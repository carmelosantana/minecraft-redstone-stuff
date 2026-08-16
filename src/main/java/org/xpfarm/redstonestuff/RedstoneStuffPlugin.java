/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * Plugin entry point.
 *
 * <p>Scaffold only at this gate: {@code minecraft-plugin-scaffold} lays down a buildable
 * repository, and {@code minecraft-plugin-dev} fills in the item registry, the resource-pack
 * delivery listener, and the Geyser asset installer.
 *
 * <h2>Why {@link #onLoad()} exists here already</h2>
 *
 * <p>The Geyser asset installer must run in {@code onLoad}, not {@code onEnable}. Geyser reads its
 * {@code custom_mappings} directory during its own {@code onEnable}, so anything written from this
 * plugin's {@code onEnable} arrives one restart too late. Paper runs every plugin's
 * {@code onLoad()} before any plugin's {@code onEnable()}, which makes the ordering safe regardless
 * of the order plugins load in -- and is why {@code plugin.yml} declares no dependency on Geyser.
 *
 * <p>The override is kept, empty, so that ordering decision is visible in the code rather than
 * living only in a design document.
 */
public final class RedstoneStuffPlugin extends JavaPlugin {

    @Override
    public void onLoad() {
        // Geyser asset installation lands here at gate 4. See the class javadoc for why this
        // phase, and not onEnable, is the correct one.
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getLogger().info("RedstoneStuff enabled.");
    }
}
