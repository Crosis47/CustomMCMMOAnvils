# Custom mcMMO Anvils

This plugin adds the mcMMO Repair Anvil and mcMMO Salvage Anvil to Paper 26.3 with mcMMO 2.3.002.
Both recipes use three ingots across the top, one block in the center, and three blocks across the bottom. Use iron for Repair and gold for Salvage. Each recipe costs 39 ingots' worth of metal.

Place a station on a solid surface and right-click it with an eligible item while in Survival mode.
The iron station uses mcMMO Repair and the gold station uses mcMMO Salvage, including the normal Salvage unlock requirements.
Right-click again when mcMMO asks for confirmation.

## Local setup

1. Build the plugin with Java 25 and `mvn clean package`. Put the resulting JAR in the Paper server's `plugins` directory alongside mcMMO.
2. In `plugins/mcMMO/config.yml`, set `Skills.Repair.Anvil_Material` to `STICK` and `Skills.Salvage.Anvil_Material` to `BLAZE_ROD`, then restart. These item-only materials turn off the original iron and gold block matches. With the old Salvage setting, the custom gold recipe and station remain disabled until the setting is updated.
3. Install PaperMCPackHoster to serve the anvil pack with your other Java packs. For standalone delivery, make TCP port `31650` reachable from Java players.

## Resource pack

The plugin exports the ZIP to `plugins/CustomMCMMOAnvils/resource-packs/custom-mcmmo-anvils-resource-pack.zip`.
PaperMCPackHoster discovers that ZIP and handles the join offer automatically. Its configuration controls the port and whether the pack is required. Add extra packs to `plugins/PaperMCPackHoster/packs/` when using it.

### Bedrock Edition through Geyser

The JAR also includes a Bedrock resource pack for the iron Repair and gold Salvage anvils. With Geyser-Spigot 2.12.1 on the same Paper server, keep `gameplay.enable-custom-content` enabled in Geyser's config and restart. Geyser registers the two items, serves the pack on join, and renders the placed models, including stations placed before this update.

The standalone pack is built as `target/custom-mcmmo-anvils-bedrock.mcpack` and exported to `plugins/CustomMCMMOAnvils/resource-packs/custom-mcmmo-anvils-bedrock.mcpack`. The mappings are registered by the plugin on the same server as Geyser. A separate Geyser proxy does not receive those registrations from the pack file.

### Standalone delivery

When no PaperMCPackHoster is installed, or a current host cannot serve the export, Custom mcMMO Anvils uses its standalone settings.
For external hosting, publish the exported ZIP and set `java.url` in `plugins/CustomMCMMOAnvils/resource-packs.yml`.
With an explicit URL, the embedded HTTP listener defaults to off. Set `java.required: false` to make the download optional or `java.enabled: false` if another plugin delivers the pack.

### Serve multiple Java packs together

List additional ZIPs or unpacked Java packs in `plugins/CustomMCMMOAnvils/resource-packs.yml`. Paths are relative to the server's `plugins` folder.

```yaml
java:
  additional-packs:
    - BlockNexus/resource-packs/block-nexus-java.zip
```

Set `java.enabled: false` in `plugins/BlockNexus/resource-packs.yml` so Block Nexus exports its Java ZIP without sending a second download. Restart the server.
After plugins finish starting, Custom mcMMO Anvils combines its own Java pack with the listed sources and serves the result from its usual URL on TCP port `31650`.
The merged export is `plugins/CustomMCMMOAnvils/resource-packs/combined-java.zip`. Use that file for external hosting when the list is populated.
The server rebuilds the ZIP and recalculates its hash on each startup. If two inputs contain different versions of the same asset, the server log names the conflicting path and pack.
Packs using metadata overlays or filters can still be delivered separately through Java pack stacking.

The placed stations use an anvil block for collision and a display entity for the iron or gold model.
A dropped station retains its type when placed again.
