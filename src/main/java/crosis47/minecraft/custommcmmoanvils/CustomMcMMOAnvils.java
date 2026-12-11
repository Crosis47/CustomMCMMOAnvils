package crosis47.minecraft.custommcmmoanvils;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.gmail.nossr50.mcMMO;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import io.papermc.paper.event.player.PlayerPickBlockEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class CustomMcMMOAnvils extends JavaPlugin implements Listener {
    private static final String SUPPORTED_MCMMO = "2.3.002";
    private static final String BEDROCK_PACK_FILE = "custom-mcmmo-anvils-bedrock.mcpack";
    private static final List<AnvilType> ANVIL_TYPES = List.of(AnvilType.values());
    private final EnumSet<AnvilType> registeredRecipes = EnumSet.noneOf(AnvilType.class);
    private final Set<Block> pendingBedrockUpdates = new HashSet<>();
    private final Map<NamespacedKey, JavaAnvilVisuals.WorldIndex> stationViews = new ConcurrentHashMap<>();
    private final Map<Block, PendingPlacement> pendingPlacements = new HashMap<>();
    private final Map<Block, PendingBreak> pendingBreaks = new HashMap<>();
    private AnvilIntegration anvilIntegration;
    private JavaAnvilPack javaPack;
    private JavaAnvilVisuals javaVisuals;
    private boolean attemptedJavaStartup;
    private BedrockAnvilVisuals bedrockVisuals;

    @Override
    public void onEnable() {
        var dependency = getServer().getPluginManager().getPlugin("mcMMO");
        if (!(dependency instanceof mcMMO mcmmo)
                || !SUPPORTED_MCMMO.equals(mcmmo.getPluginMeta().getVersion())) {
            getLogger().severe("This prototype requires mcMMO " + SUPPORTED_MCMMO + ".");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        var configuredMaterial = mcmmo.getGeneralConfig().getRepairAnvilMaterial();
        if (configuredMaterial == null || configuredMaterial.isBlock()) {
            getLogger().severe("Set Skills.Repair.Anvil_Material in mcMMO config.yml to an item-only "
                    + "material such as STICK, then restart the server.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        var salvageMaterial = mcmmo.getGeneralConfig().getSalvageAnvilMaterial();
        boolean salvageConfigured = salvageMaterial != null && !salvageMaterial.isBlock()
                && salvageMaterial != configuredMaterial;
        if (!salvageConfigured) {
            getLogger().warning("Set Skills.Salvage.Anvil_Material in mcMMO config.yml to a distinct item-only "
                    + "material such as BLAZE_ROD, then restart to enable the mcMMO Salvage Anvil.");
        }
        anvilIntegration = new AnvilIntegration(mcmmo);
        for (var type : ANVIL_TYPES) {
            if (type == AnvilType.SALVAGE && !salvageConfigured) {
                continue;
            }
            if (!getServer().addRecipe(type.recipe())) {
                getLogger().severe("Could not register the recipe for " + type.displayName() + ".");
                getServer().getPluginManager().disablePlugin(this);
                return;
            }
            registeredRecipes.add(type);
        }
        getServer().getPluginManager().registerEvents(this, this);
        configureBedrockPack();
        for (var world : Bukkit.getWorlds()) {
            stationViews.put(world.getKey(), new JavaAnvilVisuals.WorldIndex(world.getMinHeight() >> 4));
            for (var chunk : world.getLoadedChunks()) {
                indexStations(chunk);
                if (chunk.isEntitiesLoaded()) {
                    removeLegacyDisplays(List.of(chunk.getEntities()));
                }
            }
        }
    }

    private void configureBedrockPack() {
        var pack = getDataFolder().toPath().resolve("resource-packs").resolve(BEDROCK_PACK_FILE);
        try (var bundled = getResource("bedrock/" + BEDROCK_PACK_FILE)) {
            if (bundled == null) {
                throw new IOException("Missing bundled Bedrock resource pack.");
            }
            Files.createDirectories(pack.getParent());
            Files.copy(bundled, pack, StandardCopyOption.REPLACE_EXISTING);
            var geyser = getServer().getPluginManager().getPlugin("Geyser-Spigot");
            if (geyser != null && geyser.isEnabled()) {
                bedrockVisuals = new BedrockAnvilVisuals(this, pack);
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            getLogger().log(Level.WARNING, "Could not set up the mcMMO anvil Bedrock pack.", e);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onServerLoad(ServerLoadEvent event) {
        if (attemptedJavaStartup) {
            return;
        }
        attemptedJavaStartup = true;
        JavaAnvilPack delivery = null;
        JavaAnvilVisuals visuals = null;
        YamlConfiguration settings = null;
        try {
            var exported = JavaAnvilPack.export(this);
            settings = JavaAnvilPack.loadSettings(this);
            delivery = JavaAnvilPack.install(this, exported, settings);
            if (delivery == null) {
                return;
            }
            visuals = new JavaAnvilVisuals(this, new JavaAnvilPackets(), delivery, stationViews);
            getServer().getPluginManager().registerEvents(visuals, this);
            delivery.logHosting();
            javaVisuals = visuals;
            javaPack = delivery;
        } catch (IOException | RuntimeException | LinkageError e) {
            getLogger().log(Level.WARNING, "Java anvil pack delivery and terrain rendering are unavailable. "
                    + "Java players will see vanilla anvil models.", e);
        } finally {
            if (javaPack == null) {
                try {
                    if (visuals != null) visuals.close();
                } finally {
                    if (delivery != null) delivery.close();
                }
            }
            if (settings != null) JavaAnvilPack.warnAboutLegacyPacks(this, settings, javaPack != null);
        }
    }

    @Override
    public void onDisable() {
        if (javaVisuals != null) {
            javaVisuals.close();
            javaVisuals = null;
        }
        if (javaPack != null) {
            javaPack.close();
            javaPack = null;
        }
        attemptedJavaStartup = false;
        if (bedrockVisuals != null) {
            for (var player : getServer().getOnlinePlayers()) {
                if (bedrockVisuals.canRender(player)) {
                    for (var chunk : player.getSentChunks()) {
                        if (chunk.isLoaded() && chunk.getWorld().equals(player.getWorld())) {
                            forStations(chunk, (block, type) ->
                                    player.sendBlockChange(block.getLocation(), block.getBlockData()));
                        }
                    }
                }
            }
            bedrockVisuals.close();
        }
        for (var type : registeredRecipes) {
            getServer().removeRecipe(type.itemKey());
        }
        registeredRecipes.clear();
        stationViews.clear();
        pendingPlacements.clear();
        pendingBreaks.clear();
        pendingBedrockUpdates.clear();
    }

    private AnvilType anvilItemType(ItemStack item) {
        if (item == null || item.isEmpty() || item.getType() != Material.ANVIL) {
            return null;
        }
        var data = item.getPersistentDataContainer();
        for (var type : ANVIL_TYPES) {
            if (data.has(type.itemKey(), PersistentDataType.BYTE)) {
                return type;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void requireSupportedPlacement(BlockPlaceEvent event) {
        var type = anvilItemType(event.getItemInHand());
        if (type != null && !event.getBlockPlaced().getRelative(BlockFace.DOWN)
                .getBlockData().isFaceSturdy(BlockFace.UP, BlockSupport.FULL)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text("The " + type.displayName() + " needs a solid block beneath it."));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!event.canBuild()) {
            return;
        }
        var block = event.getBlockPlaced();
        var type = anvilItemType(event.getItemInHand());
        if (type == null && indexedType(block) == null) {
            return;
        }
        var placement = new PendingPlacement(event, type, block.getBlockData());
        pendingPlacements.put(block, placement);
        // On Paper, the placement's physics normally arrives after the event is accepted.
        // Check on the next tick too for placements that did not send that notification.
        Bukkit.getScheduler().runTask(this, () -> completePlacement(block, placement));
    }

    private void completePlacement(Block block, PendingPlacement placement) {
        if (!pendingPlacements.remove(block, placement) || placement.event().isCancelled()
                || !placement.event().canBuild() || !isLoaded(block)
                || !block.getBlockData().equals(placement.data())) {
            return;
        }
        var chunk = block.getChunk();
        var data = chunk.getPersistentDataContainer();
        var type = placement.type();
        boolean indexChanged = false;
        for (var candidate : ANVIL_TYPES) {
            var key = placedKey(block, candidate);
            if (data.has(key, PersistentDataType.STRING)) {
                data.remove(key);
                indexChanged = true;
            }
        }
        if (type != null && block.getType() == Material.ANVIL) {
            // A placement token protects a new station from delayed cleanup for a previous block.
            data.set(placedKey(block, type), PersistentDataType.STRING, UUID.randomUUID().toString());
            indexChanged = true;
            if (bedrockVisuals != null) pendingBedrockUpdates.add(block);
            if (registeredRecipes.contains(type)) {
                anvilIntegration.placed(type, placement.event().getPlayer());
            }
        }
        if (indexChanged) {
            indexStations(chunk);
            if (javaVisuals != null) javaVisuals.refreshStation(block, chunk);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        var action = event.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        var type = placedAnvilType(event.getClickedBlock());
        if (type == null) {
            return;
        }
        if (bedrockVisuals != null && bedrockVisuals.canRender(event.getPlayer())) {
            // A cancelled interaction can make Paper resend the authoritative block state.
            pendingBedrockUpdates.add(event.getClickedBlock());
        }
        if (registeredRecipes.contains(type)) {
            anvilIntegration.interact(type, event);
        } else if (action == Action.RIGHT_CLICK_BLOCK) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                event.getPlayer().sendMessage(Component.text("The " + type.displayName() + " is disabled."));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent event) {
        var block = event.getBlock();
        var pending = pendingPlacements.get(block);
        if (pending != null) completePlacement(block, pending);
        var type = placedAnvilType(block);
        if (type == null) {
            return;
        }
        var placement = new PendingBreak(event, type);
        pendingBreaks.put(block, placement);
        // Physics can retire the chunk record before Paper calls the drop event.
        // Keep the break's type separately and check its token for the deferred fallback.
        var token = placementToken(block, type);
        Bukkit.getScheduler().runTask(this, () -> {
            pendingBreaks.remove(block, placement);
            if (!event.isCancelled()) {
                reconcileRemoval(block, type, token);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent event) {
        var block = event.getBlock();
        if (event.getBlockState().getType() != Material.ANVIL) {
            return;
        }
        var placement = pendingBreaks.get(block);
        if (placement == null || placement.event().isCancelled()
                || !placement.event().getPlayer().equals(event.getPlayer())) {
            return;
        }
        for (var drop : event.getItems()) {
            var stack = drop.getItemStack();
            if (!stack.isEmpty() && stack.getType() == Material.ANVIL) {
                placement.type().decorate(stack);
                drop.setItemStack(stack);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickAnvil(PlayerPickBlockEvent event) {
        var player = event.getPlayer();
        var mode = player.getGameMode();
        if (mode != GameMode.CREATIVE && mode != GameMode.SURVIVAL) {
            return;
        }
        var type = placedAnvilType(event.getBlock());
        if (type == null) {
            return;
        }

        var inventory = player.getInventory();
        int owned = findAnvilSlot(inventory.getStorageContents(), type);
        if (owned != -1) {
            if (owned < 9) event.setTargetSlot(owned);
            event.setSourceSlot(owned);
            return;
        }

        if (mode == GameMode.SURVIVAL) {
            // The original pick may have found an ordinary anvil in the inventory.
            event.setCancelled(true);
            return;
        }

        // Paper grants the original vanilla stack for source -1. Keep its slot action
        // on the current slot, then wait for all listeners before granting the station.
        int firstEmpty = inventory.firstEmpty();
        int target = firstEmpty >= 0 && firstEmpty < 9 ? firstEmpty : event.getTargetSlot();
        int held = inventory.getHeldItemSlot();
        var stack = inventory.getItem(target);
        var expected = stack == null ? null : stack.clone();
        event.setSourceSlot(held);
        event.setTargetSlot(held);
        Bukkit.getScheduler().runTask(this, () -> {
            var current = inventory.getItem(target);
            if (event.isCancelled() || event.getSourceSlot() != held || event.getTargetSlot() != held
                    || !player.isOnline() || player.isDead() || player.getGameMode() != GameMode.CREATIVE
                    || !player.getWorld().equals(event.getBlock().getWorld())
                    || inventory.getHeldItemSlot() != held || !Objects.equals(expected, current)
                    || findAnvilSlot(inventory.getStorageContents(), type) != -1) {
                return;
            }

            // Match Paper's add-and-pick behavior, including replacement when storage is full.
            int empty = inventory.firstEmpty();
            if (current != null && !current.isEmpty() && empty != -1) {
                inventory.setItem(empty, current);
            }
            inventory.setItem(target, type.newItem());
            inventory.setHeldItemSlot(target);
        });
    }

    private int findAnvilSlot(ItemStack[] contents, AnvilType type) {
        for (int slot = 0; slot < contents.length; slot++) {
            if (anvilItemType(contents[slot]) == type) {
                return slot;
            }
        }
        return -1;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void keepStationInPlace(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock && placedAnvilType(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityBlockChange(EntityChangeBlockEvent event) {
        if (event.getTo() != Material.ANVIL) {
            watchRemoval(event.getBlock(), event);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDestroy(BlockDestroyEvent event) {
        watchRemoval(event.getBlock(), event);
    }

    private void watchRemoval(Block block, Cancellable event) {
        var type = indexedType(block);
        if (type == null || !isLoaded(block)) return;
        var token = placementToken(block, type);
        Bukkit.getScheduler().runTask(this, () -> {
            if (!event.isCancelled()) reconcileRemoval(block, type, token);
        });
    }

    private void reconcileRemoval(Block block, AnvilType type, String token) {
        if (token != null && isLoaded(block) && block.getType() != Material.ANVIL
                && token.equals(placementToken(block, type))) {
            indexStations(block.getChunk());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPhysics(BlockPhysicsEvent event) {
        // The source can already have changed even if a listener cancels neighbor physics.
        // Some Bukkit writes report the source only on a neighbor's notification.
        var source = event.getSourceBlock();
        var pending = pendingPlacements.get(source);
        if (pending != null) completePlacement(source, pending);
        reconcileObservedBlock(source);
        if (!event.getBlock().equals(source)) reconcileObservedBlock(event.getBlock());
    }

    private void reconcileObservedBlock(Block block) {
        if (indexedType(block) != null && isLoaded(block) && block.getType() != Material.ANVIL) {
            indexStations(block.getChunk());
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        removeLegacyDisplays(event.getEntities());
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        indexStations(event.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        var index = stationViews.get(event.getWorld().getKey());
        if (index != null) index.forget(event.getChunk());
    }

    @EventHandler
    public void onWorldInit(WorldInitEvent event) {
        var world = event.getWorld();
        stationViews.put(world.getKey(), new JavaAnvilVisuals.WorldIndex(world.getMinHeight() >> 4));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        var world = event.getWorld();
        var index = stationViews.get(world.getKey());
        if (index != null) {
            Bukkit.getScheduler().runTask(this, () -> {
                if (!event.isCancelled() && Bukkit.getWorld(world.getUID()) != world) {
                    stationViews.remove(world.getKey(), index);
                }
            });
        }
    }

    @EventHandler
    public void onPlayerChunkLoad(PlayerChunkLoadEvent event) {
        var player = event.getPlayer();
        var chunk = event.getChunk();
        if (bedrockVisuals != null && bedrockVisuals.canRender(player)) {
            forStations(chunk, (block, type) -> sendBedrockStation(player, block, type));
        }
    }

    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        for (var block : pendingBedrockUpdates) {
            if (!isLoaded(block)) continue;
            var type = placedAnvilType(block);
            if (type == null) {
                continue;
            }
            for (var player : block.getChunk().getPlayersSeeingChunk()) {
                if (bedrockVisuals.canRender(player)) {
                    sendBedrockStation(player, block, type);
                }
            }
        }
        pendingBedrockUpdates.clear();
    }

    private void sendBedrockStation(Player player, Block block, AnvilType type) {
        var model = BedrockStationModel.of(type, block.getBlockData());
        player.sendBlockChange(block.getLocation(), model.blockData());
    }

    private AnvilType placedAnvilType(Block block) {
        return block != null && block.getType() == Material.ANVIL ? placementType(block) : null;
    }

    private String placementToken(Block block, AnvilType type) {
        return block.getChunk().getPersistentDataContainer().get(placedKey(block, type), PersistentDataType.STRING);
    }

    private AnvilType indexedType(Block block) {
        var index = stationViews.get(block.getWorld().getKey());
        return index == null ? null : index.station(block.getX(), block.getY(), block.getZ());
    }

    private boolean isLoaded(Block block) {
        var world = block.getWorld();
        return Bukkit.getWorld(world.getUID()) == world && world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private AnvilType placementType(Block block) {
        var data = block.getChunk().getPersistentDataContainer();
        for (var type : ANVIL_TYPES) {
            if (data.has(placedKey(block, type), PersistentDataType.STRING)) {
                return type;
            }
        }
        return null;
    }

    private NamespacedKey placedKey(Block block, AnvilType type) {
        return new NamespacedKey(this, type.placedPrefix() + block.getX() + "_" + block.getY() + "_" + block.getZ());
    }

    private void indexStations(Chunk chunk) {
        var world = chunk.getWorld();
        var index = stationViews.computeIfAbsent(world.getKey(),
                key -> new JavaAnvilVisuals.WorldIndex(world.getMinHeight() >> 4));
        var data = chunk.getPersistentDataContainer();
        var sections = new HashMap<Integer, Map<Integer, AnvilType>>();
        forStationRecords(chunk, data, (block, type) -> {
            if (block.getType() != Material.ANVIL) {
                data.remove(placedKey(block, type));
            } else {
                sections.computeIfAbsent(block.getY() >> 4, key -> new HashMap<>())
                        .putIfAbsent(JavaAnvilChunkSections.index(block.getX(), block.getY(), block.getZ()), type);
            }
        });
        sections.replaceAll((section, entries) -> Map.copyOf(entries));
        index.replace(chunk, sections);
    }

    private void removeLegacyDisplays(Collection<Entity> entities) {
        for (var entity : entities) {
            if (entity instanceof ItemDisplay && ANVIL_TYPES.stream().anyMatch(type ->
                    entity.getPersistentDataContainer().has(type.displayKey(), PersistentDataType.BYTE))) {
                entity.remove();
            }
        }
    }

    void forStations(Chunk chunk, BiConsumer<Block, AnvilType> action) {
        var index = stationViews.get(chunk.getWorld().getKey());
        if (index == null || !chunk.isLoaded()) return;
        boolean stale = false;
        for (var section : index.chunk(chunk.getX(), chunk.getZ()).entrySet()) {
            for (var entry : section.getValue().entrySet()) {
                int cell = entry.getKey();
                var block = chunk.getBlock(cell & 15, (section.getKey() << 4) + (cell >> 8), (cell >> 4) & 15);
                if (block.getType() == Material.ANVIL) {
                    action.accept(block, entry.getValue());
                } else {
                    stale = true;
                }
            }
        }
        if (stale && chunk.isLoaded()) indexStations(chunk);
    }

    private void forStationRecords(Chunk chunk, PersistentDataContainer data,
                                   BiConsumer<Block, AnvilType> action) {
        var keys = data.getKeys();
        for (var type : ANVIL_TYPES) {
            var prefix = type.placedPrefix();
            for (var key : keys) {
                if (!key.getNamespace().equals(type.itemKey().getNamespace()) || !key.getKey().startsWith(prefix)
                        || !data.has(key, PersistentDataType.STRING)) {
                    continue;
                }
                var coordinates = key.getKey().substring(prefix.length()).split("_");
                if (coordinates.length != 3) continue;
                int x;
                int y;
                int z;
                try {
                    x = Integer.parseInt(coordinates[0]);
                    y = Integer.parseInt(coordinates[1]);
                    z = Integer.parseInt(coordinates[2]);
                } catch (NumberFormatException invalidKey) {
                    continue;
                }
                if (x >> 4 == chunk.getX() && z >> 4 == chunk.getZ()
                        && y >= chunk.getWorld().getMinHeight() && y < chunk.getWorld().getMaxHeight()) {
                    action.accept(chunk.getBlock(x & 15, y, z & 15), type);
                }
            }
        }
    }

    private record PendingPlacement(BlockPlaceEvent event, AnvilType type, BlockData data) {}

    private record PendingBreak(BlockBreakEvent event, AnvilType type) {}
}
