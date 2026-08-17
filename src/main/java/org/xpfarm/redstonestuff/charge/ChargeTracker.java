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
     *
     * <p>Callers must supply {@code nowMillis} from a monotonically non-decreasing source: the idle
     * check is {@code nowMillis - lastHitMillis >= idleResetMillis}, so a backwards clock step (an
     * NTP correction, for instance) yields a negative delta that reads as "not idle" and silently
     * continues a charge that should have reset.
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
