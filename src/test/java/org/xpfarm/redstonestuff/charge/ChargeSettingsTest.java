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

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ChargeSettings}. Configs are built from YAML strings; no server. The one
 * exception is {@link #theShippedConfigYmlMatchesTheRecordDefaults()}, which reads the real
 * {@code src/main/resources/config.yml} off disk on purpose.
 */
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

    /**
     * {@code hits-to-charge} is the one key with an upper bound, and this is why it earns one: the
     * action bar meter {@code ChargeFeedback} renders is one character per hit, so a large value is
     * not merely absurd -- {@code 2000000000} makes the first sword hit build a two-billion-character
     * string and throw {@link OutOfMemoryError} out of the damage event on the main thread. Over the
     * bound is handled like every other invalid value: a WARNING naming the key, and the default.
     */
    @Test
    void aHitsToChargeOverTheUpperBoundWarnsAndFallsBack() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      hits-to-charge: 65
                """), log[0]);

        assertEquals(3, settings.hitsToCharge());
        assertEquals(ChargeSettings.defaults().hitsToCharge(), settings.hitsToCharge());
        assertEquals(1, handler.level(Level.WARNING).size());
        assertTrue(handler.level(Level.WARNING).get(0).getMessage().contains("hits-to-charge"));
    }

    /** The bound is inclusive: 64 is a legal, if silly, choice and is accepted as written. */
    @Test
    void theLargestLegalHitsToChargeIsAccepted() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      hits-to-charge: 64
                """), log[0]);

        assertEquals(64, settings.hitsToCharge());
        assertTrue(handler.level(Level.WARNING).isEmpty());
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

    /**
     * {@code arc.radius} and {@code arc.max-targets} are capped for main-thread CPU: every discharge
     * queries a cube of side {@code 2 * radius} and fires a nested damage event per target. The cap
     * itself is legal; one past it warns and falls back like any other invalid value.
     */
    @Test
    void arcRadiusAndMaxTargetsAreCappedForCpu() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);
        ChargeSettings atCap = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        max-targets: %d
                        radius: %s
                """.formatted(ChargeSettings.MAX_ARC_TARGETS, ChargeSettings.MAX_RADIUS)), log[0]);
        assertEquals(ChargeSettings.MAX_ARC_TARGETS, atCap.maxTargets());
        assertEquals(ChargeSettings.MAX_RADIUS, atCap.radius());
        assertTrue(handler.level(Level.WARNING).isEmpty());

        Logger[] log2 = new Logger[1];
        RecordingHandler handler2 = newLogger(log2);
        ChargeSettings over = ChargeSettings.from(section("""
                items:
                  redstone-sword:
                    charge:
                      arc:
                        max-targets: %d
                        radius: 5000
                """.formatted(ChargeSettings.MAX_ARC_TARGETS + 1)), log2[0]);
        assertEquals(ChargeSettings.defaults().maxTargets(), over.maxTargets());
        assertEquals(ChargeSettings.defaults().radius(), over.radius());
        assertEquals(2, handler2.level(Level.WARNING).size());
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
     * <p>The messages are asserted <b>exactly</b>, and the exactness is the whole point. An earlier
     * version asserted only {@code contains("root")} on the reasoning that removing the guard would
     * leave the JVM's helpful-NPE text, which "names the Bukkit method rather than {@code root}".
     * That reasoning was wrong, and was disproved by removing the guard and reading the message: this
     * project compiles with debug info (maven-compiler-plugin's default, no {@code <debug>}
     * override), so the JVM reads the parameter name out of the LocalVariableTable and produces
     * {@code Cannot invoke "...ConfigurationSection.getBoolean(String, boolean)" because "root" is
     * null} -- which <em>does</em> contain {@code "root"}. The loose assertion therefore passed with
     * the guard deleted and pinned nothing. {@link org.junit.jupiter.api.Assertions#assertEquals} on
     * the bare literal does kill that mutant, because the guard's message is precisely {@code "root"}
     * while the helpful-NPE text is a sentence. (A null {@code logger} still needs its guard for a
     * second reason: without one, a config with nothing to warn about never touches the logger and
     * nothing throws at all.)
     */
    @Test
    void nullArgumentsThrowNullPointerException() {
        Logger[] log = new Logger[1];
        newLogger(log);

        NullPointerException nullRoot =
                assertThrows(NullPointerException.class, () -> ChargeSettings.from(null, log[0]));
        assertEquals("root", nullRoot.getMessage(),
                "expected the guard's own message, not the JVM's helpful-NPE sentence");

        NullPointerException nullLogger = assertThrows(
                NullPointerException.class, () -> ChargeSettings.from(section("{}"), null));
        assertEquals("logger", nullLogger.getMessage(),
                "expected the guard's own message, not the JVM's helpful-NPE sentence");
    }

    /**
     * Every other test here builds a bare {@link YamlConfiguration} with no defaults, which for the
     * numeric keys does not model production at all -- and that blind spot hid a real defect.
     *
     * <p>{@code JavaPlugin.reloadConfig()} calls {@code setDefaults(loadConfiguration(getResource(
     * "config.yml")))}, so the config handed to {@code ChargeSettings.from} has the JAR's bundled
     * YAML as its defaults {@code Configuration}. The one-argument {@code MemorySection.get(String)}
     * resolves an absent path through that Configuration, while {@code getBoolean(path, def)} uses
     * the passed default -- so reading raw values with {@code get(key)} silently made the bundled
     * YAML a second source of truth for some keys and {@code ChargeSettings.DEFAULTS} the source for
     * the rest. This mirrors {@code reloadConfig()} with deliberately <em>different</em> charge
     * values in the defaults and pins that an operator config predating every charge key -- the
     * ordinary upgrade case, since {@code saveDefaultConfig()} only writes the file when it is absent
     * -- still yields exactly {@link ChargeSettings#defaults()}.
     */
    @Test
    void absentKeysTakeDefaultsFromTheRecordNotFromTheBundledConfig() {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        YamlConfiguration operatorConfig = YamlConfiguration.loadConfiguration(new StringReader("""
                items:
                  redstone-sword:
                    enabled: true
                """));
        // Every charge key present, every value different from the record's default.
        operatorConfig.setDefaults(YamlConfiguration.loadConfiguration(new StringReader("""
                items:
                  redstone-sword:
                    charge:
                      enabled: false
                      hits-to-charge: 99
                      idle-reset-seconds: 99
                      arc:
                        max-targets: 99
                        radius: 99.0
                        damage: 99.0
                """)));

        assertEquals(ChargeSettings.defaults(), ChargeSettings.from(operatorConfig, log[0]),
                "absent keys must come from ChargeSettings.DEFAULTS, not from the bundled config.yml");
        assertTrue(handler.level(Level.WARNING).isEmpty(), "absent keys are not a misconfiguration");
    }

    /**
     * A non-finite radius is not a large-but-legal one: besides exceeding the CPU cap, {@code
     * Infinity} is a well-formedness failure,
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
        assertIntWarningQuotes("9000000000000000000", "-494665728");
        assertIntWarningQuotes("0.5", "0");
    }

    /**
     * The double keys had the same defect one pass longer: reading them through {@code
     * getDouble(path, def)} funnels the value through {@code doubleValue()}, and an integer literal
     * too large for a {@code double} -- YAML resolves this one to a {@code BigInteger} -- arrives as
     * {@code Infinity}. The WARNING then names a value that appears nowhere in the operator's file.
     *
     * <p>Note the limit of the fix, which is why this test uses an <em>integer</em> literal: {@code
     * radius: 1.0e+400} is resolved to {@code Double.POSITIVE_INFINITY} by SnakeYAML itself, so by
     * the time any Bukkit accessor is involved there is no operator text left to recover, and the
     * message says {@code Infinity} however the value is read. Only the raw-object read can be
     * pinned, and only this shape distinguishes it from the coercing one.
     */
    @Test
    void aWarningQuotesTheOperatorsValueForTheDoubleKeysToo() {
        String tooBigForADouble = "1" + "0".repeat(400);
        assertDoubleWarningQuotes("arc.radius", "radius", tooBigForADouble, "Infinity");
        assertDoubleWarningQuotes("arc.damage", "damage", "-" + tooBigForADouble, "-Infinity");
    }

    private static void assertIntWarningQuotes(String written, String coerced) {
        String message = soleWarningFor("idle-reset-seconds: " + written, settings ->
                assertEquals(ChargeSettings.defaults().idleResetMillis(), settings.idleResetMillis(),
                        written));
        assertQuotesValue(message, written, coerced);
    }

    private static void assertDoubleWarningQuotes(
            String key, String leaf, String written, String coerced) {
        String message = soleWarningFor("arc:\n        " + leaf + ": " + written, settings ->
                assertEquals(ChargeSettings.defaults(), settings, written));
        assertTrue(message.contains(key), message);
        assertQuotesValue(message, written, coerced);
    }

    /**
     * Pins which value the WARNING quotes by matching the whole {@code "is <value> but must be"}
     * clause rather than searching for the value anywhere in the message.
     *
     * <p>Matching the clause is what makes this unambiguous. {@code contains(written)} alone would
     * also pass for a message quoting a coerced value that happens to contain the written one, and
     * {@code !contains(coerced)} alone cannot separate {@code is 0.5 but} from {@code is 0 but} at
     * all without leaning on a trailing space -- which the earlier version of this helper did, via
     * the easily-missed {@code "is 0 "} literal. Anchoring both ends of the clause needs no such
     * trick.
     */
    private static void assertQuotesValue(String message, String written, String coerced) {
        assertTrue(message.contains("is " + written + " but must be"),
                "should quote what was written: " + message);
        assertFalse(message.contains("is " + coerced + " but must be"),
                "should not quote the coerced value: " + message);
    }

    /**
     * Runs {@code from} over one fragment spliced under {@code charge:} at its six-space indent, and
     * returns the sole WARNING it produced.
     */
    private static String soleWarningFor(
            String fragment, Consumer<ChargeSettings> alsoAssert) {
        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        ChargeSettings settings = ChargeSettings.from(
                section("items:\n  redstone-sword:\n    charge:\n      " + fragment + "\n"), log[0]);

        alsoAssert.accept(settings);
        assertEquals(1, handler.level(Level.WARNING).size(), fragment);
        return handler.level(Level.WARNING).get(0).getMessage();
    }

    /**
     * The whole point of this class: config validation must never throw and never prevent the plugin
     * enabling, whatever an operator types. Each of these is a distinct failure shape -- a scalar
     * where a section is expected, a list where a scalar is expected, a <em>mapping</em> where a
     * scalar is expected, a non-numeric string, the non-finite float literals, and integers outside
     * {@code int} range -- and every one of them must come back as a usable settings object.
     *
     * <p>The mapping shapes matter most of the six now that all five numeric keys read the raw
     * object: a nested mapping is the one input whose value arrives as a {@code MemorySection}, the
     * single case where loosening the {@code instanceof Number} gate would push a non-trivial {@code
     * toString} -- {@code MemorySection[path='...', root='YamlConfiguration']} -- into a WARNING
     * aimed at an operator.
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
                "items:\n  redstone-sword:\n    charge:\n      hits-to-charge:\n        nested: 1\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        radius:\n          nested: 1\n",
                "items:\n  redstone-sword:\n    charge:\n      hits-to-charge: {}\n",
                "items:\n  redstone-sword:\n    charge:\n      enabled:\n        nested: true\n",
                "items:\n  redstone-sword:\n    charge:\n      hits-to-charge: banana\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        damage: banana\n",
                "items:\n  redstone-sword:\n    charge:\n      idle-reset-seconds: .nan\n",
                "items:\n  redstone-sword:\n    charge:\n      idle-reset-seconds: .inf\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        radius: .nan\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        radius: .inf\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        radius: -.inf\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        damage: 1.0e+400\n",
                "items:\n  redstone-sword:\n    charge:\n      idle-reset-seconds: -.inf\n",
                "items:\n  redstone-sword:\n    charge:\n      hits-to-charge: 9000000000000000000\n",
                "items:\n  redstone-sword:\n    charge:\n      arc:\n        max-targets: -9000000000000000000\n",
                "items:\n  redstone-sword:\n    charge:\n      enabled: fasle\n",
                "items:\n  redstone-sword:\n    charge:\n      enabled: 0\n");

        for (String yaml : hostile) {
            Logger[] log = new Logger[1];
            RecordingHandler handler = newLogger(log);
            ChargeSettings settings =
                    assertDoesNotThrow(() -> ChargeSettings.from(section(yaml), log[0]), yaml);
            assertNotNull(settings, yaml);
            for (LogRecord record : handler.level(Level.WARNING)) {
                assertFalse(record.getMessage().contains("MemorySection"),
                        "a Bukkit internal toString must never reach an operator: "
                                + record.getMessage());
            }
        }
    }

    /**
     * Pins the shipped {@code config.yml} against {@link ChargeSettings#defaults()}.
     *
     * <p>{@link #absentKeysTakeDefaultsFromTheRecordNotFromTheBundledConfig()} proves that an
     * operator config missing the {@code charge} subtree takes {@link ChargeSettings#defaults()}.
     * Nothing proved that the YAML this plugin actually ships <em>agrees</em> with those constants,
     * and the two populations are both real: {@code saveDefaultConfig()} writes the file only when it
     * is absent, so a fresh install gets its values from the shipped YAML while every server that
     * upgraded from a version predating the {@code charge} subtree gets them from {@code DEFAULTS}.
     * Editing {@code hits-to-charge: 3} to {@code 5} in the YAML without touching {@code DEFAULTS}
     * would therefore give those two populations different behaviour off the same JAR, silently.
     *
     * <p>This reads the real shipped file rather than a fixture, the same technique the tests under
     * {@code org.xpfarm.redstonestuff.pack} use for the resource-pack files, because a fixture copy
     * would drift exactly as the YAML does.
     *
     * <p>{@code loadConfiguration(Reader)} is used rather than {@code setDefaults}, so the shipped
     * YAML is the <em>only</em> source in play: every key must be present and valid in the file
     * itself for this to pass. Zero WARNINGs is asserted alongside equality because a value that is
     * invalid rather than merely different would fall back to its default and satisfy the equality
     * check on its own.
     */
    @Test
    void theShippedConfigYmlMatchesTheRecordDefaults() throws IOException {
        Path shipped = Path.of("src", "main", "resources", "config.yml");
        assertTrue(Files.exists(shipped), "shipped config.yml is missing: " + shipped);

        Logger[] log = new Logger[1];
        RecordingHandler handler = newLogger(log);

        YamlConfiguration shippedConfig;
        try (Reader reader = Files.newBufferedReader(shipped)) {
            shippedConfig = YamlConfiguration.loadConfiguration(reader);
        }

        assertEquals(ChargeSettings.defaults(), ChargeSettings.from(shippedConfig, log[0]),
                "the charge values in src/main/resources/config.yml must equal "
                        + "ChargeSettings.defaults(); a fresh install reads the YAML while an "
                        + "upgraded server reads the record, so any difference splits behaviour "
                        + "across servers running the same JAR");
        assertTrue(handler.level(Level.WARNING).isEmpty(),
                "the shipped config.yml must not contain a value this plugin warns about");
    }
}
