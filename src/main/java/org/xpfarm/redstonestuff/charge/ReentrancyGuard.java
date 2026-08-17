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

/**
 * A one-deep latch that makes the plugin's own arc damage invisible to the plugin's own listener.
 *
 * <h2>Why this is necessary</h2>
 *
 * <p>Applying arc damage fires {@code EntityDamageByEntityEvent}, the very event the combat listener
 * consumes. Unguarded, the listener sees its own arc, builds charge from it, and can discharge
 * again -- a cascade that grows with the number of mobs in range.
 *
 * <p>A plain field is correct here because Bukkit events are main-thread, and that is the whole of
 * the reason. Note that {@code compareAndSet} on an {@code AtomicBoolean} <em>would</em> now be a
 * real guarantee, since {@link #runGuarded(Runnable)} performs the check and the set inside one
 * method -- so if this ever needs to hold off the main thread (Folia's regionised threading, an
 * async damage source), the fix is that one-line swap, not coarse synchronisation. It is a plain
 * field today because nothing needs more, not because more is unachievable.
 *
 * <h2>Why the latch is not exposed directly</h2>
 *
 * <p>{@link #runGuarded(Runnable)} is the only way to <em>hold</em> the latch, so the release cannot
 * be forgotten. An {@code enter()}/{@code exit()} pair would put a {@code try}/{@code finally} on
 * every caller, and a caller that omits it leaves the latch shut for the rest of the server's uptime
 * -- the sword simply stops working, with nothing in the log pointing at the cause. Java cannot
 * enforce that pairing at compile time, so the discipline lives here instead, where a test can hold
 * it.
 */
public final class ReentrancyGuard {

    private boolean inside;

    /**
     * Runs {@code body} at most one level deep, releasing the latch afterwards even if it throws.
     *
     * <p>A re-entrant call does not run {@code body} at all and leaves the latch held, so the
     * outermost call still owns the release. Any {@link RuntimeException} or {@link Error} from
     * {@code body} propagates unchanged -- the latch is reopened on the way out rather than the
     * failure being swallowed, because a guard that hid the original exception would trade a visible
     * failure for an invisible one.
     *
     * @param body the work to run while the latch is held; must not be {@code null}
     * @return {@code true} if {@code body} ran; {@code false} if a call was already in progress
     */
    public boolean runGuarded(Runnable body) {
        Objects.requireNonNull(body, "body");
        if (inside) {
            return false;
        }
        inside = true;
        try {
            body.run();
        } finally {
            inside = false;
        }
        return true;
    }

    /**
     * Whether the latch is currently held.
     *
     * <p><strong>The combat listener's early-out on this is required for correctness, not a
     * micro-optimisation -- do not remove it.</strong> The guard wraps only the arc's damage-application
     * loop, not the whole event handler. An arc-generated {@code EntityDamageByEntityEvent} therefore
     * reaches the handler like any other, and without this early-out it would run the handler's full
     * body first: charge would be incremented from the plugin's own arc damage and discharge feedback
     * would fire, with {@link #runGuarded(Runnable)} refusing only afterwards, once the counter had
     * already been corrupted. That is the charge inflation and cascade this class exists to prevent,
     * and because the refusal is returned rather than thrown, nothing would appear in the log.
     */
    public boolean isInside() {
        return inside;
    }
}
