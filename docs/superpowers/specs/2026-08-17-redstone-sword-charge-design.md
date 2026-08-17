# Redstone Sword — Charge & Discharge (v0.2.0)

Date: 2026-08-17
Status: approved
Author: Carmelo Santana (design captured by an agent session)
Supersedes nothing; extends [`2026-08-16-redstone-stuff-design.md`](2026-08-16-redstone-stuff-design.md),
which deliberately shipped the sword cosmetic-only and deferred powers to v0.2.0.

## 1. Purpose

Give the Redstone Sword its first gameplay power. v0.1.x proved the custom-item pipeline end to end
on both editions; the sword looks right and does nothing. This adds a mechanic that reads
identically to Java and Bedrock players.

**The mechanic.** Hitting a living target builds **charge**. At 3 charge the sword is charged, and
the **next** hit discharges: an arc jumps to up to 3 nearby mobs, dealing damage, with a lightning
crack and spark particles. Charge then resets to 0. Charge decays after 8 seconds without a hit.

Target version: **0.2.0** (a minor bump — new player-facing behaviour, no breaking change).

## 2. The constraint that shaped every choice

Geyser cannot display custom item **attributes** (GeyserMC/Geyser#6266) or custom **enchantment
tooltips** (#5024), and Bedrock cannot modify item properties dynamically at runtime. So any power
expressed as a *number on the item* is invisible to Bedrock players — they would receive the effect
and never learn why.

Server-driven effects have no such problem. Particles, sounds, entity damage, action-bar text and
mob behaviour are packets Geyser already translates, so they land identically on both editions.

**Every decision below follows from that: this power is something you watch happen in the world, not
a stat you read on an item.** It is also why the sword still carries **no attribute modifiers** —
see §2.3 of the v0.1.0 design for the second reason (adding any modifier replaces the whole
prototype set and silently strips the diamond sword's base attack speed).

## 3. Decisions and why

Captured in interview on 2026-08-17. Recorded with rationale so a later session does not relitigate
them.

| Decision | Choice | Why |
|---|---|---|
| Power fantasy | Charge & discharge (chain lightning) | Redstone-thematic (a capacitor), highly visual, wholly server-driven, and it gives the item a rhythm rather than a passive stat. |
| Charge display | Particles + rising sound pitch + action bar | Zero new art, no new Bedrock mapping, no re-opening the four-way name contract. Feedback lands where the player is already looking — the mob they are hitting. |
| Discharge trigger | Automatic, on the next hit once charged | No new input to learn (this server has younger players), and **no cross-play input hazard**. Right-click was rejected: on Bedrock, tapping with a sword often registers as an attack rather than an interact. |
| Charge storage | In memory, per player, 8s idle decay | No persistence layer, no per-hit item mutation, and it avoids the still-unverified question of whether item PDC survives an anvil or grindstone. Decay stops a player farming charge on a harmless mob and dumping it on a boss. |
| Arc targets | **Mobs only, never players — not configurable** | Safest for a server with younger players, and it closes a chain-damage grief vector (arcing through a crowd into bystanders). A config-flag variant was offered and **not** chosen; there is deliberately no `hit-players` key, so there is no surface to misconfigure and one less path to test. Adding one later is a small change if it is ever actually wanted. |

> **Amendment, approved 2026-08-17 (supersedes the "Arc targets" row above).** That row, and the
> wording in §4.2, §7, §8.2 and §10.4, specify that the arc excludes **players only**. The shipped
> arc spares more than that, and the human approved the widening explicitly during Task 6.
>
> As shipped, an entity is never an arc target if it is a `Player`, a `Tameable` that
> `isTamed()`, an `AbstractVillager`, an `IronGolem`, or an `ArmorStand`. A **wild** animal is still
> a valid target — only `isTamed()` protects, so a wild wolf takes the arc and a tamed one does not.
> `AbstractVillager` is the shared supertype of `Villager` and `WanderingTrader`, so both are
> covered by the one check. `ArmorStand` is on the list because Bukkit models it as a `LivingEntity`,
> which is what makes it reachable by an arc at all.
>
> The reasoning is the row's own. Its stated reason for excluding players is that it is "safest for a
> server with younger players" — and killing somebody's tamed wolf, or wrecking a trading hall, cuts
> against that same intent just as directly as hitting the player. The widening follows the decision
> rather than reversing it. Like the player exclusion it is **not configurable**, and there is
> deliberately no key for any of it.
>
> Two consequences of the Bukkit type hierarchy worth recording, because both are easy to get
> backwards from the type names alone. `AbstractHorse extends Tameable`, so a tamed horse, donkey,
> mule, llama or camel is already covered by the `Tameable` check and needs no entry of its own.
> `Snowman` is a `Golem` but **not** an `IronGolem`, so a player-built snow golem remains a valid
> arc target; the check names `IronGolem` specifically and not `Golem`.
>
> The decision lives in the pure, tested layer. `ArcCandidate.isPlayer` was generalised to
> `isProtected`, and `ArcTargetSelector` filters on that flag, so the rule "protected candidates are
> never selected" stays unit-tested while `RedstoneSwordCombatListener` remains the only place that
> names Bukkit types. Because the flag is one opaque boolean, the selector's tests cannot distinguish
> "protected because it is a player" from "protected because it is a tamed pet" — the *type list*
> itself is verified only by inspection and by the play-test item added for it in §10.

Rejected alternatives worth remembering: **powered-by-environment** (stronger when standing on
powered redstone) is the most thematic idea available and was rejected because its whole effect is a
stat — invisible on Bedrock and nearly invisible on Java. **Durability-as-charge-meter** would render
on Bedrock (Geyser supports `max_damage`) but hijacks real durability, which is a gameplay change
beyond "add a power". **Enchant glint when charged** was rejected as the sole indicator because glint
on a 2D custom Bedrock item is recorded as unverified.

## 4. Architecture

Four units. The split exists so the actual logic is unit-testable without a server — this project
has **no MockBukkit and must not add one**, so anything touching Bukkit types is untestable by
construction and must therefore be as thin as possible.

### 4.1 `ChargeTracker` — the logic

Package `org.xpfarm.redstonestuff.charge`.

A `Map<UUID, ChargeState>` where **every method takes `long nowMillis`**. Decay is computed **lazily
on the next hit**, not by a scheduled task:

```java
ChargeResult recordHit(UUID player, long nowMillis);   // -> {int level, boolean discharged}
void         clear(UUID player);
```

`level` is the charge level **after** the hit, so on the discharging hit it reads `0`, not
`hits-to-charge`. `ChargeFeedback` therefore drives entirely off the result and never needs a second
lookup: `discharged == true` means show the arc feedback, otherwise show `level` of
`hits-to-charge`. Stating this here because "the level after" and "the level that triggered" are
both defensible readings, and the ambiguity would surface as an off-by-one in the action bar.

Counting, made explicit: with `hits-to-charge: 3`, hits 1–3 return `discharged = false` with levels
1, 2, 3; **hit 4** returns `discharged = true` with level `0`.

Two consequences, both deliberate:

- **No `BukkitScheduler` and no repeating job.** A per-player decay timer would be a task per player
  for a mechanic that only matters at the moment of a hit. Reading the elapsed time on the next hit
  is equivalent and free.
- **Tests control time by passing it in.** No clock abstraction, no sleeping, no flakiness.

`clear` is called on discharge, on `PlayerQuitEvent` and on `PlayerDeathEvent`. Quit-clearing also
prevents the map growing without bound across a long uptime, which is the only memory concern here.

### 4.2 `ArcTargetSelector` — a pure function

Takes a `List<ArcCandidate>` — a small record of `(UUID id, boolean isPlayer, double
distanceSquared)` — plus the primary victim's id and the config, and returns the ids to arc to.

Rules: **always exclude players**; exclude the primary victim (already damaged by the swing itself);
exclude anything beyond `radius`; take the nearest up to `max-targets`.

The `isPlayer` flag stays on the candidate record rather than being filtered out by the caller, so
the exclusion is enforced — and tested — in one place where it can be asserted, instead of relying
on every call site to pre-filter correctly.

> **Amendment, approved 2026-08-17 (supersedes the record shape and the rule above).** The shipped
> record is `(UUID id, boolean isProtected, double distanceSquared)` — `isPlayer` was generalised to
> `isProtected` — and the shipped rule is "always exclude **protected** candidates", which is a
> larger set than players. The technique this section describes is unchanged and is exactly what made
> the widening cheap: the flag still stays on the record, the filter still lives in one tested place,
> and the listener is still the only code that names Bukkit types. See the amendment in §3 for the
> full protected-type list and the approval behind it.

**It deliberately does not take `LivingEntity`.** Bukkit entities need a running server, so the
selector would be untestable. Adapting real entities into plain records is the listener's job, and
that adapter is trivial enough to be reviewed by eye. This is the same technique that kept the
config layer and the command parser testable.

### 4.3 `RedstoneSwordCombatListener` — the Bukkit adapter

Listens on `EntityDamageByEntityEvent`. Guards, in order:

1. The event is not cancelled and final damage is greater than zero — a blocked or zero-damage hit
   must not build charge.
2. The damager is a `Player`, not in spectator mode.
3. The player's **main-hand** item is a Redstone Sword, identified by its PDC marker. Not the event's
   weapon and never display name or lore, which players forge in an anvil.
4. The victim is a `LivingEntity`.

Then it calls the tracker, and on a discharge result adapts nearby entities from
`World#getNearbyEntities` into `ArcCandidate` records, asks the selector, and applies damage.

Damage uses `LivingEntity#damage(double, Entity)` **with the player as the source**, so kills credit
the player and death messages, advancements and loot behave as they would from any other hit.

### 4.4 `ChargeFeedback` — presentation

Particles, sounds and action bar, isolated so the listener stays about combat and presentation is
swappable without touching combat logic.

## 5. The correctness problem this design must solve

**Arc damage fires `EntityDamageByEntityEvent` again.** Left unguarded, that re-enters
`RedstoneSwordCombatListener`, builds more charge from the plugin's own arc, and can cascade —
potentially arcing from every arc, in a chain that grows with mob density.

The fix is an **instance-level re-entrancy guard**: set a boolean before applying arc damage, clear
it in a `finally`, and return early from the listener while it is set. Bukkit events are
main-thread, so a plain field is correct and no synchronisation is needed — but the `finally` is not
optional, because an exception mid-arc would otherwise leave the listener permanently deaf.

**This is the single most important correctness detail in this design and gets its own test.** The
guard must also be verified to reset after a thrown exception, not merely on the happy path.

## 6. Cross-play — verify, do not assume

The mechanic is server-driven precisely so Geyser translates it. The specific choices below are
**intended, not yet verified**, and each must be confirmed to reach a Bedrock client before this
ships:

| Effect | Choice | Status |
|---|---|---|
| Charge particles | `Particle.ELECTRIC_SPARK` | to verify on Bedrock |
| Charge tick sound | `Sound.BLOCK_LEVER_CLICK`, pitch rising per charge level | to verify on Bedrock |
| Discharge sound | `Sound.ENTITY_LIGHTNING_BOLT_THUNDER`, reduced volume | to verify on Bedrock |
| Charge readout | Adventure `Audience#sendActionBar` | to verify on Bedrock |

If any one does not translate, the fallback is another vanilla particle or sound that does — the
design does not depend on these specific identifiers, only on *some* server-driven effect in each
role. Record whatever is actually observed rather than assuming the first choice worked.

No real lightning entity is spawned. `LightningStrike` would set fires, damage terrain and be
affected by weather; the arc is a sound, particles and direct damage.

## 7. Configuration

Extends `items.redstone-sword` in `config.yml`:

```yaml
items:
  redstone-sword:
    enabled: true
    recipe: true
    charge:
      enabled: true
      hits-to-charge: 3
      idle-reset-seconds: 8
      arc:
        max-targets: 3
        radius: 5.0
        damage: 4.0
```

Validation follows the existing discipline exactly — **degrade, never throw, never block startup**:

- `hits-to-charge` must be ≥ 1; `max-targets` ≥ 0; `idle-reset-seconds` > 0; `radius` > 0;
  `damage` ≥ 0.
- Any invalid value logs a WARNING naming the key, and that key falls back to its default. An
  invalid value must not disable the whole feature silently, and must not throw.
- `charge.enabled: false` disables the mechanic entirely; the sword remains a cosmetic weapon,
  exactly as v0.1.x.

Players are excluded from the arc unconditionally and **there is no config key for it** (§3). The
exclusion holds even in a world where PvP is enabled — it is the plugin's own policy, not a
reflection of the world's.

`max-targets: 0` is legal and means "charge and discharge feedback, but no arc damage" — a usable
way to keep the flavour without the combat effect.

> **Amendment, approved 2026-08-17 (supersedes the `hits-to-charge` bound above).** The bullet above
> says `hits-to-charge` "must be ≥ 1". The shipped bound is **1 to 64 inclusive** — it is the only
> key in this subtree with a maximum, and the maximum is load-bearing.
>
> `ChargeFeedback` renders the action-bar meter as one character per hit. `hits-to-charge:
> 2000000000` therefore made the *first* sword hit build a two-billion-character action bar and throw
> `OutOfMemoryError` out of the damage event, on the main thread. `ChargeTracker` caps `level` at
> `hitsToCharge`, so the heap gives out on hit one; nothing further along ever gets the chance to
> misbehave.
>
> This is not a reversal of the "no upper bounds" policy but that policy's own stated exception: the
> bounds this spec enforces are the ones where a value can make a downstream collaborator
> *misbehave*, rather than merely behave absurdly. `radius: 5000` is still accepted as written,
> because absurd is the operator's visible choice. Over the bound is treated like every other invalid
> value — a WARNING naming the key, and the shipped default. `ChargeSettings`' own Javadoc asks that
> this bound not be deleted in the name of consistency; do not.
>
> Also worth recording here, because §7 documents the config surface: the charge mechanic is gated on
> **both** `items.redstone-sword.enabled` and `items.redstone-sword.charge.enabled`, and requires both
> to be true. The item-level flag already governs the recipe and `/redstonestuff give`, so an operator
> setting it to `false` reads it as the item's master switch; having the mechanic ignore it left every
> sword already in a chest charging and arcing after the item was believed switched off.

## 8. Testing

Unit tests, no server required:

1. **`ChargeTrackerTest`** — charge increments per hit; the hit **after** the threshold reports
   `discharged = true` with `level = 0` (the counting in §4.1, asserted explicitly so an off-by-one
   cannot pass); a hit after `idle-reset-seconds` starts from 1 rather than continuing; a hit just
   inside the window continues; a hit exactly on the boundary is decided one way and pinned; players
   are tracked independently; `clear` resets one player without touching others; time passed in is
   never read from the system clock.
2. **`ArcTargetSelectorTest`** — **players always excluded**, including when they are the only
   candidates and when they are nearer than any mob; the primary victim always excluded; candidates
   beyond `radius` excluded; result capped at `max-targets`; nearest chosen first when more
   candidates than slots; `max-targets: 0` returns empty; empty candidate list returns empty.
3. **`ChargeConfigTest`** — every new key parses, defaults apply when absent, and each invalid value
   warns and falls back without throwing.

The **re-entrancy guard** is the one piece of listener logic that must be tested despite living next
to Bukkit types. Extract it into a small, server-free holder so the guard itself is unit-testable,
including that the latch is released after an exception. Do not leave it as an untested bare boolean
inside the listener.

> **Amendment, approved 2026-08-17.** This section originally specified "an object with `tryEnter()` /
> `exit()`". That shape was implemented, reviewed, and rejected: an `enter`/`exit` pair puts the
> `try`/`finally` on every caller, and its exception test could only place that `finally` in the test
> itself — so the test asserted a property of the test, not of the guard, and the class could not hold
> the discipline it existed to hold. Java cannot enforce the pairing at compile time, and a caller
> that omits it latches the guard shut for the rest of the server's uptime, silently.
>
> The shipped guard exposes `runGuarded(Runnable)` and `isInside()` instead, moving the
> `try`/`finally` inside the class where a test can pin it. The requirement this section states — that
> release-after-exception be unit-tested — is *better* met by the new shape, not waived. See the
> matching amendment in
> [`docs/superpowers/plans/2026-08-17-redstone-sword-charge.md`](../plans/2026-08-17-redstone-sword-charge.md)
> Task 3 for the rationale and the superseded code.

Not unit-testable, and to be declared as such rather than faked: the listener's event handling,
`World#getNearbyEntities`, particle/sound emission, and action-bar delivery.

## 9. Acceptance checks

Provable at gate 6:

- `mvn --batch-mode --no-transfer-progress clean verify` succeeds with all tests above passing.
- The shaded JAR still embeds `plugin.yml`, the Bedrock `.mcpack` and the Geyser mappings.

Provable at gate 7a over RCON, with no client:

- The plugin enables with the new listener registered, and Paper/Geyser/Floodgate/ViaVersion start.
- `/redstonestuff reload` re-reads the new `charge` keys and does not leak a second listener
  registration.
- An invalid `charge` value warns and falls back without preventing enable.
- `charge.enabled: false` produces no charge listener behaviour and no warnings.

**Not provable headlessly** — no player exists to swing a sword, so the *entire mechanic* is
unverifiable at gate 7a. This is the same class of gap the texture had, and is deferred to the
play-test in §10.

## 10. Play-test obligation

Owner: Carmelo Santana. To be scheduled when this ships; recorded in `CURRENT_STATE.md` at gate 12
alongside the v0.1.x items still open there.

1. Charge builds over successive hits, with particles and a rising pitch each time.
2. The action bar shows the charge level, **on Java and on Bedrock**.
3. The fourth hit arcs: nearby mobs take damage, with the discharge sound and particles.
4. **The arc does not hit players**, including in a PvP-enabled world.
5. **No cascade** — one swing produces exactly one arc, never a chain reaction, in a dense mob crowd.
6. Charge decays: wait past `idle-reset-seconds`, hit again, and charge starts from 1.
7. Kills made by the arc credit the player (death message, loot, advancement progress).
8. Charge resets on death and on relog.
9. Three consecutive `/redstonestuff reload` calls followed by one swing produce exactly one arc —
   the listener-leak check.
10. **The protected-type list.** At the shipped defaults (`arc.radius: 5`, `arc.max-targets: 3`,
    `arc.damage: 4`), and within 5 blocks of the mob being charged on, place: a tamed wolf, a tamed
    cat, a tamed and saddled horse, a villager, a wandering trader, an iron golem, an armour stand
    wearing armour, a snow golem, and a **wild** wolf. Charge the sword on the mob and discharge.
    Expect damage on **the wild wolf and the snow golem only** — a snow golem is a `Golem` but not an
    `IronGolem`, and only a *tamed* animal is protected — and **zero damage and zero knockback** on
    the other seven. Then untame the wolf and confirm it *does* take the arc, which is what
    distinguishes "the `isTamed()` check works" from "wolves are simply excluded".
11. **The `DamageCause` filter, both halves.** (a) Wear Thorns III armour with the sword in the main
    hand, stand still, and let mobs hit you 6 or more times without swinging: expect **no action bar,
    no particles, no arc** — a `THORNS` event names the wearer as damager, so an unfiltered handler
    would charge and discharge from being hit. (b) With Sweeping Edge, take one swing into 3 or more
    adjacent mobs: the action bar must advance **exactly one** level, not four — one swing delivers
    one `ENTITY_ATTACK` plus N `ENTITY_SWEEP_ATTACK` events, and the re-entrancy guard does not cover
    those because they are vanilla events rather than the plugin's own arc.

Item 5 is the highest-risk item: a re-entrancy bug would not be subtle, but it would only appear
with several mobs in range, which is exactly the condition a casual test misses.

Item 10 is the item with **no automated coverage at all**, and it is where the human's approved
decision in §3's amendment actually lives. `ArcTargetSelectorTest` proves that a candidate flagged
protected is never selected, but the flag is one opaque boolean, so no unit test can see which Bukkit
types set it; that mapping is verified only by inspection. The risk is asymmetric. An
*over*-protective mistake fails loudly — players watch the arc do nothing. An *under*-protective one
fails **silently**, in precisely the direction the decision exists to prevent: inverting `isTamed()`
to `!isTamed()`, or writing `Villager` where `AbstractVillager` is meant, keeps the whole suite green
and passes every other item on this list.

## 11. Known limitations

1. **The whole mechanic is client-unverifiable headlessly** (§9), so it ships on the strength of unit
   tests plus a play-test.
2. **Bedrock players never see a stat.** Deliberate — that is why the power is effects-based — but a
   Bedrock player has no tooltip telling them the sword does anything at all. The action bar is the
   only affordance.
3. **Charge does not survive a relog or restart.** By design; charge belongs to the fight.
4. **The four cross-play effect identifiers in §6 are unverified** and may need substituting.
5. **No custom enchantment.** `RegistryEvents.ENCHANTMENT` exists in 26.x and would be the
   idiomatic home for a "charged" concept, but it requires a Paper `PluginBootstrap` rather than a
   Bukkit `JavaPlugin`, and Bedrock would not render its tooltip (#5024). Out of scope; noted as the
   natural next step if the ecosystem ever adopts bootstrap-based plugins.
6. **The arc ignores line of sight.** It can reach a mob through a wall within `radius`. Accepted
   for v0.2.0: a ray-trace per candidate is more cost and more edge cases than the effect warrants.
   Revisit if it reads badly in play.

## 12. Out of scope

- Any second item. This spec covers the Redstone Sword only.
- Attribute modifiers, custom enchantments, and durability changes.
- A charged-state texture variant. Rejected in §3; revisit only if the play-test shows the action
  bar is insufficient.
- Persistence of charge.

## 13. Sources

Geyser limitations: GeyserMC/Geyser issues #6266 (custom item attributes do not apply for Bedrock
players), #5024 (custom enchantments absent from Bedrock tooltips), and the runtime-property note in
<https://geysermc.org/wiki/geyser/custom-items/>.

Paper API: <https://jd.papermc.io/paper/26.1.2/org/bukkit/event/entity/EntityDamageByEntityEvent.html>,
<https://jd.papermc.io/paper/26.1.2/org/bukkit/entity/LivingEntity.html>,
<https://jd.papermc.io/paper/26.1.2/org/bukkit/World.html>.

Prior design and its inherited constraints:
[`2026-08-16-redstone-stuff-design.md`](2026-08-16-redstone-stuff-design.md) §2.3 (attribute
modifiers replace the prototype set), §2.5 (Bedrock gaps), §2.8 (pack cache).
