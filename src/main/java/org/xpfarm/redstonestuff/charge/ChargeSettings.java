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

import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Validated view of the {@code items.redstone-sword.charge} config subtree.
 *
 * <p>Follows the same discipline as {@code RedstoneStuffConfig}: never throws, never blocks the
 * plugin enabling, and an invalid value logs a WARNING naming the key and falls back to that key's
 * default. One bad value never discards its valid neighbours.
 *
 * <h2>Deliberately unenforced</h2>
 *
 * <p>Two things are checked by nobody, on purpose:
 *
 * <ul>
 *   <li><b>Wrong-typed values are not distinguished from absent ones.</b>
 *       {@link ConfigurationSection#getInt(String, int)} and its {@code getDouble}/{@code
 *       getBoolean} siblings return the supplied default for any value that is not of the requested
 *       type, so {@code hits-to-charge: banana} silently becomes {@code 3} with no WARNING. Only
 *       values that arrive as numbers and fail a <em>range</em> check are reported. Detecting the
 *       type mistake would mean reading each key as a raw {@code Object} and re-implementing
 *       Bukkit's coercion, which buys one extra log line at the cost of owning that coercion
 *       forever.
 *   <li><b>There is no upper bound on any value.</b> {@code radius: 5000} or {@code damage: 1e9} is
 *       accepted as written. Only the lower bounds are enforced, because only they can make a
 *       downstream collaborator misbehave rather than merely behave absurdly -- most importantly
 *       {@code arc.radius}, which {@code ArcTargetSelector} squares before comparing and therefore
 *       cannot tell apart from its negative twin.
 * </ul>
 *
 * <p>There is deliberately <b>no key controlling whether players can be arc targets</b>. Players
 * are never valid arc targets and that is not configurable.
 *
 * @param enabled whether the charge mechanic runs at all; when false the sword stays cosmetic
 * @param hitsToCharge charge level after which the next hit discharges
 * @param idleResetMillis inactivity before charge resets, stored in millis to match
 *     {@link ChargeTracker}'s parameter and avoid a unit conversion at the call site
 * @param maxTargets arc target cap; {@code 0} legally means feedback without arc damage
 * @param radius arc reach in blocks
 * @param arcDamage damage applied to each arced target
 */
public record ChargeSettings(
        boolean enabled,
        int hitsToCharge,
        long idleResetMillis,
        int maxTargets,
        double radius,
        double arcDamage) {

    private static final ChargeSettings DEFAULTS =
            new ChargeSettings(true, 3, 8_000L, 3, 5.0, 4.0);

    private static final String BASE = "items.redstone-sword.charge.";

    /** The shipped defaults, matching the comments in {@code config.yml}. */
    public static ChargeSettings defaults() {
        return DEFAULTS;
    }

    /**
     * Reads and validates the subtree from the plugin's root config section.
     *
     * <p>Never throws for a bad config <em>value</em>. A null {@code root} or {@code logger} is a
     * different thing -- a wiring mistake in the plugin's own code, not an operator's typo -- and
     * fails fast with {@link NullPointerException}.
     *
     * @param root the root section, typically the plugin's {@code FileConfiguration}; must not be
     *     null. An absent {@code charge} subtree is not an error: dotted paths resolve through
     *     missing sections, so every key simply takes its default.
     * @param logger where WARNINGs about invalid values are written; must not be null
     */
    public static ChargeSettings from(ConfigurationSection root, Logger logger) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(logger, "logger");

        boolean enabled = root.getBoolean(BASE + "enabled", DEFAULTS.enabled());

        int hitsToCharge = atLeast(
                root.getInt(BASE + "hits-to-charge", DEFAULTS.hitsToCharge()),
                1, DEFAULTS.hitsToCharge(), BASE + "hits-to-charge", "at least 1", logger);

        int idleSeconds = atLeast(
                root.getInt(BASE + "idle-reset-seconds", (int) (DEFAULTS.idleResetMillis() / 1000L)),
                1, (int) (DEFAULTS.idleResetMillis() / 1000L), BASE + "idle-reset-seconds",
                "greater than 0", logger);

        int maxTargets = atLeast(
                root.getInt(BASE + "arc.max-targets", DEFAULTS.maxTargets()),
                0, DEFAULTS.maxTargets(), BASE + "arc.max-targets",
                "0 or more (0 means feedback with no arc damage)", logger);

        double radius = atLeastExclusive(
                root.getDouble(BASE + "arc.radius", DEFAULTS.radius()),
                0.0, DEFAULTS.radius(), BASE + "arc.radius", "greater than 0", logger);

        double arcDamage = atLeastInclusive(
                root.getDouble(BASE + "arc.damage", DEFAULTS.arcDamage()),
                0.0, DEFAULTS.arcDamage(), BASE + "arc.damage", "0 or more", logger);

        return new ChargeSettings(
                enabled, hitsToCharge, idleSeconds * 1000L, maxTargets, radius, arcDamage);
    }

    private static int atLeast(
            int value, int minimum, int fallback, String key, String requirement, Logger logger) {
        if (value < minimum) {
            warn(key, value, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    private static double atLeastExclusive(
            double value, double bound, double fallback, String key, String requirement,
            Logger logger) {
        if (!(value > bound)) {
            warn(key, value, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    private static double atLeastInclusive(
            double value, double bound, double fallback, String key, String requirement,
            Logger logger) {
        if (!(value >= bound)) {
            warn(key, value, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    private static void warn(
            String key, Object value, String requirement, Object fallback, Logger logger) {
        logger.warning(key + " is " + value + " but must be " + requirement
                + "; falling back to " + fallback + ".");
    }
}
