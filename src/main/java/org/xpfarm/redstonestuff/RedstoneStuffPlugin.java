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
import org.xpfarm.redstonestuff.charge.RedstoneSwordCombatListener;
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
    private RedstoneSwordCombatListener combatListener;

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
        registerCombatListener();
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
     * Re-reads {@code config.yml}, re-applies crafting-recipe registration, and rebuilds both the
     * resource-pack delivery listener and the charge/combat listener against the fresh config.
     * Called by {@code /redstonestuff reload}.
     *
     * <p>Rebuilding the combat listener discards its in-memory charge state, so every player's
     * accumulated charge resets to zero on a reload. That is a consequence of the rebuild rather
     * than a designed behaviour, and it is harmless: charge belongs to the fight, is already
     * discarded after {@code idle-reset-seconds} of inactivity, and is nowhere persisted.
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
        registerCombatListener();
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

    /**
     * (Re)builds the combat listener against the current config and registers it, unregistering any
     * previous instance first.
     *
     * <p>Rebuilt rather than mutated because {@link RedstoneSwordCombatListener} takes its settings
     * as a {@code final} field and derives its {@code ChargeTracker} from them. Unregistering first
     * matters: without it, {@code /redstonestuff reload} leaves both instances listening and one
     * swing produces two arcs. The unregister happens unconditionally, before the flag check below,
     * so flipping {@code items.redstone-sword.enabled} from {@code true} to {@code false} and
     * reloading really does stop the mechanic rather than leaving the old listener attached.
     *
     * <h2>Two flags gate the charge mechanic, and both must be true</h2>
     *
     * <p>{@link RedstoneStuffConfig#redstoneSwordEnabled()} ({@code items.redstone-sword.enabled})
     * is checked here; {@code items.redstone-sword.charge.enabled} is checked by the handler itself
     * via {@link org.xpfarm.redstonestuff.charge.ChargeSettings#enabled()}. The effective condition
     * is therefore the conjunction: the mechanic runs only when both are true.
     *
     * <p>The item-level flag is included deliberately, and it governs more than acquisition. It also
     * unregisters the recipe (see {@link #applyRecipeRegistration()}) and makes {@code
     * /redstonestuff give} refuse, so an operator who sets it to {@code false} has every reason to
     * read it as the item's master switch. If the charge mechanic ignored it, every sword already in
     * a chest would keep charging and keep arcing after the operator believed they had switched the
     * item off -- and the reason an operator reaches for that switch is usually that the arc is
     * doing something they want stopped. Failing the other way (the mechanic keeps running) is the
     * more harmful direction, so the flag is honoured here.
     *
     * <p>Registration is skipped entirely rather than left to a per-event early-out, matching {@link
     * #applyRecipeRegistration()}, which gates the recipe on the same pair of flags.
     */
    private void registerCombatListener() {
        if (combatListener != null) {
            HandlerList.unregisterAll(combatListener);
            combatListener = null;
        }
        if (!config.redstoneSwordEnabled()) {
            return;
        }
        // The arc's damage is applied one tick after the hit, outside the damage event; see the
        // listener's handler Javadoc.
        combatListener = new RedstoneSwordCombatListener(
                config.charge(), task -> getServer().getScheduler().runTask(this, task));
        getServer().getPluginManager().registerEvents(combatListener, this);
    }
}
