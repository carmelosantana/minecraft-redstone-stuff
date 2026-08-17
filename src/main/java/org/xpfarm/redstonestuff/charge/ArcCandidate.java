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
 * <p>{@code isProtected} is carried here rather than filtered out by the caller so the
 * never-hit-a-protected-entity rule is enforced -- and asserted -- in exactly one place, instead of
 * depending on every call site to pre-filter correctly.
 *
 * <h2>Why the flag says "protected" and not "player"</h2>
 *
 * <p>The flag is deliberately a single opaque boolean rather than one boolean per protected
 * category, and it deliberately does not name players. Deciding <em>which</em> entities are
 * protected needs Bukkit types ({@code Player}, a tamed {@code Tameable}, {@code AbstractVillager},
 * {@code IronGolem}, {@code ArmorStand}), and this record and {@link ArcTargetSelector} are kept
 * free of Bukkit types so the selection rules can be unit-tested with no server. So the split is:
 * {@code RedstoneSwordCombatListener} is the only place that knows which Bukkit types qualify, and
 * the rule "a protected candidate is never arced to" lives here and in the selector, where it is
 * tested.
 *
 * <p>A consequence worth stating, because it bounds what the selector's tests can prove: once a
 * candidate is built, "protected because it is a player" and "protected because it is someone's
 * tamed wolf" are indistinguishable. A unit test can pin that protected candidates are excluded; it
 * cannot pin the type-to-flag mapping, which is in the untestable listener.
 *
 * @param id the entity's unique id
 * @param isProtected whether this entity is protected from arcs and must never be a target
 * @param distanceSquared squared distance from the arc's origin; squared to avoid a needless
 *     {@code sqrt} per candidate, and compared against a squared radius
 */
public record ArcCandidate(UUID id, boolean isProtected, double distanceSquared) {
}
