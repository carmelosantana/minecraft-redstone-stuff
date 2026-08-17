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
 * {@link ArcCandidate}s is the listener's job, which keeps the rules here testable -- including
 * deciding which entities count as protected, since that decision needs Bukkit types.
 *
 * <p>Three grounds for exclusion, all applied here rather than by the caller: a candidate marked
 * {@link ArcCandidate#isProtected()}, the primary victim, and anything past the radius. Protection
 * covers more than players -- see {@link ArcCandidate} for why the flag is a single opaque boolean
 * and which Bukkit types the listener maps onto it.
 */
public final class ArcTargetSelector {

    private ArcTargetSelector() {
    }

    /**
     * @param candidates every entity near the arc's origin, protected ones included -- they are
     *     excluded here rather than by the caller
     * @param primaryVictim the entity the swing itself already damaged; never arced to. May be
     *     {@code null}, which means no candidate is excluded on this ground
     * @param maxTargets how many to arc to at most; {@code 0} is legal and means no arc damage
     * @param radius maximum distance to arc; a candidate exactly on the radius is included. Must be
     *     finite and non-negative -- the caller owns that, because this is a per-swing event path
     *     where a throwing guard would turn a config typo into an exception storm (the config layer
     *     rejects a {@code radius} that is not a finite number greater than 0 -- so {@code 0},
     *     negatives, {@code .nan} and the infinities all fall back to the default instead). An
     *     infinite radius is excluded there rather than here because it would make the filter below
     *     match every candidate. The comparison is against
     *     {@code radius * radius}, so the sign is not distinguished: a negative radius silently
     *     behaves as its positive magnitude
     * @return the chosen ids, nearest first, never containing a protected candidate or the primary
     *     victim
     */
    public static List<UUID> select(
            List<ArcCandidate> candidates, UUID primaryVictim, int maxTargets, double radius) {
        Objects.requireNonNull(candidates, "candidates");
        if (maxTargets <= 0) {
            return List.of();
        }

        double radiusSquared = radius * radius;
        return candidates.stream()
                .filter(candidate -> !candidate.isProtected())
                .filter(candidate -> !candidate.id().equals(primaryVictim))
                .filter(candidate -> candidate.distanceSquared() <= radiusSquared)
                .sorted(Comparator.comparingDouble(ArcCandidate::distanceSquared))
                .limit(maxTargets)
                .map(ArcCandidate::id)
                .toList();
    }
}
