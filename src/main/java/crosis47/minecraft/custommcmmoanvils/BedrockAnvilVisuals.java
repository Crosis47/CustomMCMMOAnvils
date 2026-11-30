package crosis47.minecraft.custommcmmoanvils;

import java.nio.file.Path;
import java.util.Locale;
import org.bukkit.entity.Player;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.block.custom.CustomBlockData;
import org.geysermc.geyser.api.block.custom.component.BoxComponent;
import org.geysermc.geyser.api.block.custom.component.CustomBlockComponents;
import org.geysermc.geyser.api.block.custom.component.GeometryComponent;
import org.geysermc.geyser.api.block.custom.component.MaterialInstance;
import org.geysermc.geyser.api.block.custom.component.TransformationComponent;
import org.geysermc.geyser.api.event.EventRegistrar;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineCustomBlocksEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineCustomItemsEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.item.custom.v2.CustomItemBedrockOptions;
import org.geysermc.geyser.api.item.custom.v2.CustomItemDefinition;
import org.geysermc.geyser.api.pack.PackCodec;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.geysermc.geyser.api.util.CreativeCategory;
import org.geysermc.geyser.api.util.Identifier;

final class BedrockAnvilVisuals implements AutoCloseable {
    private final GeyserApi geyser = GeyserApi.api();
    private final EventRegistrar owner;
    private volatile boolean blocksRegistered;

    BedrockAnvilVisuals(CustomMcMMOAnvils plugin, Path pack) {
        owner = EventRegistrar.of(plugin);
        var events = geyser.eventBus();
        try {
            events.subscribe(owner, GeyserDefineResourcePacksEvent.class,
                    event -> event.register(ResourcePack.create(PackCodec.path(pack))));
            events.subscribe(owner, GeyserDefineCustomItemsEvent.class, this::registerItems);
            events.subscribe(owner, GeyserDefineCustomBlocksEvent.class, this::registerBlocks);
        } catch (RuntimeException | LinkageError e) {
            events.unregisterAll(owner);
            throw e;
        }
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

    private void registerBlocks(GeyserDefineCustomBlocksEvent event) {
        for (var model : BedrockStationModel.values()) {
            var components = CustomBlockComponents.builder()
                    .displayName(model.type().displayName())
                    .geometry(GeometryComponent.builder().identifier("geometry.custommcmmoanvils.station").build())
                    .materialInstance("*", material(model.type().itemKey().getKey()))
                    .materialInstance("top", material(model.type().itemKey().getKey() + "_top"))
                    .transformation(new TransformationComponent(0, -model.rotation(), 0))
                    .selectionBox(new BoxComponent(-6, 0, -8, 12, 16, 16))
                    .collisionBoxes(
                            new BoxComponent(-6, 0, -6, 12, 4, 12),
                            new BoxComponent(-4, 4, -5, 8, 1, 10),
                            new BoxComponent(-2, 5, -4, 4, 5, 8),
                            new BoxComponent(-5, 10, -8, 10, 6, 16))
                    .destructibleByMining(5f)
                    .lightDampening(0)
                    .build();
            var name = "custommcmmoanvils_" + model.name().toLowerCase(Locale.ROOT);
            var block = CustomBlockData.builder().name(name).components(components).build();
            event.register(block);
            event.registerOverride(model.identifier(), block.blockStateBuilder().build());
        }
        blocksRegistered = true;
    }

    private MaterialInstance material(String texture) {
        return MaterialInstance.builder().texture(texture).renderMethod("opaque")
                .faceDimming(true).ambientOcclusionExponent(1f).build();
    }

    boolean canRender(Player player) {
        return blocksRegistered && geyser.isBedrockPlayer(player.getUniqueId());
    }

    @Override
    public void close() {
        geyser.eventBus().unregisterAll(owner);
    }
}
