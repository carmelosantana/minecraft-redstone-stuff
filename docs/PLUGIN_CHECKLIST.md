# New or Edited Plugin Checklist

Copy this file for one plugin and replace every `<...>` field. Leave an unchecked box with a short explanation when a gate is not complete; do not silently remove inapplicable checks.

- Plugin name: `RedstoneStuff`
- Slug: `redstone-stuff`
- Repository: `carmelosantana/minecraft-redstone-stuff`
- Owner: `Carmelo Santana`
- Target version: `0.2.0`
- Paper version: `26.1.2 build 74`
- Java version: `25`
- Updater destination: `redstone-stuff.jar`
- External services: `none`
- Status: `active`
- Autonomy: `autonomous`

Naming chain, established at gate 1 and verified by `minecraft-plugin-scaffold`'s exit check:
slug `redstone-stuff` → repository `carmelosantana/minecraft-redstone-stuff` → Maven `artifactId`
`redstone-stuff` (group `org.xpfarm`) → shaded JAR `redstone-stuff-<version>.jar` → updater
destination `redstone-stuff.jar` → `plugin.yml` `name: RedstoneStuff`. Java package
`org.xpfarm.redstonestuff`. Resource-pack namespace `redstone_stuff` (underscore — Minecraft
namespaces do not permit hyphens).

A second release asset, `redstone-stuff-pack-<version>.zip`, ships beside the JAR. It does not
collide with gate 9's "exactly one JAR" rule because every updater `asset_regex` in the ecosystem
is anchored to `\.jar$`.

Full design: [`docs/superpowers/specs/2026-08-16-redstone-stuff-design.md`](superpowers/specs/2026-08-16-redstone-stuff-design.md).

## 1. Scope

- [x] Status is explicitly recorded as active, experimental, or excluded.
- [x] Purpose, commands, events, permissions, configuration, persistence, and acceptance checks are defined.
- [x] Known limitations and any intentionally withheld gates are recorded.

