# Redstone Stuff v0.1.0 — Design

Date: 2026-08-16
Status: approved
Author: Carmelo Santana (design captured by an agent session)

## 1. Purpose

Redstone Stuff adds custom items — items that are *not* vanilla Minecraft objects — to
`play.xpfarm.org`, with correct custom textures on **both** Java and Bedrock clients. The first
item is a **Redstone Sword**. Later versions add more items; the plugin is built as an item
*registry* from the start so item #2 costs a texture and a definition, not an architecture change.

This is the first plugin in the xpfarm ecosystem to ship a resource pack. Every prior plugin
deliberately avoided custom models: `electric-furnace`'s `GearItemFactory` documents the reason in
a comment — `item_model` and `setCustomModelData` are "invisible to Bedrock without an authored
resource pack, and base material is the whole visual-identity mechanism instead." **This plugin
reverses that decision by authoring the resource pack.** The resource-pack pipeline, not the sword,
is the substance of the work.

### Non-goals for v0.1.0

The Redstone Sword is **cosmetic only**: a diamond-sword-equivalent weapon that looks like
redstone. No special powers, no attribute overrides, no custom enchantments. The release exists to
prove the custom-item pipeline end to end on both editions. Gameplay powers are v0.2.0 and get
their own design pass.

## 2. Research findings this design rests on

These were settled by dispatched research on 2026-08-16 and are recorded here so implementation
inherits answers instead of rediscovering them. Sources are listed in §11.

### 2.1 There is no custom-item registry on Paper 26.1

`RegistryEvents` at 26.1.2 exposes 15 registries and **none is `ITEM`/`ITEM_TYPE`**. This is
structural, not an oversight: a vanilla client resolves items against its own hardcoded table, so a
server-registered item would have nothing to map to client-side. Every "custom item" on Paper is a
vanilla `Material` wearing a different model, selected client-side by the `minecraft:item_model`
data component pointing at an item-model definition shipped in a resource pack.

**Resource pack + `item_model` is not a workaround — it is the supported mechanism.**

`RegistryEvents.ENCHANTMENT` *does* exist, so custom enchantments are available in 26.x. Out of
scope for v0.1.0; noted for future redstone-themed enchants. It requires a Paper `PluginBootstrap`,
not a Bukkit `JavaPlugin`.

### 2.2 The Java API surface

- `ItemMeta#setItemModel(NamespacedKey)` is **stable** at 26.1.2 — no `@Experimental`, no
  `@Deprecated`. Use it. The data-component route (`DataComponentTypes.ITEM_MODEL`) also exists but
  its value types carry `@Experimental`.
- `ItemMeta#setCustomModelData(int)` is **deprecated since 1.21.5**. `custom_model_data` is now a
  predicate *input* for model branching, not an identity mechanism. We do not use it.
- Use `ItemMeta#itemName(Component)`, **not** `displayName()` or `customName()`. Item name cannot be
  renamed away in an anvil, is not rendered italic, and shows no "renamed" label. `displayName()` is
  obsolete since 1.21.4.
- Identity is a **PersistentDataContainer** marker. Paper deliberately exposes no `CUSTOM_DATA`
  component because item PDC *is* `custom_data` under the hood (serialized under
  `PublicBukkitValues`). Never identify a custom item by display name or lore — both are
  anvil-forgeable by players.
- `ItemStack#editPersistentDataContainer(Consumer)` is the fast path (skips the `ItemMeta` copy);
  `ItemStack#getPersistentDataContainer()` returns a read-only `PersistentDataContainerView`.

### 2.3 Trap: attribute modifiers replace the prototype set

Adding *any* modifier to an item's `ATTRIBUTE_MODIFIERS` replaces the whole prototype set. A
`DIAMOND_SWORD` given only an `ATTACK_DAMAGE` modifier **silently loses its base attack speed**.

v0.1.0 sets **no attribute modifiers at all**, inheriting vanilla diamond stats. This avoids the
trap and simultaneously avoids Geyser's broken custom-attribute path (§2.5). When v0.2.0 adds
stats, both `ATTACK_DAMAGE` and `ATTACK_SPEED` must be restated explicitly.

Note also that `Attribute` is an **interface**, not an enum, and the constants dropped the
`GENERIC_` prefix: `Attribute.ATTACK_DAMAGE`. The UUID/String `AttributeModifier` constructors are
`@Deprecated(forRemoval = true)`; use the `NamespacedKey` form.

