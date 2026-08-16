/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.geyser;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for {@link GeyserAssetInstaller}. Everything here is plain {@link Path} work against
 * a {@code @TempDir}, exactly as the class javadoc promises -- no server, no plugin instance.
 */
final class GeyserAssetInstallerTest {

    private static final String VERSION = "0.1.0";

    /** Records emitted {@link LogRecord}s so tests can assert on level and message content. */
    private static final class RecordingHandler extends Handler {
        final List<LogRecord> records = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}

        List<LogRecord> level(Level level) {
            return records.stream().filter(r -> r.getLevel().equals(level)).toList();
        }
    }

    private static final AtomicInteger LOGGER_SEQ = new AtomicInteger();

    private static RecordingHandler newLogger(Logger[] loggerOut) {
        Logger logger = Logger.getLogger(
                GeyserAssetInstallerTest.class.getName() + "." + LOGGER_SEQ.incrementAndGet());
        logger.setUseParentHandlers(false);
        RecordingHandler handler = new RecordingHandler();
        logger.addHandler(handler);
        loggerOut[0] = logger;
        return handler;
    }

    private static Path geyserDir(Path pluginsDir) {
        return pluginsDir.resolve("Geyser-Spigot");
    }

    private static Path mappingsFile(Path pluginsDir) {
        return geyserDir(pluginsDir).resolve("custom_mappings").resolve("redstone-stuff.json");
    }

    private static Path mappingsHashFile(Path pluginsDir) {
        return geyserDir(pluginsDir)
                .resolve("custom_mappings")
                .resolve("redstone-stuff.json.sha256");
    }

    private static Path packsDir(Path pluginsDir) {
        return geyserDir(pluginsDir).resolve("packs");
    }

    private static Path mcpackFile(Path pluginsDir, String version) {
        return packsDir(pluginsDir).resolve("redstone-stuff-" + version + ".mcpack");
    }

    private static String sha256Hex(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    @Test
    void freshInstall_createsBothFilesAndParentDirectories(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        assertTrue(Files.isDirectory(mappingsFile(pluginsDir).getParent()), "custom_mappings/ created");
        assertTrue(Files.isDirectory(packsDir(pluginsDir)), "packs/ created");
        assertTrue(Files.isRegularFile(mappingsFile(pluginsDir)), "mappings JSON written");
        assertTrue(Files.isRegularFile(mcpackFile(pluginsDir, VERSION)), ".mcpack written");
    }

    @Test
    void mcpackIsValidZipWithManifestAtRoot(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        try (ZipFile zip = new ZipFile(mcpackFile(pluginsDir, VERSION).toFile())) {
            Set<String> entryNames =
                    zip.stream().map(e -> e.getName()).collect(Collectors.toSet());
            assertTrue(entryNames.contains("manifest.json"),
                    "manifest.json must be at the zip root, not nested under bedrock/");
            assertFalse(entryNames.contains("bedrock/manifest.json"));
            assertTrue(entryNames.contains("textures/item_texture.json"));
            assertTrue(entryNames.contains("textures/items/redstone_sword.png"));
            assertTrue(entryNames.contains("pack_icon.png"));
        }
    }

    @Test
    void mappingsJsonIsValidWithFormatVersion2(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        String content = Files.readString(mappingsFile(pluginsDir));
        YamlConfiguration parsed = new YamlConfiguration();
        assertDoesNotThrow(() -> parsed.loadFromString(content));
        assertEquals(2, parsed.getInt("format_version"));
    }

    @Test
    void secondRunSameVersion_doesNotRewriteFiles(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        // Pin both files to an artificial, easily-distinguished past mtime.
        FileTime past = FileTime.from(Instant.parse("2000-01-01T00:00:00Z"));
        Files.setLastModifiedTime(mappingsFile(pluginsDir), past);
        Files.setLastModifiedTime(mcpackFile(pluginsDir, VERSION), past);
        byte[] mappingsBefore = Files.readAllBytes(mappingsFile(pluginsDir));
        byte[] mcpackBefore = Files.readAllBytes(mcpackFile(pluginsDir, VERSION));

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        assertEquals(past, Files.getLastModifiedTime(mappingsFile(pluginsDir)),
                "mappings JSON must not be rewritten on an unchanged second run");
        assertEquals(past, Files.getLastModifiedTime(mcpackFile(pluginsDir, VERSION)),
                ".mcpack must not be rewritten on an unchanged second run");
        assertArrayEquals(mappingsBefore, Files.readAllBytes(mappingsFile(pluginsDir)));
        assertArrayEquals(mcpackBefore, Files.readAllBytes(mcpackFile(pluginsDir, VERSION)));

        try (var packEntries = Files.list(packsDir(pluginsDir))) {
            assertEquals(1, packEntries.count(), "no duplicate/extra pack files");
        }
    }

    @Test
    void olderVersionMcpackIsRemovedWhenNewVersionIsInstalled(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, "0.1.0", loggerHolder[0]);
        assertTrue(Files.exists(mcpackFile(pluginsDir, "0.1.0")));

        GeyserAssetInstaller.install(pluginsDir, "0.2.0", loggerHolder[0]);

        assertFalse(Files.exists(mcpackFile(pluginsDir, "0.1.0")), "stale versioned pack removed");
        assertTrue(Files.exists(mcpackFile(pluginsDir, "0.2.0")), "new versioned pack written");
        try (var packEntries = Files.list(packsDir(pluginsDir))) {
            assertEquals(1, packEntries.count(), "exactly one pack file remains");
        }
    }

    @Test
    void noGeyserDirectory_writesNothingAndLogsInfoNotWarning(@TempDir Path pluginsDir) {
        // Deliberately do not create Geyser-Spigot/.
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        assertDoesNotThrow(() -> GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]));

        assertFalse(Files.exists(geyserDir(pluginsDir)), "no Geyser directory must be created");
        assertTrue(handler.level(Level.WARNING).isEmpty());
        assertEquals(1, handler.level(Level.INFO).size());
    }

    @Test
    void unwritablePath_logsWarningAndDoesNotThrow(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        // Block custom_mappings/ from being created as a directory by pre-creating it as a file.
        Files.writeString(geyserDir(pluginsDir).resolve("custom_mappings"), "not a directory");
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        assertDoesNotThrow(() -> GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]));

        assertEquals(1, handler.level(Level.WARNING).size());
        String message = handler.level(Level.WARNING).get(0).getMessage();
        assertTrue(message.contains("custom_mappings"), "warning should name the offending path");

        // The independent .mcpack write must still have succeeded despite the mappings failure.
        assertTrue(Files.exists(mcpackFile(pluginsDir, VERSION)));
    }

    @Test
    void operatorEditedMappingsFileIsNeverOverwritten(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        byte[] operatorContent = "{\"format_version\": 2, \"operator\": true}".getBytes(StandardCharsets.UTF_8);
        Files.write(mappingsFile(pluginsDir), operatorContent);
        // Sidecar is left as-is: it now records the hash of the file we originally wrote, which
        // no longer matches what's on disk -- that mismatch is exactly the signal we rely on.

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        assertArrayEquals(operatorContent, Files.readAllBytes(mappingsFile(pluginsDir)),
                "an operator's edit must never be silently overwritten");
    }

    @Test
    void mappingsFilePresentWithoutSidecarIsTreatedAsUnknownProvenanceAndLeftAlone(
            @TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(mappingsFile(pluginsDir).getParent());
        byte[] foreignContent = "{\"not\": \"ours\"}".getBytes(StandardCharsets.UTF_8);
        Files.write(mappingsFile(pluginsDir), foreignContent);
        Files.createDirectories(packsDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        assertArrayEquals(foreignContent, Files.readAllBytes(mappingsFile(pluginsDir)),
                "a pre-existing file with no bookkeeping sidecar must be left untouched");
        assertFalse(Files.exists(mappingsHashFile(pluginsDir)),
                "no sidecar should be created for a file we did not write");
    }

    @Test
    void staleOwnedMappingsAreReplacedWhenHashProvesWeWroteThem(@TempDir Path pluginsDir)
            throws Exception {
        Path mappingsFile = mappingsFile(pluginsDir);
        Path hashFile = mappingsHashFile(pluginsDir);
        Files.createDirectories(mappingsFile.getParent());
        Files.createDirectories(packsDir(pluginsDir));

        // Simulate "an older version of this installer wrote this file": content differs from the
        // currently-bundled resource, but the sidecar hash matches that (old) content exactly.
        byte[] oldContent = "{\"format_version\": 2, \"old\": true}".getBytes(StandardCharsets.UTF_8);
        Files.write(mappingsFile, oldContent);
        Files.writeString(hashFile, sha256Hex(oldContent));

        Logger[] loggerHolder = new Logger[1];
        newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        byte[] afterContent = Files.readAllBytes(mappingsFile);
        assertFalse(Arrays.equals(oldContent, afterContent),
                "a file we provably wrote ourselves, but that is stale, must be replaced");
        assertEquals(sha256Hex(afterContent), Files.readString(hashFile).strip(),
                "the sidecar must be updated to match the newly-written content");
    }

    /**
     * {@code install()} must never emit the enable-custom-content advisory, whatever Geyser's
     * config says at that moment.
     *
     * <p>This is the regression test for a defect the full-roster matrix caught and the
     * single-plugin stack did not. {@code install()} runs in {@code onLoad}, but Geyser writes and
     * upgrades its own {@code config.yml} during <em>its</em> enable — so reading that file from
     * {@code onLoad} races Geyser's own config generation. On a fresh-volume roster boot this
     * warned that Geyser would ignore all custom items; Geyser then enabled and logged
     * {@code Registered 2 custom items}, with the setting plainly present. A warning that fires on
     * a correctly configured server trains operators to ignore the one case that matters.
     *
     * <p>Note the config here says {@code false}: even the genuinely-warnable case must stay
     * silent from {@code install()}, because the value read at that point is not trustworthy.
     */
    @Test
    void installNeverEmitsTheCustomContentAdvisory(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Files.writeString(geyserDir(pluginsDir).resolve("config.yml"),
                "gameplay:\n  enable-custom-content: false\n");
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]);

        assertTrue(handler.level(Level.WARNING).isEmpty(),
                "install() runs in onLoad and must not read Geyser's config there; the advisory "
                        + "belongs to verifyCustomContentEnabled(), called from onEnable");
        assertTrue(Files.isRegularFile(mappingsFile(pluginsDir)),
                "the assets must still be installed regardless");
    }

    @Test
    void enableCustomContentFalse_logsWarningWithRemedy(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Files.writeString(geyserDir(pluginsDir).resolve("config.yml"), "enable-custom-content: false\n");
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        GeyserAssetInstaller.verifyCustomContentEnabled(pluginsDir, loggerHolder[0]);

        List<LogRecord> warnings = handler.level(Level.WARNING);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).getMessage().contains("enable-custom-content"));
    }

    @Test
    void enableCustomContentTrue_logsNoWarning(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Files.writeString(geyserDir(pluginsDir).resolve("config.yml"), "enable-custom-content: true\n");
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        GeyserAssetInstaller.verifyCustomContentEnabled(pluginsDir, loggerHolder[0]);

        assertTrue(handler.level(Level.WARNING).isEmpty());
    }

    /**
     * Geyser 2.11 nests the flag under a top-level {@code gameplay:} section.
     *
     * <p>This is a regression test for a real defect caught at gate 7a and not by any unit test:
     * on a live Geyser 2.11.1 stack whose config had {@code gameplay.enable-custom-content: true},
     * the installer checked only the root key, warned that Geyser would ignore all custom items,
     * and Geyser then logged {@code Registered 2 custom items} three seconds later. A warning that
     * fires on every boot of a correctly configured server is exactly the noise this plugin set
     * out not to produce.
     */
    @Test
    void enableCustomContentTrueUnderGameplaySection_logsNoWarning(@TempDir Path pluginsDir)
            throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Files.writeString(geyserDir(pluginsDir).resolve("config.yml"),
                "gameplay:\n  enable-custom-content: true\n");
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        GeyserAssetInstaller.verifyCustomContentEnabled(pluginsDir, loggerHolder[0]);

        assertTrue(handler.level(Level.WARNING).isEmpty(),
                "a nested gameplay.enable-custom-content: true must not warn");
    }

    @Test
    void enableCustomContentFalseUnderGameplaySection_logsWarning(@TempDir Path pluginsDir)
            throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Files.writeString(geyserDir(pluginsDir).resolve("config.yml"),
                "gameplay:\n  enable-custom-content: false\n");
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        GeyserAssetInstaller.verifyCustomContentEnabled(pluginsDir, loggerHolder[0]);

        List<LogRecord> warnings = handler.level(Level.WARNING);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).getMessage().contains("enable-custom-content"));
    }

    @Test
    void enableCustomContentAbsentConfigFile_logsNoWarning(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        // No config.yml at all.
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        GeyserAssetInstaller.verifyCustomContentEnabled(pluginsDir, loggerHolder[0]);

        assertTrue(handler.level(Level.WARNING).isEmpty());
    }

    @Test
    void enableCustomContentUnparseableConfigFile_logsNoWarning(@TempDir Path pluginsDir)
            throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        // Deliberately invalid YAML: an unquoted colon-space inside a scalar breaks SnakeYAML.
        Files.writeString(geyserDir(pluginsDir).resolve("config.yml"), "not: valid: yaml: at: all: :\n");
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        assertDoesNotThrow(() -> GeyserAssetInstaller.install(pluginsDir, VERSION, loggerHolder[0]));

        assertTrue(handler.level(Level.WARNING).isEmpty(),
                "must never warn about a file it failed to parse");
    }

    @Test
    void nullArgumentsDoNotThrow(@TempDir Path pluginsDir) {
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        // install() runs in onLoad(): it must never throw, for any input, including nulls.
        assertDoesNotThrow(() -> GeyserAssetInstaller.install(null, VERSION, loggerHolder[0]));
        assertDoesNotThrow(() -> GeyserAssetInstaller.install(pluginsDir, null, loggerHolder[0]));
        // A null logger leaves nowhere safe to report the problem; still must not throw.
        assertDoesNotThrow(() -> GeyserAssetInstaller.install(pluginsDir, VERSION, null));

        // The two calls with a usable logger but a null non-logger argument must each have logged
        // a WARNING naming the problem; the null-logger call has nothing to log to.
        assertEquals(2, handler.level(Level.WARNING).size());
    }

    @Test
    void failedPackWriteLeavesPreviousPackInPlace(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        GeyserAssetInstaller.install(pluginsDir, "0.1.0", loggerHolder[0]);
        assertTrue(Files.exists(mcpackFile(pluginsDir, "0.1.0")), "precondition: old pack installed");
        byte[] oldPackBytes = Files.readAllBytes(mcpackFile(pluginsDir, "0.1.0"));

        // Make packs/ read-only so writing the new version's .mcpack (even to a temp file) fails.
        Path packsDir = packsDir(pluginsDir);
        boolean readOnlySupported = packsDir.toFile().setWritable(false);

        try {
            if (!readOnlySupported) {
                // Some environments (e.g. running as root) ignore the write-permission bit; skip
                // rather than assert on an unenforceable precondition.
                return;
            }

            assertDoesNotThrow(() -> GeyserAssetInstaller.install(pluginsDir, "0.2.0", loggerHolder[0]));

            // The previously-working pack must still be present and byte-for-byte unchanged --
            // never deleted ahead of a new write that turned out to fail.
            assertTrue(Files.exists(mcpackFile(pluginsDir, "0.1.0")),
                    "previous working pack must remain after a failed write of the new one");
            assertArrayEquals(oldPackBytes, Files.readAllBytes(mcpackFile(pluginsDir, "0.1.0")));
            // And no half-written (or any) new-version pack must have been left behind.
            assertFalse(Files.exists(mcpackFile(pluginsDir, "0.2.0")),
                    "a failed write must not leave a new pack file behind");

            assertFalse(handler.level(Level.WARNING).isEmpty(), "the failure must be logged");
        } finally {
            packsDir.toFile().setWritable(true);
        }
    }

    @Test
    void pluginVersionWithPathSeparatorIsSanitizedAndWarned(@TempDir Path pluginsDir) throws Exception {
        Files.createDirectories(geyserDir(pluginsDir));
        Logger[] loggerHolder = new Logger[1];
        RecordingHandler handler = newLogger(loggerHolder);

        String unsafeVersion = "1.0.0/evil";

        assertDoesNotThrow(() -> GeyserAssetInstaller.install(pluginsDir, unsafeVersion, loggerHolder[0]));

        Path expected = packsDir(pluginsDir).resolve("redstone-stuff-1.0.0_evil.mcpack");
        assertTrue(Files.exists(expected), "unsafe version must be sanitized into the pack filename");
        assertFalse(Files.exists(pluginsDir.resolve("evil.mcpack")),
                "the path separator must never be interpreted as a real path component");

        try (var packEntries = Files.list(packsDir(pluginsDir))) {
            assertEquals(1, packEntries.count(), "exactly one, safely-named pack file written");
        }

        List<LogRecord> warnings = handler.level(Level.WARNING);
        assertTrue(warnings.stream().anyMatch(r -> r.getMessage().contains("sanitised")
                        && r.getMessage().contains(unsafeVersion)),
                "a warning naming the original and sanitised version must be logged");
    }
}
