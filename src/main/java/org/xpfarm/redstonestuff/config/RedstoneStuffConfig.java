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
 * <h2>Validation philosophy</h2>
 *
 * <p>This class never throws for a bad config value and never prevents the plugin from enabling.
 * An empty {@code url}/{@code sha1} is the shipped "not configured yet" state and logs at INFO.
 * Any other invalid value logs a WARNING naming the key and the reason, and disables
 * {@link #packDeliveryEnabled()}. See {@link #from(ConfigurationSection, Logger)} for the specific
 * rules.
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
        boolean packDeliveryEnabled) {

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
     * Reads and validates every key documented in the shipped {@code config.yml}, logs the result,
     * and returns an immutable snapshot. Missing keys fall back to the same defaults the shipped
     * file uses; missing sections behave exactly like missing keys, since {@link
     * ConfigurationSection#getBoolean(String, boolean)} and {@link ConfigurationSection#getString(String,
     * String)} resolve dotted paths through absent nested sections without throwing.
     *
     * @param config the root section to read {@code resource-pack.*}, {@code geyser.*}, and
     *     {@code items.*} keys from -- typically a plugin's {@code FileConfiguration}, or a
     *     {@code YamlConfiguration} loaded directly from a string in tests
     * @param logger where INFO (unconfigured) and WARNING (invalid) messages are written
     */
    public static RedstoneStuffConfig from(ConfigurationSection config, Logger logger) {
        Objects.requireNonNull(config, "config must not be null");
        Objects.requireNonNull(logger, "logger must not be null");

        boolean resourcePackEnabled = config.getBoolean("resource-pack.enabled", true);
        String resourcePackUrl = config.getString("resource-pack.url", "");
        String resourcePackSha1 = config.getString("resource-pack.sha1", "");
        boolean resourcePackRequired = config.getBoolean("resource-pack.required", false);
        String resourcePackPrompt = config.getString("resource-pack.prompt", DEFAULT_PROMPT);
        boolean geyserInstallAssets = config.getBoolean("geyser.install-assets", true);
        boolean redstoneSwordEnabled = config.getBoolean("items.redstone-sword.enabled", true);
        boolean redstoneSwordRecipeEnabled = config.getBoolean("items.redstone-sword.recipe", true);

        boolean urlEmpty = resourcePackUrl == null || resourcePackUrl.isEmpty();
        boolean sha1Empty = resourcePackSha1 == null || resourcePackSha1.isEmpty();

        boolean urlValid = !urlEmpty && validateUrl(resourcePackUrl, logger);
        boolean sha1Valid = !sha1Empty && validateSha1(resourcePackSha1, logger);

        logUnconfigured(urlEmpty, sha1Empty, logger);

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
                packDeliveryEnabled);
    }

    /**
     * Rule 3: an empty {@code url} or {@code sha1} is the documented "not configured yet" state,
     * not an error -- log at INFO, never WARNING, so an operator who has not configured a pack yet
     * does not see a scary message on every boot.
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
