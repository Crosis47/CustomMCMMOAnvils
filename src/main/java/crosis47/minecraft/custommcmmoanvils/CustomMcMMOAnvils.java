package crosis47.minecraft.custommcmmoanvils;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.gmail.nossr50.mcMMO;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import io.papermc.paper.event.player.PlayerPickBlockEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class CustomMcMMOAnvils extends JavaPlugin implements Listener {
    private static final String SUPPORTED_MCMMO = "2.3.002";
    private static final String BEDROCK_PACK_FILE = "custom-mcmmo-anvils-bedrock.mcpack";
    private static final List<AnvilType> ANVIL_TYPES = List.of(AnvilType.values());
    private final EnumSet<AnvilType> registeredRecipes = EnumSet.noneOf(AnvilType.class);
    private final Set<Block> pendingBedrockUpdates = new HashSet<>();
    private AnvilIntegration anvilIntegration;
    private Path exportedJavaPack;
    private JavaAnvilPack javaPack;
    private JavaAnvilVisuals javaVisuals;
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
        try {
            var packets = new JavaAnvilPackets();
            exportedJavaPack = JavaAnvilPack.export(this);
            javaVisuals = new JavaAnvilVisuals(this, packets);
        } catch (IOException | RuntimeException | LinkageError e) {
            getLogger().log(Level.SEVERE, "Could not initialize native Java anvil rendering.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        configureBedrockPack();
        for (var world : Bukkit.getWorlds()) {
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
        if (exportedJavaPack != null && javaPack == null) {
            try {
                javaPack = JavaAnvilPack.install(this, exportedJavaPack);
            } catch (IOException | IllegalArgumentException e) {
                getLogger().log(Level.WARNING, "Could not set up Java resource pack delivery.", e);
            }
        }
    }

    @Override
    public void onDisable() {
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
        if (javaVisuals != null) {
            javaVisuals.close();
        }
        if (javaPack != null) {
            javaPack.close();
        }
        for (var type : registeredRecipes) {
            getServer().removeRecipe(type.itemKey());
        }
        registeredRecipes.clear();
    }

    private AnvilType anvilItemType(ItemStack item) {
        if (item.getType() == Material.ANVIL) {
            var data = item.getItemMeta().getPersistentDataContainer();
            for (var type : ANVIL_TYPES) {
                if (data.has(type.itemKey(), PersistentDataType.BYTE)) {
                    return type;
                }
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
        var chunk = block.getChunk();
        var data = chunk.getPersistentDataContainer();
        var type = anvilItemType(event.getItemInHand());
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
                anvilIntegration.placed(type, event.getPlayer());
            }
        }
        if (indexChanged) indexStations(chunk);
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

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        var block = event.getBlock();
        var type = placedAnvilType(block);
        if (type == null) {
            return;
        }
        var key = placedKey(block, type);
        var chunk = block.getChunk();
        var placement = chunk.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        // Drops are processed after BlockBreakEvent. Keep the placement until they are tagged.
        Bukkit.getScheduler().runTask(this, () -> {
            if (block.getType() != Material.ANVIL
                    && placement.equals(chunk.getPersistentDataContainer().get(key, PersistentDataType.STRING))) {
                chunk.getPersistentDataContainer().remove(key);
                if (chunk.isLoaded()) indexStations(chunk);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent event) {
        var block = event.getBlock();
        if (event.getBlockState().getType() != Material.ANVIL) {
            return;
        }
        var type = placementType(block);
        if (type == null) {
            return;
        }
        for (var drop : event.getItems()) {
            if (drop.getItemStack().getType() == Material.ANVIL) {
                drop.setItemStack(type.newItem());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickAnvil(PlayerPickBlockEvent event) {
        var mode = event.getPlayer().getGameMode();
        if (mode != GameMode.CREATIVE && mode != GameMode.SURVIVAL) {
            return;
        }
        var type = placedAnvilType(event.getBlock());
        if (type == null) {
            return;
        }

        var inventory = event.getPlayer().getInventory();
        var item = type.newItem();
        var contents = inventory.getStorageContents();
        int empty = -1;
        for (int slot = 0; slot < contents.length; slot++) {
            var stack = contents[slot];
            if (stack == null || stack.getType().isAir()) {
                if (empty == -1) empty = slot;
            } else if (item.isSimilar(stack)) {
                if (slot < 9) event.setTargetSlot(slot);
                event.setSourceSlot(slot);
                return;
            }
        }

        if (mode == GameMode.SURVIVAL) {
            // The original pick may have found an ordinary anvil in the inventory.
            event.setCancelled(true);
            return;
        }

        // Paper exposes slot redirection, and the event's picked item is a copy.
        // Put the custom item in the target so Paper selects and syncs that slot normally.
        int target = event.getTargetSlot();
        if (empty >= 0 && empty < 9) {
            target = empty;
        } else if (empty >= 0 && contents[target] != null && !contents[target].getType().isAir()) {
            inventory.setItem(empty, contents[target]);
        }
        inventory.setItem(target, item);
        event.setSourceSlot(target);
        event.setTargetSlot(target);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void keepStationInPlace(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock && placedAnvilType(event.getBlock()) != null) {
            event.setCancelled(true);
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
        javaVisuals.forget(event.getChunk());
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
        var sections = new HashMap<Integer, Map<Integer, AnvilType>>();
        forStationRecords(chunk, (block, type) -> {
            if (block.getType() == Material.ANVIL) {
                sections.computeIfAbsent(block.getY() >> 4, key -> new HashMap<>())
                        .putIfAbsent(JavaAnvilChunkSections.index(block.getX(), block.getY(), block.getZ()), type);
            } else {
                chunk.getPersistentDataContainer().remove(placedKey(block, type));
            }
        });
        sections.replaceAll((section, entries) -> Map.copyOf(entries));
        javaVisuals.replace(chunk, sections);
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
        forStationRecords(chunk, (block, type) -> {
            if (block.getType() == Material.ANVIL) {
                action.accept(block, type);
            }
        });
    }

    private void forStationRecords(Chunk chunk, BiConsumer<Block, AnvilType> action) {
        var data = chunk.getPersistentDataContainer();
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
}
