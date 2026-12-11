package crosis47.minecraft.custommcmmoanvils;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import java.net.URI;
import java.nio.channels.ClosedChannelException;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

final class JavaAnvilVisuals implements Listener, AutoCloseable {
    private static final String HANDLER = "custommcmmoanvils_terrain";
    private final CustomMcMMOAnvils plugin;
    private final JavaAnvilPackets packets;
    private final JavaAnvilPack delivery;
    private final Map<NamespacedKey, WorldIndex> worlds;
    private final Map<UUID, PlayerChannel> viewers = new HashMap<>();

    JavaAnvilVisuals(CustomMcMMOAnvils plugin, JavaAnvilPackets packets, JavaAnvilPack delivery,
                     Map<NamespacedKey, WorldIndex> worlds) {
        this.plugin = plugin;
        this.packets = packets;
        this.delivery = delivery;
        this.worlds = worlds;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        var player = event.getPlayer();
        if (BedrockPlayerDetector.isBedrockPlayer(player)) {
            return;
        }
        PlayerChannel view = null;
        try {
            var url = delivery.urlFor(player);
            if (url == null) return;
            var channel = packets.channel(player);
            view = new PlayerChannel(channel, worlds.get(player.getWorld().getKey()), player.getUniqueId());
            channel.pipeline().addBefore("packet_handler", HANDLER, view);
            viewers.put(player.getUniqueId(), view);
            scheduleOffer(player, view, url);
        } catch (RuntimeException | LinkageError e) {
            viewers.remove(player.getUniqueId(), view);
            detach(view);
            plugin.getLogger().log(Level.WARNING, "Could not prepare the Java anvil pack for " + player.getName(), e);
        }
    }

    private void scheduleOffer(Player player, PlayerChannel view, URI url) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (viewers.get(player.getUniqueId()) != view) return;
            if (!player.isOnline() || !view.channel.isActive() || BedrockPlayerDetector.isBedrockPlayer(player)) {
                detach(viewers.remove(player.getUniqueId()));
                return;
            }
            view.packMayBeInUse = true;
            try {
                delivery.offer(player, url);
            } catch (RuntimeException | LinkageError e) {
                // The offer might already be queued. Keep the handler until the connection closes.
                view.channel.close();
                plugin.getLogger().log(Level.WARNING, "Could not offer the Java anvil pack to " + player.getName(), e);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        detach(viewers.remove(event.getPlayer().getUniqueId()));
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        if (!JavaAnvilPack.PACK_ID.equals(event.getID())) return;
        var player = event.getPlayer();
        var view = viewers.get(player.getUniqueId());
        if (view == null || !view.packMayBeInUse) return;
        boolean loaded;
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> loaded = true;
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
                view.packMayBeInUse = false;
                loaded = false;
            }
            default -> { return; }
        }
        if (view.custom != loaded) {
            view.custom = loaded;
            refresh(player);
        }
        delivery.onPackStatus(event);
    }

    private void refresh(Player player) {
        for (var chunk : player.getSentChunks()) {
            if (chunk.isLoaded() && chunk.getWorld().equals(player.getWorld())) {
                plugin.forStations(chunk, (block, type) -> player.sendBlockChange(block.getLocation(), block.getBlockData()));
            }
        }
    }

    void refreshStation(Block block, Chunk chunk) {
        for (var player : chunk.getPlayersSeeingChunk()) {
            var viewer = viewers.get(player.getUniqueId());
            if (viewer != null && viewer.custom) {
                player.sendBlockChange(block.getLocation(), block.getBlockData());
            }
        }
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        viewers.values().forEach(this::detach);
        viewers.clear();
    }

    private void detach(PlayerChannel viewer) {
        if (viewer == null) return;
        if (viewer.packMayBeInUse) {
            // Pack removal is asynchronous on the client. Keep remapping until disconnect.
            viewer.channel.close();
        } else {
            try {
                viewer.channel.pipeline().remove(viewer);
            } catch (NoSuchElementException ignored) {
                // The channel already removed this handler.
            }
        }
    }

    static final class WorldIndex {
        private final int firstSection;
        private final Map<Long, Map<Integer, Map<Integer, AnvilType>>> chunks = new ConcurrentHashMap<>();

        WorldIndex(int firstSection) {
            this.firstSection = firstSection;
        }

        int firstSection() {
            return firstSection;
        }

        void replace(Chunk chunk, Map<Integer, Map<Integer, AnvilType>> stations) {
            if (stations.isEmpty()) {
                forget(chunk);
            } else {
                chunks.put(chunk.getChunkKey(), Map.copyOf(stations));
            }
        }

        void forget(Chunk chunk) {
            chunks.remove(chunk.getChunkKey());
        }

        Map<Integer, Map<Integer, AnvilType>> chunk(int x, int z) {
            return chunks.getOrDefault(Chunk.getChunkKey(x, z), Map.of());
        }

        AnvilType station(int x, int y, int z) {
            var entries = chunk(x >> 4, z >> 4).get(y >> 4);
            return entries == null ? null : entries.get(JavaAnvilChunkSections.index(x, y, z));
        }
    }

    private final class PlayerChannel extends ChannelOutboundHandlerAdapter {
        private final Channel channel;
        private final UUID playerId;
        private WorldIndex world;
        private volatile boolean custom;
        private boolean packMayBeInUse;
        private boolean failed;

        PlayerChannel(Channel channel, WorldIndex world, UUID playerId) {
            this.channel = channel;
            this.world = world;
            this.playerId = playerId;
        }

        @Override
        public void write(ChannelHandlerContext context, Object packet, ChannelPromise promise) {
            if (failed) {
                ReferenceCountUtil.release(packet);
                promise.tryFailure(new ClosedChannelException());
                return;
            }
            Object replacement;
            try {
                var dimension = packets.newWorld(packet);
                if (dimension != null) {
                    var destination = worlds.get(dimension);
                    if (destination == null) throw new IllegalStateException("Unindexed Java dimension " + dimension);
                    world = destination;
                }
                replacement = packets.rewrite(packet, world, custom);
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                ReferenceCountUtil.release(packet);
                promise.tryFailure(e);
                plugin.getLogger().log(Level.SEVERE, "Could not rewrite Java anvil packet for " + playerId, e);
                context.close();
                return;
            }
            context.write(replacement, promise);
        }
    }
}
