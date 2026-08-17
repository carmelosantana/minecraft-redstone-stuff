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
                victim, MAX, RADIUS);

        // The expected list is written out for MAX == 3; retuning MAX means rewriting it (and the
        // candidate list, so there is still one candidate past the cap) rather than just this call.
        assertEquals(List.of(nearest, middle, furthest), selected);
    }

    @Test
    void maxTargetsZeroYieldsNoTargets() {
        UUID victim = UUID.randomUUID();

        List<UUID> selected = ArcTargetSelector.select(
                List.of(mob(UUID.randomUUID(), 1.0)), victim, 0, RADIUS);

        assertTrue(selected.isEmpty(), "max-targets: 0 means feedback only, no arc damage");

        // Pins the guard as <= rather than == 0: a negative cap must never reach Stream.limit,
        // which throws IllegalArgumentException on a negative argument.
        List<UUID> whenNegative = ArcTargetSelector.select(
                List.of(mob(UUID.randomUUID(), 1.0)), victim, -1, RADIUS);

        assertTrue(whenNegative.isEmpty(), "a negative max-targets must return empty, not throw");
    }

    @Test
    void anEmptyCandidateListYieldsNoTargets() {
        assertTrue(ArcTargetSelector.select(List.of(), UUID.randomUUID(), MAX, RADIUS).isEmpty());
    }

    @Test
    void nullCandidateListThrowsNullPointerException() {
        // Asserts the message, not just the type: without the explicit guard the stream would
        // throw an unnamed NPE anyway, and the maxTargets == 0 case would return early instead.
        NullPointerException thrown = assertThrows(NullPointerException.class,
                () -> ArcTargetSelector.select(null, UUID.randomUUID(), MAX, RADIUS));
        assertEquals("candidates", thrown.getMessage());

        NullPointerException whenCapped = assertThrows(NullPointerException.class,
                () -> ArcTargetSelector.select(null, UUID.randomUUID(), 0, RADIUS));
        assertEquals("candidates", whenCapped.getMessage());
    }
}
