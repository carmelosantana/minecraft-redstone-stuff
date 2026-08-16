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

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * The Redstone Sword: a vanilla {@link Material#DIAMOND_SWORD} wearing a different model.
 *
 * <p>Paper 26.1 has no custom item registry -- {@code RegistryEvents} exposes 15 registries and
 * none is {@code ITEM}. A custom item is therefore a vanilla material selected by the {@code
 * minecraft:item_model} data component via {@link ItemMeta#setItemModel(NamespacedKey)}, which
 * resolves against the resource pack shipped in {@code src/main/resources/pack/}. That pack
 * defines the model key {@code redstone_stuff:redstone_sword} (see {@code
 * pack/assets/redstone_stuff/items/redstone_sword.json}) -- {@link #ITEM_MODEL_KEY} must keep
 * matching it exactly.
 *
 * <h2>No attribute modifiers, on purpose</h2>
 *
 * <p>{@link #build()} sets no {@code ATTRIBUTE_MODIFIERS}. The sword is cosmetic in v0.1.0 and
 * inherits vanilla diamond stats. Adding <em>any</em> modifier (say, only {@code ATTACK_DAMAGE})
 * replaces the entire prototype attribute set, so the diamond sword would silently lose its base
 * attack speed too. It would also fail to display on Bedrock at all (Geyser issue #6266). Do not
 * add one.
 *
 * <h2>Only valid way to identify this item at runtime</h2>
 *
 * <p>{@link #isRedstoneSword(ItemStack)} reads the {@link #ITEM_ID_KEY} marker from the item's
 * {@link PersistentDataContainer}. Display name and lore are not identity: both are forgeable by a
 * player in an anvil.
 */
public final class RedstoneSword {

    /** The id this item is registered under in {@link ItemRegistry}. */
    public static final String ID = "redstone_sword";

    /**
     * The {@code minecraft:item_model} value. Must match {@code
     * pack/assets/redstone_stuff/items/redstone_sword.json} exactly -- that file, not this
     * constant, is the source of truth; this only has to keep agreeing with it.
     */
    public static final NamespacedKey ITEM_MODEL_KEY = new NamespacedKey("redstone_stuff", "redstone_sword");

    /**
     * The {@link PersistentDataContainer} marker key used to identify a built stack as a Redstone
     * Sword. This is a plugin-owned namespace, not the plugin's own namespace as {@link
     * NamespacedKey#NamespacedKey(org.bukkit.plugin.Plugin, String)} would derive it (that would
     * lowercase "RedstoneStuff" to "redstonestuff", dropping the underscore) -- it must read
     * exactly {@code redstone_stuff:item_id} to match the brief.
     */
    public static final NamespacedKey ITEM_ID_KEY = new NamespacedKey("redstone_stuff", "item_id");

    private static final Component ITEM_NAME =
            Component.translatable("item.redstone_stuff.redstone_sword", "Redstone Sword");

    private static final Component LORE_LINE =
            Component.translatable("item.redstone_stuff.redstone_sword.lore", "Forged from live redstone.")
                    .decoration(TextDecoration.ITALIC, false);

    private RedstoneSword() {}

    /**
     * Builds a fresh Redstone Sword {@link ItemStack}.
     *
     * <p>Requires a running Bukkit server ({@link ItemStack} construction and {@link
     * ItemStack#getItemMeta()} both reach into CraftBukkit), so this cannot run in a plain JUnit
     * test. Runtime behaviour is verified separately at gate 7a on a real server.
     */
    public static ItemStack build() {
        ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta meta = stack.getItemMeta();

        meta.setItemModel(ITEM_MODEL_KEY);
        meta.itemName(ITEM_NAME);
        meta.lore(List.of(LORE_LINE));

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(ITEM_ID_KEY, PersistentDataType.STRING, ID);

        stack.setItemMeta(meta);
        return stack;
    }

    /**
     * Null-safe, empty-safe predicate for whether {@code stack} is a Redstone Sword, decided
     * solely by the {@link #ITEM_ID_KEY} PDC marker -- never by display name or lore, both of
     * which a player can change in an anvil.
     */
    public static boolean isRedstoneSword(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return false;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String value = pdc.get(ITEM_ID_KEY, PersistentDataType.STRING);
        return ID.equals(value);
    }
}
