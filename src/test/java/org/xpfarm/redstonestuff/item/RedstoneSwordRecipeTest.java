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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the shape/ingredient data {@link RedstoneSwordRecipe} exposes with no Bukkit
 * server needed.
 *
 * <p>{@link RedstoneSwordRecipe#build(org.bukkit.plugin.Plugin)}, {@link
 * RedstoneSwordRecipe#register(org.bukkit.plugin.Plugin)}, and {@link
 * RedstoneSwordRecipe#unregister(org.bukkit.plugin.Plugin)} are <strong>not</strong> covered here:
 * all three need either a real {@link org.bukkit.plugin.Plugin} (to construct a {@link
 * org.bukkit.Server} to register against) or a running server (to construct the {@link
 * org.bukkit.inventory.ShapedRecipe} via {@link RedstoneSword#build()}), and there is no MockBukkit
 * dependency in this project to fabricate either. They are exercised at gate 7a on a real server.
 *
 * <p>{@link RedstoneSwordRecipe#key(org.bukkit.plugin.Plugin)}, by contrast, <strong>is</strong>
 * covered: it no longer derives its namespace from the {@code Plugin} argument (see its javadoc),
 * so {@link org.bukkit.NamespacedKey#NamespacedKey(String, String)} construction happens with no
 * server needed at all, and {@code null} can stand in for the unused {@code Plugin} parameter.
 */
final class RedstoneSwordRecipeTest {

    @Test
    void keyUsesTheExplicitRedstoneStuffNamespace() {
        // Must read "redstone_stuff:redstone_sword", not "redstonestuff:redstone_sword" -- the
        // latter is what NamespacedKey(Plugin, String) would derive from the plugin's own name
        // "RedstoneStuff", lowercased and stripped of its underscore. The Plugin argument is
        // unused by key(), so null is safe to pass here.
        assertEquals("redstone_stuff:redstone_sword", RedstoneSwordRecipe.key(null).toString());
    }

    @Test
    void shapeMatchesBrief() {
        assertArrayEquals(new String[] {"R", "R", "S"}, RedstoneSwordRecipe.SHAPE_ROWS);
    }

    @Test
    void ingredientsMatchBrief() {
        assertEquals(2, RedstoneSwordRecipe.INGREDIENTS.size());
        assertEquals(Material.REDSTONE_BLOCK, RedstoneSwordRecipe.INGREDIENTS.get('R'));
        assertEquals(Material.STICK, RedstoneSwordRecipe.INGREDIENTS.get('S'));
    }

    @Test
    void shapeContainsNoAirFiller() {
        for (char c : String.join("", RedstoneSwordRecipe.SHAPE_ROWS).toCharArray()) {
            if (c == ' ') {
                continue;
            }
            // Every non-space character in the shape must be a mapped ingredient -- i.e. no
            // filler character silently falls through to Material.AIR, which Bukkit errors on.
            org.junit.jupiter.api.Assertions.assertTrue(
                    RedstoneSwordRecipe.INGREDIENTS.containsKey(c),
                    "shape character '" + c + "' has no mapped ingredient");
        }
    }
}
