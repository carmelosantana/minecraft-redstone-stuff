# Redstone Sword Charge & Discharge Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the Redstone Sword a charge-and-discharge power — three hits charge it, the fourth arcs lightning to nearby mobs — that reads identically to Java and Bedrock players.

**Architecture:** All logic lives in pure, server-free units (`ChargeTracker`, `ArcTargetSelector`, `ReentrancyGuard`) that take plain values and an injected `nowMillis`; a thin Bukkit listener adapts real entities into those units and applies the result. Decay is computed lazily on the next hit rather than by a scheduled task, so there is no `BukkitScheduler` involvement and tests control time by passing it in.

**Tech Stack:** Java 25, Paper API 26.1.2 build 74 (`provided` scope), JUnit 5, Maven. No other dependencies.

Full design: [`docs/superpowers/specs/2026-08-17-redstone-sword-charge-design.md`](../specs/2026-08-17-redstone-sword-charge-design.md).

## Global Constraints

Every task's requirements implicitly include this section.

- Java 25, Paper **26.1.2 build 74**, `api-version: '26.1'`, Maven group `org.xpfarm`.
- Owner is `carmelosantana`. The string `herobrinesystems` must never appear anywhere.
- **Every new `.java` file starts with the AGPL-3.0-or-later header**, copied byte-for-byte from `src/main/java/org/xpfarm/redstonestuff/RedstoneStuffPlugin.java`.
- **No new Maven dependency.** There is no MockBukkit and you must not add one, nor Mockito, nor any test library beyond the existing `junit-jupiter`.
- **No `depend` or `softdepend` in `plugin.yml`.** `PluginDescriptorTest#pluginYmlDeclaresNoDependencies` asserts their absence deliberately; do not "fix" it.
- **The sword must carry no attribute modifiers.** Adding any modifier replaces the whole prototype set and silently strips the diamond sword's base attack speed.
- **Config validation must never throw and never prevent the plugin enabling.** Invalid values log a WARNING naming the key and fall back to the default.
- **Players are never valid arc targets.** There is deliberately no config key for this.
- Build command (Java and Maven are **not** on the bare PATH — this exact form is required):
  ```bash
  bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress clean verify'
  ```
- Do **not** bump `pom.xml`'s `<version>` or `src/main/resources/bedrock/manifest.json` in any task. The release pass handles both together.

## File Structure

**Create:**

| File | Responsibility |
|---|---|
| `src/main/java/org/xpfarm/redstonestuff/charge/ChargeResult.java` | Immutable result of one hit: level after the hit, and whether it discharged. |
| `src/main/java/org/xpfarm/redstonestuff/charge/ChargeTracker.java` | Per-player charge state with lazy idle decay. The mechanic's actual logic. |
| `src/main/java/org/xpfarm/redstonestuff/charge/ArcCandidate.java` | Plain record describing one potential arc target, free of Bukkit types. |
| `src/main/java/org/xpfarm/redstonestuff/charge/ArcTargetSelector.java` | Pure selection: excludes players and the primary victim, honours radius and cap, nearest first. |
| `src/main/java/org/xpfarm/redstonestuff/charge/ReentrancyGuard.java` | One-shot re-entrancy latch, so arc damage is invisible to our own listener. |
| `src/main/java/org/xpfarm/redstonestuff/charge/ChargeSettings.java` | Validated view of the `items.redstone-sword.charge` config subtree. |
| `src/main/java/org/xpfarm/redstonestuff/charge/ChargeFeedback.java` | Particles, sound and action bar. The only presentation code. |
| `src/main/java/org/xpfarm/redstonestuff/charge/RedstoneSwordCombatListener.java` | Thin Bukkit adapter over `EntityDamageByEntityEvent`. |
| `src/test/java/org/xpfarm/redstonestuff/charge/ChargeTrackerTest.java` | Tests for the tracker. |
| `src/test/java/org/xpfarm/redstonestuff/charge/ArcTargetSelectorTest.java` | Tests for selection. |
| `src/test/java/org/xpfarm/redstonestuff/charge/ReentrancyGuardTest.java` | Tests for the latch, including the exception path. |
| `src/test/java/org/xpfarm/redstonestuff/charge/ChargeSettingsTest.java` | Tests for config parsing and fallback. |

**Modify:**

| File | Change |
|---|---|
| `src/main/resources/config.yml` | Add the `charge` subtree under `items.redstone-sword`. |
| `src/main/java/org/xpfarm/redstonestuff/config/RedstoneStuffConfig.java` | Expose a `ChargeSettings` component. |
| `src/test/java/org/xpfarm/redstonestuff/config/ConfigValidationTest.java` | Assert the new component is populated. |
| `src/main/java/org/xpfarm/redstonestuff/RedstoneStuffPlugin.java` | Register the combat listener; re-register on reload without leaking. |

Tasks 1–5 are independent of each other and each ends green. Task 6 wires them together and is the only task touching the plugin class.

---

### Task 1: `ChargeResult` and `ChargeTracker`

**Files:**
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/ChargeResult.java`
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/ChargeTracker.java`
- Test: `src/test/java/org/xpfarm/redstonestuff/charge/ChargeTrackerTest.java`

**Interfaces:**
- Consumes: nothing.
- Produces: `ChargeResult(int level, boolean discharged)`; `new ChargeTracker(int hitsToCharge, long idleResetMillis)`, `ChargeResult recordHit(UUID player, long nowMillis)`, `void clear(UUID player)`, `int trackedPlayers()`.

**Counting contract, which the tests pin.** With `hitsToCharge = 3`: hits 1–3 return `discharged = false` with `level` 1, 2, 3; **hit 4** returns `discharged = true` with `level = 0`. `level` is always the level *after* the hit.

- [ ] **Step 1: Write the failing test**

