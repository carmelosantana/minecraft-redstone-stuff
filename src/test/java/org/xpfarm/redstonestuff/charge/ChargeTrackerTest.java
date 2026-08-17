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
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        assertFalse(inside.discharged(), "a continued charge below the threshold must not discharge");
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

        ChargeResult last = null;
        for (int i = 0; i < HITS + 1; i++) {
            last = tracker.recordHit(player, 1_000L + i);
        }
        assertTrue(last.discharged(), "the entry must be removed by the discharging hit, not an earlier one");
        assertEquals(0, tracker.trackedPlayers(), "a discharge must not leave a zeroed entry behind");
    }

    @Test
    void aTrackerRequiringOneHitDischargesOnTheSecond() {
        ChargeTracker tracker = new ChargeTracker(1, IDLE_MS);
        UUID player = UUID.randomUUID();

        assertEquals(1, tracker.recordHit(player, 1_000L).level());
        assertTrue(tracker.recordHit(player, 1_100L).discharged());
    }

    /**
     * The {@code hitsToCharge >= 1} guard is what makes "a fresh state cannot immediately discharge"
     * true: with 0, {@code level >= hitsToCharge} would hold on the very first hit and every hit
     * would discharge. Pinned here so a weakened guard fails a test instead of shipping.
     */
    @Test
    void hitsToChargeBelowOneThrows() {
        assertThrows(IllegalArgumentException.class, () -> new ChargeTracker(0, IDLE_MS));
        assertThrows(IllegalArgumentException.class, () -> new ChargeTracker(-1, IDLE_MS));
    }

    @Test
    void nonPositiveIdleResetMillisThrows() {
        assertThrows(IllegalArgumentException.class, () -> new ChargeTracker(HITS, 0L));
        assertThrows(IllegalArgumentException.class, () -> new ChargeTracker(HITS, -1L));
    }

    @Test
    void nullPlayerThrowsNullPointerException() {
        ChargeTracker tracker = tracker();

        assertThrows(NullPointerException.class, () -> tracker.recordHit(null, 1_000L));
        assertThrows(NullPointerException.class, () -> tracker.clear(null));
    }
}
