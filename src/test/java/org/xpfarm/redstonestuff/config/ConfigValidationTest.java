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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.xpfarm.redstonestuff.charge.ChargeSettings;

/**
 * Unit tests for {@link RedstoneStuffConfig}. All configs are built with {@link
 * YamlConfiguration#loadConfiguration(java.io.Reader)} from an in-memory YAML string, exactly as
 * the class javadoc requires -- no server, no plugin instance.
 */
final class ConfigValidationTest {

    private static final String VALID_SHA1 = "da39a3ee5e6b4b0d3255bfef95601890afd80709";

    /** A minimal, always-unique-Logger-per-call handler that records emitted {@link LogRecord}s. */
    private static final class RecordingHandler extends Handler {
        final List<LogRecord> records = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {
            // no-op
        }

        @Override
        public void close() {
            // no-op
        }

        List<LogRecord> level(Level level) {
            return records.stream().filter(r -> r.getLevel().equals(level)).toList();
        }
    }

    private static final AtomicInteger LOGGER_SEQ = new AtomicInteger();

    /** A fresh, non-parent-propagating logger with a fresh recording handler attached. */
    private static RecordingHandler newLogger(Logger[] loggerOut) {
        Logger logger = Logger.getLogger(
                ConfigValidationTest.class.getName() + "." + LOGGER_SEQ.incrementAndGet());
        logger.setUseParentHandlers(false);
        RecordingHandler handler = new RecordingHandler();
        logger.addHandler(handler);
        loggerOut[0] = logger;
        return handler;
    }

    private static ConfigurationSection section(String yaml) {
        return YamlConfiguration.loadConfiguration(new StringReader(yaml));
    }