**Purpose.** Redstone Stuff adds custom items — items that are not vanilla Minecraft objects — to
`play.xpfarm.org`, with correct custom textures on **both** Java and Bedrock clients. The first
item is a **Redstone Sword**. This is the first plugin in the ecosystem to ship a resource pack;
every prior plugin deliberately avoided custom models because they are invisible to Bedrock without
an authored pack (see the comment in `electric-furnace`'s `GearItemFactory`). The resource-pack
pipeline, not the sword, is the substance of the work.

v0.1.x is **cosmetic only**: a diamond-sword-equivalent weapon that looks like redstone. No powers,
no attribute overrides, no custom enchantments. The release exists to prove the pipeline end to end
on both editions; gameplay powers are v0.2.0 with their own design pass.

**Commands.**

| Command | Arguments | Who |
|---|---|---|
| `/redstonestuff give [player] [item]` | optional target, optional item id (default `redstone_sword`) | `redstonestuff.give`, default op |
| `/redstonestuff pack` | none — re-send the resource pack to self | `redstonestuff.pack`, default true |
| `/redstonestuff reload` | none | `redstonestuff.reload`, default op |

Alias `/rstuff`. `/redstonestuff pack` lets a player who declined the pack retry without relogging.

**Events.** `PlayerJoinEvent` — send the Java resource pack (Java players only; Bedrock players are
skipped because Geyser already serves them its own pack). `PlayerResourcePackStatusEvent` — record
and log the per-player outcome, filtered to our own pack by `getID()`; this is the diagnostic
surface when a player reports a missing texture. No inventory or click listeners: v0.1.0 is
cosmetic.

**Permissions.** `redstonestuff.give` (op), `redstonestuff.pack` (default true),
`redstonestuff.reload` (op). These three are what the code checks and therefore what
`PluginDescriptorTest` asserts.

**Configuration.** `config.yml` holds `resource-pack` (`enabled`, `url`, `sha1`, `required`,
`prompt`), `geyser.install-assets`, and `items.redstone-sword` (`enabled`, `recipe`). Validation at
load: `url` must parse and be `https` (an `http` URL is refused, because the JDK will not follow a
scheme-changing redirect — JDK-4620571); `sha1` must match `^[a-f0-9]{40}$`. An invalid value
disables pack sending and logs the reason; it never throws and never blocks startup. `url` and
`sha1` ship **empty** — the plugin cannot know its own release URL at build time, and a wrong hash
is a hard client-side failure whereas an absent one degrades gracefully.

**Persistence.** None. No database and no flat file beyond `config.yml` and the two Geyser assets
written on load. Item identity lives in the item's own PersistentDataContainer.

**Dependencies.** **None**, hard or soft. No Geyser compile dependency — Bedrock support ships as a
mappings JSON file rather than through the Geyser Java API, which avoids both the confirmed
`@Subscribe`-silently-not-firing bug in Spigot plugins (Geyser #3694) and any registry-init timing
assumption. No Floodgate compile dependency — a reflective boolean `isBedrockPlayer` check is
adequate, matching the ecosystem convention.

`plugin.yml` deliberately declares **no `depend` and no `softdepend` on Geyser.** Geyser reads
`custom_mappings/` during its own `onEnable`, so a dependency declaration would constrain the wrong
phase; the plugin instead writes its Geyser assets in `onLoad()`, which Paper runs for every plugin
before any plugin's `onEnable()`. A hard `depend` would additionally make Geyser a startup
requirement for a Java-only server.

**External integrations.** `none`. The plugin makes no outbound network calls of any kind — the
resource pack is fetched by the *client* from GitHub, never by the server. Gate 5 is satisfied
trivially.

**Acceptance checks.** Full list in §7 of the design. Provable at gate 6: `mvn clean verify`
succeeds; the shaded JAR embeds `plugin.yml`, the Bedrock `.mcpack` and the Geyser mappings JSON;
the pack zip is produced with `pack.mcmeta` at its root and a build-computed SHA-1. Provable at
gate 7a over RCON: the plugin enables on a fresh Legendary stack; both Geyser assets exist and
parse after the **first** boot (the empirical proof of the `onLoad()` ordering claim); `give`
yields an item carrying the PDC marker; `reload` re-reads config and re-registers the recipe
without a duplicate-key error; a second boot neither duplicates nor clobbers the Geyser assets;
`geyser.install-assets: false` writes nothing outside the plugin's own folder.

**Known limitations.**

1. **Client rendering is unverified until a human play-test.** Architectural, not a tooling gap: a
   headless rig can observe the packets Geyser emitted, never what a client drew from them.
   Deferred to gate 12 with a named owner and date.
2. **Bedrock players must accept a pack download to join.** Geyser packs are effectively mandatory —
   the request to make them declinable was closed as *not planned* (Geyser #5098). This is a
   server-wide player-experience change caused by one plugin and the most consequential side effect
   of this project.
3. **`enable-custom-content: true` must be set once, by hand, in Geyser's config.** Without it
   Geyser custom items silently do nothing. The plugin detects and warns with the exact remedy but
   will not edit another plugin's configuration.
4. ~~`resource-pack.url` and `.sha1` must be populated once per release`~~ **Resolved in Task 7
   (v0.1.3 dev).** CI now runs PackSquash before the Maven build, computes the published pack's
   SHA-1, and feeds it back as `-Dredstone.pack.sha1=<hash>` so the JAR bakes in its own matching
   URL and hash (`pack-defaults.properties`, `PackDefaults`). `config.yml` ships `url`/`sha1` empty
   by design and both remain **overrides**: a non-empty operator value still wins, with a WARNING
   if a configured `sha1` looks stale against the running version's built-in one.
5. **Java players who decline the pack see a plain diamond sword** with a readable fallback name.
   Intentional — the plugin never kicks.
6. **Bedrock cannot display custom attributes or custom enchantment tooltips** (Geyser #6266,
   #5024). Harmless for a cosmetic v0.1.0; blocking for v0.2.0 stats, which must be designed around
   it. Combat damage is server-authoritative, so damage *dealt* is always correct.
7. **PDC survival through crafting, anvil and grindstone is unverified.** No authoritative source
   found. Attempted over RCON at gate 7a; recorded as an open limitation if the harness cannot
   drive it.
8. **No gates are intentionally withheld.** Status is active and the plugin runs the full pipeline.

## 2. Repository

- [x] Repository is `carmelosantana/minecraft-<slug>` with an SSH `origin` and `main` branch.
- [x] Existing user-owned worktree changes were identified and preserved.
- [x] No `herobrinesystems` references remain in source, metadata, workflows, remotes, or documentation.

**Evidence (2026-08-16).** Repository created at
<https://github.com/carmelosantana/minecraft-redstone-stuff>, `origin` =
`git@github.com:carmelosantana/minecraft-redstone-stuff.git`, branch `main`, initial commit
`5fcc677` pushed. The directory was empty before this gate (no prior repository, no user-owned
changes to preserve — preflight `git status` returned "not a git repository", which is the expected
state for a new plugin).

`rg -n 'herobrinesystems' . --hidden -g '!target/**' -g '!.git/**'` returns exactly one line:
the text of the checkbox above, inside this checklist. That is the template asking the question,
not an inherited reference. No source, metadata, workflow, remote, or documentation reference
exists.

## 3. Metadata

- [x] AGPL-3.0-or-later `LICENSE` and Maven license metadata are present and consistent.
- [x] `https://xpfarm.org` metadata and Carmelo Santana author metadata are present.
- [x] `play.xpfarm.org` is recorded as the public Minecraft server hostname where server identity is documented.
- [x] New work uses the `org.xpfarm` Maven group, or an existing-coordinate compatibility decision is documented.
- [x] Repository slug, artifact, releasable JAR, updater destination, and `plugin.yml` names are consistent.
- [x] No secrets committed in source, defaults, tests, logs, history, or documentation.

**Evidence (2026-08-16).** Full AGPL-3.0 text in `LICENSE` (661 lines), matched by
`<licenses><license>` in `pom.xml` naming "GNU Affero General Public License v3.0 or later" at
<https://www.gnu.org/licenses/agpl-3.0.html>. `pom.xml` carries `<url>https://xpfarm.org</url>` and
a `<developers>` entry for Carmelo Santana; `plugin.yml` carries `author: Carmelo Santana` and
`website: https://xpfarm.org`. `play.xpfarm.org` is documented in `README.md` with both ports
(Java `25565`, Bedrock `19132`) — `plugin.yml` has no hostname field, so the README is where server
identity is recorded.

Maven group is `org.xpfarm`; no existing-coordinate carve-out applies, since this is a new plugin.

Name-consistency check output: `pom.xml` project `<artifactId>redstone-stuff</artifactId>` (the
first match, directly under `<project>`; the other matches are dependency and build-plugin
coordinates) and `plugin.yml` `name: RedstoneStuff`. Both agree with the header's naming chain,
and the built artifact is `target/redstone-stuff-0.1.0.jar`, matching the expected updater
destination `redstone-stuff.jar`.

No secrets: the plugin makes no outbound network calls, declares no endpoints, and its only
config values requiring an operator are a public pack URL and its public SHA-1, both shipped empty.

## 4. Compatibility

- [x] Java 25/Paper 26.1.2 build 74 compile succeeds and `plugin.yml` uses `api-version: '26.1'`, matching the API compiled against (see `PLUGIN_LIFECYCLE.md` §4 — a lower value opts the JAR into Paper's `Commodore` bytecode rewrites).
- [x] Hard dependencies, soft dependencies, optional APIs, and load ordering were reviewed and declared.
- [x] Geyser/Floodgate/ViaVersion review covers Bedrock-safe input, UI, inventory, identity, and protocol behavior.

**Evidence (2026-08-16).** Compiles clean with `release 25` against `paper-api
26.1.2.build.74-stable`; `plugin.yml` declares `api-version: '26.1'`, asserted as a `String` by
`PluginDescriptorTest`.

**Dependencies: none, hard or soft, and the absence is deliberate and load-bearing.** Geyser reads
its `custom_mappings/` directory during its own `onEnable`; a `depend` or `softdepend` constrains
only *enable* order, which is the wrong phase, and would guarantee the mappings arrive one restart
late. The plugin writes them in `onLoad()` instead, which Paper runs for every plugin before any
`onEnable()`. `PluginDescriptorTest#pluginYmlDeclaresNoDependencies` asserts the absence with that
reasoning attached, so a future "fix" fails loudly. **This ordering was empirically confirmed at
gate 7a** — see §7 — not merely reasoned about.

No Geyser Maven dependency: Bedrock support ships as a mappings JSON file rather than through
`GeyserDefineCustomItemsEvent`, avoiding both the confirmed bug where `@Subscribe` silently does
not fire in Spigot plugins (GeyserMC/Geyser#3694) and any registry-init timing assumption. No
Floodgate Maven dependency: a reflective boolean `isBedrockPlayer` check is adequate.

**Cross-play review.** Bedrock players are explicitly skipped by pack delivery (Geyser serves them
its own pack; a Java pack URL is meaningless to a Bedrock client). Floodgate detection resolves
lazily on first use rather than at construction — an eager check could latch "no Floodgate" before
Floodgate enabled, since we intentionally declare no dependency on it. No forms, no inventory UI,
no chat input, so no Bedrock input-modality concerns. ViaVersion started cleanly alongside at
gate 7a. The item is cosmetic and carries no attribute modifiers, which also sidesteps Geyser's
inability to apply custom item attributes for Bedrock players (Geyser#6266).

## 5. External services

- [x] External integrations are disabled by default or require explicit configuration and have bounded timeouts.
- [x] Ollama/Umami-style external endpoints are optional and failure-tolerant when applicable.
- [x] Endpoint failure cannot fail server/plugin startup, and diagnostics redact secrets.

**Evidence (2026-08-16).** **The plugin makes no outbound network calls of any kind**, so this gate
is satisfied by construction rather than by mitigation. The resource pack is fetched by the
*client* from a URL the operator configures; the server never retrieves it. There is no Ollama,
Umami, or other integration.

The two operator-supplied values (`resource-pack.url`, `resource-pack.sha1`) are validated at load
and both ship empty; an invalid value logs a WARNING and disables pack delivery without throwing,
and the empty default logs INFO rather than a warning so an unconfigured server is not noisy. No
secret-bearing values exist to redact — a pack URL and its SHA-1 are public by nature.

## 6. Tests and build

- [x] Unit tests cover separable logic, configuration, serialization, permissions, and failure paths where applicable.
- [x] `PluginDescriptorTest` parses `plugin.yml` and `config.yml` with SnakeYAML and asserts `name`, `main`, a `String`-typed `api-version`, a fully-substituted `version`, every command the code looks up, every permission the code checks, and the declared soft dependencies.
- [x] `mvn --batch-mode --no-transfer-progress clean verify` succeeds.
- [x] The shaded releasable JAR and embedded `plugin.yml` were inspected; `original-*` JARs are excluded.

**Evidence (2026-08-16).** `mvn --batch-mode --no-transfer-progress clean verify` → **BUILD
SUCCESS, 102 tests, 0 failures**. Releasable JAR `target/redstone-stuff-0.1.0.jar`; the embedded
`plugin.yml` reads `name: RedstoneStuff`, `version: '0.1.0'` (Maven property substituted),
`main: org.xpfarm.redstonestuff.RedstoneStuffPlugin`, `api-version: '26.1'`. Nothing is shaded in —
the only compile dependency is `provided`-scope `paper-api`, so no server API is bundled and no
third-party library is either.

`PluginDescriptorTest` additionally asserts the **absence** of `depend`/`softdepend`, which is the
inverse of the template's usual assertion and is deliberate (see §4).

Test coverage is concentrated where it can be real without a server. **This project has no
MockBukkit and deliberately did not add one**, so Bukkit-facing code (the command executor, the
join listener, `ItemStack` construction) is not unit-tested; that is a declared gap, not an
oversight, and those paths were exercised at gate 7a instead. What *is* tested:

- config parsing and every validation rule, including the derived-invariant guard (12 tests)
- the Geyser installer end to end against a `@TempDir`, including zip-root placement, write-if-
  absent-or-stale, stale-pack cleanup, failure isolation, and version sanitisation (19 tests)
- command argument parsing and the item-enabled gate (20 tests)
- the Adventure `ResourcePackRequest` builder, pinning `.replace(false)` (14 tests)
- **cross-file asset consistency** (16 tests) — `pack.mcmeta` format 84 with no removed
  `supported_formats` key, the item-definition → model → texture chain, PNG square-and-
  power-of-two, the Geyser mapping's `format_version` 2 and `display_handheld: true`, the
  four-way Bedrock icon/texture name contract, distinct manifest UUIDs, Java/Bedrock texture
  byte-identity, and the Bedrock manifest version matching the POM version

That last group is the highest-value set here: nothing else in the pipeline parses those files, and
every defect they catch has the same runtime symptom — a silently missing texture.

## 7. Matrix

- [x] Fresh-volume [Legendary Java Minecraft Geyser Floodgate stack](https://github.com/TheRemote/Legendary-Java-Minecraft-Geyser-Floodgate) test covers every updater-managed plugin.
- [x] Each updater-managed plugin's manifest `enabled` value, default state, and expected fresh-volume behavior are recorded separately.
- [x] Paper, Geyser, Floodgate, and ViaVersion start successfully together.

### 7a — single-plugin runtime verification, v0.2.0: **PASSED** (2026-08-17)

Re-run for the charge-and-discharge release, because v0.2.0 adds the plugin's first live event
listener and its first per-player runtime state. Fresh-volume boot of the shared rig
(`scripts/test-stack.sh up` / `rcon` / `down`), JAR `redstone-stuff-0.2.0.jar`.

- **All four plugins enabled and green** via RCON `plugins`: `floodgate`, `Geyser-Spigot`,
  `RedstoneStuff`, `ViaVersion`. Paper logged `Done (17.673s)!`, protocol 775, and the rig confirmed
  a real Minecraft handshake on the Java port rather than merely an open TCP socket.
- **`RedstoneStuff v0.2.0` loaded and enabled**, and **Geyser accepted the mappings** again on a
  fresh volume: `[Geyser-Spigot] Registered 2 custom items`.
- **Three consecutive `redstonestuff reload`s, each clean**, and the log carries **exactly one**
  RedstoneStuff INFO line per reload. That count is the observable proxy for the listener-leak risk
  the plan named: a re-registration that failed to unregister first would show duplicated per-reload
  output. Combined with `registerCombatListener()` unregistering and nulling the field *before* it
  checks any flag, no double registration occurred.
- **The never-throw config invariant, proven on a real server rather than only in unit tests.**
  Three deliberately invalid values were written into the live `config.yml` and reloaded —
  `hits-to-charge: 999`, `arc.radius: -2.0`, `arc.damage: .inf`. Each produced one WARNING naming
  its full key path and its fallback:

  ```
  items.redstone-sword.charge.hits-to-charge is 999 but must be a whole number from 1 to 64; falling back to 3.
  items.redstone-sword.charge.arc.radius is -2.0 but must be a finite number greater than 0; falling back to 5.0.
  items.redstone-sword.charge.arc.damage is Infinity but must be a finite number of 0 or more; falling back to 4.0.
  ```

  The plugin stayed enabled, the reload reported success, and RCON `plugins` still listed
  `RedstoneStuff` afterwards. Note the third message reads `is Infinity`, not `is .inf`: SnakeYAML
  resolves that literal to `Double.POSITIVE_INFINITY` before Bukkit sees it, so no operator text
  survives to quote. That limitation is documented in `ChargeSettings` and is visible here in its
  production form.
- **The master switch turns the mechanic off, not just acquisition.** With
  `items.redstone-sword.enabled: false`, reload succeeded with no exception from the conditional
  registration path. This is the fix for the final review's one behavioural finding: previously the
  flag stopped the recipe and `give` while leaving every already-crafted sword charging and arcing.
- **No exceptions, no `SEVERE`, and no secrets** across startup, three reloads, the invalid-config
  reload, the master-switch reload, and shutdown. Teardown released the slot lease cleanly.
- **Expected and not a defect:** `resource-pack.sha1 is not configured yet; pack delivery is
  disabled until it is set.` logs at INFO on each load. This was a local `mvn` build with no
  `-Dredstone.pack.sha1`, so the JAR's `pack-defaults.properties` carries an empty hash, which
  `RedstoneStuffConfig` treats exactly like an unconfigured value — INFO, never a warning. A CI
  build bakes the real pair in.

**Still not provable headlessly, and deferred to the play-test:** the mechanic itself. No player
exists to swing a sword, so charge accrual, the discharge arc, target selection, the protected-type
list, and all particle/sound/action-bar delivery remain client-verified only. See §12.

### 7a — single-plugin runtime verification, v0.1.0: **PASSED** (2026-08-16)

The 7b boxes above are ticked because the full-roster matrix **was** run for this release (see the
7b note at the end of this section); it is normally out-of-band, but this plugin's own enrollment
was one of its trigger conditions.

Two fresh-volume boots of the shared rig (`scripts/test-stack.sh up` / `rcon` / `down`), the second
re-run to confirm a fix. Evidence:

- **All four plugins enabled and green** via RCON `plugins`: `floodgate`, `Geyser-Spigot`,
  `RedstoneStuff`, `ViaVersion`. Paper logged `Done (15.725s)!`, protocol 775, and the rig
  confirmed a real Minecraft handshake on the Java port, not merely an open TCP socket.
- **The `onLoad()` ordering claim is now proven, not reasoned.** After the **first** boot on a
  **fresh volume**, both Geyser assets existed:
  `plugins/Geyser-Spigot/custom_mappings/redstone-stuff.json` (+ its `.sha256` sidecar) and
  `plugins/Geyser-Spigot/packs/redstone-stuff-0.1.0.mcpack`.
- **Geyser accepted the mappings**: `[Geyser-Spigot] Registered 2 custom items`. This is the
  evidence that matters — file existence alone would not prove Geyser parsed them.
- **The `.mcpack` structure is correct on a real server**, not just in a unit test: unzipped in the
  container it contains `./manifest.json` at the **root** (Bedrock rejects a nested manifest),
  plus `pack_icon.png`, `textures/item_texture.json`, `textures/items/redstone_sword.png`.
- **Commands exercised over RCON**, every failure path returning a specific message rather than a
  stack trace or silence: no subcommand, unknown subcommand `bogus`, `give` from console without a
  player, `give` naming an offline player, `give` with an unknown item id (which usefully lists the
  valid ids), `pack` from console (player-only), and `reload` (succeeded, re-registering the recipe
  without a duplicate-key error).
- **No exceptions, no `SEVERE`, and no secrets in the logs** across startup, command use, reload,
  and shutdown.
- Teardown released the slot lease cleanly on both runs.

### A real defect this gate caught that no unit test could

The first boot logged a WARNING that Geyser's `enable-custom-content` was not set — and three
seconds later Geyser logged `Registered 2 custom items`. The flag *was* set: Geyser 2.11 nests it
under a top-level `gameplay:` section, and the installer only checked the root key. A warning that
fires on every boot of a correctly configured server is exactly the noise this plugin set out not
to produce, and it would have trained operators to ignore the one message that matters when the
setting really is missing. Fixed in `e453b83`, with a regression test for both the nested and root
spellings, and re-verified on a second fresh-volume boot: warning gone, custom items still
registered.

### What this gate could NOT reach — carried to gate 12

- **What either client actually renders.** No client attaches to this rig, by design: a headless
  observer sees only the packets Geyser emitted, never what a Bedrock client drew from them. **The
  Redstone Sword's texture is unverified on both Java and Bedrock.**
- **Event behaviour.** `PlayerJoinEvent` and `PlayerResourcePackStatusEvent` handlers never fired —
  no player ever joined. Resource-pack delivery, the Bedrock skip, and every pack-status branch are
  therefore untested at runtime. Pack delivery was additionally inert because `resource-pack.url`
  and `.sha1` ship empty by design.
- **The crafting recipe and item identity.** No player existed to craft or hold the sword, so the
  PDC marker, the `item_model` component on a live stack, and the recipe appearing in a recipe book
  were not observed. **PDC survival through crafting, anvil, and grindstone remains unverified** —
  no authoritative source was found for it during research either.
- **`Registered 2 custom items`** — our mapping declares one definition, so it is worth confirming
  during the play-test that the count is Geyser's own accounting and not a duplicate registration.
- [ ] Affected commands, permissions, persistence, and configuration reload were exercised over RCON with no server-wide hot reload.
- [ ] Ollama and Umami unavailable-endpoint tests keep the server and plugins available when applicable.

## 8. CI/CD

- [x] Identical standard plugin Actions workflow is installed with the required triggers, Temurin 25 build, artifact, checksum, and release behavior.
- [x] Successful main Actions run is recorded before tagging.
- [x] Workflow permissions contain no broader access than the documented contract.

**Evidence (2026-08-16).** `.github/workflows/build.yml` installed per `GITHUB_ACTIONS.md`:
triggers on push to `main`, `v*` tags, `pull_request` to `main`, and `workflow_dispatch`;
`permissions: contents: write` and nothing broader; `actions/checkout@v7`;
`actions/setup-java@v5` with Temurin 25 and the Maven cache; `mvn --batch-mode
--no-transfer-progress clean verify`; `actions/upload-artifact@v7`; and `gh release view` /
`gh release create` / `gh release upload --clobber` on a `v*` tag, excluding `original-*` JARs.

`SHA256SUMS.txt` is generated from **inside** `target/` with `-printf '%f\0'`, so it records bare
filenames. This is deliberate: piping `find target …` straight into `sha256sum` records
`target/<name>.jar`, and because release assets download into a flat directory, such a manifest
makes `sha256sum --check` fail to locate the file and the release cannot pass gate 9. That defect
shipped in every plugin's workflow before 2026-07-19.

**Gate 8b, v0.2.0 (2026-08-17):** main-branch run
[`32049106747`](https://github.com/carmelosantana/minecraft-redstone-stuff/actions/runs/32049106747)
on commit `04fd63e` completed **success** before the tag was created. The run immediately before it
(`32048901335`, the version bump) also passed. Recorded here because the second box above is
scaffold's deliberate hand-off to this gate.

One rule was exercised for real on this release rather than merely respected: when first checked,
`04fd63e`'s run was **`in_progress`**, which is exactly as disqualifying as a failure — tagging then
would have raced production, creating a release from a commit CI had not finished validating. The
tag was withheld until the run resolved to a completed success.

**Deferred to gate 4:** the workflow does not yet build or publish the Java resource-pack zip, and
does not yet run PackSquash. Both are added by `minecraft-plugin-dev` alongside the pack sources
themselves — a workflow step referencing `src/main/resources/pack/` before that directory exists
would fail CI on the very first push.

## 9. Release

- [x] Semantic version matches the POM, plugin metadata, and `v<version>` tag.
- [x] Successful tag Actions run and GitHub release are recorded.
- [x] Release contains exactly one updater-matching JAR plus `SHA256SUMS.txt` and no `original-*` JAR.
- [x] Downloaded release assets pass `sha256sum --check SHA256SUMS.txt`.

**Evidence (2026-08-17), v0.2.0 — the current release.**

- Main-branch run **32049106747** on commit `04fd63e` — `completed` / `success` — verified before
  tagging; see §8's gate 8b note for the in-flight run that was deliberately waited out.
- Version `0.2.0` set once in `pom.xml`; the shipped JAR's embedded `plugin.yml` reads
  `version: '0.2.0'`, resolved by Maven filtering rather than hand-edited. `bedrock/manifest.json`
  moved to `[0, 2, 0]` in **both** places in the same commit, which `BedrockManifestVersionTest`
  asserts — Bedrock caches packs by UUID plus manifest version, so a stale manifest would leave
  Bedrock clients on the v0.1.3 pack.
- Tag run **32049190949** — `completed` / `success`. Release
  <https://github.com/carmelosantana/minecraft-redstone-stuff/releases/tag/v0.2.0> created by the
  workflow, `draft: false`, `prerelease: false`.
- `sha256sum --check SHA256SUMS.txt` on the downloaded assets → `redstone-stuff-0.2.0.jar: OK`.
- Exactly one JAR matching the updater regex `^redstone-stuff-[0-9].*\.jar$`; **no `original-*`
  JAR**. The two extra pack assets are the same recorded, contract-safe deviation documented for
  v0.1.0 below.
- **The pack hash chain agrees end to end**, which is the check worth doing every release because a
  mismatch is not a soft failure: the client raises a hard `IOException` and, with a required pack,
  disconnects. All three values are `335d9d74f5ef52e89b629237f3abf452dd8fdda7` — the published
  `.sha1` sidecar, `sha1sum` of the published zip, and the `pack.sha1` baked into the JAR's
  `pack-defaults.properties`. `pack.url` in the same file points at the v0.2.0 asset, so an operator
  who leaves `resource-pack.url` / `.sha1` empty gets a matching pair with no configuration at all.
  `pack.mcmeta` is at the zip **root**.
- One transient non-defect, recorded so it is not mistaken for one later: GitHub returned HTTP 503
  for several minutes after the tag run finished, and the run's own PackSquash step logged the same
  outage as an annotation about not fetching the previous ZIP. Both were service-side; the release
  and its assets were correct once the API responded.

**Evidence (2026-08-16), v0.1.0 — superseded, kept for the audit trail.**

- Main-branch run **31958330386** on commit `a480b90` — `completed` / `success` — verified before
  tagging. The tag was created on that exact commit, with a clean worktree and no divergence from
  `origin/main`.
- Version `0.1.0` set once in `pom.xml`; `plugin.yml` carries `version: '${project.version}'` and
  Maven filtering resolved it to `0.1.0` in the shipped JAR (confirmed at gate 6).
- Tag run **31958374477** — `completed` / `success`. Release
  <https://github.com/carmelosantana/minecraft-redstone-stuff/releases/tag/v0.1.0> created by
  `github-actions[bot]`, `draft: false`, `prerelease: false`.
- `sha256sum --check SHA256SUMS.txt` on the downloaded assets → `redstone-stuff-0.1.0.jar: OK`.
- No `original-*` JAR is present.

**Deliberate deviation from the "exactly one JAR plus `SHA256SUMS.txt`" wording, recorded rather
than silently taken.** The release also carries two non-JAR assets:

| Asset | Purpose |
|---|---|
| `redstone-stuff-0.1.0.jar` | the updater-matching JAR |
| `SHA256SUMS.txt` | checksum manifest |
| `redstone-stuff-pack-0.1.0.zip` | the Java resource pack players download |
| `redstone-stuff-pack-0.1.0.zip.sha1` | that pack's SHA-1, for `resource-pack.sha1` |

This does not violate the updater contract: every `asset_regex` in `plugins.json` is anchored to
`\.jar$`, so neither extra asset can ever match, and the updater still sees exactly one candidate
JAR. The pack is a player-facing artifact, not a server-installed one — it must be reachable over
HTTPS by the *client*, which is why it ships as a release asset rather than inside the JAR.

Verified independently: the published `.sha1` (`c8a1432652c3d1a87b16aad0adb64fe6f099542c`) matches
`sha1sum` of the published zip byte for byte, and the zip has **`pack.mcmeta` at its root** (a pack
whose `pack.mcmeta` is nested one level down is silently invalid to the client). That hash is the
value an operator must paste into `resource-pack.sha1`, and it is computed from the exact
post-PackSquash bytes that are published — the client caches packs by hash and skips the download
entirely on a match, so a hash taken before optimisation would leave every returning player on a
stale pack with nothing in the server log.

## 10. Updater

- [x] Updater manifest/tests cover repository, destination, anchored asset regex, legacy globs, enabled state, and optional pin.
- [x] Fresh install, upgrade, no-op, legacy archival, endpoint failure, and checksum failure behaviors pass.
- [x] Updater dry-run uses a disposable directory and never a production plugin directory.
- [x] Failure retains the installed JAR and default fail-open behavior permits Minecraft startup.

**Evidence (2026-08-16).** Enrolled in `carmelosantana/minecraft-plugin-updater` at commit
`89dab80`:

```json
{"name": "Redstone Stuff", "repo": "carmelosantana/minecraft-redstone-stuff",
 "destination": "redstone-stuff.jar", "asset_regex": "^redstone-stuff-[0-9].*\\.jar$",
 "legacy_globs": ["redstone-stuff-[0-9]*.jar"]}
```

No `pin` — the entry follows the latest stable release, which is the intended behaviour and not an
omission. `enabled` is absent, equivalent to `true`. `destination` is unique across all 18 entries.

**The version-leading digit in the regex is load-bearing here in a way it is not for the other
plugins.** This release carries two extra non-JAR assets, so the pattern was verified explicitly to
select exactly one:

| Asset | `^redstone-stuff-[0-9].*\.jar$` |
|---|---|
| `redstone-stuff-0.1.0.jar` | **match** |
| `redstone-stuff-pack-0.1.0.zip` | skip |
| `redstone-stuff-pack-0.1.0.zip.sha1` | skip |
| `SHA256SUMS.txt` | skip |

A looser pattern would see more than one candidate and the updater would refuse to install.

`python3 -m json.tool plugins.json` passed; `python3 -m unittest discover -s tests` → **11 tests,
OK**, which is where the checksum-failure path is covered
(`test_bad_checksum_preserves_installed_jar`) — a real release cannot be corrupted to exercise it
live.

Behaviours exercised against `/tmp/minecraft-plugin-updater-dry-run`, never `/minecraft/plugins`,
with `--plugins-dir`, `--state-file` and `--backup-dir` **all three** pointed inside the sandbox so
nothing could fall through to a production default:

| Behaviour | Result |
|---|---|
| Dry run, fresh | `Redstone Stuff: would install v0.1.0` |
| Real install (sandbox) | `installed v0.1.0` |
| Repeat run | `already current (v0.1.0)` |
| Stale destination JAR | replaced, 29 → 46083 bytes, prior file backed up as `redstone-stuff.jar.<ts>.bak` |
| Legacy glob | `archived legacy JARs: redstone-stuff-0.0.9.jar` → `redstone-stuff-0.0.9.jar.<ts>.legacy.bak` |
| Endpoint failure | **observed for real**, not mocked — GitHub rate-limited a run: `WARNING: request failed … HTTP Error 403: rate limit exceeded; keeping installed JAR`. The installed JAR was left byte-for-byte untouched, the batch continued, and the exit stayed fail-open. |

The sandbox tree was discarded afterwards; it held real installed JARs, a real state file and real
backups.

## 11. Deployment

Not a gate. Deployment is updater pickup: a verified release plus a correct manifest entry is all
this lifecycle owes. Leaving this section entirely unticked is the normal resting state and blocks
nothing — not release, not enrolment, not handoff.

- [ ] Enrolment confirmed live and correct: release sound, manifest entry on `origin/main`, gate 10 genuinely completed.
- [ ] Deployment evidence recorded, if and only if an operator relayed some. Otherwise note "enrolled, not known to be deployed" and leave unticked.

## 12. Handoff

- [x] Current-state documentation refreshed with release, CI, updater, deployment, and local pending state.
- [x] Known limitations, skipped checks, configuration or migration notes, rollback guidance, and follow-up owner are recorded.
- [x] Evidence distinguishes source commit, published tag/release, updater state, and deployed state without exposing secrets.
- [x] Client play-test obligation recorded with a named owner and a target date: `Carmelo Santana` / `2026-08-23`.
- [ ] Client play-test outcome recorded once performed, covering Java join, Bedrock join, and any form, inventory, or rendered item behavior this plugin introduces. Leave unchecked with the owner and date above until the team has run it; an unchecked box here does not block a release, but an unrecorded obligation is a gate 12 failure.

  **Partially performed.** On 2026-08-16 Carmelo Santana confirmed from a live Bedrock client that
  the Redstone Sword renders correctly — the first end-to-end proof of the Bedrock half of the
  pipeline, and the single riskiest unknown in this project. It establishes that Geyser accepted
  the mappings, served and downloaded the `.mcpack`, and that the four-way icon/texture name
  contract holds. Left unchecked because the Java client, the pack-decline path, the Floodgate
  skip, crafting/PDC identity, and anvil/grindstone survival remain unobserved. Full item-by-item
  status in `CURRENT_STATE.md` under "Client Play-Test Obligation".
- [ ] Public deployment reachability confirmed during that pass: `play.xpfarm.org` reaches the intended Java and Bedrock entry points.

**Evidence (2026-08-16).** Recorded in the local-only handbook
`xpfarm-plugin-toolkit/CURRENT_STATE.md` at commit `5748b66` (committed, never pushed — that
repository has no remote by design). Four states recorded separately and they genuinely differ:

| State | Value |
|---|---|
| Source | `carmelosantana/minecraft-redstone-stuff`, clean tree, `main` at `39a6038` |
| Published | tag `v0.1.1`; main run `31958908538`, tag run `31958945852`, both `completed/success`; `sha256sum --check` → OK |
| Updater | `plugins.json` at updater commit `89dab80`, destination `redstone-stuff.jar`, enabled, **no pin** — verified to resolve `v0.1.1` by dry run after publishing |
| Deployed | **unknown to this toolkit** — gate 11 never ran, which is the normal resting state |

The last two boxes are intentionally unchecked: the play-test has not happened yet. The obligation
itself is recorded with a named owner, a date, and **nine specific named behaviors** rather than a
vague "client testing pending" — the whole plugin is client-visual, so this is the largest genuinely
open item. A `play.xpfarm.org` server-list ping on 2026-08-16 reached it (Paper 26.2, protocol 776),
but that is reachability, not the play-test, and production being one minor version ahead of the
pinned 26.1.2 target is noted in the handbook.

**Gate 7b was run for this release** (2026-08-16, 18/18 passed) and is recorded in §7 above — this
plugin's enrollment was itself the trigger. Nothing was skipped silently.

**`v0.1.0` is superseded by `v0.1.1`.** The earlier tag remains published but should not be used;
it warned spuriously on every boot that Geyser would ignore custom items while Geyser was in fact
registering them. Rollback guidance, migration notes (none — first release), and the follow-up
owner are in the handbook.

### 7b — full-roster matrix: **PASSED 18/18** (2026-08-16)

Run because this plugin's updater enrollment (commit `89dab80`) is one of gate 7b's three trigger
conditions. Fresh-volume stack via `xpfarm-test-stack matrix up --from-releases`, installing every
enrolled plugin from published release assets. `plugins.json` and `CURRENT_STATE.md` were
cross-checked and agreed at 18 entries before booting; **no entry is `enabled: false` and none
carries a `pin`**, so every row's expected fresh-volume behaviour was "installs and enables" and
there was no intentional-absence row to verify on this run.

All 18 plugins installed and enabled together, alongside Paper 26.1.2 (protocol 775), Geyser
2.11.1-b1225, Floodgate 2.2.5-SNAPSHOT and ViaVersion 5.11.0. Ollama and Umami both reported their
integrations disabled and started no network clients — the negative path, confirmed across the full
enrolled set. No secrets in any log line. One pre-existing, unrelated observation: Magic Carpet logs
a `ClassNotFoundException` probing for WorldGuard, which is not installed on the rig.

**This run is what caught the v0.1.0 defect** that two clean single-plugin 7a runs had missed — the
`enable-custom-content` advisory racing Geyser's own config generation in `onLoad`. The race
resolves differently depending on how many plugins are loading, so it is invisible with one plugin
installed. Full detail in `CURRENT_STATE.md`.

## Release log — v0.3.0 (2026-12-13, Paper 26.3 security and CPU pass)

- **Scope.** Retarget to Paper 26.3 (paper-api `26.3.build.273-stable`, `api-version: '26.3'`;
  26.1.2 unsupported since 2026-07-26), fixes from the Codex Sol 5.6 / Daybreak Blue security
  review (see this repo's commit log), and workflow actions pinned to commit SHAs.
- **Gate 6.** `mvn clean verify` on Java 25.0.3: Tests run: 178, Failures: 0, Errors: 0, Skipped: 0, BUILD SUCCESS.
- **Gate 7a/7b.** Full-roster `xpfarm-test-stack matrix up --from-local` on Paper 26.3
  (protocol 777): 23/23 PRESENT, no plugin errors in the boot log. Idle and synthetic-load
  JFR profiles via `tools/xpfarm-cpu-profile`; tick time 0.1 ms. No client join was performed.
- **Gate 8b/9.** Main run `49171316097` completed/success; tag run
  `49171551843` completed/success; assets are exactly one JAR plus `SHA256SUMS.txt`, no
  `original-*`; `sha256sum --check`: `redstone-stuff-0.3.0.jar: OK`.
- **Published as a prerelease on purpose.** Production reported Paper 26.2 on 2026-12-13, and a
  26.3 `api-version` will not load there. The updater follows the latest *stable* release, so
  production keeps the previous version until the operator moves the server to 26.3 and the
  release is flipped with `gh release edit v0.3.0 --prerelease=false --latest`.