### 2.4 Java resource pack format at 26.1

Minecraft moved to `YY.D.H` versioning in 2026. There is no 1.22; the ladder is
`1.21.11 → 26.1 → 26.2 → 26.3`. Most tutorial content online targets a numbering scheme that no
longer exists, and much of it is wrong for this target.

- **`pack_format` for 26.1.x is `84`**, and the shape changed: since 1.21.9 it is a `major.minor`
  tuple, `min_format`/`max_format` are the required fields, and **`supported_formats` was removed**.
- `pack.mcmeta` must sit at the **zip root**, not inside a folder.
- Textures must be **square and a power of two**. A single non-power-of-two texture degrades or
  disables mipmapping *game-wide*. 16x16.

### 2.5 Geyser keys off `item_model` — Bedrock parity is achievable

Geyser's **Custom Items V2** (mappings `"format_version": 2`, introduced in PR #5189, Geyser API
2.9.3 build #1062; we run 2.11.0) has a `definition` type whose `model` field is documented as "a
specific item's `item_model` component value." `custom_model_data` appears only in the separate
`legacy` definition type, the pre-1.21.4 path.

**One Java-side design therefore drives both editions. We do not set `custom_model_data`.**

Constraints that follow:

- **`enable-custom-content: true` is required in Geyser's config.** Without it custom items
  silently do nothing. This is a silent failure, so the plugin detects and warns.
- **`display_handheld: true` is mandatory** in `bedrock_options` or the sword renders flat in hand.
- **Bedrock does not support modifying item properties dynamically at runtime.** Anything visual
  must be baked into the pack, not driven per-stack from the server.
