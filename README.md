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
3. Set `resource-pack.url` and `resource-pack.sha1` in `plugins/RedstoneStuff/config.yml` to the
   published pack asset for your version, then run `/redstonestuff reload`.

   These ship empty on purpose. A wrong SHA-1 is a hard client-side failure, whereas an absent one
   just means Java players see a plain diamond sword — so the plugin refuses to guess.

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
