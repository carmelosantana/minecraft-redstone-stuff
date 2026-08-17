/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.xpfarm.redstonestuff.charge.ChargeSettings;

/**
 * Validated, immutable view over {@code config.yml}.
 *
 * <p>Build one with {@link #from(ConfigurationSection, Logger)}. The factory takes the narrowest
 * Bukkit type that carries the data it needs -- a {@link ConfigurationSection}, which
 * {@code YamlConfiguration} implements -- specifically so it can be constructed in a plain JUnit
 * test from a YAML string with no server running. Do not widen the parameter to
 * {@code JavaPlugin} or {@code FileConfiguration}; that would break that testability for no gain,
 * since every value this class needs is reachable through {@link ConfigurationSection}.
 *
 * <h2>Resolution order for {@code resource-pack.url} / {@code resource-pack.sha1}</h2>
 *
 * <p>A non-empty value in {@code config.yml} always wins -- an explicit operator override. An
 * empty value falls back to {@link PackDefaults}, the URL/SHA-1 the plugin's own release baked
 * into itself (see that class). Only if the winning value is <em>still</em> empty -- a local dev
 * build with no {@code -Dredstone.pack.sha1} -- does this mean "not configured", exactly as it did
 * before built-in defaults existed. This is what lets a plugin upgrade ship its own matching pack
 * with zero operator action, while still letting an operator who has deliberately pinned a
 * different pack keep it.
 *
 * <p><b>{@code url} and {@code sha1} are resolved independently, which creates one dangerous
 * combination:</b> an operator who sets only one of the two keys in {@code config.yml} gets that
 * key's custom value paired with the built-in default for the other -- two individually
 * well-formed values that almost certainly belong to two different packs. Validation alone cannot
 * catch this, since neither value is malformed on its own; it is caught as a dedicated rule (see
 * {@link #from(ConfigurationSection, Logger)}) that disables pack delivery and warns rather than
 * letting the client discover the mismatch itself via a failed hash check.
 *
 * <h2>Validation philosophy</h2>
 *
 * <p>This class never throws for a bad config value and never prevents the plugin from enabling.
 * An empty resolved {@code url}/{@code sha1} is the "not configured, and no built-in default
 * either" state and logs at INFO. Any other invalid value logs a WARNING naming the key and the
 * reason, and disables {@link #packDeliveryEnabled()}. See {@link #from(ConfigurationSection,
 * Logger)} for the specific rules.
 */