    @Test
    void fullyValidConfigEnablesPackDelivery() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  enabled: true
                  url: 'https://example.com/pack.zip'
                  sha1: '%s'
                  required: false
                  prompt: 'hi'
                geyser:
                  install-assets: true
                items:
                  redstone-sword:
                    enabled: true
                    recipe: true
                """.formatted(VALID_SHA1));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertTrue(result.packDeliveryEnabled());
        assertEquals("https://example.com/pack.zip", result.resourcePackUrl());
        assertEquals(VALID_SHA1, result.resourcePackSha1());
        assertTrue(handler.level(Level.WARNING).isEmpty(), "no warnings expected for a valid config");
    }

    @Test
    void httpUrlIsRefused() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'http://example.com/pack.zip'
                  sha1: '%s'
                """.formatted(VALID_SHA1));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertEquals(1, handler.level(Level.WARNING).size());
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("http"));
    }

    @Test
    void malformedUrlIsRefused() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://exa mple.com/pack zip file.zip'
                  sha1: '%s'
                """.formatted(VALID_SHA1));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    @Test
    void uppercaseHexSha1IsRefused() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/pack.zip'
                  sha1: '%s'
                """.formatted(VALID_SHA1.toUpperCase(java.util.Locale.ROOT)));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertEquals(1, handler.level(Level.WARNING).size());
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().toLowerCase(java.util.Locale.ROOT)
                .contains("uppercase"));
    }

    @Test
    void thirtyNineCharacterSha1IsRefused() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        String shortSha1 = VALID_SHA1.substring(0, 39);
        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/pack.zip'
                  sha1: '%s'
                """.formatted(shortSha1));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    @Test
    void fortyOneCharacterSha1IsRefused() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        String longSha1 = VALID_SHA1 + "a";
        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/pack.zip'
                  sha1: '%s'
                """.formatted(longSha1));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    @Test
    void nonHexSha1IsRefused() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        String nonHex = "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz";
        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/pack.zip'
                  sha1: '%s'
                """.formatted(nonHex));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    /**
     * Empty config values with empty built-in defaults too -- i.e. a local dev build with no
     * {@code -Dredstone.pack.sha1} -- is the one case where "empty" still means "not configured at
     * all". This is the pre-Task-7 behaviour, preserved exactly.
     */
    @Test
    void emptyUrlAndSha1WithNoBuiltInDefaultsDisableDeliveryViaInfoNotWarning() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: ''
                  sha1: ''
                """);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertTrue(handler.level(Level.WARNING).isEmpty(), "empty values must not warn");
        assertEquals(1, handler.level(Level.INFO).size());
    }

    @Test
    void missingSectionsFallBackToDefaults() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        ConfigurationSection config = section("");

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertTrue(result.resourcePackEnabled());
        assertEquals("", result.resourcePackUrl());
        assertEquals("", result.resourcePackSha1());
        assertFalse(result.resourcePackRequired());
        assertTrue(result.geyserInstallAssets());
        assertTrue(result.redstoneSwordEnabled());
        assertTrue(result.redstoneSwordRecipeEnabled());
        assertFalse(result.packDeliveryEnabled());
    }

    @Test
    void booleansReadCorrectly() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  enabled: false
                  required: true
                geyser:
                  install-assets: false
                items:
                  redstone-sword:
                    enabled: false
                    recipe: false
                """);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.resourcePackEnabled());
        assertTrue(result.resourcePackRequired());
        assertFalse(result.geyserInstallAssets());
        assertFalse(result.redstoneSwordEnabled());
        assertFalse(result.redstoneSwordRecipeEnabled());
    }

    @Test
    void packDeliveryDisabledWhenResourcePackDisabledEvenIfUrlAndSha1AreValid() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  enabled: false
                  url: 'https://example.com/pack.zip'
                  sha1: '%s'
                """.formatted(VALID_SHA1));

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
    }

    private static final String BUILT_IN_SHA1 = "0123456789abcdef0123456789abcdef01234567";

    @Test
    void emptyConfigFallsBackToBuiltInDefaultsAndEnablesDelivery() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: ''
                  sha1: ''
                """);
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", BUILT_IN_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertTrue(result.packDeliveryEnabled(), "built-in values must be used when config is empty");
        assertEquals("https://example.com/built-in-pack.zip", result.resourcePackUrl());
        assertEquals(BUILT_IN_SHA1, result.resourcePackSha1());
        assertTrue(handler.level(Level.WARNING).isEmpty(), "a built-in default is not itself stale");
    }

    @Test
    void nonEmptyConfigValuesWinOverBuiltInDefaults() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/operator-pack.zip'
                  sha1: '%s'
                """.formatted(VALID_SHA1));
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", BUILT_IN_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertTrue(result.packDeliveryEnabled());
        assertEquals("https://example.com/operator-pack.zip", result.resourcePackUrl());
        assertEquals(VALID_SHA1, result.resourcePackSha1());
    }

    @Test
    void configSha1DifferingFromBuiltInLogsWarningButStillWins() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/operator-pack.zip'
                  sha1: '%s'
                """.formatted(VALID_SHA1));
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", BUILT_IN_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertEquals(VALID_SHA1, result.resourcePackSha1(), "an explicit operator value must never be overridden");
        assertTrue(result.packDeliveryEnabled());
        assertEquals(1, handler.level(Level.WARNING).size());
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("stale"));
    }

    @Test
    void configSha1MatchingBuiltInLogsNoWarning() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/operator-pack.zip'
                  sha1: '%s'
                """.formatted(BUILT_IN_SHA1));
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", BUILT_IN_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertTrue(handler.level(Level.WARNING).isEmpty(), "a config sha1 matching the built-in one is not stale");
    }

    /**
     * Task 7 defect: {@code url} and {@code sha1} used to resolve independently, so an operator
     * who set only {@code resource-pack.url} got their custom URL paired with the built-in
     * default's sha1 -- two individually well-formed values from two different packs. Both halves
     * pass validation on their own, so this silently produced a guaranteed client-side hash-check
     * failure with nothing logged at any level. This must now be caught as a partial override:
     * WARNING, delivery disabled.
     */
    @Test
    void customUrlWithEmptySha1AndNonEmptyBuiltInDefaultIsRefusedAsPartialOverride() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/custom-pack.zip'
                  sha1: ''
                """);
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", BUILT_IN_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertFalse(result.packDeliveryEnabled(), "a partial override must disable pack delivery");
        assertEquals(1, handler.level(Level.WARNING).size());
        String message = handler.level(Level.WARNING).get(0).getMessage();
        assertTrue(message.contains("resource-pack.url"), "warning must name the overridden key");
        assertTrue(message.contains("resource-pack.sha1"), "warning must name the key that fell back");
        assertTrue(handler.level(Level.INFO).isEmpty(),
                "the partial-override warning replaces the unrelated 'not configured' INFO message");
    }

    /** Mirror of the above with the roles of {@code url} and {@code sha1} swapped. */
    @Test
    void customSha1WithEmptyUrlAndNonEmptyBuiltInDefaultIsRefusedAsPartialOverride() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: ''
                  sha1: '%s'
                """.formatted(VALID_SHA1));
        // sha1 matches the built-in default so warnIfOverrideLooksStale does not also fire,
        // isolating this test to the partial-override warning alone.
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", VALID_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertFalse(result.packDeliveryEnabled(), "a partial override must disable pack delivery");
        assertEquals(1, handler.level(Level.WARNING).size());
        String message = handler.level(Level.WARNING).get(0).getMessage();
        assertTrue(message.contains("resource-pack.sha1"), "warning must name the overridden key");
        assertTrue(message.contains("resource-pack.url"), "warning must name the key that fell back");
        assertTrue(handler.level(Level.INFO).isEmpty(),
                "the partial-override warning replaces the unrelated 'not configured' INFO message");
    }

    /** Both keys set (even to values that differ from the built-in defaults) is a full override,
     *  not a partial one -- allowed with no partial-override warning. */
    @Test
    void customUrlAndCustomSha1BothSetIsAllowedWithNoPartialOverrideWarning() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: 'https://example.com/custom-pack.zip'
                  sha1: '%s'
                """.formatted(VALID_SHA1));
        // sha1 matches the built-in default so warnIfOverrideLooksStale does not also fire,
        // isolating this test to the partial-override check alone.
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", VALID_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertTrue(result.packDeliveryEnabled());
        assertEquals("https://example.com/custom-pack.zip", result.resourcePackUrl());
        assertEquals(VALID_SHA1, result.resourcePackSha1());
        assertTrue(handler.level(Level.WARNING).isEmpty(), "setting both keys is not a partial override");
    }

    /** Both empty with non-empty built-ins resolves entirely from the built-ins -- not a partial
     *  override, since neither key was overridden in config.yml. */
    @Test
    void bothEmptyWithNonEmptyBuiltInDefaultsEnablesDeliveryWithNoPartialOverrideWarning() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: ''
                  sha1: ''
                """);
        PackDefaults defaults = PackDefaults.of("https://example.com/built-in-pack.zip", BUILT_IN_SHA1);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], defaults);

        assertTrue(result.packDeliveryEnabled());
        assertEquals("https://example.com/built-in-pack.zip", result.resourcePackUrl());
        assertEquals(BUILT_IN_SHA1, result.resourcePackSha1());
        assertTrue(handler.level(Level.WARNING).isEmpty(), "neither key overridden is not a partial override");
    }

    /** Both empty with empty built-ins too (a local dev build) must NOT regress to a WARNING --
     *  this is the ordinary "not configured at all" path and must keep logging at INFO. */
    @Test
    void bothEmptyWithEmptyBuiltInDefaultsDisablesDeliveryViaInfoNotWarning() {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        ConfigurationSection config = section("""
                resource-pack:
                  url: ''
                  sha1: ''
                """);

        RedstoneStuffConfig result = RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertFalse(result.packDeliveryEnabled());
        assertTrue(handler.level(Level.WARNING).isEmpty(),
                "an empty built-in default must not be treated as a partial-override mismatch");
        assertEquals(1, handler.level(Level.INFO).size());
    }

    /**
     * The canonical constructor re-derives {@code packDeliveryEnabled}, so an inconsistent instance
     * cannot be built even deliberately.
     *
     * <p>A code review flagged that the record's public canonical constructor let a caller claim
     * delivery was enabled alongside a malformed URL, bypassing every rule the class exists to
     * enforce. Java will not allow a {@code public record} to have a private canonical constructor,
     * and the type must stay public for sibling packages, so the invariant is enforced by
     * recomputation instead of by hiding the constructor. This test is what keeps that true.
     */
    @Test
    void canonicalConstructorCannotProduceAnInconsistentInstance() {
        RedstoneStuffConfig lyingAboutABadUrl = new RedstoneStuffConfig(
                true, "not a url", VALID_SHA1, false, "prompt", true, true, true, true,
                ChargeSettings.defaults());
        assertFalse(lyingAboutABadUrl.packDeliveryEnabled(),
                "a malformed URL must force packDeliveryEnabled false regardless of what was passed");

        RedstoneStuffConfig lyingAboutHttp = new RedstoneStuffConfig(
                true, "http://example.com/pack.zip", VALID_SHA1, false, "prompt", true, true, true, true,
                ChargeSettings.defaults());
        assertFalse(lyingAboutHttp.packDeliveryEnabled(),
                "an http URL must force packDeliveryEnabled false");

        RedstoneStuffConfig lyingAboutSha1 = new RedstoneStuffConfig(
                true, "https://example.com/pack.zip", "NOTAHASH", false, "prompt", true, true, true, true,
                ChargeSettings.defaults());
        assertFalse(lyingAboutSha1.packDeliveryEnabled(),
                "an invalid sha1 must force packDeliveryEnabled false");

        RedstoneStuffConfig genuinelyValid = new RedstoneStuffConfig(
                true, "https://example.com/pack.zip", VALID_SHA1, false, "prompt", true, true, true, false,
                ChargeSettings.defaults());
        assertTrue(genuinelyValid.packDeliveryEnabled(),
                "valid inputs must enable delivery even if false was passed for the derived value");
    }

    @Test
    void chargeSettingsArePopulatedFromTheConfig() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        ConfigurationSection config = section("""
                items:
                  redstone-sword:
                    charge:
                      enabled: true
                      hits-to-charge: 4
                      arc:
                        max-targets: 2
                """);

        RedstoneStuffConfig result =
                RedstoneStuffConfig.from(config, loggerHolder[0], PackDefaults.empty());

        assertTrue(result.charge().enabled());
        assertEquals(4, result.charge().hitsToCharge());
        assertEquals(2, result.charge().maxTargets());
    }

    @Test
    void chargeSettingsFallBackToDefaultsWhenAbsent() {
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        RedstoneStuffConfig result =
                RedstoneStuffConfig.from(section("{}"), loggerHolder[0], PackDefaults.empty());

        assertEquals(ChargeSettings.defaults(), result.charge());
    }
}
