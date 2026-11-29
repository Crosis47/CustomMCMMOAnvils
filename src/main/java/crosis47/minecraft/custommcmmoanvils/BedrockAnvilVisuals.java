package crosis47.minecraft.custommcmmoanvils;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.block.Block;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.entity.custom.CustomEntityDefinition;
import org.geysermc.geyser.api.entity.data.GeyserEntityDataTypes;
import org.geysermc.geyser.api.event.EventRegistrar;
import org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineCustomItemsEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntitiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.item.custom.v2.CustomItemBedrockOptions;
import org.geysermc.geyser.api.item.custom.v2.CustomItemDefinition;
import org.geysermc.geyser.api.pack.PackCodec;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.geysermc.geyser.api.util.CreativeCategory;
import org.geysermc.geyser.api.util.Identifier;

final class BedrockAnvilVisuals implements Listener, AutoCloseable {
    private static final float MODEL_SCALE = 1.008f;
    private final CustomMcMMOAnvils plugin;
    private final GeyserApi geyser;
    private final EventRegistrar owner;
    private final Map<AnvilType, CustomEntityDefinition> definitions = new EnumMap<>(AnvilType.class);
    private final Map<UUID, ArmorStand> stands = new HashMap<>();
    // Bukkit owns the stands, but Geyser translates their spawn packets on session threads.
    private final Map<UUID, CustomEntityDefinition> spawnDefinitions = new ConcurrentHashMap<>();
    private volatile boolean entitiesRegistered;

    BedrockAnvilVisuals(CustomMcMMOAnvils plugin, Path pack) {
        this.plugin = plugin;
        geyser = GeyserApi.api();
        owner = EventRegistrar.of(plugin);
        for (var type : AnvilType.values()) {
            definitions.put(type, CustomEntityDefinition.of(type.itemKey() + "_station"));
        }
        var events = geyser.eventBus();
        try {
            events.subscribe(owner, GeyserDefineResourcePacksEvent.class,
                    event -> event.register(ResourcePack.create(PackCodec.path(pack))));
            events.subscribe(owner, GeyserDefineCustomItemsEvent.class, this::registerItems);
            events.subscribe(owner, GeyserDefineEntitiesEvent.class, event -> {
                definitions.values().forEach(event::register);
                entitiesRegistered = true;
                plugin.getLogger().info("Registered the mcMMO anvil models with Geyser.");
            });
            events.subscribe(owner, ServerSpawnEntityEvent.class, this::translateSpawn);
        } catch (RuntimeException | LinkageError e) {
            events.unregisterAll(owner);
            throw e;
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    private void registerItems(GeyserDefineCustomItemsEvent event) {
        var vanillaAnvil = Identifier.of("minecraft:anvil");
        for (var type : AnvilType.values()) {
            var id = Identifier.of(type.itemKey().toString());
            event.register(vanillaAnvil, CustomItemDefinition.builder(id, id)
                    .displayName(type.displayName())
                    .bedrockOptions(CustomItemBedrockOptions.builder()
                            .icon(id.toString())
                            .creativeCategory(CreativeCategory.ITEMS))
                    .build());
        }
    }

    private void translateSpawn(ServerSpawnEntityEvent event) {
        var definition = spawnDefinitions.get(event.uuid());
        if (definition != null) {
            event.definition(definition);
            event.preSpawnConsumer(entity -> {
                entity.override(GeyserEntityDataTypes.SCALE, MODEL_SCALE);
                entity.override(GeyserEntityDataTypes.WIDTH, 0f);
                entity.override(GeyserEntityDataTypes.HEIGHT, 0f);
            });
        }
    }

    void showStation(UUID displayId, Block block, AnvilType type) {
        if (!entitiesRegistered || stands.containsKey(displayId)) {
            return;
        }
        var location = block.getLocation().add(0.5, 0, 0.5);
        location.setYaw(switch (((Directional) block.getBlockData()).getFacing()) {
            case EAST -> -90;
            case NORTH -> 180;
            case WEST -> 90;
            default -> 0;
        });
        // Geyser can translate a marker armor stand into a custom model. The real block
        // below it still handles placement, breakage, interaction, and collision.
        var stand = block.getWorld().spawn(location, ArmorStand.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setGravity(false);
            entity.setMarker(true);
            spawnDefinitions.put(entity.getUniqueId(), definitions.get(type));
        });
        stands.put(displayId, stand);
        for (var player : block.getWorld().getPlayers()) {
            if (geyser.isBedrockPlayer(player.getUniqueId())) {
                player.showEntity(plugin, stand);
            }
        }
    }

    void removeStation(UUID displayId) {
        var stand = stands.remove(displayId);
        if (stand != null) {
            stand.remove();
            spawnDefinitions.remove(stand.getUniqueId());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        showStations(event.getPlayer());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        showStations(event.getPlayer());
    }

    private void showStations(Player player) {
        if (geyser.isBedrockPlayer(player.getUniqueId())) {
            for (var stand : stands.values()) {
                if (stand.getWorld().equals(player.getWorld())) {
                    player.showEntity(plugin, stand);
                }
            }
        }
    }

    @Override
    public void close() {
        geyser.eventBus().unregisterAll(owner);
        stands.values().forEach(ArmorStand::remove);
        stands.clear();
        spawnDefinitions.clear();
    }
}
