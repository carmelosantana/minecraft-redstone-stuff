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
