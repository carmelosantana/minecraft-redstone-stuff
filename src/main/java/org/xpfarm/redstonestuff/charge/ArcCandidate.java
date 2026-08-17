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
 * <p>{@code isPlayer} is carried here rather than filtered out by the caller so the
 * never-hit-players rule is enforced -- and asserted -- in exactly one place, instead of depending
 * on every call site to pre-filter correctly.
 *
 * @param id the entity's unique id
 * @param isPlayer whether this entity is a player
 * @param distanceSquared squared distance from the arc's origin; squared to avoid a needless
 *     {@code sqrt} per candidate, and compared against a squared radius
 */
public record ArcCandidate(UUID id, boolean isPlayer, double distanceSquared) {
}