Create `src/test/java/org/xpfarm/redstonestuff/charge/ChargeTrackerTest.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ChargeTracker}. Time is always passed in, never read from the system clock,
 * so these tests are deterministic and need neither sleeping nor a clock abstraction.
 */
final class ChargeTrackerTest {

    private static final long IDLE_MS = 8_000L;
    private static final int HITS = 3;

    private static ChargeTracker tracker() {
        return new ChargeTracker(HITS, IDLE_MS);
    }

    @Test
    void chargeIncrementsPerHitThenDischargesOnTheHitAfterTheThreshold() {
        ChargeTracker tracker = tracker();
        UUID player = UUID.randomUUID();

        ChargeResult first = tracker.recordHit(player, 1_000L);
        assertEquals(1, first.level());
        assertFalse(first.discharged());

        assertEquals(2, tracker.recordHit(player, 1_100L).level());
        assertEquals(3, tracker.recordHit(player, 1_200L).level());

        ChargeResult fourth = tracker.recordHit(player, 1_300L);
        assertTrue(fourth.discharged(), "the hit after reaching hitsToCharge must discharge");
        assertEquals(0, fourth.level(), "level is the level AFTER the hit, so a discharge reads 0");
    }

    @Test
    void chargeRestartsFromOneAfterTheIdleWindowElapses() {
        ChargeTracker tracker = tracker();
        UUID player = UUID.randomUUID();

        tracker.recordHit(player, 1_000L);
        tracker.recordHit(player, 1_100L);

        ChargeResult afterIdle = tracker.recordHit(player, 1_100L + IDLE_MS + 1L);
        assertEquals(1, afterIdle.level(), "an idle gap must reset, not continue");
        assertFalse(afterIdle.discharged());
    }

    @Test
    void chargeContinuesJustInsideTheIdleWindow() {
        ChargeTracker tracker = tracker();
        UUID player = UUID.randomUUID();

        tracker.recordHit(player, 1_000L);
        ChargeResult inside = tracker.recordHit(player, 1_000L + IDLE_MS - 1L);
        assertEquals(2, inside.level());
    }

    /** The boundary is pinned deliberately: exactly idleResetMillis later still counts as idle. */
    @Test
    void aHitExactlyOnTheIdleBoundaryResets() {
        ChargeTracker tracker = tracker();
        UUID player = UUID.randomUUID();

        tracker.recordHit(player, 1_000L);
        assertEquals(1, tracker.recordHit(player, 1_000L + IDLE_MS).level());
    }

    @Test
    void playersAreTrackedIndependently() {
        ChargeTracker tracker = tracker();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();

        tracker.recordHit(a, 1_000L);
        tracker.recordHit(a, 1_100L);
        assertEquals(1, tracker.recordHit(b, 1_200L).level(), "b must not inherit a's charge");
        assertEquals(3, tracker.recordHit(a, 1_300L).level());
    }

    @Test
    void clearResetsOnePlayerWithoutTouchingOthers() {
        ChargeTracker tracker = tracker();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();

        tracker.recordHit(a, 1_000L);
        tracker.recordHit(b, 1_000L);

        tracker.clear(a);

        assertEquals(1, tracker.recordHit(a, 1_100L).level(), "a was cleared");
        assertEquals(2, tracker.recordHit(b, 1_100L).level(), "b was not");
    }

    @Test
    void clearRemovesTheEntrySoTheMapDoesNotGrowWithoutBound() {
        ChargeTracker tracker = tracker();
        UUID player = UUID.randomUUID();

        tracker.recordHit(player, 1_000L);
        assertEquals(1, tracker.trackedPlayers());

        tracker.clear(player);
        assertEquals(0, tracker.trackedPlayers(), "clear must remove, not merely zero");
    }

    @Test
    void dischargeAlsoRemovesTheEntry() {
        ChargeTracker tracker = tracker();
        UUID player = UUID.randomUUID();

        for (int i = 0; i < HITS + 1; i++) {
            tracker.recordHit(player, 1_000L + i);
        }
        assertEquals(0, tracker.trackedPlayers(), "a discharge must not leave a zeroed entry behind");
    }

    @Test
    void aTrackerRequiringOneHitDischargesOnTheSecond() {
        ChargeTracker tracker = new ChargeTracker(1, IDLE_MS);
        UUID player = UUID.randomUUID();

        assertEquals(1, tracker.recordHit(player, 1_000L).level());
        assertTrue(tracker.recordHit(player, 1_100L).discharged());
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ChargeTrackerTest'
```
Expected: FAIL — compilation error, `package org.xpfarm.redstonestuff.charge does not exist`.

- [ ] **Step 3: Write minimal implementation**

Create `src/main/java/org/xpfarm/redstonestuff/charge/ChargeResult.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

/**
 * The outcome of one hit.
 *
 * @param level the charge level <em>after</em> this hit. On a discharging hit this is {@code 0},
 *     not {@code hitsToCharge} -- both readings are defensible, so the choice is pinned here and
 *     asserted in {@code ChargeTrackerTest}, because the ambiguity would otherwise surface as an
 *     off-by-one in the action bar.
 * @param discharged whether this hit released the charge
 */
public record ChargeResult(int level, boolean discharged) {
}
```

Create `src/main/java/org/xpfarm/redstonestuff/charge/ChargeTracker.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Per-player charge state for the Redstone Sword.
 *
 * <h2>Why time is a parameter</h2>
 *
 * <p>Every method takes {@code nowMillis} rather than reading a clock. Idle decay is therefore
 * computed <em>lazily, on the next hit</em>, instead of by a scheduled task -- a per-player decay
 * timer would be a running job for a value that only matters at the moment of a hit. It also makes
 * these tests deterministic with no sleeping and no clock abstraction.
 *
 * <p>Not thread-safe, and deliberately so: Bukkit events are main-thread, and a
 * {@code ConcurrentHashMap} here would imply a concurrency guarantee this class does not need and
 * cannot honour anyway (the read-modify-write in {@link #recordHit} is not atomic).
 */
public final class ChargeTracker {

    private final int hitsToCharge;
    private final long idleResetMillis;
    private final Map<UUID, State> states = new HashMap<>();

    private static final class State {
        int level;
        long lastHitMillis;
    }

    /**
     * @param hitsToCharge charge level at which the <em>next</em> hit discharges; must be at least 1
     * @param idleResetMillis milliseconds of inactivity after which charge resets; must be positive
     */
    public ChargeTracker(int hitsToCharge, long idleResetMillis) {
        if (hitsToCharge < 1) {
            throw new IllegalArgumentException("hitsToCharge must be >= 1, was " + hitsToCharge);
        }
        if (idleResetMillis <= 0) {
            throw new IllegalArgumentException("idleResetMillis must be > 0, was " + idleResetMillis);
        }
        this.hitsToCharge = hitsToCharge;
        this.idleResetMillis = idleResetMillis;
    }

    /**
     * Records one qualifying hit and returns the resulting charge state.
     *
     * <p>A gap of {@code idleResetMillis} or more since the player's previous hit discards the old
     * charge and starts from 1. The boundary is inclusive-reset: exactly {@code idleResetMillis}
     * later counts as idle.
     */
    public ChargeResult recordHit(UUID player, long nowMillis) {
        Objects.requireNonNull(player, "player");

        State state = states.get(player);
        if (state == null || nowMillis - state.lastHitMillis >= idleResetMillis) {
            state = new State();
            states.put(player, state);
        }

        state.lastHitMillis = nowMillis;

        if (state.level >= hitsToCharge) {
            // Discharge. Remove rather than zero, so an idle player leaves no entry behind.
            states.remove(player);
            return new ChargeResult(0, true);
        }

        state.level++;
        return new ChargeResult(state.level, false);
    }

    /** Forgets a player's charge entirely. Called on discharge, quit and death. */
    public void clear(UUID player) {
        states.remove(Objects.requireNonNull(player, "player"));
    }

    /** How many players currently hold charge. Exists so tests can assert entries are removed. */
    public int trackedPlayers() {
        return states.size();
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ChargeTrackerTest'
```
Expected: PASS — `Tests run: 8, Failures: 0, Errors: 0`.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/org/xpfarm/redstonestuff/charge/ChargeResult.java \
        src/main/java/org/xpfarm/redstonestuff/charge/ChargeTracker.java \
        src/test/java/org/xpfarm/redstonestuff/charge/ChargeTrackerTest.java
git commit -m "Add ChargeTracker with lazily-computed idle decay

Time is a parameter rather than a clock read, so decay needs no scheduled task
and the tests need no sleeping. A discharge removes the entry instead of
zeroing it, so an idle player leaves nothing behind."
```

---

### Task 2: `ArcCandidate` and `ArcTargetSelector`

**Files:**
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/ArcCandidate.java`
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/ArcTargetSelector.java`
- Test: `src/test/java/org/xpfarm/redstonestuff/charge/ArcTargetSelectorTest.java`

**Interfaces:**
- Consumes: nothing.
- Produces: `ArcCandidate(UUID id, boolean isPlayer, double distanceSquared)`; `ArcTargetSelector.select(List<ArcCandidate> candidates, UUID primaryVictim, int maxTargets, double radius) -> List<UUID>`.

The selector takes plain records, **not `LivingEntity`** — Bukkit entities need a running server, which would make this untestable. Adapting real entities is Task 6's job.

- [ ] **Step 1: Write the failing test**

Create `src/test/java/org/xpfarm/redstonestuff/charge/ArcTargetSelectorTest.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ArcTargetSelector}. Pure data in, pure data out -- no server. */
final class ArcTargetSelectorTest {

