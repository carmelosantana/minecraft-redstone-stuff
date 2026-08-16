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

import java.nio.file.Path;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;
import org.xpfarm.redstonestuff.command.RedstoneStuffCommand;
import org.xpfarm.redstonestuff.config.RedstoneStuffConfig;
import org.xpfarm.redstonestuff.delivery.BedrockDetector;
import org.xpfarm.redstonestuff.delivery.ResourcePackDeliveryListener;
import org.xpfarm.redstonestuff.geyser.GeyserAssetInstaller;
import org.xpfarm.redstonestuff.item.RedstoneSwordRecipe;

/**
 * Plugin entry point. Wires the config, item/recipe, Geyser asset installer, and resource-pack
 * delivery pieces built by earlier tasks into the Paper plugin lifecycle, and registers {@code
 * /redstonestuff}.
 *
 * <h2>Why {@link #onLoad()} installs the Bedrock assets, and only {@link #onLoad()}</h2>
 *
 * <p>The Geyser asset installer must run in {@code onLoad}, not {@code onEnable}. Geyser reads its
 * {@code custom_mappings} directory during its own {@code onEnable}, so anything written from this
 * plugin's {@code onEnable} arrives one restart too late. Paper runs every plugin's
 * {@code onLoad()} before any plugin's {@code onEnable()}, which makes the ordering safe regardless
 * of the order plugins load in -- and is why {@code plugin.yml} declares no dependency on Geyser:
 * a {@code depend}/{@code softdepend} would only constrain <em>enable</em> order, the wrong phase.
 * Moving this call to {@code onEnable} would silently cost Bedrock players their textures until the
 * next restart. {@code PluginDescriptorTest#pluginYmlDeclaresNoDependencies()} guards the {@code
 * plugin.yml} half of this contract; do not add one back.
 */
public final class RedstoneStuffPlugin extends JavaPlugin {

    private RedstoneStuffConfig config;
    private ResourcePackDeliveryListener packDeliveryListener;

    @Override
    public void onLoad() {
        saveDefaultConfig();
        config = RedstoneStuffConfig.from(getConfig(), getLogger());

        if (config.geyserInstallAssets()) {
            Path pluginsDirectory = getDataFolder().toPath().getParent();
            GeyserAssetInstaller.install(pluginsDirectory, getPluginMeta().getVersion(), getLogger());
        }
    }

    @Override
    public void onEnable() {
        applyRecipeRegistration();
        registerDeliveryListener();
        RedstoneStuffCommand.register(this, "redstonestuff");

        // Deliberately here and not in onLoad, where the assets are installed. Geyser writes and
        // upgrades its own config.yml during its enable, so reading it from onLoad races that and
        // warns spuriously on a fresh volume. See GeyserAssetInstaller#verifyCustomContentEnabled.
        if (config.geyserInstallAssets()) {
            GeyserAssetInstaller.verifyCustomContentEnabled(
                    getDataFolder().toPath().getParent(), getLogger());
        }

        getLogger().info("RedstoneStuff enabled.");
    }

    @Override
    public void onDisable() {
        // Unregister so a reload (disable followed by enable) never leaves a duplicate
        // registration under the same recipe key.
        RedstoneSwordRecipe.unregister(this);
    }

    /**
     * Re-reads {@code config.yml}, re-applies crafting-recipe registration, and rebuilds the
     * resource-pack delivery listener against the fresh config. Called by {@code /redstonestuff
     * reload}.
     *
     * <p>Never throws on a malformed config: {@link RedstoneStuffConfig#from(org.bukkit.configuration.ConfigurationSection,
     * java.util.logging.Logger)} degrades invalid values to safe defaults and logs a WARNING
     * rather than throwing, and nothing here wraps that call in anything that could turn a bad
     * value into an exception.
     */
    public void reloadRedstoneStuffState() {
        reloadConfig();
        config = RedstoneStuffConfig.from(getConfig(), getLogger());
        applyRecipeRegistration();
        registerDeliveryListener();
    }

    /** The listener currently registered for resource-pack delivery, for the {@code pack} command. */
    public ResourcePackDeliveryListener getPackDeliveryListener() {
        return packDeliveryListener;
    }

    /** The current validated config snapshot, for callers (such as {@code /redstonestuff give})
     *  that need to consult item-level flags like {@link RedstoneStuffConfig#redstoneSwordEnabled()}. */
    public RedstoneStuffConfig getRedstoneStuffConfig() {
        return config;
    }

    private void applyRecipeRegistration() {
        if (config.redstoneSwordEnabled() && config.redstoneSwordRecipeEnabled()) {
            RedstoneSwordRecipe.register(this);
        } else {
            RedstoneSwordRecipe.unregister(this);
        }
    }

    /**
     * (Re)builds the resource-pack delivery listener against the current {@link #config} and
     * registers it, unregistering any previously-registered listener from this plugin first. A
     * fresh listener is built each call, rather than mutated in place, because {@link
     * ResourcePackDeliveryListener}'s config is a {@code final} field set at construction.
     */
    private void registerDeliveryListener() {
        if (packDeliveryListener != null) {
            HandlerList.unregisterAll(packDeliveryListener);
        }
        packDeliveryListener =
                new ResourcePackDeliveryListener(config, BedrockDetector.create(getLogger()), getLogger());
        getServer().getPluginManager().registerEvents(packDeliveryListener, this);
    }
}
