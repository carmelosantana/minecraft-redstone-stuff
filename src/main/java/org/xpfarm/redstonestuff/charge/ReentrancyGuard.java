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
 * <p>A plain field is correct here because Bukkit events are main-thread. It is plain because nothing
 * needs more, not because more is unachievable.
 *
 * <p>If this ever has to hold off the main thread (Folia's regionised threading, an async damage
 * source), <strong>do not reach for {@code volatile} or {@code AtomicBoolean}</strong>. The question
 * this latch answers is "is <em>this</em> call stack already inside <em>our own</em> arc loop", and a
 * single shared flag -- atomic or not -- answers "is <em>any</em> thread inside". That turns a
 * re-entrancy guard into something worse than a mutex -- it does not block, it drops the work: one
 * region's arc would suppress another region's perfectly legitimate sword hit, silently. Making the
 * test-and-set atomic does not help; it only makes the suppression reliable instead of intermittent,
 * because atomicity was never what was missing.
 *
 * <p>Per-thread state is the right <em>direction</em> but is not by itself sufficient, and it is worth
 * knowing why before reaching for it. A real Folia port cannot damage neighbours inline the way
 * {@code arc()} does, since an entity may only be touched from its own region; it would have to
 * dispatch per target through that entity's scheduler. The resulting damage event then arrives on the
 * <em>target's</em> thread, where a {@code ThreadLocal} reads {@code false} and the initiating thread
 * has long since released it -- so cross-region arc damage would read as a fresh sword hit and the
 * charge inflation would be back, while same-region testing looked fine. At that point the guard has
 * to key on the damage being ours (an arc-identity token carried with it), not on which thread is
 * running.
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
     * micro-optimisation -- do not remove it.</strong> The guard wraps only the arc's
     * damage-application loop, not the whole event handler. An arc-generated
     * {@code EntityDamageByEntityEvent} therefore
     * reaches the handler like any other, and without this early-out it would run the handler's full
     * body first, incrementing charge from the plugin's own arc damage. On the hits that do not reach
     * the discharge threshold -- the common case -- the handler returns before {@code arc()} is called
     * at all, so {@link #runGuarded(Runnable)} never even gets the chance to refuse; on the hit that
     * does discharge, it refuses only after the counter has already been corrupted.
     *
     * <p>Note what each protection actually buys, since they are easy to conflate: the latch alone
     * bounds the <em>cascade</em> -- with the early-out gone, {@code runGuarded} still refuses the
     * nested {@code arc()}, so no further damage is applied. What this early-out uniquely prevents is
     * the charge inflation and the spurious discharge feedback that fires with it. Neither leaves a
     * trace: the handler simply returns, and a refusal is a returned value rather than a throw.
     */
    public boolean isInside() {
        return inside;
    }
}
