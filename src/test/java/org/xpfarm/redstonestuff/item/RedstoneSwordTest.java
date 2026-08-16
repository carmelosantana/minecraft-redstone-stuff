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

import org.junit.jupiter.api.Test;

/**
 * Unit tests for the parts of {@link RedstoneSword} that need no running Bukkit server.
 *
 * <p>{@link RedstoneSword#build()} constructs an {@link org.bukkit.inventory.ItemStack} and calls
 * {@link org.bukkit.inventory.ItemStack#getItemMeta()}, both of which reach into CraftBukkit and
 * throw with no server present -- there is no MockBukkit dependency in this project and this task
 * must not add one. That build path, and therefore the runtime claim "the built stack actually
 * carries the PDC marker," is <strong>not</strong> covered here; it is verified at gate 7a on a
 * real server. {@link NamespacedKey} construction, by contrast, does not touch CraftBukkit (it is
 * plain regex validation over the namespace/key strings), so the two identity keys are asserted
 * directly against the brief's exact values.
 */
final class RedstoneSwordTest {

    @Test
    void idMatchesBrief() {
        assertEquals("redstone_sword", RedstoneSword.ID);
    }

    @Test
    void itemModelKeyMatchesThePackDefinition() {
        // src/main/resources/pack/assets/redstone_stuff/items/redstone_sword.json defines
        // "redstone_stuff:item/redstone_sword" as the *model* path, but the item-model key itself
        // -- the one ItemMeta#setItemModel takes -- is the id of that file: redstone_stuff:redstone_sword.
        assertEquals("redstone_stuff:redstone_sword", RedstoneSword.ITEM_MODEL_KEY.toString());
    }

    @Test
    void itemIdKeyMatchesBrief() {
        assertEquals("redstone_stuff:item_id", RedstoneSword.ITEM_ID_KEY.toString());
    }

    @Test
    void isRedstoneSwordIsNullSafe() {
        assertFalse(RedstoneSword.isRedstoneSword(null));
    }
}
