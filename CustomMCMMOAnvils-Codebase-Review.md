# CustomMCMMOAnvils codebase review

## 1. Review Summary

CustomMCMMOAnvils builds and starts on its declared Paper release, with three priorities for the next release around Java pack upgrades, rendering failures and selection of owned stations. Reviewed `main` at `5be88e92217607ae4672e31ae13def5b6f87bd77` plus 25 pre-existing unstaged paths, including removal of Java pack merging and widespread line-ending changes (`git diff --binary --ignore-space-at-eol` SHA-256 `f3ba7906d40b175125f3ddbc52b656739331168d8d07c4fffa8e64437876542d`). **PASS** for `mvn -B -o clean verify` on JDK 26.0.2.1 targeting Java 25 (4 passed, 0 skipped), dependency resolution, packed asset checks, and a loopback smoke test on Paper 26.3 build 222, mcMMO 2.3.002 and Geyser 2.12.1 build 1325, including exact Java ZIP delivery and Bedrock export. The default Git whitespace check flagged CRLF churn and passed with CRLF recognized. Java 25 execution, player sessions, visual behavior and performance were outside this baseline.

| P0 | P1 | P2 | P3 | PATCH | TEST |
|---|---|---|---|---|---|
| 0 | 3 | 7 | 2 | 5 | 1 |

## 2. Implementation Plan

Default model for all tasks is GPT6.2 Sol.

| Order / task | Objective | Finding IDs | Requires / gates | Effort | Codex chat |
|---|---|---|---|---|---|
| 1 / PATCH-01 | Migrate removed Java pack merging | P1-01 | — | Medium | New |
| 2 / PATCH-02 | Isolate Java rendering and pack failures | P1-02 | PATCH-01 | High | PATCH-01 |
| 3 / PATCH-03 | Preserve station identity in Pick Block and drops | P1-03, P2-01, P2-02 | — | Medium | New |
| 4 / PATCH-04 | Retire stale station registrations | P2-03, P2-04 | PATCH-02, PATCH-03 | High | PATCH-03 |
| 5 / PATCH-05 | Make the release checkout reproducible | P2-05, P3-01, P3-02 | — | Medium | New |
| 6 / TEST-01 | Verify upgrades and Java/Bedrock gameplay | P2-06, P2-07 | PATCH-01, PATCH-02, PATCH-03, PATCH-04, PATCH-05, GATE-01 | Medium | New |

### PATCH-01 — Migrate removed Java pack merging

- **P1-01:** Startup silently ignores existing `java.additional-packs`. Built-in hosting loses those assets, and an external URL still serving `combined-java.zip` is offered with the standalone ZIP's hash. A failed required pack can disconnect Java players. [JavaAnvilPack.install and onPackStatus](src/main/java/crosis47/minecraft/custommcmmoanvils/JavaAnvilPack.java#L70) · [Java setup](README.md#L18)

**Model:** GPT6.2 Sol — Medium

**Implementation Prompt — Start a fresh Codex chat**