    private static final double RADIUS = 5.0;
    private static final int MAX = 3;

    private static ArcCandidate mob(UUID id, double distance) {
        return new ArcCandidate(id, false, distance * distance);
    }

    private static ArcCandidate player(UUID id, double distance) {
        return new ArcCandidate(id, true, distance * distance);
    }

    @Test
    void playersAreAlwaysExcluded() {
        UUID victim = UUID.randomUUID();
        UUID bystander = UUID.randomUUID();
        UUID mob = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(player(bystander, 1.0), mob(mob, 2.0)), victim, MAX, RADIUS);

        assertEquals(List.of(mob), selected);
        assertFalse(selected.contains(bystander), "the arc must never reach a player");
    }

    @Test
    void playersAreExcludedEvenWhenNearerThanEveryMob() {
        UUID victim = UUID.randomUUID();
        UUID nearPlayer = UUID.randomUUID();
        UUID farMob = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(player(nearPlayer, 0.5), mob(farMob, 4.5)), victim, MAX, RADIUS);

        assertEquals(List.of(farMob), selected);
    }

    @Test
    void playersOnlyYieldsNoTargets() {
        UUID victim = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(player(UUID.randomUUID(), 1.0), player(UUID.randomUUID(), 2.0)),
                victim, MAX, RADIUS);

        assertTrue(selected.isEmpty());
    }

    @Test
    void thePrimaryVictimIsExcluded() {
        UUID victim = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(mob(victim, 0.0), mob(other, 1.0)), victim, MAX, RADIUS);

        assertEquals(List.of(other), selected, "the victim already took the swing's own damage");
    }

    @Test
    void candidatesBeyondTheRadiusAreExcluded() {
        UUID victim = UUID.randomUUID();
        UUID near = UUID.randomUUID();
        UUID far = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(mob(near, 4.9), mob(far, 5.1)), victim, MAX, RADIUS);

        assertEquals(List.of(near), selected);
    }

    @Test
    void aCandidateExactlyOnTheRadiusIsIncluded() {
        UUID victim = UUID.randomUUID();
        UUID onEdge = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(mob(onEdge, RADIUS)), victim, MAX, RADIUS);

        assertEquals(List.of(onEdge), selected);
    }

    @Test
    void resultIsCappedAtMaxTargetsAndTakesTheNearestFirst() {
        UUID victim = UUID.randomUUID();
        UUID nearest = UUID.randomUUID();
        UUID middle = UUID.randomUUID();
        UUID furthest = UUID.randomUUID();
        UUID beyondCap = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(mob(beyondCap, 4.0), mob(furthest, 3.0), mob(nearest, 1.0), mob(middle, 2.0)),
                victim, 3, RADIUS);

        assertEquals(List.of(nearest, middle, furthest), selected);
    }

    @Test
    void maxTargetsZeroYieldsNoTargets() {
        UUID victim = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(mob(UUID.randomUUID(), 1.0)), victim, 0, RADIUS);

        assertTrue(selected.isEmpty(), "max-targets: 0 means feedback only, no arc damage");
    }

    @Test
    void anEmptyCandidateListYieldsNoTargets() {
        assertTrue(ArcTargetSelector.select(List.of(), UUID.randomUUID(), MAX, RADIUS).isEmpty());
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ArcTargetSelectorTest'
```
Expected: FAIL — `cannot find symbol: class ArcCandidate`.

- [ ] **Step 3: Write minimal implementation**

Create `src/main/java/org/xpfarm/redstonestuff/charge/ArcCandidate.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import java.util.UUID;

/**
 * One potential arc target, described without any Bukkit type.
 *
 * <p>{@code isPlayer} is carried here rather than filtered out by the caller so the
 * never-hit-players rule is enforced -- and asserted -- in exactly one place, instead of depending
 * on every call site to pre-filter correctly.
 *
 * @param id the entity's unique id
 * @param isPlayer whether this entity is a player
 * @param distanceSquared squared distance from the arc's origin; squared to avoid a needless
 *     {@code sqrt} per candidate, and compared against a squared radius
 */
public record ArcCandidate(UUID id, boolean isPlayer, double distanceSquared) {
}
```

Create `src/main/java/org/xpfarm/redstonestuff/charge/ArcTargetSelector.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Chooses which nearby entities a discharge arcs to.
 *
 * <p>Pure: plain records in, ids out, no Bukkit types and no server. Adapting real entities into
 * {@link ArcCandidate}s is the listener's job, which keeps the rules here testable.
 */
public final class ArcTargetSelector {

    private ArcTargetSelector() {
    }

    /**
     * @param candidates every entity near the arc's origin, players included -- they are excluded
     *     here rather than by the caller
     * @param primaryVictim the entity the swing itself already damaged; never arced to
     * @param maxTargets how many to arc to at most; {@code 0} is legal and means no arc damage
     * @param radius maximum distance to arc; a candidate exactly on the radius is included
     * @return the chosen ids, nearest first, never containing a player or the primary victim
     */
    public static List<UUID> select(
            List<ArcCandidate> candidates, UUID primaryVictim, int maxTargets, double radius) {
        Objects.requireNonNull(candidates, "candidates");
        if (maxTargets <= 0) {
            return List.of();
        }

        double radiusSquared = radius * radius;
        return candidates.stream()
                .filter(candidate -> !candidate.isPlayer())
                .filter(candidate -> !candidate.id().equals(primaryVictim))
                .filter(candidate -> candidate.distanceSquared() <= radiusSquared)
                .sorted(Comparator.comparingDouble(ArcCandidate::distanceSquared))
                .limit(maxTargets)
                .map(ArcCandidate::id)
                .toList();
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ArcTargetSelectorTest'
```
Expected: PASS — `Tests run: 9, Failures: 0, Errors: 0`.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/org/xpfarm/redstonestuff/charge/ArcCandidate.java \
        src/main/java/org/xpfarm/redstonestuff/charge/ArcTargetSelector.java \
        src/test/java/org/xpfarm/redstonestuff/charge/ArcTargetSelectorTest.java
git commit -m "Add pure ArcTargetSelector over Bukkit-free candidate records

Players are excluded inside the selector rather than by the caller, so the
never-hit-players rule lives in one testable place instead of depending on
every call site to pre-filter."
```

---

### Task 3: `ReentrancyGuard`

**Files:**
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/ReentrancyGuard.java`
- Test: `src/test/java/org/xpfarm/redstonestuff/charge/ReentrancyGuardTest.java`

**Interfaces:**
- Consumes: nothing.
- Produces: `new ReentrancyGuard()`, `boolean runGuarded(Runnable body)`, `boolean isInside()`.

> **Amendment, approved 2026-08-17 (supersedes the code below).** This task originally specified a
> `tryEnter()` / `exit()` pair, which put the `try`/`finally` on every caller. It shipped that way in
> `ed84995` and the task review found the shape itself defective: the exception-path test's `finally`
> lived in the *test*, so it asserted the same fact as its sibling and both died to the same mutant --
> the class could not hold the discipline it existed to hold, and Java cannot enforce the pairing at
> compile time. A caller that forgets it leaves the latch shut for the rest of the server's uptime and
> the sword silently stops working, with nothing in the log.
>
> `5574b8b` replaced it with `runGuarded(Runnable)`, moving the `try`/`finally` inside the class:
>
> ```java
> public boolean runGuarded(Runnable body) {
>     Objects.requireNonNull(body, "body");
>     if (inside) {
>         return false;
>     }
>     inside = true;
>     try {
>         body.run();
>     } finally {
>         inside = false;
>     }
>     return true;
> }
> ```
>
> `tryEnter()` and `exit()` are **deleted**, not made private -- `runGuarded` inlines both, so private
> versions would be unreachable. `isInside()` stays public for Task 6's handler early-out. The call
> site needed no restructuring: every local the guarded region captures (`origin`, `radius`, `chosen`,
> `player`) is already effectively final. Two properties are pinned by mutation-verified tests -- a
> throwing body still releases the latch (uniquely load-bearing), and a *refused* entry leaves the
> latch **held**, since clearing it would let the next arc-generated event read as a fresh sword hit.
>
> The Step 1-5 code below is left as written for the audit trail. Task 6 uses `runGuarded`.

**Why this exists.** Arc damage fires `EntityDamageByEntityEvent` again. Unguarded, that re-enters our own listener, builds charge from our own arc, and can cascade through a mob crowd. This is the most important correctness detail in the feature, so it is extracted here where it can actually be tested rather than left as a bare boolean inside a listener.

- [ ] **Step 1: Write the failing test**

Create `src/test/java/org/xpfarm/redstonestuff/charge/ReentrancyGuardTest.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Unit tests for {@link ReentrancyGuard}, the latch that stops an arc arcing from itself. */
final class ReentrancyGuardTest {

    @Test
    void theFirstEnterSucceeds() {
        assertTrue(new ReentrancyGuard().tryEnter());
    }

    @Test
    void aSecondEnterWhileInsideIsRefused() {
        ReentrancyGuard guard = new ReentrancyGuard();
        assertTrue(guard.tryEnter());
        assertFalse(guard.tryEnter(), "re-entry must be refused, or an arc can arc from itself");
    }

    @Test
    void enterSucceedsAgainAfterExit() {
        ReentrancyGuard guard = new ReentrancyGuard();
        guard.tryEnter();
        guard.exit();
        assertTrue(guard.tryEnter(), "the guard must not latch shut permanently");
    }

    @Test
    void isInsideReflectsTheCurrentState() {
        ReentrancyGuard guard = new ReentrancyGuard();
        assertFalse(guard.isInside());
        guard.tryEnter();
        assertTrue(guard.isInside());
        guard.exit();
        assertFalse(guard.isInside());
    }

    /**
     * The reason {@code exit()} belongs in a {@code finally}: without it, one exception mid-arc
     * leaves the guard shut and the listener permanently deaf, which would look like "the sword
     * stopped working" with nothing pointing at the cause.
     */
    @Test
    void exitInAFinallyReopensTheGuardAfterAnException() {
        ReentrancyGuard guard = new ReentrancyGuard();

        assertThrows(IllegalStateException.class, () -> {
            if (guard.tryEnter()) {
                try {
                    throw new IllegalStateException("boom mid-arc");
                } finally {
                    guard.exit();
                }
            }
        });

        assertTrue(guard.tryEnter(), "an exception must not leave the guard latched shut");
    }

    @Test
    void exitWithoutEnterIsHarmless() {
        ReentrancyGuard guard = new ReentrancyGuard();
        guard.exit();
        assertTrue(guard.tryEnter());
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ReentrancyGuardTest'
```
Expected: FAIL — `cannot find symbol: class ReentrancyGuard`.

- [ ] **Step 3: Write minimal implementation**

Create `src/main/java/org/xpfarm/redstonestuff/charge/ReentrancyGuard.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

/**
 * A one-deep latch that makes the plugin's own arc damage invisible to the plugin's own listener.
 *
 * <h2>Why this is necessary</h2>
 *
 * <p>Applying arc damage fires {@code EntityDamageByEntityEvent}, the very event the combat listener
 * consumes. Unguarded, the listener sees its own arc, builds charge from it, and can discharge
 * again -- a cascade that grows with the number of mobs in range.
 *
 * <p>A plain field is correct here because Bukkit events are main-thread. Making it {@code volatile}
 * or an {@code AtomicBoolean} would imply a cross-thread guarantee this class neither needs nor
 * could honour, since check-then-set is not atomic either way.
 *
 * <p>Callers must pair {@link #tryEnter()} with {@link #exit()} in a {@code finally}. See
 * {@code ReentrancyGuardTest#exitInAFinallyReopensTheGuardAfterAnException} for what goes wrong
 * otherwise: the guard latches shut and the sword silently stops working.
 */
public final class ReentrancyGuard {

    private boolean inside;

    /** @return {@code true} if the caller may proceed; {@code false} if already inside */
    public boolean tryEnter() {
        if (inside) {
            return false;
        }
        inside = true;
        return true;
    }

    /** Releases the latch. Safe to call when not inside. */
    public void exit() {
        inside = false;
    }

    /** Whether the latch is currently held. */
    public boolean isInside() {
        return inside;
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ReentrancyGuardTest'
```
Expected: PASS — `Tests run: 6, Failures: 0, Errors: 0`.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/org/xpfarm/redstonestuff/charge/ReentrancyGuard.java \
        src/test/java/org/xpfarm/redstonestuff/charge/ReentrancyGuardTest.java
git commit -m "Add ReentrancyGuard so an arc cannot arc from itself

Arc damage re-fires the same event the combat listener consumes; unguarded that
cascades through a mob crowd. Extracted rather than left as a bare boolean in
the listener specifically so the exception path is testable -- a missing finally
would latch the guard shut and silently kill the mechanic."
```

---

### Task 4: `ChargeSettings` config parsing

**Files:**
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/ChargeSettings.java`
- Modify: `src/main/resources/config.yml`
- Test: `src/test/java/org/xpfarm/redstonestuff/charge/ChargeSettingsTest.java`

**Interfaces:**
- Consumes: nothing.
- Produces: `ChargeSettings(boolean enabled, int hitsToCharge, long idleResetMillis, int maxTargets, double radius, double arcDamage)`; `ChargeSettings.from(ConfigurationSection root, Logger logger)`; `ChargeSettings.defaults()`.

**Read first:** `src/main/java/org/xpfarm/redstonestuff/config/RedstoneStuffConfig.java`. Follow its established discipline exactly — validate, log a WARNING naming the key, fall back to the default, **never throw**.

Defaults: `enabled true`, `hits-to-charge 3`, `idle-reset-seconds 8`, `max-targets 3`, `radius 5.0`, `damage 4.0`.

- [ ] **Step 1: Write the failing test**

Create `src/test/java/org/xpfarm/redstonestuff/charge/ChargeSettingsTest.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ChargeSettings}. Configs are built from YAML strings; no server. */
final class ChargeSettingsTest {

    private static final class RecordingHandler extends Handler {
        final List<LogRecord> records = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        List<LogRecord> level(Level level) {
            return records.stream().filter(r -> r.getLevel().equals(level)).toList();
        }
    }

    private static final AtomicInteger LOGGER_SEQ = new AtomicInteger();

    private static RecordingHandler newLogger(Logger[] out) {
        Logger logger = Logger.getLogger(
                ChargeSettingsTest.class.getName() + "." + LOGGER_SEQ.incrementAndGet());
        logger.setUseParentHandlers(false);
        RecordingHandler handler = new RecordingHandler();
        logger.addHandler(handler);
        out[0] = logger;
        return handler;
    }

    private static ConfigurationSection section(String yaml) {
        return YamlConfiguration.loadConfiguration(new StringReader(yaml));
    }

    @Test
    void aFullyValidConfigParses() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      enabled: true
                      hits-to-charge: 5
                      idle-reset-seconds: 12
                      arc:
                        max-targets: 2
                        radius: 7.5
                        damage: 6.0
                """), log[0]);

        assertTrue(settings.enabled());
        assertEquals(5, settings.hitsToCharge());
        assertEquals(12_000L, settings.idleResetMillis());
        assertEquals(2, settings.maxTargets());
        assertEquals(7.5, settings.radius());
        assertEquals(6.0, settings.arcDamage());
        assertTrue(handler.level(Level.WARNING).isEmpty());
    }

    @Test
    void anAbsentChargeSectionYieldsDefaults() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("items:\n  redstone-sword:\n    enabled: true\n"), log[0]);

        assertEquals(ChargeSettings.defaults(), settings);
        assertTrue(handler.level(Level.WARNING).isEmpty(), "an absent section is not a misconfiguration");
    }

    @Test
    void anEmptyConfigYieldsDefaults() {
        Logger[] log = new Logger[1];
        newLogger(log);
        assertEquals(ChargeSettings.defaults(), ChargeSettings.from(section("{}"), log[0]));
    }

    @Test
    void chargeCanBeDisabled() {
        Logger[] log = new Logger[1];
        newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      enabled: false
                """), log[0]);

        assertFalse(settings.enabled());
    }

    @Test
    void aZeroHitsToChargeWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      hits-to-charge: 0
                """), log[0]);

        assertEquals(ChargeSettings.defaults().hitsToCharge(), settings.hitsToCharge());
        assertEquals(1, handler.level(Level.WARNING).size());
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("hits-to-charge"));
    }

    @Test
    void aNonPositiveIdleResetWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      idle-reset-seconds: 0
                """), log[0]);

        assertEquals(ChargeSettings.defaults().idleResetMillis(), settings.idleResetMillis());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    @Test
    void aNegativeMaxTargetsWarnsAndFallsBackButZeroIsLegal() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings negative = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        max-targets: -1
                """), log[0]);
        assertEquals(ChargeSettings.defaults().maxTargets(), negative.maxTargets());
        assertEquals(1, handler.level(Level.WARNING).size());

        Logger[] log2 = new Logger[1];
        RecordingHandler handler2 = newLogger(log2);
        ChargeSettings zero = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        max-targets: 0
                """), log2[0]);
        assertEquals(0, zero.maxTargets(), "0 is legal: feedback without arc damage");
        assertTrue(handler2.level(Level.WARNING).isEmpty());
    }

    @Test
    void aNonPositiveRadiusWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        radius: 0.0
                """), log[0]);

        assertEquals(ChargeSettings.defaults().radius(), settings.radius());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    @Test
    void aNegativeDamageWarnsAndFallsBackButZeroIsLegal() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings negative = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        damage: -2.0
                """), log[0]);
        assertEquals(ChargeSettings.defaults().arcDamage(), negative.arcDamage());
        assertEquals(1, handler.level(Level.WARNING).size());

        Logger[] log2 = new Logger[1];
        RecordingHandler handler2 = newLogger(log2);
        ChargeSettings zero = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        damage: 0.0
                """), log2[0]);
        assertEquals(0.0, zero.arcDamage());
        assertTrue(handler2.level(Level.WARNING).isEmpty());
    }

    @Test
    void oneInvalidValueDoesNotDiscardTheOthers() {
        Logger[] log = new Logger[1];
        newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      hits-to-charge: -5
                      idle-reset-seconds: 20
                """), log[0]);

        assertEquals(ChargeSettings.defaults().hitsToCharge(), settings.hitsToCharge());
        assertEquals(20_000L, settings.idleResetMillis(), "a valid neighbour must survive");
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ChargeSettingsTest'
```
Expected: FAIL — `cannot find symbol: class ChargeSettings`.

- [ ] **Step 3: Write minimal implementation**

Create `src/main/java/org/xpfarm/redstonestuff/charge/ChargeSettings.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Validated view of the {@code items.redstone-sword.charge} config subtree.
 *
 * <p>Follows the same discipline as {@code RedstoneStuffConfig}: never throws, never blocks the
 * plugin enabling, and an invalid value logs a WARNING naming the key and falls back to that key's
 * default. One bad value never discards its valid neighbours.
 *
 * @param enabled whether the charge mechanic runs at all; when false the sword stays cosmetic
 * @param hitsToCharge charge level after which the next hit discharges
 * @param idleResetMillis inactivity before charge resets, stored in millis to match
 *     {@link ChargeTracker}'s parameter and avoid a unit conversion at the call site
 * @param maxTargets arc target cap; {@code 0} legally means feedback without arc damage
 * @param radius arc reach in blocks
 * @param arcDamage damage applied to each arced target
 */
