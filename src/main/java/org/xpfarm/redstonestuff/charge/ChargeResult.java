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
 * The outcome of one hit.
 *
 * @param level the charge level <em>after</em> this hit. On a discharging hit this is {@code 0},
 *     not {@code hitsToCharge} -- both readings are defensible, so the choice is pinned here and
 *     asserted in {@code ChargeTrackerTest}, because the ambiguity would otherwise surface as an
 *     off-by-one in the action bar.
 * @param discharged whether this hit released the charge
 */
public record ChargeResult(int level, boolean discharged) {
}
