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
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.bukkit.inventory.ItemStack;

/**
 * Id-to-definition indirection for every custom item this plugin ships.
 *
 * <p>Deliberately small: a map from a string id to a {@link Supplier} that builds the stack, plus
 * a lookup. Adding item #2 later is one new map entry, not a refactor of this class. This is not a
 * plugin-wide service locator -- it knows nothing about config, commands, or recipes.
 *
 * <h2>Why a {@code Supplier}, not the built {@link ItemStack}</h2>
 *
 * <p>{@link RedstoneSword#build()} needs a running Bukkit server. Storing the factory rather than
 * an eagerly-built stack means the id&rarr;definition lookup itself -- {@link #factory(String)},
 * {@link #ids()} -- is plain map logic with no server dependency, and is what {@link
 * ItemRegistryTest} exercises. {@link #create(String)} is the thin, server-dependent layer on top
 * that a caller uses once a server is actually running; it is not unit-tested for the same reason
 * {@link RedstoneSword#build()} is not.
 */
public final class ItemRegistry {

    private static final Map<String, Supplier<ItemStack>> DEFINITIONS =
            Map.of(RedstoneSword.ID, RedstoneSword::build);

    private ItemRegistry() {}

    /**
     * The factory registered for {@code id}, or empty if no item is registered under it -- or if
     * {@code id} is {@code null}. {@code DEFINITIONS} is a {@link Map#of} instance, whose {@code
     * get} throws {@link NullPointerException} on a {@code null} key rather than returning {@code
     * null}, so {@code null} is checked explicitly first to keep this method's documented "empty
     * for an unregistered id" contract for every {@code String} input, including {@code null}.
     */
    public static Optional<Supplier<ItemStack>> factory(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(DEFINITIONS.get(id));
    }

    /**
     * Builds the item registered under {@code id}, or empty if no item is registered under it.
     * Requires a running Bukkit server whenever a factory is actually present -- see {@link
     * RedstoneSword#build()}.
     */
    public static Optional<ItemStack> create(String id) {
        return factory(id).map(Supplier::get);
    }

    /** Every id currently registered. */
    public static Set<String> ids() {
        return DEFINITIONS.keySet();
    }
}
