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

    /**
     * Releases the latch. Safe to call when not inside.
     *
     * <p>An unbalanced call is deliberately tolerated rather than rejected: this method is meant to
     * live in a {@code finally}, where the only safe behaviour is to reopen the latch unconditionally.
     * Throwing on an unbalanced exit would replace a silently stuck sword with an exception raised
     * from a {@code finally}, which would mask whatever the original failure was.
     */
    public void exit() {
        inside = false;
    }

    /** Whether the latch is currently held. */
    public boolean isInside() {
        return inside;
    }
}
