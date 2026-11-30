package crosis47.minecraft.custommcmmoanvils;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.event.world.WorldUnloadEvent;

final class JavaAnvilVisuals implements Listener, AutoCloseable {
    private static final String HANDLER = "custommcmmoanvils_terrain";
    private final CustomMcMMOAnvils plugin;
    private final JavaAnvilPackets packets;
    private final Map<NamespacedKey, WorldIndex> worlds = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerChannel> viewers = new HashMap<>();

    JavaAnvilVisuals(CustomMcMMOAnvils plugin, JavaAnvilPackets packets) {
        this.plugin = plugin;
        this.packets = packets;
        plugin.getServer().getWorlds().forEach(this::index);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onWorldInit(WorldInitEvent event) {
        index(event.getWorld());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        worlds.remove(event.getWorld().getKey());
    }

    private WorldIndex index(World world) {
        return worlds.computeIfAbsent(world.getKey(), key -> new WorldIndex(world.getMinHeight() >> 4));
    }

    void replace(Chunk chunk, Map<Integer, Map<Integer, AnvilType>> stations) {
        var index = index(chunk.getWorld());
        if (stations.isEmpty()) {
            index.chunks.remove(chunk.getChunkKey());
        } else {
            index.chunks.put(chunk.getChunkKey(), Map.copyOf(stations));
        }
    }

    void forget(Chunk chunk) {
        var index = worlds.get(chunk.getWorld().getKey());
        if (index != null) index.chunks.remove(chunk.getChunkKey());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        var player = event.getPlayer();
        if (BedrockPlayerDetector.isBedrockPlayer(player)) {
            return;
        }
        try {
            var channel = packets.channel(player);
            var view = new PlayerChannel(channel, index(player.getWorld()), player.getUniqueId());
            channel.pipeline().addBefore("packet_handler", HANDLER, view);
            viewers.put(player.getUniqueId(), view);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not install Java anvil rendering for " + player.getName(), e);
            player.kick(net.kyori.adventure.text.Component.text("The server could not initialize custom anvil rendering."));
        }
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
        if (view == null) return;
        boolean loaded;
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> loaded = true;
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> loaded = false;
            default -> { return; }
        }
        if (view.custom == loaded) return;
        view.custom = loaded;
        refresh(player);
    }

    private void refresh(Player player) {
        for (var chunk : player.getSentChunks()) {
            if (chunk.isLoaded() && chunk.getWorld().equals(player.getWorld())) {
                plugin.forStations(chunk, (block, type) -> player.sendBlockChange(block.getLocation(), block.getBlockData()));
            }
        }
    }

    @Override
    public void close() {
        for (var player : plugin.getServer().getOnlinePlayers()) {
            var view = viewers.remove(player.getUniqueId());
            if (view == null) continue;
            if (view.custom) {
                view.custom = false;
                player.removeResourcePacks(JavaAnvilPack.PACK_ID);
            }
            refresh(player);
            detach(view);
        }
        viewers.clear();
    }

    private void detach(PlayerChannel viewer) {
        if (viewer != null && viewer.channel.pipeline().context(viewer) != null) {
            viewer.channel.pipeline().remove(viewer);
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

        PlayerChannel(Channel channel, WorldIndex world, UUID playerId) {
            this.channel = channel;
            this.world = world;
            this.playerId = playerId;
        }

        @Override
        public void write(ChannelHandlerContext context, Object packet, ChannelPromise promise) {
            Object replacement;
            try {
                var dimension = packets.newWorld(packet);
                if (dimension != null) {
                    var destination = worlds.get(dimension);
                    if (destination == null) throw new IllegalStateException("Unindexed Java dimension " + dimension);
                    world = destination;
                }
                replacement = packets.rewrite(packet, world, custom);
            } catch (RuntimeException e) {
                promise.tryFailure(e);
                plugin.getLogger().log(Level.SEVERE, "Could not rewrite Java anvil packet for " + playerId, e);
                context.close();
                return;
            }
            context.write(replacement, promise);
        }
    }
}
