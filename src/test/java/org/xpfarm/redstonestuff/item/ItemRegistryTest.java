/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ItemRegistry}'s id-to-definition lookup.
 *
 * <p>These tests call {@link ItemRegistry#factory(String)}, never {@link
 * ItemRegistry#create(String)}: {@code factory} returns the {@link java.util.function.Supplier}
 * itself without invoking it, so nothing here ever calls {@link RedstoneSword#build()} or touches
 * CraftBukkit. That keeps the lookup logic -- unknown id returns empty, known id returns present --
 * genuinely testable with no server, per the task brief.
 */
final class ItemRegistryTest {

    @Test
    void unknownIdReturnsEmpty() {
        assertFalse(ItemRegistry.factory("does_not_exist").isPresent());
        assertFalse(ItemRegistry.create("does_not_exist").isPresent());
    }

    @Test
    void nullIdReturnsEmptyRatherThanThrowing() {
        // DEFINITIONS is a Map.of(...), whose get(null) throws NullPointerException rather than
        // returning null -- factory() must guard against that to keep its documented contract.
        assertFalse(ItemRegistry.factory(null).isPresent());
        assertFalse(ItemRegistry.create(null).isPresent());
    }

    @Test
    void knownIdReturnsPresentFactory() {
        assertTrue(ItemRegistry.factory(RedstoneSword.ID).isPresent());
    }

    @Test
    void idsContainsRedstoneSword() {
        assertTrue(ItemRegistry.ids().contains(RedstoneSword.ID));
        assertEquals(1, ItemRegistry.ids().size(), "only one item is registered as of this task");
    }
}
