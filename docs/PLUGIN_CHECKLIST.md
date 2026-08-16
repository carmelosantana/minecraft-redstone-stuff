# New or Edited Plugin Checklist

Copy this file for one plugin and replace every `<...>` field. Leave an unchecked box with a short explanation when a gate is not complete; do not silently remove inapplicable checks.

- Plugin name: `RedstoneStuff`
- Slug: `redstone-stuff`
- Repository: `carmelosantana/minecraft-redstone-stuff`
- Owner: `Carmelo Santana`
- Target version: `0.1.0`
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

v0.1.0 is **cosmetic only**: a diamond-sword-equivalent weapon that looks like redstone. No powers,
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
4. **`resource-pack.url` and `.sha1` must be populated once per release** by the operator from the
   published release assets. Shipped empty by design.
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

- [ ] Java 25/Paper 26.1.2 build 74 compile succeeds and `plugin.yml` uses `api-version: '26.1'`, matching the API compiled against (see `PLUGIN_LIFECYCLE.md` §4 — a lower value opts the JAR into Paper's `Commodore` bytecode rewrites).
- [ ] Hard dependencies, soft dependencies, optional APIs, and load ordering were reviewed and declared.
- [ ] Geyser/Floodgate/ViaVersion review covers Bedrock-safe input, UI, inventory, identity, and protocol behavior.

## 5. External services

- [ ] External integrations are disabled by default or require explicit configuration and have bounded timeouts.
- [ ] Ollama/Umami-style external endpoints are optional and failure-tolerant when applicable.
- [ ] Endpoint failure cannot fail server/plugin startup, and diagnostics redact secrets.

## 6. Tests and build

- [ ] Unit tests cover separable logic, configuration, serialization, permissions, and failure paths where applicable.
- [ ] `PluginDescriptorTest` parses `plugin.yml` and `config.yml` with SnakeYAML and asserts `name`, `main`, a `String`-typed `api-version`, a fully-substituted `version`, every command the code looks up, every permission the code checks, and the declared soft dependencies.
- [ ] `mvn --batch-mode --no-transfer-progress clean verify` succeeds.
- [ ] The shaded releasable JAR and embedded `plugin.yml` were inspected; `original-*` JARs are excluded.

## 7. Matrix

- [ ] Fresh-volume [Legendary Java Minecraft Geyser Floodgate stack](https://github.com/TheRemote/Legendary-Java-Minecraft-Geyser-Floodgate) test covers every updater-managed plugin.
- [ ] Each updater-managed plugin's manifest `enabled` value, default state, and expected fresh-volume behavior are recorded separately.
- [ ] Paper, Geyser, Floodgate, and ViaVersion start successfully together.
- [ ] Affected commands, permissions, persistence, and configuration reload were exercised over RCON with no server-wide hot reload.
- [ ] Ollama and Umami unavailable-endpoint tests keep the server and plugins available when applicable.

## 8. CI/CD

- [x] Identical standard plugin Actions workflow is installed with the required triggers, Temurin 25 build, artifact, checksum, and release behavior.
- [ ] Successful main Actions run is recorded before tagging.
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

The second box is left unchecked on purpose: recording a successful main-branch run is
`minecraft-plugin-release`'s (gate 8b), not scaffold's. The first run is in progress at scaffold
exit.

**Deferred to gate 4:** the workflow does not yet build or publish the Java resource-pack zip, and
does not yet run PackSquash. Both are added by `minecraft-plugin-dev` alongside the pack sources
themselves — a workflow step referencing `src/main/resources/pack/` before that directory exists
would fail CI on the very first push.

## 9. Release

- [ ] Semantic version matches the POM, plugin metadata, and `v<version>` tag.
- [ ] Successful tag Actions run and GitHub release are recorded.
- [ ] Release contains exactly one updater-matching JAR plus `SHA256SUMS.txt` and no `original-*` JAR.
- [ ] Downloaded release assets pass `sha256sum --check SHA256SUMS.txt`.

## 10. Updater

- [ ] Updater manifest/tests cover repository, destination, anchored asset regex, legacy globs, enabled state, and optional pin.
- [ ] Fresh install, upgrade, no-op, legacy archival, endpoint failure, and checksum failure behaviors pass.
- [ ] Updater dry-run uses a disposable directory and never a production plugin directory.
- [ ] Failure retains the installed JAR and default fail-open behavior permits Minecraft startup.

## 11. Deployment

Not a gate. Deployment is updater pickup: a verified release plus a correct manifest entry is all
this lifecycle owes. Leaving this section entirely unticked is the normal resting state and blocks
nothing — not release, not enrolment, not handoff.

- [ ] Enrolment confirmed live and correct: release sound, manifest entry on `origin/main`, gate 10 genuinely completed.
- [ ] Deployment evidence recorded, if and only if an operator relayed some. Otherwise note "enrolled, not known to be deployed" and leave unticked.

## 12. Handoff

- [ ] Current-state documentation refreshed with release, CI, updater, deployment, and local pending state.
- [ ] Known limitations, skipped checks, configuration or migration notes, rollback guidance, and follow-up owner are recorded.
- [ ] Evidence distinguishes source commit, published tag/release, updater state, and deployed state without exposing secrets.
- [ ] Client play-test obligation recorded with a named owner and a target date: `<owner>` / `<date>`.
- [ ] Client play-test outcome recorded once performed, covering Java join, Bedrock join, and any form, inventory, or rendered item behavior this plugin introduces. Leave unchecked with the owner and date above until the team has run it; an unchecked box here does not block a release, but an unrecorded obligation is a gate 12 failure.
- [ ] Public deployment reachability confirmed during that pass: `play.xpfarm.org` reaches the intended Java and Bedrock entry points.
