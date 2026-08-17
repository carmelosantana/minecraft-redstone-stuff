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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

/** Unit tests for {@link ChargeSettings}. Configs are built from YAML strings; no server. */
final class ChargeSettingsTest {

    private static final class RecordingHandler extends Handler {
        final List<LogRecord> records = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        List<LogRecord> level(Level level) {
            return records.stream().filter(r -> r.getLevel().equals(level)).toList();
        }
    }

    private static final AtomicInteger LOGGER_SEQ = new AtomicInteger();

    private static RecordingHandler newLogger(Logger[] out) {
        Logger logger = Logger.getLogger(
                ChargeSettingsTest.class.getName() + "." + LOGGER_SEQ.incrementAndGet());
        logger.setUseParentHandlers(false);
        RecordingHandler handler = new RecordingHandler();
        logger.addHandler(handler);
        out[0] = logger;
        return handler;
    }

    private static ConfigurationSection section(String yaml) {
        return YamlConfiguration.loadConfiguration(new StringReader(yaml));
    }

    @Test
    void aFullyValidConfigParses() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      enabled: true
                      hits-to-charge: 5
                      idle-reset-seconds: 12
                      arc:
                        max-targets: 2
                        radius: 7.5
                        damage: 6.0
                """), log[0]);

        assertTrue(settings.enabled());
        assertEquals(5, settings.hitsToCharge());
        assertEquals(12_000L, settings.idleResetMillis());
        assertEquals(2, settings.maxTargets());
        assertEquals(7.5, settings.radius());
        assertEquals(6.0, settings.arcDamage());
        assertTrue(handler.level(Level.WARNING).isEmpty());
    }

    @Test
    void anAbsentChargeSectionYieldsDefaults() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("items:\n  redstone-sword:\n    enabled: true\n"), log[0]);

        assertEquals(ChargeSettings.defaults(), settings);
        assertTrue(handler.level(Level.WARNING).isEmpty(), "an absent section is not a misconfiguration");
    }

    @Test
    void anEmptyConfigYieldsDefaults() {
        Logger[] log = new Logger[1];
        newLogger(log);
        assertEquals(ChargeSettings.defaults(), ChargeSettings.from(section("{}"), log[0]));
    }

    @Test
    void chargeCanBeDisabled() {
        Logger[] log = new Logger[1];
        newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      enabled: false
                """), log[0]);

        assertFalse(settings.enabled());
    }

    @Test
    void aZeroHitsToChargeWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      hits-to-charge: 0
                """), log[0]);

        assertEquals(ChargeSettings.defaults().hitsToCharge(), settings.hitsToCharge());
        assertEquals(1, handler.level(Level.WARNING).size());
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("hits-to-charge"));
    }

    @Test
    void aNonPositiveIdleResetWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      idle-reset-seconds: 0
                """), log[0]);

        assertEquals(ChargeSettings.defaults().idleResetMillis(), settings.idleResetMillis());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    @Test
    void aNegativeMaxTargetsWarnsAndFallsBackButZeroIsLegal() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings negative = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        max-targets: -1
                """), log[0]);
        assertEquals(ChargeSettings.defaults().maxTargets(), negative.maxTargets());
        assertEquals(1, handler.level(Level.WARNING).size());

        Logger[] log2 = new Logger[1];
        RecordingHandler handler2 = newLogger(log2);
        ChargeSettings zero = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        max-targets: 0
                """), log2[0]);
        assertEquals(0, zero.maxTargets(), "0 is legal: feedback without arc damage");
        assertTrue(handler2.level(Level.WARNING).isEmpty());
    }

    @Test
    void aNonPositiveRadiusWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        radius: 0.0
                """), log[0]);

        assertEquals(ChargeSettings.defaults().radius(), settings.radius());
        assertEquals(1, handler.level(Level.WARNING).size());
    }

    /**
     * The negative half of the same bound, pinned separately because it is load-bearing:
     * {@code ArcTargetSelector} compares squared distance against {@code radius * radius} and so
     * cannot distinguish a negative radius from its positive twin. If a negative value reached the
     * selector it would behave like a working radius, not like a disabled one.
     */
    @Test
    void aNegativeRadiusWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        radius: -5.0
                """), log[0]);

        assertEquals(ChargeSettings.defaults().radius(), settings.radius());
        assertEquals(1, handler.level(Level.WARNING).size());
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("arc.radius"));
    }

    @Test
    void aNegativeDamageWarnsAndFallsBackButZeroIsLegal() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings negative = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        damage: -2.0
                """), log[0]);
        assertEquals(ChargeSettings.defaults().arcDamage(), negative.arcDamage());
        assertEquals(1, handler.level(Level.WARNING).size());

        Logger[] log2 = new Logger[1];
        RecordingHandler handler2 = newLogger(log2);
        ChargeSettings zero = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        damage: 0.0
                """), log2[0]);
        assertEquals(0.0, zero.arcDamage());
        assertTrue(handler2.level(Level.WARNING).isEmpty());
    }

    @Test
    void oneInvalidValueDoesNotDiscardTheOthers() {
        Logger[] log = new Logger[1];
        newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      hits-to-charge: -5
                      idle-reset-seconds: 20
                """), log[0]);

        assertEquals(ChargeSettings.defaults().hitsToCharge(), settings.hitsToCharge());
        assertEquals(20_000L, settings.idleResetMillis(), "a valid neighbour must survive");
    }

    /**
     * The never-throw discipline covers bad config <em>values</em>, not a null section or logger --
     * those are programming errors in the plugin's own wiring, not operator mistakes, so they fail
     * loudly rather than degrading.
     */
    @Test
    void nullArgumentsThrowNullPointerException() {
        Logger[] log = new Logger[1];
        newLogger(log);

        assertThrows(NullPointerException.class, () -> ChargeSettings.from(null, log[0]));
        assertThrows(NullPointerException.class, () -> ChargeSettings.from(section("{}"), null));
    }
}