public record ChargeSettings(
        boolean enabled,
        int hitsToCharge,
        long idleResetMillis,
        int maxTargets,
        double radius,
        double arcDamage) {

    private static final ChargeSettings DEFAULTS =
            new ChargeSettings(true, 3, 8_000L, 3, 5.0, 4.0);

    private static final String BASE = "items.redstone-sword.charge.";

    /** The shipped defaults, matching the comments in {@code config.yml}. */
    public static ChargeSettings defaults() {
        return DEFAULTS;
    }

    /**
     * Reads and validates the subtree from the plugin's root config section.
     *
     * @param root the root section, typically the plugin's {@code FileConfiguration}
     * @param logger where WARNINGs about invalid values are written
     */
    public static ChargeSettings from(ConfigurationSection root, Logger logger) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(logger, "logger");

        boolean enabled = root.getBoolean(BASE + "enabled", DEFAULTS.enabled());

        int hitsToCharge = atLeast(
                root.getInt(BASE + "hits-to-charge", DEFAULTS.hitsToCharge()),
                1, DEFAULTS.hitsToCharge(), BASE + "hits-to-charge", "at least 1", logger);

        int idleSeconds = atLeast(
                root.getInt(BASE + "idle-reset-seconds", (int) (DEFAULTS.idleResetMillis() / 1000L)),
                1, (int) (DEFAULTS.idleResetMillis() / 1000L), BASE + "idle-reset-seconds",
                "greater than 0", logger);

        int maxTargets = atLeast(
                root.getInt(BASE + "arc.max-targets", DEFAULTS.maxTargets()),
                0, DEFAULTS.maxTargets(), BASE + "arc.max-targets",
                "0 or more (0 means feedback with no arc damage)", logger);

        double radius = atLeastExclusive(
                root.getDouble(BASE + "arc.radius", DEFAULTS.radius()),
                0.0, DEFAULTS.radius(), BASE + "arc.radius", "greater than 0", logger);

        double arcDamage = atLeastInclusive(
                root.getDouble(BASE + "arc.damage", DEFAULTS.arcDamage()),
                0.0, DEFAULTS.arcDamage(), BASE + "arc.damage", "0 or more", logger);

        return new ChargeSettings(
                enabled, hitsToCharge, idleSeconds * 1000L, maxTargets, radius, arcDamage);
    }

    private static int atLeast(
            int value, int minimum, int fallback, String key, String requirement, Logger logger) {
        if (value < minimum) {
            warn(key, value, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    private static double atLeastExclusive(
            double value, double bound, double fallback, String key, String requirement,
            Logger logger) {
        if (!(value > bound)) {
            warn(key, value, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    private static double atLeastInclusive(
            double value, double bound, double fallback, String key, String requirement,
            Logger logger) {
        if (!(value >= bound)) {
            warn(key, value, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    private static void warn(
            String key, Object value, String requirement, Object fallback, Logger logger) {
        logger.warning(key + " is " + value + " but must be " + requirement
                + "; falling back to " + fallback + ".");
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ChargeSettingsTest'
```
Expected: PASS — `Tests run: 10, Failures: 0, Errors: 0`.

- [ ] **Step 5: Add the config subtree**

In `src/main/resources/config.yml`, replace the existing `items:` block with:

```yaml
items:
  redstone-sword:
    enabled: true
    # Register the crafting recipe (two redstone blocks over a stick).
    recipe: true

    # Charge & discharge. Hitting a living target builds charge; once charged, the NEXT hit releases
    # an arc to nearby mobs. Charge is held in memory per player, decays when idle, and is cleared on
    # death and disconnect -- it belongs to the fight, not to the item, so nothing is written to the
    # sword itself.
    #
    # Every effect here is server-driven (particles, sound, action bar, direct damage), which is why
    # it reads identically to Java and Bedrock players. A power expressed as an item STAT would not:
    # Geyser cannot show custom item attributes to Bedrock clients, so they would feel the effect and
    # never see why.
    charge:
      enabled: true

      # Charge level after which the next hit discharges. With 3, hits 1-3 build and hit 4 arcs.
      hits-to-charge: 3

      # Seconds without a hit before charge resets. Stops a player charging up on a harmless mob and
      # carrying it into a real fight.
      idle-reset-seconds: 8

      arc:
        # How many nearby mobs one discharge reaches. 0 is legal and means "keep the charge feedback
        # but deal no arc damage".
        max-targets: 3

        # Arc reach in blocks.
        radius: 5.0

        # Damage dealt to each arced mob.
        damage: 4.0
```

**Players are never arc targets and there is deliberately no config key for it** — see the design's §3. Do not add one.

- [ ] **Step 6: Verify the whole suite still passes**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress clean verify'
```
Expected: `BUILD SUCCESS`. `PluginDescriptorTest` parses `config.yml`, so a YAML error here fails there.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/org/xpfarm/redstonestuff/charge/ChargeSettings.java \
        src/test/java/org/xpfarm/redstonestuff/charge/ChargeSettingsTest.java \
        src/main/resources/config.yml
git commit -m "Add validated ChargeSettings and the charge config subtree

Follows the existing degrade-never-throw discipline: an invalid value warns
naming its key and falls back to that key's default, and one bad value never
discards its valid neighbours. max-targets 0 and damage 0 are legal."
```

---

### Task 5: `ChargeFeedback`

**Files:**
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/ChargeFeedback.java`

**Interfaces:**
- Consumes: `ChargeResult` (Task 1), `ChargeSettings` (Task 4).
- Produces: `new ChargeFeedback(ChargeSettings settings)`, `void onCharge(Player player, Location at, int level)`, `void onDischarge(Player player, Location at)`.

This is presentation only and touches Bukkit throughout, so it carries **no unit tests** — that is a declared gap, not an oversight. Keep it free of decisions so there is nothing to test: no branching on charge level beyond the pitch calculation, no target selection, no damage.

**The four identifiers below are intended, not verified.** Each must be confirmed to reach a Bedrock client during the play-test; if one does not, substitute another vanilla particle or sound in the same role. The design does not depend on these specific constants.

- [ ] **Step 1: Write the implementation**

Create `src/main/java/org/xpfarm/redstonestuff/charge/ChargeFeedback.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/**
 * All player-facing feedback for the charge mechanic: particles, sound and action bar.
 *
 * <h2>Why this is effects-only</h2>
 *
 * <p>Everything here is server-driven, so Geyser translates it and Bedrock players see the same
 * thing Java players do. That is the whole reason the mechanic is built from effects rather than
 * from an item stat: Geyser cannot show custom item attributes to a Bedrock client
 * (GeyserMC/Geyser#6266), so a stat-based power would be felt and never explained.
 *
 * <p>Deliberately untested. It touches Bukkit types throughout, and this project has no MockBukkit
 * by choice, so it is kept free of decisions -- no target selection, no damage, no branching beyond
 * a pitch calculation -- leaving nothing worth asserting.
 *
 * <p>The particle and sound constants are <em>intended</em> and were not verified against a Bedrock
 * client when written. Confirm each during the play-test and substitute freely if one does not
 * translate; nothing here depends on these specific identifiers, only on some server-driven effect
 * in each role.
 */
public final class ChargeFeedback {

    private static final Particle CHARGE_PARTICLE = Particle.ELECTRIC_SPARK;
    private static final Sound CHARGE_SOUND = Sound.BLOCK_LEVER_CLICK;
    private static final Sound DISCHARGE_SOUND = Sound.ENTITY_LIGHTNING_BOLT_THUNDER;

    private final ChargeSettings settings;

    public ChargeFeedback(ChargeSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /** Sparks, a rising click, and a charge readout, after a hit that did not discharge. */
    public void onCharge(Player player, Location at, int level) {
        int particles = 4 * level;
        at.getWorld().spawnParticle(CHARGE_PARTICLE, at, particles, 0.3, 0.3, 0.3, 0.0);

        // Pitch climbs with charge so the player hears progress without reading anything.
        float pitch = 0.8f + (0.4f * level);
        player.playSound(at, CHARGE_SOUND, 0.6f, pitch);

        player.sendActionBar(Component.text(meter(level) + "  Charged " + level + "/"
                + settings.hitsToCharge(), NamedTextColor.RED));
    }

    /** A thunder crack and a burst of sparks, on the hit that releases the charge. */
    public void onDischarge(Player player, Location at) {
        at.getWorld().spawnParticle(CHARGE_PARTICLE, at, 40, 1.0, 1.0, 1.0, 0.1);
        // Quiet: a full-volume thunder clap indoors is startling, and this fires often.
        player.playSound(at, DISCHARGE_SOUND, 0.4f, 1.6f);
        player.sendActionBar(Component.text("⚡ DISCHARGED", NamedTextColor.GOLD));
    }

    /** e.g. two of three reads {@code ⚡⚡○}. */
    private String meter(int level) {
        return "⚡".repeat(Math.max(0, level))
                + "○".repeat(Math.max(0, settings.hitsToCharge() - level));
    }
}
```

- [ ] **Step 2: Verify it compiles and the suite still passes**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress clean verify'
```
Expected: `BUILD SUCCESS`, test count unchanged from Task 4.

- [ ] **Step 3: Commit**

```bash
git add src/main/java/org/xpfarm/redstonestuff/charge/ChargeFeedback.java
git commit -m "Add ChargeFeedback: particles, sound and action bar

Server-driven throughout, which is why it reads identically on Bedrock. Kept
free of decisions so the absence of unit tests costs nothing -- it touches
Bukkit types and this project has no MockBukkit by choice.

The particle and sound constants are intended, not verified against a Bedrock
client; the play-test confirms them and they are freely substitutable."
```

---

### Task 6: Wire it together

**Files:**
- Create: `src/main/java/org/xpfarm/redstonestuff/charge/RedstoneSwordCombatListener.java`
- Modify: `src/main/java/org/xpfarm/redstonestuff/config/RedstoneStuffConfig.java`
- Modify: `src/test/java/org/xpfarm/redstonestuff/config/ConfigValidationTest.java`
- Modify: `src/main/java/org/xpfarm/redstonestuff/RedstoneStuffPlugin.java`

**Interfaces:**
- Consumes: everything from Tasks 1–5, plus `RedstoneSword.isRedstoneSword(ItemStack)` and `RedstoneStuffConfig.from(ConfigurationSection, Logger, PackDefaults)`.
- Produces: `RedstoneStuffConfig#charge()` returning `ChargeSettings`; a registered listener.

**Read before editing:** `RedstoneStuffConfig.java` (note its compact constructor re-derives `packDeliveryEnabled` — do not disturb that), and `RedstoneStuffPlugin.java`'s `registerDeliveryListener()`, which unregisters the previous listener before building a new one. Follow that same pattern, or `/redstonestuff reload` will leak a listener and one swing will produce two arcs.

> **Amendment, approved 2026-08-17 (supersedes the code blocks below).** This task's code is
> reproduced below as originally planned. Five things shipped differently, each after review, and this
> plan is read by tooling that extracts task text — so treat the code below as history and the list
> here as the shape that shipped. Do not reconcile the source back to the blocks below.
>
> 1. **`EventPriority.HIGHEST`, not `MONITOR`.** `MONITOR` is the one priority where other plugins may
>    assume nobody mutates anything, and this handler damages entities. Handler order within a
>    priority is registration order, so at `MONITOR` a later-registered `MONITOR` observer
>    (mob-stacking resolvers, damage indicators, kill-attribution) could read entities this arc had
>    already killed. The accepted cost is that a canceller registered at `HIGHEST` *after*
>    RedstoneStuff can now lose to us; the listener's Javadoc states both costs in full.
> 2. **`System.nanoTime() / 1_000_000L`, not `System.currentTimeMillis()`.** `ChargeTracker`'s idle
>    check reads a negative delta as "not idle", so a backwards wall-clock step (an NTP correction)
>    would silently continue a charge that should have reset. The tracker only ever uses differences,
>    so `nanoTime`'s arbitrary origin does not matter.
> 3. **A `DamageCause.ENTITY_ATTACK` filter, which the blocks below have no equivalent of.** Without
>    it, `THORNS` (where the damager is the armour *wearer*) let a player in Thorns armour build charge
>    and arc without ever swinging, and `ENTITY_SWEEP_ATTACK` let one swing into a crowd deliver
>    `1 + N` charging events and discharge at once. The re-entrancy guard does not cover the sweep
>    case, because those are vanilla events rather than the plugin's own arc.
> 4. **`ArcCandidate.isProtected`, not `isPlayer`**, and the listener sets it from
>    `isProtectedFromArcs(LivingEntity)`: `Player`, a `Tameable` that `isTamed()`, `AbstractVillager`,
>    `IronGolem`, `ArmorStand`. Human-approved widening of the players-only rule; see the amendment in
>    §3 of
>    [`docs/superpowers/specs/2026-08-17-redstone-sword-charge-design.md`](../specs/2026-08-17-redstone-sword-charge-design.md).
> 5. **`Set<UUID> chosenIds = Set.copyOf(chosen)` and `chosenIds.contains(...)`, not
>    `chosen.contains(...)`.** The damage loop tests membership once per nearby entity, which
>    `List#contains` makes O(n·m). `Set.copyOf` and not `Set.of`, because the selector maps ids
>    straight through without deduplicating and `Set.of` throws on a duplicate.
>
> One further change, from the final whole-branch review rather than from this task: `registerCombatListener()`
> returns without registering when `config.redstoneSwordEnabled()` is false, and nulls the field after
> unregistering. The charge mechanic therefore requires **both** `items.redstone-sword.enabled` and
> `items.redstone-sword.charge.enabled`. The unregister-first discipline this task's "Read before
> editing" note insists on is unchanged and still load-bearing.

- [ ] **Step 1: Write the failing test**

Append to `src/test/java/org/xpfarm/redstonestuff/config/ConfigValidationTest.java`, inside the class:

```java
    @Test
    void chargeSettingsArePopulatedFromTheConfig() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        ConfigurationSection config = section("""
                items:
                  redstone-sword:
                    charge:
                      enabled: true
                      hits-to-charge: 4
                      arc:
                        max-targets: 2
                """);

        RedstoneStuffConfig result =
                RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertTrue(result.charge().enabled());
        assertEquals(4, result.charge().hitsToCharge());
        assertEquals(2, result.charge().maxTargets());
    }

    @Test
    void chargeSettingsFallBackToDefaultsWhenAbsent() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        RedstoneStuffConfig result =
                RedstoneStuffConfig.from(section("{}"), loggerHolder[0], PackDefaults.empty());

        assertEquals(org.xpfarm.redstonestuff.charge.ChargeSettings.defaults(), result.charge());
    }
```

- [ ] **Step 2: Run test to verify it fails**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ConfigValidationTest'
```
Expected: FAIL — `cannot find symbol: method charge()`.

- [ ] **Step 3: Add the `charge` component to `RedstoneStuffConfig`**

Three edits to `src/main/java/org/xpfarm/redstonestuff/config/RedstoneStuffConfig.java`:

1. Add the import:

```java
import org.xpfarm.redstonestuff.charge.ChargeSettings;
```

2. Add a final component to the record header, after `packDeliveryEnabled`:

```java
        boolean packDeliveryEnabled,
        ChargeSettings charge) {
```

3. In the three-argument `from(...)`, build it and pass it to the constructor as the new last argument:

```java
        ChargeSettings charge = ChargeSettings.from(config, logger);
```

The compact constructor needs no change — it only recomputes `packDeliveryEnabled`, and `charge` is
independent of that.

**Note:** the existing test `canonicalConstructorCannotProduceAnInconsistentInstance` constructs the
record directly and will need the new argument. Pass `ChargeSettings.defaults()` in each of its four
constructor calls. Do not weaken that test.

- [ ] **Step 4: Run test to verify it passes**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress test -Dtest=ConfigValidationTest'
```
Expected: PASS.

- [ ] **Step 5: Write the combat listener**

Create `src/main/java/org/xpfarm/redstonestuff/charge/RedstoneSwordCombatListener.java`:

```java
/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.xpfarm.redstonestuff.item.RedstoneSword;

/**
 * Turns Redstone Sword hits into charge, and a charged hit into an arc.
 *
 * <p>A thin adapter by design. Every decision lives in {@link ChargeTracker} and
 * {@link ArcTargetSelector}, which are server-free and therefore unit-tested; this class only
 * translates between Bukkit and those. It carries no unit tests of its own, which is a declared gap
 * -- {@code EntityDamageByEntityEvent} and {@code World#getNearbyEntities} need a running server.
 *
 * <h2>The re-entrancy guard is not optional</h2>
 *
 * <p>Applying arc damage fires {@code EntityDamageByEntityEvent} again -- this very handler.
 * Unguarded, the plugin builds charge from its own arc and can cascade through a mob crowd. See
 * {@link ReentrancyGuard}.
 */
public final class RedstoneSwordCombatListener implements Listener {

    private final ChargeSettings settings;
    private final ChargeTracker tracker;
    private final ChargeFeedback feedback;
    private final ReentrancyGuard guard = new ReentrancyGuard();

    public RedstoneSwordCombatListener(ChargeSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.tracker = new ChargeTracker(settings.hitsToCharge(), settings.idleResetMillis());
        this.feedback = new ChargeFeedback(settings);
    }

    /**
     * Runs at {@link EventPriority#MONITOR} with {@code ignoreCancelled = true}: by then every other
     * plugin has had its say, so a hit cancelled by a protection plugin never builds charge.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!settings.enabled() || guard.isInside()) {
            return;
        }
        if (event.getFinalDamage() <= 0.0) {
            return;
        }
        if (!(event.getDamager() instanceof Player player)
                || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity victim)) {
            return;
        }
        // Main hand, not the event's weapon: identity is the PDC marker on the item actually held.
        if (!RedstoneSword.isRedstoneSword(player.getInventory().getItemInMainHand())) {
            return;
        }

        ChargeResult result = tracker.recordHit(player.getUniqueId(), System.currentTimeMillis());

        if (!result.discharged()) {
            feedback.onCharge(player, victim.getLocation(), result.level());
            return;
        }

        feedback.onDischarge(player, victim.getLocation());
        arc(player, victim);
    }

    private void arc(Player player, LivingEntity victim) {
        Location origin = victim.getLocation();
        double radius = settings.radius();

        List<ArcCandidate> candidates = new ArrayList<>();
        for (Entity nearby : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
            if (nearby instanceof LivingEntity living) {
                candidates.add(new ArcCandidate(
                        living.getUniqueId(),
                        living instanceof Player,
                        origin.distanceSquared(living.getLocation())));
            }
        }

        List<UUID> chosen = ArcTargetSelector.select(
                candidates, victim.getUniqueId(), settings.maxTargets(), radius);
        if (chosen.isEmpty()) {
            return;
        }

        // runGuarded owns the release, including on the exception path -- see the note under
        // "Amendment" in Task 3. A false return means a call was already in progress, which cannot
        // happen from here (the handler already returned early on isInside()), so it needs no branch.
        guard.runGuarded(() -> {
            for (Entity nearby : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
                if (nearby instanceof LivingEntity living && chosen.contains(living.getUniqueId())) {
                    // Attribute the damage to the player so kills credit them and loot behaves.
                    living.damage(settings.arcDamage(), player);
                }
            }
        });
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        tracker.clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        tracker.clear(event.getEntity().getUniqueId());
    }
}
```

- [ ] **Step 6: Register the listener in the plugin**

In `src/main/java/org/xpfarm/redstonestuff/RedstoneStuffPlugin.java`:

1. Add imports:

```java
import org.xpfarm.redstonestuff.charge.RedstoneSwordCombatListener;
```

2. Add a field beside `packDeliveryListener`:

```java
    private RedstoneSwordCombatListener combatListener;
```

3. Add this method:

```java
    /**
     * (Re)builds the combat listener against the current config and registers it, unregistering any
     * previous instance first.
     *
     * <p>Rebuilt rather than mutated because {@link RedstoneSwordCombatListener} takes its settings
     * as a {@code final} field and derives its {@code ChargeTracker} from them. Unregistering first
     * matters: without it, {@code /redstonestuff reload} leaves both instances listening and one
     * swing produces two arcs.
     */
    private void registerCombatListener() {
        if (combatListener != null) {
            HandlerList.unregisterAll(combatListener);
        }
        combatListener = new RedstoneSwordCombatListener(config.charge());
        getServer().getPluginManager().registerEvents(combatListener, this);
    }
```

4. Call it in `onEnable()`, immediately after `registerDeliveryListener();`:

```java
        registerCombatListener();
```

5. Call it in `reloadRedstoneStuffState()`, immediately after `registerDeliveryListener();`:

```java
        registerCombatListener();
```

`HandlerList` is already imported for the delivery listener; do not add a duplicate import.

- [ ] **Step 7: Run the full suite**

Run:
```bash
bash -lc 'source ~/.sdkman/bin/sdkman-init.sh; mvn -B --no-transfer-progress clean verify'
```
Expected: `BUILD SUCCESS`, and the total is the previous count plus the Task 1–4 tests plus the two new config tests.

- [ ] **Step 8: Inspect the shipped JAR**

Run:
```bash
JAR=$(find target -maxdepth 1 -type f -name '*.jar' ! -name 'original-*' -print -quit)
unzip -p "$JAR" config.yml | grep -A3 'charge:'
unzip -p "$JAR" plugin.yml | grep -E '^(name|version|api-version):'
```
Expected: the `charge:` subtree present in the shipped config, and `plugin.yml` unchanged with a
resolved version. **`plugin.yml` must still declare no `depend`/`softdepend`.**

- [ ] **Step 9: Commit**

```bash
git add src/main/java/org/xpfarm/redstonestuff/charge/RedstoneSwordCombatListener.java \
        src/main/java/org/xpfarm/redstonestuff/config/RedstoneStuffConfig.java \
        src/test/java/org/xpfarm/redstonestuff/config/ConfigValidationTest.java \
        src/main/java/org/xpfarm/redstonestuff/RedstoneStuffPlugin.java
git commit -m "Wire the charge mechanic into the plugin lifecycle

The listener is a thin adapter: every decision lives in the server-free units
that are actually unit-tested, and it only translates between them and Bukkit.

Registration unregisters any previous instance first, matching the delivery
listener -- without that, /redstonestuff reload leaves both listening and one
swing produces two arcs. MONITOR with ignoreCancelled means a hit a protection
plugin cancelled never builds charge."
```

---

## Verification before release

Not a task — the release pass owns these, and they must not be folded into Task 6.

1. **Gate 7a**, from the repository root:
   ```bash
   ./scripts/test-stack.sh up
   ./scripts/test-stack.sh rcon "plugins"
   ./scripts/test-stack.sh rcon "redstonestuff reload"
   ./scripts/test-stack.sh logs | rg -i 'redstonestuff|exception'
   ./scripts/test-stack.sh down
   ```
   Expect `RedstoneStuff` green, reload clean, no exceptions. **The mechanic itself cannot be
   verified here** — no player exists to swing a sword.
2. **Version bump**: `pom.xml` to `0.2.0` **and** `src/main/resources/bedrock/manifest.json` to
   `[0, 2, 0]` in both places. A test asserts they match; Bedrock caches packs by UUID plus version,
   so a stale manifest version means Bedrock clients keep the old pack.
3. **Play-test**, per the design's §10 — nine numbered items. The highest-risk is item 5, no cascade
   in a dense mob crowd, and the four cross-play identifiers in `ChargeFeedback` need confirming on a
   real Bedrock client.

## Self-review notes

- **Spec coverage.** §4.1 → Task 1. §4.2 → Task 2. §5 (re-entrancy) → Task 3 plus Task 6's `arc`.
  §4.4 → Task 5. §4.3 → Task 6. §7 (config) → Task 4. §8 (testing) → the tests in Tasks 1–4, with
  §8's declared gaps honoured in Tasks 5 and 6. §9 and §10 → "Verification before release".
- **No `hit-players` key anywhere**, matching the design's §3.
- **Type consistency checked**: `ChargeSettings.hitsToCharge()` / `idleResetMillis()` /
  `maxTargets()` / `radius()` / `arcDamage()` are used under those exact names in Tasks 1, 5 and 6;
  `ChargeResult.level()` / `discharged()` likewise; `ArcTargetSelector.select(...)`'s four-argument
  signature matches its call site in Task 6.
- **Known wart, accepted**: Task 6's `arc` calls `getNearbyEntities` twice — once to build
  candidates, once to apply damage — rather than holding entity references across the selector
  boundary. That keeps the selector free of Bukkit types, which is the point. A reviewer may
  reasonably suggest caching a `Map<UUID, LivingEntity>` from the first pass instead; either is
  fine, and the second pass is cheap at this radius.
