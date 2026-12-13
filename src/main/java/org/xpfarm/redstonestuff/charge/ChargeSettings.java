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
 * <p>These things are checked by nobody, on purpose:
 *
 * <ul>
 *   <li><b>Wrong-typed values are not distinguished from absent ones.</b> {@link
 *       ConfigurationSection#getBoolean(String, boolean)} returns the supplied default for any value
 *       that is not a boolean, and the five numeric keys (which read the raw object, see {@link
 *       #wholeNumberAtLeast} and {@link #realNumberGreaterThan}) match that behaviour deliberately,
 *       so {@code hits-to-charge: banana} silently becomes {@code 3} with no WARNING. Only values
 *       that arrive as <em>numbers</em> and fail a range or well-formedness check are reported.
 *       Reporting the type mistake as well would mean re-implementing Bukkit's coercion to decide
 *       which strings are "meant" to be numbers, which buys one extra log line at the cost of owning
 *       that coercion forever.
 *   <li><b>{@code charge.enabled} is the one key whose silent default is the <em>opposite</em> of
 *       the operator's intent.</b> Everywhere else a wrong-typed value degrades to a harmless
 *       shipped default, but {@code getBoolean} cannot tell a wrong type from an absent key, so
 *       {@code enabled: fasle}, {@code enabled: 'false'} (a quoted string, not a boolean) and
 *       {@code enabled: 0} all yield {@code enabled=true} with no WARNING -- the mechanic stays on
 *       for an operator who was trying to switch it off. ({@code false}, {@code off} and {@code no}
 *       are all resolved as booleans by YAML and do work.) This fails open rather than closed and is
 *       left that way for consistency with every other boolean key in {@code RedstoneStuffConfig},
 *       which has the same property; changing it here alone would make one key in the file behave
 *       unlike its neighbours.
 *   <li><b>There is no upper bound on any <em>finite</em> value, with three stated exceptions --
 *       {@code hits-to-charge}, {@code arc.radius} and {@code arc.max-targets}, described after
 *       this list. Do not "restore consistency" by deleting those bounds; the first stops an
 *       {@link OutOfMemoryError} on the main thread, the other two bound main-thread CPU.</b>
 *       {@code damage: 1e9} is accepted as written: absurd is the operator's visible choice, not a
 *       malfunction. Otherwise only the lower bounds are enforced,
 *       because only they can make a downstream collaborator misbehave rather than merely behave
 *       absurdly -- most importantly {@code
 *       arc.radius}, which {@code ArcTargetSelector} squares before comparing and therefore cannot
 *       tell apart from its negative twin. A <em>non-finite</em> value is a different question and
 *       <b>is</b> refused (see {@link #realNumberGreaterThan} and {@link #realNumberAtLeast}):
 *       {@code radius: .inf} is not a big number an operator chose, it is a value with no magnitude
 *       at all, and it makes {@code ArcTargetSelector}'s distance filter match every candidate while
 *       handing the world query that gathers candidates an infinite box. Well-formedness, not
 *       policy.
 * </ul>
 *
 * <p><b>{@code hits-to-charge} is the one key with an upper bound</b>, and it is that policy's own
 * stated exception rather than a reversal of it: it is bounded because it can make a downstream
 * collaborator <em>misbehave</em>, not merely behave absurdly. {@code ChargeFeedback} renders one
 * meter character per hit, so {@code hits-to-charge: 2000000000} makes the <em>first</em> sword hit
 * build a two-billion-character action bar and throw {@link OutOfMemoryError} out of the damage event
 * on the main thread. The meter is what actually binds: {@code 4 * level} would also overflow, but
 * only above {@code level > 536870911}, and {@code ChargeTracker} caps {@code level} at
 * {@code hitsToCharge} -- so the heap gives out on hit one, long before the multiplication could.
 * Do not relax this bound on the reasoning that the overflow needs 536 million; what limits it is
 * what an action bar can render and what the meter costs to build.
 *
 * <p>The bound is {@value #MAX_HITS_TO_CHARGE}, and it follows from the presentation rather than from
 * taste: an action bar cannot usefully display anywhere near that many characters, so past that point
 * the feedback cannot render no matter what the rest of the mechanic does. Over the bound is treated
 * like every other invalid value -- a WARNING naming the key, and the shipped default.
 *
 * <p><b>{@code arc.radius} (at most {@value #MAX_RADIUS}) and {@code arc.max-targets} (at most
 * {@value #MAX_ARC_TARGETS}) are bounded for CPU, not taste.</b> Every discharge runs a world query
 * over a cube of side {@code 2 * radius}, whose cost grows with the cube's volume and the entities in
 * it, and damages up to {@code max-targets} entities, each of which fires a nested damage event
 * through every plugin's listeners on the main thread. Unbounded, {@code radius: 5000} turns one
 * sword hit into a scan of every loaded entity, and a large target cap into thousands of damage
 * events in one tick. Over a bound is treated like every other invalid value: a WARNING naming the
 * key, and the shipped default.
 *
 * <p>There is deliberately <b>no key controlling whether players can be arc targets</b>. Players
 * are never valid arc targets and that is not configurable.
 *
 * @param enabled whether the charge mechanic runs at all; when false the sword stays cosmetic
 * @param hitsToCharge charge level after which the next hit discharges; 1 to
 *     {@value #MAX_HITS_TO_CHARGE}, the only key with an upper bound
 * @param idleResetMillis inactivity before charge resets, stored in millis to match
 *     {@link ChargeTracker}'s parameter and avoid a unit conversion at the call site
 * @param maxTargets arc target cap, 0 to {@value #MAX_ARC_TARGETS}; {@code 0} legally means
 *     feedback without arc damage
 * @param radius arc reach in blocks, greater than 0 and at most {@value #MAX_RADIUS}
 * @param arcDamage damage applied to each arced target
 */
public record ChargeSettings(
        boolean enabled,
        int hitsToCharge,
        long idleResetMillis,
        int maxTargets,
        double radius,
        double arcDamage) {

    /**
     * The shipped {@code idle-reset-seconds} default, in the unit the operator actually writes.
     *
     * <p>The millis default is derived from this rather than the reverse. Dividing a millis constant
     * back into seconds at the read sites -- {@code (int) (DEFAULTS.idleResetMillis() / 1000L)} --
     * would floor silently, so a future millis default of {@code 8_500L} would make the absent-key
     * path yield {@code 8_000} while {@link #defaults()} reported {@code 8_500}, and {@code
     * from(emptyConfig, log)} would quietly stop equalling {@link #defaults()}.
     */
    private static final int DEFAULT_IDLE_SECONDS = 8;

    /**
     * The only upper bound in this record, and the reasoning is in the class Javadoc: the action-bar
     * meter is one character per hit, so beyond this the feedback cannot render regardless, while a
     * genuinely large value hands {@code ChargeFeedback} an {@link OutOfMemoryError} on the main
     * thread.
     */
    private static final int MAX_HITS_TO_CHARGE = 64;

    /** Upper bound on {@code arc.radius}, in blocks; bounds the per-discharge world query. */
    static final double MAX_RADIUS = 16.0;

    /** Upper bound on {@code arc.max-targets}; bounds nested damage events per discharge. */
    static final int MAX_ARC_TARGETS = 16;

    private static final ChargeSettings DEFAULTS =
            new ChargeSettings(true, 3, DEFAULT_IDLE_SECONDS * 1000L, 3, 5.0, 4.0);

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

        int hitsToCharge = wholeNumberInRange(
                root, BASE + "hits-to-charge", 1, MAX_HITS_TO_CHARGE, DEFAULTS.hitsToCharge(), "",
                logger);

        int idleSeconds = wholeNumberAtLeast(
                root, BASE + "idle-reset-seconds", 1, DEFAULT_IDLE_SECONDS, "", logger);

        int maxTargets = wholeNumberInRange(
                root, BASE + "arc.max-targets", 0, MAX_ARC_TARGETS, DEFAULTS.maxTargets(),
                " (0 means feedback with no arc damage)", logger);

        double radius = realNumberGreaterThan(
                root, BASE + "arc.radius", 0.0, MAX_RADIUS, DEFAULTS.radius(),
                "a finite number greater than 0 and at most " + MAX_RADIUS, logger);

        double arcDamage = realNumberAtLeast(
                root, BASE + "arc.damage", 0.0, DEFAULTS.arcDamage(),
                "a finite number of 0 or more", logger);

        return new ChargeSettings(
                enabled, hitsToCharge, idleSeconds * 1000L, maxTargets, radius, arcDamage);
    }

    /**
     * Reads an int key with an inclusive lower bound, reporting the value the operator actually
     * wrote.
     *
     * <p>This deliberately does not use {@link ConfigurationSection#getInt(String, int)}. That method
     * funnels every {@code Number} through {@code Number#intValue()}, which truncates a fraction and
     * <em>wraps</em> an out-of-range magnitude, so the range check downstream only ever saw a number
     * the operator never typed. Two distinct bugs followed: {@code idle-reset-seconds: 4294967300}
     * (which is {@code 2^32 + 4}) wrapped to {@code 4}, passed every check, and became four seconds
     * instead of ~4.3 billion with nothing logged; and {@code 9000000000000000000} was refused with a
     * WARNING saying it "is -494665728", sending the operator hunting through a file that contains no
     * such number.
     *
     * <p>So the raw object is read instead and the operator's own value is both what gets checked and
     * what the WARNING names. An out-of-{@code int}-range magnitude and a fractional value are
     * refused rather than coerced, because a silently coerced value is worse than a documented
     * fallback: the fallback is at least a number the operator can find in the shipped
     * {@code config.yml}.
     *
     * @param note appended to the requirement in the WARNING; {@code ""} for no note
     */
    private static int wholeNumberAtLeast(
            ConfigurationSection root, String key, int minimum, int fallback, String note,
            Logger logger) {
        return wholeNumberInRange(root, key, minimum, Integer.MAX_VALUE, fallback, note, logger);
    }

    /**
     * Reads an int key with both bounds inclusive. Same raw read and same reporting as
     * {@link #wholeNumberAtLeast}, which is this method with {@code maximum} at
     * {@link Integer#MAX_VALUE} -- the representable limit, which is not a policy bound, so a key
     * that passes it is unbounded above in the sense the class Javadoc means.
     *
     * <p>Only {@code hits-to-charge} passes anything smaller (see the class Javadoc for why that key
     * earns a bound and the others do not).
     */
    private static int wholeNumberInRange(
            ConfigurationSection root, String key, int minimum, int maximum, int fallback,
            String note, Logger logger) {
        Object raw = raw(root, key);
        if (raw == null) {
            return fallback; // absent, or nested under a scalar: the default, silently
        }
        if (!(raw instanceof Number number)) {
            return fallback; // wrong type: indistinguishable from absent, by documented policy
        }

        // doubleValue() is exact for every int-range integer and, unlike intValue(), does not
        // wrap: an out-of-range magnitude stays out of range here, and an unrepresentably large
        // one (a BigInteger) becomes infinite rather than some plausible-looking small int.
        double written = number.doubleValue();
        if (!Double.isFinite(written)
                || written != Math.floor(written)
                || written < minimum
                || written > maximum) {
            warn(key, raw, "a whole number from " + minimum + " to " + maximum + note,
                    fallback, logger);
            return fallback;
        }
        return (int) written;
    }

    /**
     * Reads a double key with an exclusive lower bound, also rejecting non-finite values, and
     * reporting the value the operator actually wrote.
     *
     * <p>Like {@link #wholeNumberAtLeast} this reads the raw object rather than calling {@link
     * ConfigurationSection#getDouble(String, double)}, for the same reason: {@code getDouble}
     * funnels every {@code Number} through {@code doubleValue()}, so an integer literal too large
     * for a {@code double} -- YAML resolves a 400-digit literal to a {@link java.math.BigInteger} --
     * arrives as {@code Infinity}, and the WARNING then names a value the operator's file does not
     * contain. Reading the raw object quotes their digits back to them. Behaviour is otherwise
     * identical: {@code getDouble} also returns the default for any non-{@code Number}, which is the
     * documented wrong-type policy.
     *
     * <p>This does <b>not</b> fix every misleading message, and the limit is worth stating rather
     * than implying: a <em>float</em> literal that overflows, {@code radius: 1.0e+400}, is resolved
     * by SnakeYAML itself into {@code Double.POSITIVE_INFINITY} before Bukkit ever sees it, so the
     * raw object <em>is</em> {@code Infinity} and there is no operator text left to quote. Same for
     * {@code .nan}, whose raw object prints {@code NaN}. Recovering those would mean holding the
     * original scalar text, which Bukkit does not keep.
     *
     * <p>Both halves of the bound check are load-bearing and neither is a tidier way of writing the
     * other. {@link Double#isFinite} rejects the two infinities, which no comparison against a
     * bound can catch -- {@code Infinity > 0} is simply true, and an infinite {@code arc.radius}
     * would reach {@code ArcTargetSelector}, whose distance filter would then match every candidate.
     * The negated comparison {@code !(value > bound)} rather than {@code value <= bound} is what
     * catches {@code NaN}: every comparison involving {@code NaN} evaluates to {@code false}, so
     * {@code value <= bound} would wave it straight through. It is kept in the negated form because
     * that form is correct <em>independently</em> of the {@code isFinite} guard; "simplifying" it to
     * {@code value <= bound} would look safe only for as long as the guard in front of it survives.
     */
    private static double realNumberGreaterThan(
            ConfigurationSection root, String key, double bound, double maximum, double fallback,
            String requirement, Logger logger) {
        Object raw = raw(root, key);
        if (!(raw instanceof Number number)) {
            return fallback; // absent, nested under a scalar, or wrong-typed: silently the default
        }

        double value = number.doubleValue();
        if (!Double.isFinite(value) || !(value > bound) || value > maximum) {
            warn(key, raw, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    /**
     * Inclusive lower bound. Same raw read, same two-part condition and same reasoning as
     * {@link #realNumberGreaterThan}.
     */
    private static double realNumberAtLeast(
            ConfigurationSection root, String key, double bound, double fallback,
            String requirement, Logger logger) {
        Object raw = raw(root, key);
        if (!(raw instanceof Number number)) {
            return fallback;
        }

        double value = number.doubleValue();
        if (!Double.isFinite(value) || !(value >= bound)) {
            warn(key, raw, requirement, fallback, logger);
            return fallback;
        }
        return value;
    }

    /**
     * Reads the raw object at a key, deliberately through the <em>two</em>-argument {@link
     * ConfigurationSection#get(String, Object)}.
     *
     * <p>The one-argument {@code get(String)} is not an equivalent shorthand: it is defined as
     * {@code get(path, getDefault(path))}, and {@code getDefault} resolves an absent path through
     * the root {@link org.bukkit.configuration.Configuration}'s <em>defaults</em>. At runtime that
     * defaults Configuration is the JAR's bundled {@code config.yml}, because {@code
     * JavaPlugin.reloadConfig()} calls {@code setDefaults(loadConfiguration(getResource(
     * "config.yml")))}. So {@code get(key)} would take the absent-key value from the shipped YAML
     * while {@code getBoolean(path, def)} -- which passes the supplied default -- takes it from
     * {@link #DEFAULTS}: two sources of truth for one set of defaults.
     *
     * <p>That split is not hypothetical. {@code saveDefaultConfig()} writes the file only when it is
     * absent, so an operator upgrading from a version that predates a key keeps a {@code config.yml}
     * without it -- the common case -- and a maintainer who edited the shipped YAML without touching
     * {@link #DEFAULTS} would have some keys follow the YAML and the rest follow the constants, with
     * {@code from(emptyConfig, log)} quietly no longer equalling {@link #defaults()}. Passing {@code
     * null} as the default skips {@code getDefault} entirely and keeps {@link #DEFAULTS} the single
     * source. {@code ChargeSettingsTest} pins this with a config that actually has defaults set.
     *
     * <p>Reading the raw object cannot throw for any input. A missing key, and a key nested under a
     * scalar such as {@code charge: false}, both resolve to {@code null} -- the dotted path is
     * walked with {@code getConfigurationSection}, which returns {@code null} rather than throwing
     * for a non-section -- and anything that is not a {@code Number} (a string, a list, or the {@code
     * MemorySection} that a mapping written where a scalar was expected produces) never reaches the
     * message formatting.
     */
    private static Object raw(ConfigurationSection root, String key) {
        return root.get(key, null);
    }

    private static void warn(
            String key, Object value, String requirement, Object fallback, Logger logger) {
        logger.warning(key + " is " + value + " but must be " + requirement
                + "; falling back to " + fallback + ".");
    }
}
