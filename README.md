# Redstone Stuff

Custom redstone-themed items for [xpfarm.org](https://xpfarm.org), with matching textures on
**both** Java and Bedrock clients. The first item is the **Redstone Sword**.

Join the server at **`play.xpfarm.org`** — Java on port `25565`, Bedrock on `19132`.

## What makes this different

Minecraft has no server-side custom item registry. On Paper 26.1 the `RegistryEvents` API exposes
15 registries and none of them is `ITEM` — a vanilla client resolves items against its own
hardcoded table, so a server-registered item would have nothing to map to. Every "custom item" is
therefore a vanilla item wearing a different model, selected by the `minecraft:item_model` data
component and drawn from a resource pack the client downloads.

Doing that for Java is well-trodden. Doing it so **Bedrock players see the same texture** is the
part most plugins skip. Redstone Stuff ships both halves:

| | Java | Bedrock |
|---|---|---|
| Item identity | `minecraft:item_model` data component | Geyser mappings, `format_version: 2`, keyed off the same `item_model` value |
| Texture | resource pack sent to the player on join | Bedrock `.mcpack` served by Geyser |
| Install | pack published as a release asset | plugin writes the pack and mappings into Geyser's folder itself |

One item definition drives both editions.

## Requirements

- Paper **26.1.2** (Java 25)
- For Bedrock support: Geyser **2.9.3+** (custom items v2) with **`enable-custom-content: true`**
  set in Geyser's `config.yml`. Without that setting Geyser custom items silently do nothing.

Redstone Stuff has no hard or soft plugin dependencies and runs fine on a Java-only server, where
it simply skips the Bedrock half.

## Setup

1. Install `redstone-stuff.jar` into `plugins/`.
2. Start the server once. The plugin writes its Bedrock pack and Geyser mappings into
   `plugins/Geyser-Spigot/` during load, so Geyser picks them up on that same boot.
3. Nothing else. `resource-pack.url` and `resource-pack.sha1` ship **empty**, and empty does not
   mean "disabled" — it means "use the URL and SHA-1 this plugin version baked into itself at build
   time". Each release compiles its own published pack URL and the matching CI-computed hash into the
   JAR, so a fresh install and a version upgrade both arrive with a correct, matching pair and no
   operator action.

   Set those two keys only to pin a **different** pack than the one this version ships — a fork, a
   locally rebuilt zip, or a mirror. An explicit value always wins over the built-in one. Always take
   `url` and `sha1` from the same source: a URL from one version with a hash from another is worse
   than either being blank, because the client downloads the pack, finds the hash wrong, and throws.
   Run `/redstonestuff reload` after changing either.

   Two caveats worth knowing. A `sha1` you pinned before an upgrade will no longer match the new
   version's built-in pack; the log warns that it looks stale, and clearing both keys returns you to
   the built-in pack. And a JAR built locally from source, rather than by CI, has no baked-in hash at
   all — for that build only, empty really does mean "not configured", and Java players see a plain
   diamond sword until you set both keys yourself.

## Charge & discharge

The Redstone Sword is a capacitor. Hitting a living target with it builds charge — electric-spark
particles on the mob, a click that rises in pitch, and a meter on the action bar. Once charged, the
**next** hit discharges: a thunder crack and an arc of damage to nearby mobs, credited to the player
so kills, loot and advancements behave as they would from any other hit. At the default
`hits-to-charge: 3`, hits 1–3 build and hit 4 arcs.

Charge lives in memory, per player. It decays after `idle-reset-seconds` without a hit, and is
cleared on death and on disconnect — it belongs to the fight, not to the item, so nothing is written
to the sword and no attribute modifier or enchantment is involved. `/redstonestuff reload` also
resets it. Only a deliberate melee swing charges the sword: Thorns retaliation and sweeping-edge
splash damage do not.

Every effect is server-driven, which is why it reads the same to Java and Bedrock players. The
trade-off is that **a Bedrock player gets no tooltip** telling them the sword does anything — the
action bar is the only affordance, and this section is the only documentation.

**What the arc spares.** The arc never hits players. It also spares tamed pets (a **wild** animal is
still a valid target), villagers and wandering traders, iron golems, and armour stands. A snow golem
is not an iron golem, so it is a valid target. None of this is configurable — there is deliberately
no key for it, so a server with younger players cannot end up with the arc killing somebody's wolf or
wrecking a trading hall. An arc that appears to "miss" your pet is this rule working.

**Config**, under `items.redstone-sword` in `config.yml`:

| Key | Default | Valid range |
|---|---|---|
| `enabled` | `true` | Master switch. Governs both acquisition **and** the charge mechanic. |
| `recipe` | `true` | Register the crafting recipe. |
| `charge.enabled` | `true` | Needs `enabled` above to also be true. |
| `charge.hits-to-charge` | `3` | Whole number, **1 to 64** |
| `charge.idle-reset-seconds` | `8` | Whole number, 1 or more |
| `charge.arc.max-targets` | `3` | Whole number, **0 to 16** (`0` = feedback, no arc damage) |
| `charge.arc.radius` | `5.0` | Finite number greater than 0, **at most 16.0** |
| `charge.arc.damage` | `4.0` | Finite number, 0 or more |

`hits-to-charge` has an upper bound because the action-bar meter draws one character per hit, so a huge
value would try to build an action bar too large to render. `arc.max-targets` and `arc.radius` are
capped at 16 for server CPU: every discharge searches a cube around the victim and fires one damage
event per target on the main thread. Every other key is bounded below only — `damage: 1000` is
accepted as written, on the grounds that absurd is a visible choice.

The arc lands one tick after the hit that triggered it, and only if that hit was not cancelled: a
protection plugin that blocks the hit (at any event priority) also blocks the arc.

An invalid value never throws and never stops the plugin enabling. It logs a WARNING naming the key
and that one key falls back to its default; its valid neighbours are unaffected. One quirk to know:
a value of the wrong *type* cannot be told apart from a missing key, so `hits-to-charge: banana`
silently becomes `3` with nothing logged, and a misspelt `charge.enabled: fasle` reads as `true`. If
switching something off appears to do nothing, check the spelling of the value as well as the key.

## Commands

| Command | Permission | Default |
|---|---|---|
| `/redstonestuff give [player] [item]` | `redstonestuff.give` | op |
| `/redstonestuff pack` | `redstonestuff.pack` | everyone |
| `/redstonestuff reload` | `redstonestuff.reload` | op |

Alias: `/rstuff`.

## Notes for operators

- **Bedrock players must accept a pack download to join.** Geyser serves its packs to every Bedrock
  client and does not support declining them. This is Geyser behaviour, not a plugin setting.
- **Java players may decline** and are never kicked; they see a plain diamond sword.
- The pack's SHA-1 is effectively its version number. Clients cache packs by hash and skip the
  download entirely on a match, so a changed pack served under an unchanged hash would leave
  returning players on the stale copy. Always take both values from the same published release.

## Licence

AGPL-3.0-or-later. See [LICENSE](LICENSE).
