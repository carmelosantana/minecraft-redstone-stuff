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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("idle-reset-seconds"));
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
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("arc.max-targets"));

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
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("arc.damage"));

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
     *
     * <p>The messages are asserted, not just the type. They are not JDK or Bukkit text: they are the
     * literals passed to {@code requireNonNull(root, "root")} and {@code requireNonNull(logger,
     * "logger")}, so asserting them is what makes this test non-vacuous. Delete either guard and the
     * assertion fails -- a null {@code root} then produces the JVM's helpful-NPE text, which names
     * the Bukkit method being invoked and not {@code "root"}, and a null {@code logger} does not
     * throw at all for a config with nothing to warn about.
     */
    @Test
    void nullArgumentsThrowNullPointerException() {
        Logger[] log = new Logger[1];
        newLogger(log);

        NullPointerException nullRoot =
                assertThrows(NullPointerException.class, () -> ChargeSettings.from(null, log[0]));
        assertTrue(String.valueOf(nullRoot.getMessage()).contains("root"),
                "expected the guard's own message, got: " + nullRoot.getMessage());

        NullPointerException nullLogger = assertThrows(
                NullPointerException.class, () -> ChargeSettings.from(section("{}"), null));
        assertTrue(String.valueOf(nullLogger.getMessage()).contains("logger"),
                "expected the guard's own message, got: " + nullLogger.getMessage());
    }

    /**
     * A non-finite radius is not a large-but-legal one. {@code radius: 5000} is the operator's
     * visible choice and is accepted as written; {@code Infinity} is a well-formedness failure,
     * because {@code ArcTargetSelector} compares squared distance against {@code radius * radius}
     * and so an infinite radius makes its filter match every candidate, while the world query that
     * gathers candidates is handed an infinite box.
     *
     * <p>Both YAML spellings are covered: {@code .inf}, and an overflowing decimal literal, which
     * SnakeYAML also resolves to {@code Double.POSITIVE_INFINITY} rather than refusing.
     */
    @Test
    void aNonFiniteRadiusWarnsAndFallsBack() {
        for (String literal : List.of(".inf", "-.inf", "1.0e+400", ".nan")) {
            Logger[] log = new Logger[1];
            RecordingHandler handler = newLogger(log);

            ChargeSettings settings = ChargeSettings.from(section("""
                    items:
                      redstone-sword:
                        charge:
                          arc:
                            radius: %s
                    """.formatted(literal)), log[0]);

            assertEquals(ChargeSettings.defaults().radius(), settings.radius(), literal);
            assertEquals(1, handler.level(Level.WARNING).size(), literal);
            assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("arc.radius"),
                    literal);
        }
    }

    /** The same well-formedness rule on the other double key; {@code damage: 0.0} stays legal. */
    @Test
    void aNonFiniteDamageWarnsAndFallsBack() {
        for (String literal : List.of(".inf", "-.inf", "1.0e+400", ".nan")) {
            Logger[] log = new Logger[1];
            RecordingHandler handler = newLogger(log);

            ChargeSettings settings = ChargeSettings.from(section("""
                    items:
                      redstone-sword:
                        charge:
                          arc:
                            damage: %s
                    """.formatted(literal)), log[0]);

            assertEquals(ChargeSettings.defaults().arcDamage(), settings.arcDamage(), literal);
            assertEquals(1, handler.level(Level.WARNING).size(), literal);
            assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("arc.damage"),
                    literal);
        }
    }

    /**
     * {@code 4294967300} is {@code 2^32 + 4}, so Bukkit's {@code getInt} funnels it through
     * {@code Number.intValue()} and hands back {@code 4} -- a value that passes every range check
     * and yields {@code 4000} millis instead of the operator's ~4.3 billion seconds, wrong by nine
     * orders of magnitude with nothing logged. It must be refused like any other invalid value.
     */
    @Test
    void anIdleResetOutsideIntRangeWarnsInsteadOfTruncatingSilently() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      idle-reset-seconds: 4294967300
                """), log[0]);

        assertEquals(ChargeSettings.defaults().idleResetMillis(), settings.idleResetMillis(),
                "an out-of-int-range value must fall back, not wrap to 4 seconds");
        assertEquals(1, handler.level(Level.WARNING).size());
        String message = handler.level(Level.WARNING).get(0).getMessage();
        assertTrue(message.contains("idle-reset-seconds"), message);
        assertTrue(message.contains("4294967300"), message);
    }

    /**
     * A WARNING must quote what the operator actually wrote. Reporting the post-coercion int sends
     * them hunting through a config file for a number it does not contain: {@code
     * 9000000000000000000} wraps to {@code -494665728} and {@code 0.5} truncates to {@code 0}.
     */
    @Test
    void aWarningQuotesTheOperatorsValueNotBukkitsCoercedOne() {
        assertWarningQuotes("9000000000000000000", "-494665728");
        assertWarningQuotes("0.5", "is 0 ");
    }

    private static void assertWarningQuotes(String written, String coerced) {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      idle-reset-seconds: %s
                """.formatted(written)), log[0]);

        assertEquals(ChargeSettings.defaults().idleResetMillis(), settings.idleResetMillis(),
                written);
        assertEquals(1, handler.level(Level.WARNING).size(), written);
        String message = handler.level(Level.WARNING).get(0).getMessage();
        assertTrue(message.contains(written), "should quote what was written: " + message);
        assertFalse(message.contains(coerced), "should not quote the coerced value: " + message);
    }

    /**
     * The whole point of this class: config validation must never throw and never prevent the plugin
     * enabling, whatever an operator types. Each of these is a distinct failure shape -- a scalar
     * where a section is expected, a list where a scalar is expected, a non-numeric string, the
     * non-finite float literals, and integers outside {@code int} range -- and every one of them
     * must come back as a usable settings object.
     */
    @Test
    void noHostileValueEverThrows() {
        List<String> hostile = List.of(
                "{}",
                "items:\n  redstone-sword:\n    charge:\n",
                "items:\n  redstone-sword:\n    charge: false\n",
                "items:\n  redstone-sword:\n    charge:\n      arc: false\n",
                "items:\n  redstone-sword:\n    charge:\n      hits-to-charge: [1, 2]\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        radius: [1, 2]\n",
                "items:\n  redstone-sword:\n    charge:\n      hits-to-charge: banana\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        damage: banana\n",
                "items:\n  redstone-sword:\n    charge:\n      idle-reset-seconds: .nan\n",
                "items:\n  redstone-sword:\n    charge:\n      idle-reset-seconds: .inf\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        radius: .nan\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        radius: .inf\n",
                "items:\n  redstone-sword:\n    charge:\n      hits-to-charge: 9000000000000000000\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        max-targets: -9000000000000000000\n",
                "items:\n  redstone-sword:\n    charge:\n      enabled: fasle\n",
                "items:\n  redstone-sword:\n    charge:\n      enabled: 0\n");

        for (String yaml : hostile) {
            Logger[] log = new Logger[1];
            newLogger(log);
            ChargeSettings settings =
                    assertDoesNotThrow(() -> ChargeSettings.from(section(yaml), log[0]), yaml);
            assertNotNull(settings, yaml);
        }
    }
}