```text
In CustomMCMMOAnvils, handle upgrades from Java pack merging. Inspect JavaAnvilPack.install/onPackStatus under src/main/java/crosis47/minecraft/custommcmmoanvils/, src/main/resources/resource-packs.yml and README.md. The checkout should have removed JavaPackMerge and java.additional-packs from defaults. Verify that intent and stop if the removal has been reverted or materially changed. Existing data-folder YAML can still contain a nonempty list. JavaAnvilPack hashes the exported standalone ZIP even with java.url set, and required download failures can kick players. Earlier versions used a merged combined-java.zip at some external URLs.

Preserve standalone delivery and the removal of in-plugin merging. Detect meaningful legacy configuration on startup, give one actionable operator warning, and document migration for embedded and external hosting. Explain how to offer the extra assets separately via pack stacking, which exact ZIP to publish at java.url, and when a restart is needed. Preserve existing operator files and stale ZIPs so the operator can inspect or roll back. Keep the existing pack ID and required/optional semantics. Avoid server-side requests to arbitrary operator URLs. If standalone delivery proceeds while a legacy list is still present, say explicitly in the startup message what is being offered and what the operator needs to verify before admitting players.

Reuse Maven and one disposable Paper instance. Compare fresh settings, legacy empty and populated settings, and an external endpoint under your control that switches from synthetic old combined bytes to the exported standalone ZIP. Verify the warning boundary, served bytes and advertised hash inputs, including unchanged standalone embedded GET/HEAD. Describe any pack-status or join checks that require a client.

Verify prerequisites and current code; stop on blockers. Preserve unrelated behavior, reuse relevant context and existing tests, and default to one agent.
Report briefly:
- What Changed & Why It Matters: Explain what was wrong, what is better now, and why the improvement matters to someone with no programming knowledge. Use short, benefit-oriented statements. Focus exclusively on practical outcomes such as improved security, reliability, performance, usability, compatibility, or maintainability. Do not describe implementation mechanisms or use programming jargon. Reserve all technical details for Changed Files. For validation-only work, explain what confidence the results provide and what remains uncertain.
  Format as a bold section heading followed by short bullets: `- **Benefit:** Plain-language outcome and why it helps.` Use specific benefit labels (e.g., Better reliability), only for applicable outcomes; omit technical details and unsupported claims. Use the same style for validation-only results.
- Changed Files: Group related technical changes; state if none.
- Validation: PASS, FAIL or NOT RUN, including meaningful skips and gaps.
- Reviewer Actions: Outstanding targeted checks (setup, action, expected result) and required manual steps.
- Exceptions: Skipped, failed, partial or deviated work and why.
Distinguish verified results from expected benefits. Omit empty sections, repetition, diffs and logs.
```

### PATCH-02 — Isolate Java rendering and pack failures