- Geyser packs are **effectively mandatory** for Bedrock players — the request to make them
  declinable was closed as *not planned* (Geyser issue #5098).
- Known Bedrock gaps, both irrelevant to a cosmetic v0.1.0 but blocking for v0.2.0 stats: custom
  item **attributes do not apply for Bedrock players** (issue #6266), and custom **enchantments do
  not render in Bedrock tooltips** (issue #5024). Combat damage is server-authoritative, so damage
  *dealt* is always correct; only client-side *display* degrades.
- Only a Bedrock **resource** pack is needed. Geyser generates the Bedrock item definition
  server-side and pushes it over the protocol. No behavior pack.
- No `attachables/` JSON is needed for a 2D sword icon; `display_handheld` covers it. Attachables
  are only for custom 3D in-hand geometry.

### 2.6 Geyser mappings JSON, not the Geyser Java API

Two runtime paths exist. We use the **mappings JSON file**, deliberately:

- Geyser issue #3694 records `@Subscribe` **silently not firing in Spigot plugins** — the
  annotation processor is reliable in Geyser *extensions*, and plugins are the flaky case.
- `GeyserDefineCustomItemsEvent` fires during Geyser's registry init. Whether a plugin registering
  in `onEnable` catches it could not be verified, and it is the load-bearing assumption of the API
  path.
- The JSON path has **zero load-order risk** and needs **no Geyser compile dependency at all** —
  one fewer snapshot dependency than Pizza carries.

### 2.7 The `onLoad()` ordering guarantee

Geyser reads `custom_mappings/` during **its own `onEnable`**. A plugin that writes mapping files
in `onEnable` is therefore always one restart too late.

Paper runs **every** plugin's `onLoad()` before **any** plugin's `onEnable()`. Writing the Geyser
assets in `onLoad()` therefore lands them before Geyser initialises, on the same boot, *regardless
of plugin load order*. This is why the plugin declares **no `depend` and no `softdepend` on
Geyser** — a dependency declaration would only constrain enable order, which is the wrong phase,
and a hard `depend` would additionally make Geyser a startup requirement.

This file-drop pattern is established practice, not novel: PaperArtifacts and CuriosPaper both
ship it.

### 2.8 Java pack delivery and the cache trap

Verified by reading the client's own download path (`HttpUtil`, `DownloadQueue`,
`DownloadedPackSource`):

- The client **follows redirects** (`setInstanceFollowRedirects(true)`). GitHub Releases does
  exactly one hop, `https → https`, to `release-assets.githubusercontent.com` (GitHub moved off
  `objects.githubusercontent.com` in 2025). **GitHub Releases is a safe host.**
- The JDK refuses to follow a **scheme-changing** redirect (JDK-4620571). Always publish the
  `https://` URL directly; never let the client eat an `http → https` upgrade.
- The client **never inspects `Content-Type`** and does not require a `.zip` extension.
- Hard size cap **250 MiB**, checked twice. Irrelevant here (our pack is a few KB).

**The cache trap, which drives a design decision:** the cache key is
`downloads/<resource-pack-id>/<declared-sha1>`. If a file exists there and hashes correctly, the
client makes **no HTTP request at all**. So changing pack contents without changing the SHA-1
leaves returning players on the stale pack **forever**, silently, with nothing in the server log.
Conversely a *wrong* hash is a hard `IOException`, not a warning.

Two mitigations, both structural rather than procedural:

1. **The build computes the SHA-1.** No human ever transcribes it.
2. **The URL carries the release tag**, so every version has both a new URL and a new hash. Both
   failure modes become impossible by construction.

Delivery uses Adventure `sendResourcePacks(ResourcePackRequest)` with `.replace(false)` — `replace`
would evict any server-wide pack configured in `server.properties`. `required` is a **per-pack**
flag on the wire, so our pack can be optional even on a server that requires its own.

## 3. Naming chain

Established here; `minecraft-plugin-scaffold` verifies it.

| Link | Value |
|---|---|
| Slug | `redstone-stuff` |
| Repository | `carmelosantana/minecraft-redstone-stuff` |
| Maven group / artifactId | `org.xpfarm` / `redstone-stuff` |
| Releasable JAR | `redstone-stuff-0.1.0.jar` |
| Updater destination | `redstone-stuff.jar` |
| `plugin.yml` name | `RedstoneStuff` |
| Java package | `org.xpfarm.redstonestuff` |
| Resource-pack namespace | `redstone_stuff` |

`plugin.yml` name is PascalCase with no spaces, matching `AguaDeFlorida`, `ElectricFurnace`,
`GlutenFreeBread`, `FarmersMarket`, `SuperTrash`. The pack namespace uses an underscore because
Minecraft namespaces do not permit hyphens.

The pack release asset is `redstone-stuff-pack-<version>.zip`. It does **not** collide with the
updater, whose `asset_regex` for every plugin is anchored to `\.jar$`, so the Gate 9 rule of
"exactly one JAR matching the asset regex plus `SHA256SUMS.txt`" is preserved.

## 4. Architecture

Four units with one purpose each, each testable without a running server.

### 4.1 `item` — the item registry

`RedstoneItem` (definition record) + `ItemRegistry` (id → definition) + `RedstoneSword`.

Builds the `ItemStack`: `DIAMOND_SWORD` base, `setItemModel(redstone_stuff:redstone_sword)`,
`itemName(Component.translatable(key, fallback))`, PDC marker
`redstone_stuff:item_id = "redstone_sword"`. **No attribute modifiers** (§2.3). Lore via
translatable components with literal fallbacks, so a player without the pack sees readable English
rather than a raw translation key.

The registry indirection exists so item #2 is a definition plus assets, not a refactor.

**Crafting.** A `ShapedRecipe` under our own `NamespacedKey` (`redstone_stuff:redstone_sword`),
registered on enable when `items.redstone-sword.recipe` is true:

```
R      R = REDSTONE_BLOCK
R      S = STICK
S
```

Two redstone blocks over a stick. This shape matches no vanilla recipe, so no collision handling is
needed and no `PrepareItemCraftEvent` listener is required. The recipe's *result* is the fully
built stack from this class, so the PDC marker and `item_model` are present on the crafted output
by construction — PDC is **not** propagated from ingredients, and nothing here needs it to be.

The recipe is registered with `Bukkit.addRecipe(recipe, true)` so it reaches players who are
already online, and `Bukkit.removeRecipe(key)` is called first on reload to avoid duplicate-key
errors. Recipes must not use `Material.AIR` as a shape filler — a shorter shape is used instead.

### 4.2 `pack` — Java resource pack, built by Maven

Pack **sources** live in `src/main/resources/pack/` and are the reviewable artifact. The Maven
build zips them into `target/redstone-stuff-pack-<version>.zip` and computes its SHA-1.

Layout inside the zip:

```
pack.mcmeta                                              <- min_format/max_format 84, at zip root
pack.png
assets/redstone_stuff/items/redstone_sword.json          <- item_model target
assets/redstone_stuff/models/item/redstone_sword.json    <- parent minecraft:item/handheld
assets/redstone_stuff/textures/item/redstone_sword.png   <- 16x16
assets/redstone_stuff/lang/en_us.json
```

**PackSquash** (AGPL-3.0, same license as this project, official GitHub Action) optimises the pack
in CI. It is invoked as a separate process, so no linking question arises. The SHA-1 must be
computed **after** PackSquash runs, since it rewrites bytes.

### 4.3 `geyser` — Bedrock asset installer

Runs in `onLoad()` (§2.7). Writes, from resources bundled in our JAR:

```
plugins/Geyser-Spigot/custom_mappings/redstone-stuff.json
plugins/Geyser-Spigot/packs/redstone-stuff-<version>.mcpack
```

Semantics: **write if absent or version-stale; never clobber an operator's edits.** Creates parent
directories if missing, so a fresh volume works on first boot. Skips silently and logs at INFO if
no Geyser install is detected — a Java-only server must not see warnings for a Bedrock feature it
does not use.

Separately detects `enable-custom-content` in Geyser's config and, if false, logs a **warning with
the exact remedy**. The plugin does **not** edit Geyser's config: silently rewriting another
plugin's configuration is disproportionate and hard to debug later. This leaves one manual config
touch on first Bedrock deployment, recorded as a known limitation.

Bedrock `.mcpack` contents:

```
manifest.json                       <- format_version 2, two distinct UUIDs
textures/item_texture.json
textures/items/redstone_sword.png   <- same 16x16 art as Java
```

**The four-way name contract** — `bedrock_options.icon` == `texture_data` key == `textures` path ==
the PNG on disk. Any mismatch yields the purple/black missing texture. This is asserted by a unit
test (§6) because it is exactly the kind of cross-file consistency nothing else validates.

### 4.4 `delivery` — Java pack delivery

On `PlayerJoinEvent`, sends the pack via Adventure `sendResourcePacks(ResourcePackRequest)` with a
stable plugin-owned UUID, `.replace(false)`, `.required(false)`. Never kicks anyone.

Listens to `PlayerResourcePackStatusEvent` for diagnostics, using `getID()` (**not** `getPackId()`,
which does not exist) to filter to our own pack. Only `SUCCESSFULLY_LOADED` is terminal success;
`ACCEPTED` and `DOWNLOADED` are intermediate.

Bedrock (Floodgate) players are **skipped** — Geyser already serves them its own pack, and sending
a Java pack URL to a Bedrock client is meaningless. Detection is reflective, matching the
established ecosystem convention for a boolean `isBedrockPlayer` check; no Floodgate compile
dependency is needed for a single boolean.

## 5. Commands, permissions, events, configuration

### Commands

| Command | Arguments | Permission | Default |
|---|---|---|---|
| `/redstonestuff give [player] [item]` | optional target, optional item id (default `redstone_sword`) | `redstonestuff.give` | op |
| `/redstonestuff pack` | none — re-send the pack to self | `redstonestuff.pack` | true |
| `/redstonestuff reload` | none | `redstonestuff.reload` | op |

Alias `/rstuff`. `/redstonestuff pack` exists so a player who declined, or joined before the pack
was configured, can retry without relogging.

### Events

- `PlayerJoinEvent` — send the resource pack (Java players only).
- `PlayerResourcePackStatusEvent` — record and log outcome per player; the diagnostic surface when
  a player reports a missing texture.

No inventory or click listeners: v0.1.0 is cosmetic.

### Permissions

`redstonestuff.give` (op), `redstonestuff.pack` (true), `redstonestuff.reload` (op). These three
are what the code checks and therefore what `PluginDescriptorTest` asserts.

### Configuration (`config.yml`)

```yaml
resource-pack:
  enabled: true          # send the Java pack on join
  url: ''                # https URL; empty disables sending with an INFO log, not a warning
  sha1: ''               # 40 lowercase hex; empty disables sending
  required: false        # never kick by default
  prompt: 'Redstone Stuff adds custom item textures.'
geyser:
  install-assets: true   # write mappings + .mcpack into the Geyser plugin folder on load
items:
  redstone-sword:
    enabled: true
    recipe: true
```

Validation at load: `url` must parse and be `https` (an `http` URL is refused with a warning naming
the scheme-redirect problem); `sha1` must match `^[a-f0-9]{40}$`. An invalid value disables pack
sending and logs the reason — it never throws and never blocks startup.

`url` and `sha1` ship **empty by default**. The plugin cannot know its own release URL at build
time, and a wrong default is worse than an absent one: an absent URL degrades to "Java players see
a diamond sword," while a wrong hash is a hard client-side failure. Populating these is a
documented one-time operator step recorded as a known limitation.

### Persistence

None. No database, no flat file beyond `config.yml` and the two Geyser assets. Item identity lives
in the item's own PDC.

### Dependencies

**None**, hard or soft. No Geyser compile dependency (§2.6); no Floodgate compile dependency
(reflective boolean check only). `plugin.yml` declares no `depend` and no `softdepend`, and §2.7
explains why declaring Geyser would be actively wrong.

### External services

**None.** Gate 5 is satisfied trivially. The plugin makes no outbound network calls of any kind —
the resource pack is fetched by the *client* from GitHub, never by the server.

## 6. Testing

Unit tests (no server runtime required):

1. `PluginDescriptorTest` — the ecosystem-standard descriptor test, from the toolkit template.
   Parses `plugin.yml` and `config.yml` with SnakeYAML 2.2 and asserts `name`, `main`, a
   `String`-typed `api-version`, a fully-substituted `version`, all three commands, all three
   permission nodes, and the absence of declared dependencies.
2. `PackManifestTest` — `pack.mcmeta` parses; `min_format`/`max_format` are `84`; `supported_formats`
   is **absent** (removed at 1.21.9); the item definition, model JSON, texture PNG and lang file all
   exist at their exact expected paths.
3. `PackTextureTest` — the PNG is square and a power of two (guards the game-wide mipmap
   degradation).
4. `GeyserMappingTest` — mappings JSON parses; `format_version` is `2`; the `model` value equals the
   `item_model` key the Java code sets, character for character; `display_handheld` is `true`;
   `bedrock_identifier` is not in the `minecraft` namespace.
5. `BedrockNameContractTest` — the four-way contract of §4.3, asserted across the mappings JSON,
   `item_texture.json`, and the actual file on disk.
6. `ConfigValidationTest` — an `http` URL, a malformed URL, a short/upper-case/non-hex SHA-1, and
   empty values each disable pack sending without throwing.
7. `RedstoneSwordTest` — the built stack carries the PDC marker and the expected `item_model` key,
   and carries **no** attribute modifiers (guards §2.3 against a well-meaning future edit).

Tests 2–5 are the real value here: they validate cross-file consistency that nothing else in the
pipeline checks, and every one of them catches a defect whose runtime symptom is a silent missing
texture.

## 7. Acceptance checks

Provable at Gate 6 (build):

- `mvn --batch-mode --no-transfer-progress clean verify` succeeds; all tests above pass.
- The shaded JAR contains `plugin.yml`, the Bedrock `.mcpack`, and the Geyser mappings JSON.
- The pack zip is produced with `pack.mcmeta` at its root and a computed SHA-1.

Provable at Gate 7a (fresh Legendary stack, RCON, no client):

- Paper, Geyser, Floodgate and ViaVersion start; RCON `plugins` shows `RedstoneStuff` enabled.
- After **first** boot, both Geyser assets exist at their expected paths and parse as valid JSON —
  this is the empirical proof of the `onLoad()` ordering claim in §2.7, which is a reasoned
  guarantee until observed.
- `/redstonestuff give <player>` succeeds over RCON and the resulting item carries the PDC marker.
- `/redstonestuff reload` re-reads config live, and re-registering the recipe does not throw a
  duplicate-key error.
- The crafting recipe is present in the server's recipe list under
  `redstone_stuff:redstone_sword`, and disappears when `items.redstone-sword.recipe` is false.
- A second boot does not duplicate or clobber the Geyser assets.
- With `geyser.install-assets: false`, no files are written outside the plugin's own folder.
- The published pack URL returns bytes whose SHA-1 matches the released hash.

**Not provable headlessly, deferred to Gate 12 with a named owner and a date:**

- What a Java client actually renders.
- What a Bedrock client actually renders.
- PDC survival through crafting, anvil and grindstone. Attempted over RCON at 7a; if the harness
  cannot drive it, it is recorded as an open limitation rather than assumed.

This split is deliberate and follows `PLUGIN_LIFECYCLE.md` §7: a headless rig can observe the
packets Geyser emitted, never what a client drew from them. A blocking gate no agent can satisfy
would stall the pipeline until someone ticks it untruthfully.

## 8. Known limitations

1. **Client rendering is unverified until a human play-test.** Architectural, not a tooling gap.
2. **Bedrock players must accept a pack download to join.** Geyser packs are effectively mandatory
   (issue #5098, closed as *not planned*). This is a server-wide player-experience change caused by
   one plugin, and the most consequential side effect of this project.
3. **`enable-custom-content: true` must be set once in Geyser's config**, by hand. The plugin warns
   with the exact remedy but will not edit another plugin's configuration.
4. **`resource-pack.url` and `.sha1` must be populated once per release** by the operator, from the
   published release assets. The plugin ships them empty.
5. **Java players who decline the pack see a plain diamond sword** with a readable fallback name.
   Intentional: never kick.
6. **Bedrock cannot show custom attributes or custom enchantment tooltips** (Geyser #6266, #5024).
   Harmless for a cosmetic v0.1.0; blocking for v0.2.0 stats, which must be designed around it.
7. **PDC survival through crafting/anvil/grindstone is unverified** (see §7).
8. No gates are intentionally withheld. Status is **active**.

## 9. Alternatives rejected

- **Adopt a framework.** Oraxen's license forbids redistribution (hard AGPL conflict);
  ItemsAdder is closed and its author advises against Geyser; Nexo's Bedrock parity needs a €59.98
  paid add-on and a cloud conversion service; CraftEngine is GPL-3.0-**only** (a two-license
  combined work) and its Bedrock support is player *detection* only. For one sword the "framework"
  is about five small JSON files per edition.
- **The `creative` library (MIT).** Genuinely the right tool at item #5 — it fully models the
  1.21.4+ item-model system. Deferred because its Maven repo was unreachable during research and
  its last tagged release is 2024. Revisit from a position of knowing exactly what we need.
- **`java2bedrock.sh`.** Rejected: ~17 months stale and still emitting `format_version: 1`
  mappings, deprecated since Geyser 2.9.3.
- **Rainbow (GeyserMC, LGPL).** The official Java→Bedrock converter, and the only tool emitting
  both a Bedrock pack and v2 mappings. Rejected as a build dependency because it is a **client-side
  Fabric mod** requiring a manual GUI session — incompatible with an autonomous pipeline. Retained
  as an optional one-off cross-check that our hand-written mapping matches what the official tool
  emits.
- **`server.properties` for pack delivery.** One pack slot server-wide, a manual production step
  outside the updater, and every future xpfarm pack would contend for the same slot.
- **Geyser Java API instead of mappings JSON.** See §2.6.

## 10. Future work

- v0.2.0: Redstone Sword gameplay powers, designed around the Bedrock attribute gap (§2.5).
- Additional items; adopt `creative` if hand-authoring becomes the bottleneck.
- `creative-central` if a second xpfarm plugin ever ships a pack — merging packs is a real problem
  the moment there are two.
- Custom redstone enchantments via `RegistryEvents.ENCHANTMENT`, which needs a `PluginBootstrap`.

Unrelated but discovered during research and worth raising separately: **`api.papermc.io/v2` now
returns HTTP 410 Gone**, superseded by `https://fill.papermc.io/v3/projects/paper`. Any ecosystem
workflow or rig querying Paper's API for build numbers is already broken or soon will be. Out of
scope for this plugin.

## 11. Sources

Paper API:
<https://jd.papermc.io/paper/26.1.2/org/bukkit/inventory/meta/ItemMeta.html>,
<https://jd.papermc.io/paper/26.1.2/io/papermc/paper/registry/event/RegistryEvents.html>,
<https://docs.papermc.io/paper/dev/data-component-api/>,
<https://docs.papermc.io/paper/dev/pdc/>,
<https://docs.papermc.io/adventure/resource-pack/>

Resource packs:
<https://minecraft.wiki/w/Pack_format>,
<https://minecraft.wiki/w/Items_model_definition>,
<https://minecraft.wiki/w/Server.properties>,
JDK-4620571 (cross-scheme redirect refusal)

Geyser:
<https://geysermc.org/wiki/geyser/custom-items/>,
<https://geysermc.org/wiki/geyser/packs/>,
<https://geysermc.org/wiki/other/rainbow/>,
GeyserMC/Geyser PR #5189, issues #3694, #5024, #5098, #6266

Tooling:
<https://github.com/ComunidadAylas/PackSquash>,
<https://github.com/unnamed/creative>,
<https://github.com/GeyserMC/Rainbow>
