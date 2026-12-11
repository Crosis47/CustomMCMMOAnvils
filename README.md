# Custom mcMMO Anvils

This plugin adds the mcMMO Repair Anvil and mcMMO Salvage Anvil to Paper 26.3 with mcMMO 2.3.002.
Both recipes use three ingots across the top, one block in the center, and three blocks across the bottom. Use iron for Repair and gold for Salvage. Each recipe costs 39 ingots' worth of metal.

Place a station on a solid surface and right-click it with an eligible item while in Survival mode.
The iron station uses mcMMO Repair and the gold station uses mcMMO Salvage, including the normal Salvage unlock requirements.
Right-click again when mcMMO asks for confirmation.

## Local setup

The verified server combination is Paper 26.3 build 222, mcMMO 2.3.002, and Geyser-Spigot 2.12.1 build 1325.

1. Build the plugin with Java 25 and `mvn clean package`. Put the resulting JAR in the Paper server's `plugins` directory alongside mcMMO.
2. In `plugins/mcMMO/config.yml`, set `Skills.Repair.Anvil_Material` to `STICK` and `Skills.Salvage.Anvil_Material` to `BLAZE_ROD`, then restart. These item-only materials turn off the original iron and gold block matches. With the old Salvage setting, the custom gold recipe and station remain disabled until the setting is updated.
3. Make TCP port `31650` reachable from Java players if you use the built-in resource pack server.

### Release verification

Run `mvn "-Dmaven.repo.local=<absolute-path-to-empty-directory>" clean verify` to check resolution without the project cache configured in `.mvn/maven.config`. The build uses the following OpenCollab artifacts.

| Artifact | Upstream snapshot directory | Exact version | JAR SHA-256 |
| --- | --- | --- | --- |
| `org.geysermc.geyser:api` | `2.12.1-SNAPSHOT` | `2.12.1-20261130.023115-44` | `f6bed4f84b12c666b0963d48ec369edcaa624fb16ccda0e96989d1b1d3e51ce4` |
| `org.geysermc.event:events` | `1.1-SNAPSHOT` | `1.1-20230815.153219-4` | `2d3530f40e64a7590e6f3129eb1edd2b4169793d397265c15d9709a248e60231` |

When upgrading Geyser, confirm that OpenCollab serves the exact API and transitive events POMs and JARs from an empty Maven repository, then record the selected versions and hashes. Run `clean verify` and start Paper with mcMMO and that Geyser build. Confirm registration of both Bedrock items and their placed block mappings, then join from Java and Bedrock to check that each client receives its pack and displays both stations.

## Resource pack

### Java Edition

The plugin exports the ZIP to `plugins/CustomMCMMOAnvils/resource-packs/custom-mcmmo-anvils-resource-pack.zip` and offers it when a Java player joins.
To serve that ZIP from a different HTTP endpoint, publish it and set `java.url` in `plugins/CustomMCMMOAnvils/resource-packs.yml`. With an explicit URL, the embedded HTTP listener defaults to off.
Set `java.required: false` to make the download optional. Set `java.enabled: false` to disable the Java pack offer and use vanilla models for placed anvils on Java.

#### Upgrade from merged Java packs

This plugin now offers only its standalone anvil pack. A populated `java.additional-packs` list in an existing `resource-packs.yml` is ignored and triggers a startup warning. The plugin leaves that file, the extra packs and any old `combined-java.zip` in place for inspection or rollback.

- **Built-in hosting.** Leave `java.url` blank and keep the embedded port reachable. After upgrading and restarting, the built-in endpoint serves the standalone anvil pack.
- **External hosting.** After starting the upgraded server, publish the exact bytes of `plugins/CustomMCMMOAnvils/resource-packs/custom-mcmmo-anvils-resource-pack.zip` at `java.url`, replacing any previously hosted merged ZIP. Refresh any proxy or CDN cache for that URL. Before admitting players, download from the configured URL and compare its SHA-1 to the exported ZIP. An old merged copy has a different hash, and a failed required download can disconnect Java players.
- **Extra assets.** Use a Java pack delivery plugin or proxy that supports stacking to send each extra ZIP as a separate pack with its own ID, URL and hash. Configure it to add to the existing stack so the anvil pack stays loaded. Check that the packs work together in a Java client, especially if they override the same assets.

Remove `java.additional-packs` after migrating the extra packs. Restart after updating the plugin JAR or editing `resource-packs.yml`. If the upgraded server is already running, publishing the matching standalone ZIP at the same URL takes effect for subsequent downloads without another restart.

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

### Editing placed stations

Remove a station before replacing it with an ordinary anvil. A player break or a vanilla `/setblock <x> <y> <z> air` gives the plugin a chance to see the removal. You can then place the ordinary anvil or use `/setblock` again. Rotating the existing anvil keeps its station type.

An editor that swaps in another anvil without an observable non-anvil state can leave the station registration in place. The same applies to an identical-state write. If an ordinary anvil still acts as a station after such an edit, use `/setblock <x> <y> <z> air` at that position, then place the ordinary anvil. A chunk load also clears registrations where the block is still absent or has changed to another material.