- **P1-02:** Java packet reflection runs before the pack setting is read. A reflection or Java ZIP export failure disables recipes, stations and Bedrock setup. Java joins still install a packet handler with delivery disabled or unavailable, including a kick path if installation fails. [Plugin startup](src/main/java/crosis47/minecraft/custommcmmoanvils/CustomMcMMOAnvils.java#L100) · [Visual join handler](src/main/java/crosis47/minecraft/custommcmmoanvils/JavaAnvilVisuals.java#L67) · [Pack settings](src/main/resources/resource-packs.yml#L1)

**Model:** GPT6.2 Sol — High

**Implementation Prompt — Continue in PATCH-01's Codex chat**

```text
Make Java pack delivery and terrain rendering optional subsystems of CustomMCMMOAnvils. Verify that startup gives migration guidance for nonempty legacy java.additional-packs while still using the standalone ZIP. Work in CustomMcMMOAnvils.onEnable/onServerLoad/onDisable/indexStations, JavaAnvilPack.export/install/close, JavaAnvilVisuals (join, status, dimension and detach paths), and JavaAnvilPackets under src/main/java/crosis47/minecraft/custommcmmoanvils/. Current startup unconditionally binds NMS reflection and exports the ZIP, disabling the entire plugin on failure, even with java.enabled=false. JavaAnvilVisuals injects a handler independently of successful delivery. PacketShape looks up accessor names at use time, so a missing accessor can survive initialization and fail a later packet.

Keep recipes, station storage, interactions and Bedrock independent of Java visual readiness. Preserve the supported standalone ZIP export behavior where possible. Handle disabled delivery, invalid configuration, export/bind failures and unavailable reflection without a Java terrain handler or pack offer. Log what failed once at startup. Make the validated packet adapter and pack offer start or roll back together, close partially started resources, and validate reflective members before offering the pack. Avoid scanning/rebuilding Java packets when delivery is disabled. Preserve required/optional status handling for a pack already offered, and keep the agreed four reclaimed states, real blocks and legacy-display migration. Make station snapshots available before active viewers need them. During shutdown or a rewrite failure with an active pack, keep pack state and rewrite state consistent. Passing raw reclaimed states to a client still using the custom pack would mislabel vanilla blocks. Ensure ordinary Java and Geyser/Floodgate routing remain separate.

Reuse JavaAnvilChunkSectionsTest and a disposable Paper build 222 server with mcMMO 2.3.002. Exercise disabled delivery, a controlled local initialization failure and the supported path. Verify station use, ordinary packets in the disabled path, correct pack gating and state refresh on acceptance, optional failure and dimension changes, and clean shutdown. Include an indirect palette rewrite case if the packet/codec changes touch that path. Retain existing tests and avoid a new packet framework.

Verify prerequisites and current code; stop on blockers. Preserve unrelated behavior, reuse relevant context and existing tests, and default to one agent.
Report briefly:
- What Changed & Why It Matters: Explain what was wrong, what is better now, and why the improvement matters to someone with no programming knowledge. Use short, benefit-oriented statements. Focus exclusively on practical outcomes such as improved security, reliability, performance, usability, compatibility, or maintainability. Do not describe implementation mechanisms or use programming jargon. Reserve all technical details for Changed Files. For validation-only work, explain what confidence the results provide and what remains uncertain.
  Format as a bold section heading followed by short bullets: `- **Benefit:** Plain-language outcome and why it helps.` Use specific benefit labels (e.g., Better reliability), only for applicable outcomes; omit technical details and unsupported claims. Use the same style for validation-only results.
- Changed Files: Group related technical changes; state if none.
- Validation: PASS, FAIL or NOT RUN, including meaningful skips and gaps.
- Reviewer Actions: Outstanding targeted checks (setup, action, expected result) and required manual steps.
- Exceptions: Skipped, failed, partial or deviated work and why.
Distinguish verified results from expected benefits. Omit empty sections, repetition, diffs and logs.
```

### PATCH-03 — Preserve station identity in Pick Block and drops

- **P1-03:** Pick Block compares the stack to a newly generated item with `isSimilar`. Paper compares item components, so a renamed station can still be placed as custom but is skipped by Survival Pick Block. [Item identity and Pick Block](src/main/java/crosis47/minecraft/custommcmmoanvils/CustomMcMMOAnvils.java#L176)
- **P2-01:** Break-drop handling replaces the entire stack with a new single item and discards amounts or metadata another plugin added to that drop. [onDrops](src/main/java/crosis47/minecraft/custommcmmoanvils/CustomMcMMOAnvils.java#L271)
- **P2-02:** A Creative Pick Block grant writes inventory inside the cancellable event. A later listener's veto prevents Paper's selection while the inventory change has already occurred. [onPickAnvil](src/main/java/crosis47/minecraft/custommcmmoanvils/CustomMcMMOAnvils.java#L288)

**Model:** GPT6.2 Sol — Medium

**Implementation Prompt — Start a fresh Codex chat**

```text
Audit and correct CustomMCMMOAnvils.anvilItemType/onPickAnvil/onDrops and AnvilType.newItem in src/main/java/crosis47/minecraft/custommcmmoanvils/. Reuse the placement path's persistent station type for Pick Block. Paper 26.3 CraftItemStack.isSimilar compares components. A renamed or otherwise legitimately customized station keeps its persistent marker and must still be selectable. Handle empty slots and both station types. In Survival, select an owned hotbar item or swap an owned storage item through Paper's slot API, preserving both stacks. Cancel a no-match station pick even if a regular anvil is present. In Creative, keep the existing select-or-grant behavior and verify how the Paper slot event resumes after callbacks. Ensure a later cancellation vetoes the grant as well as selection. Any deferred grant must recheck the player's state and avoid stale inventory writes. Preserve Paper's normal full-inventory Creative behavior unless a separately verified product decision changes it.

For BlockDropItemEvent, retain the final amount and unrelated metadata of the eligible vanilla-anvil drop while applying the station marker, correct item model and default name where appropriate. Reuse targeted station item decoration between normal creation and drop conversion. Keep existing item keys, recipe outputs, intentional no-drop/cancel behavior and ordinary anvil drops. Do not accept a display name or model alone as station identity.

Validate Pick Block with renamed and unmodified items for both types, hotbar and storage selection with a displaced stack, no-match with a vanilla anvil, Creative grant and later veto, and single, externally adjusted and suppressed drops. Use a disposable server and the smallest available event fixture, including verifying the final contents after Paper completes the event. Leave chunk record handling and Geyser custom item registration to separate work.

Verify prerequisites and current code; stop on blockers. Preserve unrelated behavior, reuse relevant context and existing tests, and default to one agent.
Report briefly:
- What Changed & Why It Matters: Explain what was wrong, what is better now, and why the improvement matters to someone with no programming knowledge. Use short, benefit-oriented statements. Focus exclusively on practical outcomes such as improved security, reliability, performance, usability, compatibility, or maintainability. Do not describe implementation mechanisms or use programming jargon. Reserve all technical details for Changed Files. For validation-only work, explain what confidence the results provide and what remains uncertain.
  Format as a bold section heading followed by short bullets: `- **Benefit:** Plain-language outcome and why it helps.` Use specific benefit labels (e.g., Better reliability), only for applicable outcomes; omit technical details and unsupported claims. Use the same style for validation-only results.
- Changed Files: Group related technical changes; state if none.
- Validation: PASS, FAIL or NOT RUN, including meaningful skips and gaps.
- Reviewer Actions: Outstanding targeted checks (setup, action, expected result) and required manual steps.
- Exceptions: Skipped, failed, partial or deviated work and why.
Distinguish verified results from expected benefits. Omit empty sections, repetition, diffs and logs.
```

### PATCH-04 — Retire stale station registrations

- **P2-03:** A station record is tied to a coordinate and the current block material. Non-player edits bypass player break/place cleanup, so a regular anvil restored at that coordinate before reconciliation can inherit the previous station type. [Break cleanup and station lookup](src/main/java/crosis47/minecraft/custommcmmoanvils/CustomMcMMOAnvils.java#L251)
- **P2-04:** Java indexes each chunk's records, but Bedrock sends and Java pack refreshes independently rescan the PDC keys for each type and reparse coordinate strings per viewer. The repeated work is visible in source. Its gameplay cost is unmeasured. [indexStations, forStations and forStationRecords](src/main/java/crosis47/minecraft/custommcmmoanvils/CustomMcMMOAnvils.java#L403)

**Model:** GPT6.2 Sol — High

**Implementation Prompt — Continue in PATCH-03's Codex chat**

```text
Reconcile loaded CustomMCMMOAnvils station records across observable block changes. Verify that ordinary recipe/use/storage can run with Java rendering disabled and that successful break drops retain their type, amount and unrelated metadata. Work in CustomMcMMOAnvils.onPlace/onBreak/onDrops/keepStationInPlace/indexStations/forStations/forStationRecords and chunk/world lifecycle handlers, with JavaAnvilVisuals.WorldIndex as the existing Java view. Per-chunk PDC stores placed_repair_X_Y_Z and placed_salvage_X_Y_Z string tokens. Lookup accepts any Material.ANVIL at a registered coordinate. Player placement clears prior records and player break schedules guarded removal after drop processing. Vanilla commands or external editors can bypass both player events and replace a station with air and later a normal anvil while its record is still live.

First map and exercise the relevant observable Paper 26.3 events in a disposable world. Retire records on supported confirmed replacements, protect cancelled mutations and new placements from deferred cleanup, and reconcile loaded or reloaded records whose block is no longer an anvil. Preserve the snapshot needed for successful drop tagging. Avoid forcing unloaded chunks to load for cleanup. For external same-state writes or changes with no observable transition, document the exact limitation and any operator recovery supported by the chosen design. Avoid global polling, guessed identities or a world-data rewrite to cover edits the plugin cannot observe. Keep existing keys, token compatibility, genuine station identity and legacy-display conversion.

Share one authoritative traversal or already-built immutable per-chunk records for the Java and Bedrock readers where the lifecycle permits. Remove redundant per-viewer PDC parsing in those paths without introducing another independently maintained identity map. Retain main-thread access to Bukkit world/PDC and immutable snapshots for the Netty thread. Verify successful and cancelled breaks, no-drop and rapid re-placement, external removal and later ordinary replacement, both types in one chunk, negative heights, chunk/world unload and reload, and old records after restart. Report which external edit routes were actually exercised. Check the number of scans on a multi-viewer refresh before claiming an improvement beyond the eliminated repeat work.

Verify prerequisites and current code; stop on blockers. Preserve unrelated behavior, reuse relevant context and existing tests, and default to one agent.
Report briefly:
- What Changed & Why It Matters: Explain what was wrong, what is better now, and why the improvement matters to someone with no programming knowledge. Use short, benefit-oriented statements. Focus exclusively on practical outcomes such as improved security, reliability, performance, usability, compatibility, or maintainability. Do not describe implementation mechanisms or use programming jargon. Reserve all technical details for Changed Files. For validation-only work, explain what confidence the results provide and what remains uncertain.
  Format as a bold section heading followed by short bullets: `- **Benefit:** Plain-language outcome and why it helps.` Use specific benefit labels (e.g., Better reliability), only for applicable outcomes; omit technical details and unsupported claims. Use the same style for validation-only results.
- Changed Files: Group related technical changes; state if none.
- Validation: PASS, FAIL or NOT RUN, including meaningful skips and gaps.
- Reviewer Actions: Outstanding targeted checks (setup, action, expected result) and required manual steps.
- Exceptions: Skipped, failed, partial or deviated work and why.
Distinguish verified results from expected benefits. Omit empty sections, repetition, diffs and logs.
```

### PATCH-05 — Make the release checkout reproducible

- **P2-05:** `pom.xml` resolves a moving Geyser API snapshot. The cached API build and the independently downloaded Geyser runtime can drift between otherwise identical builds. [Maven versions](pom.xml#L10)
- **P3-01:** Three tracked runtime logs, including two compressed archives, can expose operational data when future logs are committed. The current copies did not match common login or chat patterns. [Ignore rules](.gitignore)
- **P3-02:** Java and JSON source files show CRLF or mixed line endings against LF in the index. This obscures the substantive pack-removal diff, trips the default whitespace check and can change ZIP bytes through line endings alone. [Pack build](pom.xml#L103)

**Model:** GPT6.2 Sol — Medium

**Implementation Prompt — Start a fresh Codex chat**

```text
Make the CustomMCMMOAnvils release checkout repeatable with bounded repository changes. In pom.xml, pin the exact validated Geyser API artifact where upstream still publishes it. The local cache resolved 2.12.1-20261130.023115-44 under 2.12.1-SNAPSHOT with SHA-256 f6bed4f84b12c666b0963d48ec369edcaa624fb16ccda0e96989d1b1d3e51ce4. Check .mvn/maven.config, cache metadata and the resolved transitive Geyser events snapshot before claiming repeatability. Validate with a clean dependency cache or isolated local Maven repository and the known Paper 26.3 build 222, mcMMO 2.3.002 and Geyser 2.12.1 build 1325 combination. If the exact API artifact cannot be fetched reliably, report that blocking evidence and document the verified artifact identifiers and the upgrade check. Preserve the verified API baseline. Record the exact runtime combination in README.md and keep the dependencies provided.

Use .gitignore and Git attributes as needed to keep server logs out of version control and project Java, JSON, YAML and Maven text consistently LF. The tracked paths are logs/latest.log, logs/2026-11-29-1.log.gz and logs/2026-11-29-2.log.gz. Remove them from the index only as part of this authorized patch, retaining local copies and history. Normalize only applicable tracked text, preserving every substantive in-progress edit and binary assets. The reviewed checkout contained pre-existing whitespace churn. Record current churn before editing and verify the patch using CRLF-aware comparison as well as the default Git diff check.

Use the existing clean Maven verification. Inspect the plugin JAR for both embedded packs and compare their entries, JSON and references to source. Verify consecutive builds under the normalized setup produce the same pack ZIP hashes and that runtime logs remain ignored. Keep build tooling and release automation out of this patch unless required for the exact dependency selection.

Verify prerequisites and current code; stop on blockers. Preserve unrelated behavior, reuse relevant context and existing tests, and default to one agent.
Report briefly:
- What Changed & Why It Matters: Explain what was wrong, what is better now, and why the improvement matters to someone with no programming knowledge. Use short, benefit-oriented statements. Focus exclusively on practical outcomes such as improved security, reliability, performance, usability, compatibility, or maintainability. Do not describe implementation mechanisms or use programming jargon. Reserve all technical details for Changed Files. For validation-only work, explain what confidence the results provide and what remains uncertain.
  Format as a bold section heading followed by short bullets: `- **Benefit:** Plain-language outcome and why it helps.` Use specific benefit labels (e.g., Better reliability), only for applicable outcomes; omit technical details and unsupported claims. Use the same style for validation-only results.
- Changed Files: Group related technical changes; state if none.
- Validation: PASS, FAIL or NOT RUN, including meaningful skips and gaps.
- Reviewer Actions: Outstanding targeted checks (setup, action, expected result) and required manual steps.
- Exceptions: Skipped, failed, partial or deviated work and why.
Distinguish verified results from expected benefits. Omit empty sections, repetition, diffs and logs.
```

### TEST-01 — Verify upgrades and Java/Bedrock gameplay

- **P2-06, investigation:** Geyser exposes both mapped items in Creative, while placement identifies them through a server-side item marker. The tested Geyser build translates the Creative entry back to a Java stack, and functional placement of those entries remains unverified. [registerItems](src/main/java/crosis47/minecraft/custommcmmoanvils/BedrockAnvilVisuals.java#L43) · [Item marker](src/main/java/crosis47/minecraft/custommcmmoanvils/AnvilType.java#L53)
- **P2-07, investigation:** Paper can resend the authoritative anvil on an interaction or break veto. The plugin queues Bedrock repaints for placement and for interactions that reach its uncancelled handler. The break handler skips cancelled events. The client-visible outcome after a veto still needs verification. [onInteract, onBreak and onTickEnd](src/main/java/crosis47/minecraft/custommcmmoanvils/CustomMcMMOAnvils.java#L227)

**Model:** GPT6.2 Sol — Medium

**Testing Prompt — Start a fresh Codex chat**

```text
Run validation only for CustomMCMMOAnvils using the current patched checkout. Confirm legacy Java pack settings warn with actionable upgrade guidance, disabled or failed Java rendering leaves core stations and Bedrock operational, Pick Block uses saved item identity with event vetoes respected, drops retain amounts/metadata, and confirmed observable block replacements retire old records while preserving legacy stations. Confirm the build resolves the reviewed Geyser API artifact or records a verified fallback. Stop and report if required changes are missing or if the release environment cannot represent the scenario.

Reuse the Maven suite, its JavaAnvilChunkSectionsTest, and one disposable Paper 26.3 build 222 server with mcMMO 2.3.002 and Geyser 2.12.1 build 1325. Prefer Java 25 for this gate and record the actual JVM. Run a clean build and compare embedded pack bytes, the served Java ZIP and its advertised hash, including a controlled upgrade from a stale merged external ZIP. Exercise an existing-world fixture with both stations, a legacy tagged display and vanilla anvils. Verify save/reload, station drops and re-placement, Repair/Salvage confirmation and permission vetoes, survival selection of renamed stock, and the custom/no-custom Java terrain paths across chunk reload, dimension change and pack decline. Use enough variety to distinguish station misidentification from a valid vanilla anvil.

For GATE-01, real client checks are required to close visual acceptance. Verify Java rendering under default settings and the supported shader configuration if shader support is part of the release claim. With a matching real Bedrock client, exercise both Creative catalog entries through placement and record the Java stack's persistent ID and resulting station behavior. Recheck normal crafted items as controls. Inspect BedrockAnvilVisuals.registerItems and AnvilType.newItem if the Creative entries do not preserve the marker. Also verify whether a denied interaction or cancelled break leaves a live station looking vanilla after the server's corrective update. Inspect CustomMcMMOAnvils.onInteract/onBreak/onTickEnd if the model remains wrong. Test both orientations, hitboxes and reload with ordinary anvils and normal sculk sensors nearby. Close each investigation without changes if its observed behavior is correct. Report a targeted follow-up if it fails, including the matching build and affected flow. Record missing clients or shaders as NOT RUN and leave the release gate open. No production deployment or production source edits.

Verify prerequisites and current code; stop on blockers. Preserve unrelated behavior, reuse relevant context and existing tests, and default to one agent.
Report briefly:
- What Changed & Why It Matters: Explain what was wrong, what is better now, and why the improvement matters to someone with no programming knowledge. Use short, benefit-oriented statements. Focus exclusively on practical outcomes such as improved security, reliability, performance, usability, compatibility, or maintainability. Do not describe implementation mechanisms or use programming jargon. Reserve all technical details for Changed Files. For validation-only work, explain what confidence the results provide and what remains uncertain.
  Format as a bold section heading followed by short bullets: `- **Benefit:** Plain-language outcome and why it helps.` Use specific benefit labels (e.g., Better reliability), only for applicable outcomes; omit technical details and unsupported claims. Use the same style for validation-only results.
- Changed Files: Group related technical changes; state if none.
- Validation: PASS, FAIL or NOT RUN, including meaningful skips and gaps.
- Reviewer Actions: Outstanding targeted checks (setup, action, expected result) and required manual steps.
- Exceptions: Skipped, failed, partial or deviated work and why.
Distinguish verified results from expected benefits. Omit empty sections, repetition, diffs and logs.
```

## 3. Outstanding Reviewer Actions & Risks

- **GATE-01 — Release acceptance for TEST-01.** Use the disposable server, a matching Java client, the supported shader setup if applicable, and a compatible Bedrock client. Compare both station types and ordinary blocks before and after pack acceptance, rotate them, then reload the chunk and reconnect. Place the Bedrock Creative entries and try an interaction and break veto under the same protection rules. Proceed when correct station identity, appearance and hitboxes survive each flow. Hold the affected release claim if a client is unavailable or a check fails.
- **External pack cutover.** Before exposing a migrated server with required Java packs, publish the exact exported standalone ZIP at `java.url`, arrange delivery of any extra pack separately, restart and verify a Java client joins successfully. Hold cutover if the endpoint still serves the old combined ZIP or the required pack cannot load. See PATCH-01.
- **Deployment dependency coverage.** The tested runtime combination came from official build artifacts. Provided APIs and Netty classes are absent from the plugin JAR. Direct Maven-coordinate advisory queries are limited evidence for the separately installed Paper, mcMMO and Geyser binaries. Confirm advisories against the actual binaries selected for release. [Paper build 222](https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/222) · [Geyser build 1325](https://download.geysermc.org/v2/projects/geyser/versions/2.12.1/builds/1325)

