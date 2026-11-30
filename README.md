# Custom mcMMO Anvils

This plugin adds the mcMMO Repair Anvil and mcMMO Salvage Anvil to Paper 26.3 with mcMMO 2.3.002.
Both recipes use three ingots across the top, one block in the center, and three blocks across the bottom. Use iron for Repair and gold for Salvage. Each recipe costs 39 ingots' worth of metal.

Place a station on a solid surface and right-click it with an eligible item while in Survival mode.
The iron station uses mcMMO Repair and the gold station uses mcMMO Salvage, including the normal Salvage unlock requirements.
Right-click again when mcMMO asks for confirmation.

## Local setup

1. Build the plugin with Java 25 and `mvn clean package`. Put the resulting JAR in the Paper server's `plugins` directory alongside mcMMO.
2. In `plugins/mcMMO/config.yml`, set `Skills.Repair.Anvil_Material` to `STICK` and `Skills.Salvage.Anvil_Material` to `BLAZE_ROD`, then restart. These item-only materials turn off the original iron and gold block matches. With the old Salvage setting, the custom gold recipe and station remain disabled until the setting is updated.
3. Make TCP port `31650` reachable from Java players if you use the built-in resource pack server.

## Resource pack

### Java Edition

The plugin exports the ZIP to `plugins/CustomMCMMOAnvils/resource-packs/custom-mcmmo-anvils-resource-pack.zip` and offers it when a Java player joins.
To serve that ZIP from a different HTTP endpoint, publish it and set `java.url` in `plugins/CustomMCMMOAnvils/resource-packs.yml`. With an explicit URL, the embedded HTTP listener defaults to off.
Set `java.required: false` to make the download optional. Set `java.enabled: false` to disable the Java pack offer and use vanilla models for placed anvils on Java.

#### Include additional Java assets

List additional ZIPs or unpacked Java packs in `plugins/CustomMCMMOAnvils/resource-packs.yml`. Paths are relative to the server's `plugins` folder.

```yaml
java:
  additional-packs:
    - packs/extra-assets.zip
```

After plugins finish starting, Custom mcMMO Anvils combines its own Java pack with the listed sources and serves the result from its usual URL on TCP port `31650`.
The merged export is `plugins/CustomMCMMOAnvils/resource-packs/combined-java.zip`. If you set `java.url`, publish that ZIP when the list is populated.
The server rebuilds the ZIP and recalculates its hash on each startup. If two inputs contain different versions of the same asset, the server log names the conflicting path and pack.
Packs using metadata overlays or filters can still be delivered separately through Java pack stacking.

### Bedrock Edition through Geyser

The JAR also includes a Bedrock resource pack for the iron Repair and gold Salvage anvils. With Geyser-Spigot 2.12.1 on the same Paper server, keep `gameplay.enable-custom-content` enabled in Geyser's config and restart. Geyser registers the two items, serves the pack on join, and renders the placed models, including stations placed before this update.

The standalone pack is built as `target/custom-mcmmo-anvils-bedrock.mcpack` and exported to `plugins/CustomMCMMOAnvils/resource-packs/custom-mcmmo-anvils-bedrock.mcpack`. The mappings are registered by the plugin on the same server as Geyser. A separate Geyser proxy does not receive those registrations from the pack file.

## Placed rendering

Placed stations keep their real anvil block and saved mcMMO station type on the server. A dropped station retains its type when placed again.
Pick Block selects a matching mcMMO anvil from your inventory in Survival or Creative. In Creative, it gives you one if you do not already have it.

Earlier releases drew a 1.008× display entity over the real anvil and extended several faces to hide the underlying model. The overlapping models could expose edges and receive different shading in the terrain and entity passes. Placed stations now use terrain models at unit scale.

Geyser now sends a custom terrain block at each station position. Its four cuboids and face UVs match Mojang's Java 26.3 anvil template, centred horizontally at the block base with unit scale and zero translation. The existing textures are used for the body and top. The eight station appearances use inactive sculk sensor states with nonzero power as client-only IDs. Ordinary anvils and naturally occurring sculk sensors keep their vanilla appearance.

Java uses four reclaimed states in the vanilla anvil family. Iron uses `chipped_anvil` facing south or west, and gold uses `damaged_anvil` facing south or west. Both inherit the undamaged vanilla model. Ordinary chipped and damaged anvils use north for the north–south axis and east for the east–west axis. All four ordinary undamaged anvil states retain their original models and facings.

Paper still owns the real blocks and the saved station registrations. The plugin indexes those registrations per loaded chunk and removes old plugin-tagged item displays as their entities load. Players can upgrade existing worlds without replacing their stations.

Java packet rewriting covers full chunks, block and section updates, packet bundles, anvil block particles and falling anvils. The client receives ordinary anvil models until it acknowledges the pack. The Java rewrite skips Geyser and Floodgate sessions, which use the Bedrock custom-block mapping. Most chunk sections are skipped after inspecting their local palette. Sections with a direct registry palette are checked by block, and only changed packets are rebuilt.

Java predicts placement locally before the server confirms it. An already chipped or damaged anvil can briefly show the corresponding custom texture in a reclaimed direction. A newly placed custom anvil can briefly show the undamaged vanilla texture. Opposite placements share the same texture orientation on reclaimed states.
