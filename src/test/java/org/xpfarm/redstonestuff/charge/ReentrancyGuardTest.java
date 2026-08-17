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

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ReentrancyGuard}, the latch that stops an arc arcing from itself. */
final class ReentrancyGuardTest {

    @Test
    void theBodyRunsAndTheGuardReportsItRan() {
        ReentrancyGuard guard = new ReentrancyGuard();
        AtomicInteger runs = new AtomicInteger();

        assertTrue(guard.runGuarded(runs::incrementAndGet));

        assertEquals(1, runs.get());
    }

    @Test
    void aReentrantCallIsRefusedAndItsBodyNeverRuns() {
        ReentrancyGuard guard = new ReentrancyGuard();
        AtomicInteger innerRuns = new AtomicInteger();

        assertTrue(guard.runGuarded(() -> {
            assertFalse(
                    guard.runGuarded(innerRuns::incrementAndGet),
                    "re-entry must be refused, or an arc can arc from itself");
            assertTrue(
                    guard.isInside(),
                    "a refused call must leave the latch HELD -- clearing it would let the next "
                            + "arc-generated event look like a fresh sword hit");
        }));

        assertEquals(0, innerRuns.get(), "the refused body must not have run");
    }

    @Test
    void theGuardIsReusableAfterACompletedRun() {
        ReentrancyGuard guard = new ReentrancyGuard();

        assertTrue(guard.runGuarded(() -> {}));

        assertFalse(guard.isInside(), "a completed run must release the latch");
        assertTrue(guard.runGuarded(() -> {}), "the guard must not latch shut permanently");
    }

    /**
     * The whole reason this class owns the {@code finally}: without it, one exception mid-arc leaves
     * the guard shut and the listener permanently deaf, which would look like "the sword stopped
     * working" with nothing pointing at the cause.
     */
    @Test
    void aThrowingBodyStillReleasesTheLatch() {
        ReentrancyGuard guard = new ReentrancyGuard();

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> guard.runGuarded(() -> {
                    throw new IllegalStateException("boom mid-arc");
                }));

        assertEquals("boom mid-arc", thrown.getMessage(), "the original failure must propagate");
        assertFalse(guard.isInside(), "an exception must not leave the guard latched shut");
        assertTrue(guard.runGuarded(() -> {}), "the guard must still be usable after a failure");
    }

    @Test
    void isInsideIsHeldOnlyForTheDurationOfTheBody() {
        ReentrancyGuard guard = new ReentrancyGuard();
        assertFalse(guard.isInside());

        guard.runGuarded(() -> assertTrue(guard.isInside(), "the latch is held while the body runs"));

        assertFalse(guard.isInside());
    }

    @Test
    void aNullBodyIsRejected() {
        NullPointerException thrown =
                assertThrows(NullPointerException.class, () -> new ReentrancyGuard().runGuarded(null));

        assertEquals("body", thrown.getMessage());
    }

    @Test
    void aRejectedNullBodyDoesNotLeaveTheLatchHeld() {
        ReentrancyGuard guard = new ReentrancyGuard();

        assertThrows(NullPointerException.class, () -> guard.runGuarded(null));

        assertFalse(guard.isInside(), "a rejected call must not consume the latch");
    }
}
