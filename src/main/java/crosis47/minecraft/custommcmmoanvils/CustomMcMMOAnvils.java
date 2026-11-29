package crosis47.minecraft.custommcmmoanvils;

import com.gmail.nossr50.mcMMO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.ItemDisplay;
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
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class CustomMcMMOAnvils extends JavaPlugin implements Listener {
    private static final String SUPPORTED_MCMMO = "2.3.002";
    private static final String PACK_HOST = "PaperMCPackHoster";
    private static final String BEDROCK_PACK_FILE = "custom-mcmmo-anvils-bedrock.mcpack";
    private static final List<AnvilType> ANVIL_TYPES = List.of(AnvilType.values());
    private final EnumSet<AnvilType> registeredRecipes = EnumSet.noneOf(AnvilType.class);
    private AnvilIntegration anvilIntegration;
    private Path exportedJavaPack;
    private JavaAnvilPack javaPack;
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
            exportedJavaPack = JavaAnvilPack.export(this);
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Could not export the bundled Java resource pack.", e);
        }
        configureBedrockPack();
        reconcileLoadedChunks();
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

    private void reconcileLoadedChunks() {
        for (var world : Bukkit.getWorlds()) {
            for (var chunk : world.getLoadedChunks()) {
                if (chunk.isEntitiesLoaded()) {
                    reconcileDisplays(chunk, List.of(chunk.getEntities()));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onServerLoad(ServerLoadEvent event) {
        if (bedrockVisuals != null) {
            // Geyser builds its registries during server startup, after plugin enable.
            getServer().getScheduler().runTask(this, this::reconcileLoadedChunks);
        }
        if (exportedJavaPack != null && javaPack == null) {
            if (usesCentralPackHost()) {
                getLogger().info(PACK_HOST + " is handling Java resource pack delivery.");
                return;
            }
            try {
                javaPack = JavaAnvilPack.install(this, exportedJavaPack);
            } catch (IOException | IllegalArgumentException e) {
                getLogger().log(Level.WARNING, "Could not set up Java resource pack delivery.", e);
            }
        }
    }

    private boolean usesCentralPackHost() {
        var host = getServer().getPluginManager().getPlugin(PACK_HOST);
        if (host == null || !host.isEnabled()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(host.getClass().getMethod("isHostingPack", Path.class)
                    .invoke(host, exportedJavaPack));
        } catch (NoSuchMethodException e) {
            // Earlier host builds recognize our export but do not expose a readiness check.
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            getLogger().log(Level.WARNING, "Could not check pack delivery through " + PACK_HOST + ".", e);
            return false;
        }
    }

    @Override
    public void onDisable() {
        if (bedrockVisuals != null) {
            bedrockVisuals.close();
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
        for (var type : ANVIL_TYPES) {
            clearPlacement(chunk, placedKey(block, type), type);
        }
        var type = anvilItemType(event.getItemInHand());
        if (type != null && block.getType() == Material.ANVIL) {
            spawnDisplay(block, placedKey(block, type), type);
            if (registeredRecipes.contains(type)) {
                anvilIntegration.placed(type, event.getPlayer());
            }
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
                clearPlacement(chunk, key, type);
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
    public void keepStationInPlace(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock && placedAnvilType(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        reconcileDisplays(event.getChunk(), event.getEntities());
    }

    @EventHandler
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        if (bedrockVisuals != null) {
            for (var entity : event.getEntities()) {
                if (entity instanceof ItemDisplay) {
                    bedrockVisuals.removeStation(entity.getUniqueId());
                }
            }
        }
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

    private void spawnDisplay(Block block, NamespacedKey placementKey, AnvilType type) {
        var facing = ((Directional) block.getBlockData()).getFacing();
        float angle = switch (facing) {
            case EAST -> (float) (Math.PI / 2);
            case NORTH -> (float) Math.PI;
            case WEST -> (float) (-Math.PI / 2);
            default -> 0f;
        };
        var display = block.getWorld().spawn(block.getLocation().add(0.5, 0.5, 0.5), ItemDisplay.class, entity -> {
            entity.setItemStack(type.newItem());
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            entity.setViewRange(2);
            // Enclose the vanilla block model to avoid coplanar faces while keeping its hitbox.
            entity.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotationY(angle),
                    new Vector3f(1.008f), new Quaternionf()));
            entity.getPersistentDataContainer().set(type.displayKey(), PersistentDataType.BYTE, (byte) 1);
        });
        block.getChunk().getPersistentDataContainer().set(placementKey, PersistentDataType.STRING,
                display.getUniqueId().toString());
        if (bedrockVisuals != null) {
            bedrockVisuals.showStation(display.getUniqueId(), block, type);
        }
    }

    private void reconcileDisplays(Chunk chunk, Collection<Entity> entities) {
        var data = chunk.getPersistentDataContainer();
        var seen = new HashSet<String>();
        for (var entity : entities) {
            if (!(entity instanceof ItemDisplay)) {
                continue;
            }
            var type = displayType(entity);
            if (type == null) {
                continue;
            }
            var block = entity.getLocation().getBlock();
            var id = entity.getUniqueId().toString();
            if (block.getType() == Material.ANVIL && id.equals(data.get(placedKey(block, type), PersistentDataType.STRING))) {
                seen.add(id);
                if (bedrockVisuals != null) {
                    bedrockVisuals.showStation(entity.getUniqueId(), block, type);
                }
            } else {
                if (bedrockVisuals != null) {
                    bedrockVisuals.removeStation(entity.getUniqueId());
                }
                entity.remove();
            }
        }
        var keys = data.getKeys();
        for (var type : ANVIL_TYPES) {
            var prefix = type.placedPrefix();
            for (var key : keys) {
                if (!key.getNamespace().equals(type.itemKey().getNamespace()) || !key.getKey().startsWith(prefix)
                        || !data.has(key, PersistentDataType.STRING)
                        || seen.contains(data.get(key, PersistentDataType.STRING))) {
                    continue;
                }
                var coordinates = key.getKey().substring(prefix.length()).split("_");
                var block = chunk.getWorld().getBlockAt(Integer.parseInt(coordinates[0]),
                        Integer.parseInt(coordinates[1]), Integer.parseInt(coordinates[2]));
                if (block.getType() == Material.ANVIL) {
                    spawnDisplay(block, key, type);
                } else {
                    data.remove(key);
                }
            }
        }
    }

    private AnvilType displayType(Entity entity) {
        var data = entity.getPersistentDataContainer();
        for (var type : ANVIL_TYPES) {
            if (data.has(type.displayKey(), PersistentDataType.BYTE)) {
                return type;
            }
        }
        return null;
    }

    private void clearPlacement(Chunk chunk, NamespacedKey key, AnvilType type) {
        var data = chunk.getPersistentDataContainer();
        var id = data.get(key, PersistentDataType.STRING);
        if (id != null) {
            var displayId = UUID.fromString(id);
            if (bedrockVisuals != null) {
                bedrockVisuals.removeStation(displayId);
            }
            var entity = Bukkit.getEntity(displayId);
            if (entity instanceof ItemDisplay
                    && entity.getPersistentDataContainer().has(type.displayKey(), PersistentDataType.BYTE)) {
                entity.remove();
            }
            data.remove(key);
        }
    }
}
