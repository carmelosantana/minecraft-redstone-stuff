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

import java.util.Map;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.plugin.Plugin;

/**
 * The crafting recipe for the {@link RedstoneSword}.
 *
 * <pre>
 * R      R = Material.REDSTONE_BLOCK
 * R      S = Material.STICK
 * S
 * </pre>
 *
 * <p>This shape matches no vanilla recipe, so no {@code PrepareItemCraftEvent} collision handling
 * is needed. The result is the fully built {@link RedstoneSword#build()} stack, so the PDC marker
 * and {@code item_model} are present on the crafted output by construction -- PDC is not
 * propagated from ingredients, and nothing here needs it to be.
 *
 * <h2>Registration belongs to a later task</h2>
 *
 * <p>{@link #register(Plugin)} and {@link #unregister(Plugin)} exist so a later wiring task can
 * call them from the plugin lifecycle, driven by {@code
 * RedstoneStuffConfig#redstoneSwordRecipeEnabled()}. This class does not call itself from anywhere
 * -- {@code RedstoneStuffPlugin} is untouched by this task.
 */
public final class RedstoneSwordRecipe {

    /**
     * The recipe shape, as plain data -- one row per array element, in reading order. Kept
     * separate from {@link #build(Plugin)} so the shape itself is assertable in a JUnit test with
     * no Bukkit server: constructing a {@link ShapedRecipe} requires one, but referencing {@link
     * Material} constants and building this array does not.
     */
    public static final String[] SHAPE_ROWS = {"R", "R", "S"};

    /** Ingredient-character to {@link Material} mapping, as plain data. See {@link #SHAPE_ROWS}. */
    public static final Map<Character, Material> INGREDIENTS =
            Map.of('R', Material.REDSTONE_BLOCK, 'S', Material.STICK);

    private RedstoneSwordRecipe() {}

    /**
     * The key this recipe is registered under: {@code redstone_stuff:redstone_sword}.
     *
     * <p>{@code plugin} is accepted (and required by {@link #build(Plugin)}'s call site) but
     * deliberately unused here: {@link NamespacedKey#NamespacedKey(org.bukkit.plugin.Plugin,
     * String)} would derive the namespace from the plugin's name, lowercasing "RedstoneStuff" to
     * "redstonestuff" and dropping the underscore -- the exact pitfall {@link
     * RedstoneSword#ITEM_ID_KEY}'s javadoc calls out. The explicit two-string constructor keeps
     * this recipe's key on the same {@code redstone_stuff} namespace as every other key in this
     * plugin.
     */
    public static NamespacedKey key(Plugin plugin) {
        return new NamespacedKey("redstone_stuff", RedstoneSword.ID);
    }

    /**
     * Builds the {@link ShapedRecipe}. Requires a running Bukkit server ({@link
     * RedstoneSword#build()} does), so this is not unit-tested; {@link #SHAPE_ROWS} and {@link
     * #INGREDIENTS} carry the part of this definition that is.
     */
    public static ShapedRecipe build(Plugin plugin) {
        ShapedRecipe recipe = new ShapedRecipe(key(plugin), RedstoneSword.build());
        recipe.shape(SHAPE_ROWS);
        for (Map.Entry<Character, Material> ingredient : INGREDIENTS.entrySet()) {
            recipe.setIngredient(ingredient.getKey(), ingredient.getValue());
        }
        return recipe;
    }

    /**
     * Registers the recipe with {@code plugin}'s server, safe to call twice: the previous
     * registration under {@link #key(Plugin)} is removed first, so a config reload does not throw
     * a duplicate-key error.
     *
     * <p>Uses the two-arg {@code removeRecipe}/{@code addRecipe} overloads with {@code
     * resendRecipes=true} (the single-arg overloads default to {@code false}) so a {@code
     * /redstonestuff reload} that toggles {@code items.redstone-sword.recipe} reaches players
     * already online, instead of leaving their recipe books stale until they relog.
     */
    public static void register(Plugin plugin) {
        plugin.getServer().removeRecipe(key(plugin), true);
        plugin.getServer().addRecipe(build(plugin), true);
    }

    /**
     * Removes the recipe from {@code plugin}'s server, if present. Safe to call when absent. Uses
     * the two-arg {@code removeRecipe} overload with {@code resendRecipes=true} for the same
     * reason {@link #register(Plugin)} does.
     */
    public static void unregister(Plugin plugin) {
        plugin.getServer().removeRecipe(key(plugin), true);
    }
}