public record RedstoneStuffConfig(
        boolean resourcePackEnabled,
        String resourcePackUrl,
        String resourcePackSha1,
        boolean resourcePackRequired,
        String resourcePackPrompt,
        boolean geyserInstallAssets,
        boolean redstoneSwordEnabled,
        boolean redstoneSwordRecipeEnabled,
        boolean packDeliveryEnabled,
        ChargeSettings charge) {

    /**
     * Re-derives {@link #packDeliveryEnabled()} so it can never contradict the other components.
     *
     * <p>The canonical constructor of a {@code public record} cannot be made private -- Java
     * rejects a canonical constructor weaker than the record itself -- and this type must stay
     * public because the plugin main class and the delivery listener live in sibling packages. So
     * the invariant is enforced here instead of by hiding the constructor: whatever a caller
     * passes for {@code packDeliveryEnabled}, it is recomputed from the values that actually
     * govern it. A hand-built instance claiming delivery is enabled alongside a malformed URL is
     * therefore not merely discouraged, it is unrepresentable.
     *
     * <p>Only {@code packDeliveryEnabled} is recomputed. Every other component -- {@link #charge()}
     * included -- is stored exactly as passed: {@code charge} is validated by {@link
     * ChargeSettings#from(ConfigurationSection, Logger)} and has no bearing on pack delivery, so
     * there is nothing here for it to contradict.
     *
     * <p>This stays silent by design. {@link #from(ConfigurationSection, Logger)} owns the
     * operator-facing INFO and WARNING messages; duplicating them here would log twice for every
     * config load, and this class must never throw for a bad value.
     */
    public RedstoneStuffConfig {
        packDeliveryEnabled = resourcePackEnabled
                && isUrlAcceptable(resourcePackUrl)
                && isSha1Acceptable(resourcePackSha1);
    }

    /** Scheme-and-syntax half of rule 1, without the logging. See {@link #validateUrl}. */
    private static boolean isUrlAcceptable(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) {
            return false;
        }
        try {
            String scheme = new URI(rawUrl).getScheme();
            return scheme != null && scheme.equalsIgnoreCase("https");
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** Shape half of rule 2, without the logging. See {@link #validateSha1}. */
    private static boolean isSha1Acceptable(String rawSha1) {
        return rawSha1 != null && SHA1_LOWERCASE.matcher(rawSha1).matches();
    }

    /** Exactly 40 lowercase hex characters -- the only shape accepted without a warning. */
    private static final Pattern SHA1_LOWERCASE = Pattern.compile("^[a-f0-9]{40}$");

    /** Same length and charset as {@link #SHA1_LOWERCASE} but case-insensitive, to detect the
     *  specific "right hash, wrong case" mistake and explain it rather than just saying "invalid". */
    private static final Pattern SHA1_ANY_CASE = Pattern.compile("^[a-fA-F0-9]{40}$");

    private static final String DEFAULT_PROMPT = "Redstone Stuff adds custom item textures.";

    /**
     * Convenience overload that loads {@link PackDefaults} from the classpath. This is what the
     * plugin's own main class calls; use {@link #from(ConfigurationSection, Logger, PackDefaults)}
     * in tests that need to control the built-in fallback without depending on Maven's resource
     * filtering having run.
     */
    public static RedstoneStuffConfig from(ConfigurationSection config, Logger logger) {
        return from(config, logger, PackDefaults.load(logger));
    }

    /**
     * Reads and validates every key documented in the shipped {@code config.yml}, resolves
     * {@code resource-pack.url}/{@code .sha1} against {@code defaults} (see the class javadoc for
     * the resolution order), logs the result, and returns an immutable snapshot. Missing keys fall
     * back to the same defaults the shipped file uses; missing sections behave exactly like missing
     * keys, since {@link ConfigurationSection#getBoolean(String, boolean)} and {@link
     * ConfigurationSection#getString(String, String)} resolve dotted paths through absent nested
     * sections without throwing.
     *
     * @param config the root section to read {@code resource-pack.*}, {@code geyser.*}, and
     *     {@code items.*} keys from -- typically a plugin's {@code FileConfiguration}, or a
     *     {@code YamlConfiguration} loaded directly from a string in tests
     * @param logger where INFO (unconfigured) and WARNING (invalid or stale) messages are written
     * @param defaults the plugin's built-in fallback URL/SHA-1, used only where {@code config}
     *     leaves the corresponding value empty
     */
    public static RedstoneStuffConfig from(
            ConfigurationSection config, Logger logger, PackDefaults defaults) {
        Objects.requireNonNull(config, "config must not be null");
        Objects.requireNonNull(logger, "logger must not be null");
        Objects.requireNonNull(defaults, "defaults must not be null");

        boolean resourcePackEnabled = config.getBoolean("resource-pack.enabled", true);
        String configUrl = config.getString("resource-pack.url", "");
        String configSha1 = config.getString("resource-pack.sha1", "");
        boolean resourcePackRequired = config.getBoolean("resource-pack.required", false);
        String resourcePackPrompt = config.getString("resource-pack.prompt", DEFAULT_PROMPT);
        boolean geyserInstallAssets = config.getBoolean("geyser.install-assets", true);
        boolean redstoneSwordEnabled = config.getBoolean("items.redstone-sword.enabled", true);
        boolean redstoneSwordRecipeEnabled = config.getBoolean("items.redstone-sword.recipe", true);
        ChargeSettings charge = ChargeSettings.from(config, logger);

        boolean urlOverridden = configUrl != null && !configUrl.isEmpty();
        boolean sha1Overridden = configSha1 != null && !configSha1.isEmpty();

        warnIfOverrideLooksStale(sha1Overridden, configSha1, defaults.sha1(), logger);

        boolean partialOverride =
                warnIfPartialOverride(urlOverridden, sha1Overridden, defaults, logger);

        // A partial override is refused outright: clearing the non-overridden side to "" (rather
        // than letting it fall back to a built-in default that almost certainly belongs to a
        // different pack) forces both the packDeliveryEnabled computed below and the canonical
        // constructor's own invariant recomputation to agree that delivery must stay disabled --
        // an empty value can never pass isUrlAcceptable/isSha1Acceptable, so there is no way for
        // the constructor to silently re-enable what this method just refused.
        String resourcePackUrl;
        String resourcePackSha1;
        if (partialOverride) {
            resourcePackUrl = urlOverridden ? configUrl : "";
            resourcePackSha1 = sha1Overridden ? configSha1 : "";
        } else {
            resourcePackUrl = urlOverridden ? configUrl : defaults.url();
            resourcePackSha1 = sha1Overridden ? configSha1 : defaults.sha1();
        }

        boolean urlEmpty = resourcePackUrl == null || resourcePackUrl.isEmpty();
        boolean sha1Empty = resourcePackSha1 == null || resourcePackSha1.isEmpty();

        boolean urlValid = !urlEmpty && validateUrl(resourcePackUrl, logger);
        boolean sha1Valid = !sha1Empty && validateSha1(resourcePackSha1, logger);

        // The partial-override warning above already explains why delivery is disabled; do not
        // also log the unrelated "not configured" INFO message for the side we just cleared.
        if (!partialOverride) {
            logUnconfigured(urlEmpty, sha1Empty, logger);
        }

        boolean packDeliveryEnabled = resourcePackEnabled && urlValid && sha1Valid;

        return new RedstoneStuffConfig(
                resourcePackEnabled,
                resourcePackUrl,
                resourcePackSha1,
                resourcePackRequired,
                resourcePackPrompt,
                geyserInstallAssets,
                redstoneSwordEnabled,
                redstoneSwordRecipeEnabled,
                packDeliveryEnabled,
                charge);
    }

    /**
     * An operator override is never replaced -- it always wins over the built-in default, even
     * when it looks stale. But a {@code config.yml} {@code sha1} that differs from this plugin
     * version's built-in hash is exactly the shape of a server that was upgraded from an earlier
     * release and never cleared its old pin, so it gets a WARNING naming the actionable fix rather
     * than silent use. Only compares when a built-in default actually exists (a local dev build's
     * empty default is not "stale", it is simply absent).
     */
    private static void warnIfOverrideLooksStale(
            boolean sha1Overridden, String configSha1, String defaultSha1, Logger logger) {
        if (sha1Overridden
                && defaultSha1 != null
                && !defaultSha1.isEmpty()
                && !configSha1.equals(defaultSha1)) {
            logger.warning("resource-pack.sha1 in config.yml ('" + configSha1 + "') differs from "
                    + "this plugin version's built-in pack hash ('" + defaultSha1 + "'); the "
                    + "configured value may be stale for this version. It still wins -- an explicit "
                    + "operator setting is never overridden -- but if it was left over from an "
                    + "earlier release, clearing both resource-pack.url and resource-pack.sha1 in "
                    + "config.yml adopts this version's built-in pack automatically.");
        }
    }

    /**
     * The partial-override rule (applied before the empty/invalid checks below, i.e. before what
     * this class's other javadoc calls Rule 1-3): {@code url} and {@code sha1} are resolved
     * independently, each falling back to the built-in default only when
     * its own {@code config.yml} value is empty. If exactly one of the two is overridden in {@code
     * config.yml} and the other one's built-in default is non-empty, the resolved pair combines a
     * custom value with a built-in value from what is almost certainly a <em>different</em> pack.
     * Both halves are individually well-formed, so ordinary validation would pass, {@code
     * packDeliveryEnabled} would become {@code true}, and nothing would be logged -- until the
     * client downloads the pack, finds the hash does not match, and throws, disconnecting the
     * player when {@code resource-pack.required} is {@code true}. This is config.yml's own
     * documented "worst combination available." Caught here instead: log a WARNING naming both the
     * overridden key and the one that fell back, and refuse the combination (the caller clears the
     * non-overridden side to {@code ""}, which disables delivery). When the built-in default for
     * the missing side is itself empty (a local dev build with no {@code -Dredstone.pack.sha1}),
     * this is not a partial override -- it is the ordinary "not configured" path handled by {@link
     * #logUnconfigured}, which must keep logging at INFO, not WARNING.
     *
     * @return {@code true} if this was a partial override that must be refused
     */
    private static boolean warnIfPartialOverride(
            boolean urlOverridden, boolean sha1Overridden, PackDefaults defaults, Logger logger) {
        if (urlOverridden == sha1Overridden) {
            return false; // both or neither overridden -- not a partial override
        }
        String fallbackKey = urlOverridden ? "resource-pack.sha1" : "resource-pack.url";
        String fallbackValue = urlOverridden ? defaults.sha1() : defaults.url();
        if (fallbackValue == null || fallbackValue.isEmpty()) {
            return false; // no built-in default to mismatch against -- ordinary "not configured"
        }
        String overriddenKey = urlOverridden ? "resource-pack.url" : "resource-pack.sha1";
        logger.warning("config.yml sets " + overriddenKey + " but leaves " + fallbackKey + " empty; "
                + "the empty key falls back to this plugin version's built-in default, which "
                + "almost certainly belongs to a different resource pack than the one named by "
                + overriddenKey + ". Both values are individually well-formed, so they would pass "
                + "validation, but the client's hash check would fail and the download would throw "
                + "-- disconnecting the player when resource-pack.required is true. Set both "
                + "resource-pack.url and resource-pack.sha1 in config.yml to values from the same "
                + "pack, or leave both empty to use this version's built-in pack; pack delivery "
                + "disabled.");
        return true;
    }

    /**
     * Rule 3: an empty <em>resolved</em> {@code url} or {@code sha1} -- meaning both
     * {@code config.yml} and the built-in {@link PackDefaults} left it empty, e.g. a local dev
     * build with no {@code -Dredstone.pack.sha1} -- is the documented "not configured at all"
     * state, not an error. Log at INFO, never WARNING, so an operator who has not overridden
     * anything, on a build that also has no built-in pack, does not see a scary message on every
     * boot.
     */
    private static void logUnconfigured(boolean urlEmpty, boolean sha1Empty, Logger logger) {
        if (urlEmpty && sha1Empty) {
            logger.info("resource-pack.url and resource-pack.sha1 are not configured yet; "
                    + "pack delivery is disabled until both are set.");
        } else if (urlEmpty) {
            logger.info("resource-pack.url is not configured yet; pack delivery is disabled until it is set.");
        } else if (sha1Empty) {
            logger.info("resource-pack.sha1 is not configured yet; pack delivery is disabled until it is set.");
        }
    }

    /**
     * Rule 1: {@code url} must parse as a {@link URI} with scheme {@code https}. {@code http} is
     * refused with a dedicated message rather than folded into the generic "wrong scheme" case,
     * because it is the one wrong value an operator is likely to type on purpose.
     */
    private static boolean validateUrl(String rawUrl, Logger logger) {
        URI uri;
        try {
            uri = new URI(rawUrl);
        } catch (URISyntaxException e) {
            logger.warning("resource-pack.url '" + rawUrl + "' is not a valid URI (" + e.getMessage()
                    + "); pack delivery disabled.");
            return false;
        }

        String scheme = uri.getScheme();
        if (scheme != null && scheme.equalsIgnoreCase("http")) {
            logger.warning("resource-pack.url '" + rawUrl + "' uses http, which is refused: the JDK "
                    + "will not follow a redirect that changes scheme (JDK-4620571), and virtually "
                    + "every host upgrades http to https, so an http pack URL would fail at the "
                    + "client with no server-side signal. Use an https URL instead; pack delivery "
                    + "disabled.");
            return false;
        }
        if (scheme == null || !scheme.equalsIgnoreCase("https")) {
            logger.warning("resource-pack.url '" + rawUrl + "' must use the https scheme (found '"
                    + (scheme == null ? "none" : scheme) + "'); pack delivery disabled.");
            return false;
        }
        return true;
    }

    /**
     * Rule 2: {@code sha1} must match {@code ^[a-f0-9]{40}$} exactly. Uppercase hex of the correct
     * length is refused rather than silently lowercased and gets its own message: the server-side
     * validity gate is strict, and a hash the client cannot parse silently degrades to "no hash",
     * which means the pack re-downloads on every join with no integrity check.
     */
    private static boolean validateSha1(String rawSha1, Logger logger) {
        if (SHA1_LOWERCASE.matcher(rawSha1).matches()) {
            return true;
        }
        if (SHA1_ANY_CASE.matcher(rawSha1).matches()) {
            logger.warning("resource-pack.sha1 '" + rawSha1 + "' contains uppercase hex characters, "
                    + "which is refused rather than silently lowercased: the server-side validity "
                    + "gate is strict, and a hash the client cannot parse silently degrades to \"no "
                    + "hash\", which means the pack re-downloads on every join with no integrity "
                    + "check. Use 40 lowercase hex characters; pack delivery disabled.");
        } else {
            logger.warning("resource-pack.sha1 '" + rawSha1 + "' must be exactly 40 lowercase hex "
                    + "characters; pack delivery disabled.");
        }
        return false;
    }
}
