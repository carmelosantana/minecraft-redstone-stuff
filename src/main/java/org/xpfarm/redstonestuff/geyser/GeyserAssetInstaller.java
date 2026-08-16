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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Installs the two files Geyser needs to show the Bedrock texture for our custom items.
 *
 * <h2>Why this exists, and why it must run in {@code onLoad()}</h2>
 *
 * <p>Geyser reads {@code custom_mappings/} during its own {@code onEnable}. Paper runs every
 * plugin's {@code onLoad()} before any plugin's {@code onEnable()}, so calling {@link
 * #install(Path, String, Logger)} from {@code onLoad()} is the only phase that lands these files
 * before Geyser initialises, regardless of plugin load order. Calling it from {@code onEnable}
 * would arrive one restart too late. See {@code RedstoneStuffPlugin}'s class javadoc for the
 * caller-side half of this contract; wiring the call itself is a later task, not this one.
 *
 * <p>This class takes {@link Path} and {@link Logger} parameters only -- never a {@code
 * JavaPlugin}, {@code Server}, or {@code Plugin} -- so it can be exercised in a plain JUnit test
 * against a {@code @TempDir}, with no server running, exactly as it runs in production.
 *
 * <h2>Write semantics: write-if-absent-or-stale, never clobber</h2>
 *
 * <p>The Bedrock pack ({@code packs/redstone-stuff-<version>.mcpack}) is version-stamped in its
 * own filename, so "ours and current" is simply "a file with this exact name already exists" --
 * if it does, we leave it alone; if an older-versioned sibling exists, it is deleted so {@code
 * packs/} does not accumulate one file per release forever.
 *
 * <p>The mappings JSON ({@code custom_mappings/redstone-stuff.json}) has a filename fixed by
 * Geyser's own convention, so it cannot carry a version in its name. Instead, every time this
 * class writes that file it also writes a sidecar, {@code redstone-stuff.json.sha256}, containing
 * the SHA-256 of the exact bytes just written. On a later run:
 *
 * <ul>
 *   <li>No mappings file -&gt; write it (fresh install).
 *   <li>Mappings file present, no sidecar -&gt; provenance is unknown (predates this mechanism, or
 *       an operator dropped in their own file); left alone rather than guessed at.
 *   <li>Mappings file present, sidecar present, but the file's current hash does not match the
 *       sidecar -&gt; the file changed since we wrote it, i.e. an operator edited it; left alone.
 *   <li>Mappings file present, sidecar matches the file's current hash, and that hash also matches
 *       the bundled resource's hash -&gt; ours and current; left alone, silently.
 *   <li>Mappings file present, sidecar matches the file's current hash, but that hash does
 *       <em>not</em> match the bundled resource's hash -&gt; ours, but from an older plugin
 *       version (the bundled resource only changes between releases); replaced, and the sidecar
 *       updated.
 * </ul>
 *
 * <p>In short: we only ever overwrite a file we can prove, by hash, that we ourselves wrote and
 * that nothing has touched since. Anything else is treated as an operator's and left untouched.
 *
 * <h2>Failure behaviour</h2>
 *
 * <p>Every IO failure is caught at the point it happens, logged as a WARNING naming the path and
 * cause, and does not propagate. This runs in {@code onLoad()}; an uncaught exception there can
 * prevent the plugin, or the server, from starting. Bedrock texture installation failing is never
 * a reason to take a server down.
 */
public final class GeyserAssetInstaller {

    /**
     * Data-folder names this class will look for next to our own plugin's data folder.
     *
     * <p>Deliberately a list of one. Geyser's Spigot/Paper platform jar's {@code plugin.yml} names
     * it {@code Geyser-Spigot}, and Bukkit derives a plugin's data folder from that {@code name},
     * not from the jar's filename -- so the folder name is stable regardless of how an operator
     * names or renames the jar on disk. Guessing further alternate spellings would risk writing
     * Bedrock assets into some unrelated plugin's folder that happens to match a guessed name; if
     * a real alternate spelling is ever found in the wild, add it here with a comment citing the
     * evidence rather than speculatively widening this list.
     */
    private static final List<String> GEYSER_DIRECTORY_NAMES = List.of("Geyser-Spigot");

    private static final String MAPPINGS_RESOURCE = "/geyser/redstone-stuff.json";
    private static final String MAPPINGS_FILENAME = "redstone-stuff.json";
    private static final String MAPPINGS_HASH_SIDECAR = MAPPINGS_FILENAME + ".sha256";

    private static final String[] BEDROCK_PACK_ENTRIES = {
        "manifest.json",
        "pack_icon.png",
        "textures/item_texture.json",
        "textures/items/redstone_sword.png"
    };
    private static final String MCPACK_PREFIX = "redstone-stuff-";
    private static final String MCPACK_SUFFIX = ".mcpack";

    private static final String ENABLE_CUSTOM_CONTENT_KEY = "enable-custom-content";

    private GeyserAssetInstaller() {}

    /**
     * Installs the Geyser mappings JSON and the Bedrock {@code .mcpack} into Geyser's data folder,
     * if one is found under {@code pluginsDirectory}. Does nothing, at INFO not WARNING, if no
     * Geyser installation is detected -- a Java-only server must never see a warning about a
     * Bedrock feature it does not use.
     *
     * <p>Never throws. Every failure is caught, logged as a WARNING with the offending path, and
     * swallowed so a Bedrock-asset problem can never fail plugin or server startup.
     *
     * @param pluginsDirectory the server's {@code plugins/} directory -- our own plugin's data
     *     folder's parent -- searched for a Geyser data folder next to our own
     * @param pluginVersion this plugin's version string, used to version-stamp the {@code
     *     .mcpack} filename
     * @param logger where INFO and WARNING messages are written
     */
    public static void install(Path pluginsDirectory, String pluginVersion, Logger logger) {
        Objects.requireNonNull(pluginsDirectory, "pluginsDirectory must not be null");
        Objects.requireNonNull(pluginVersion, "pluginVersion must not be null");
        Objects.requireNonNull(logger, "logger must not be null");

        try {
            Optional<Path> geyserDirectory = locateGeyserDirectory(pluginsDirectory);
            if (geyserDirectory.isEmpty()) {
                logger.info("No Geyser installation found under " + pluginsDirectory
                        + "; skipping Bedrock asset installation.");
                return;
            }

            Path geyserDir = geyserDirectory.get();
            installMappings(geyserDir, logger);
            installPack(geyserDir, pluginVersion, logger);
            checkEnableCustomContent(geyserDir, logger);
        } catch (RuntimeException e) {
            // Last-resort safety net. Every anticipated failure is already caught closer to its
            // source with a more specific message; this exists only so a bug here can never take
            // onLoad(), and therefore the server, down with it.
            logger.warning("Unexpected failure installing Geyser/Bedrock assets under "
                    + pluginsDirectory + ": " + e);
        }
    }

    private static Optional<Path> locateGeyserDirectory(Path pluginsDirectory) {
        for (String name : GEYSER_DIRECTORY_NAMES) {
            Path candidate = pluginsDirectory.resolve(name);
            if (Files.isDirectory(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------------
    // custom_mappings/redstone-stuff.json
    // ---------------------------------------------------------------------

    private static void installMappings(Path geyserDir, Logger logger) {
        Path mappingsDir = geyserDir.resolve("custom_mappings");
        Path mappingsFile = mappingsDir.resolve(MAPPINGS_FILENAME);
        Path hashFile = mappingsDir.resolve(MAPPINGS_HASH_SIDECAR);

        try {
            byte[] bundled = readResource(MAPPINGS_RESOURCE);
            String bundledHash = sha256Hex(bundled);

            Files.createDirectories(mappingsDir);

            if (Files.exists(mappingsFile)) {
                if (!Files.exists(hashFile)) {
                    // Unknown provenance: could be an operator's own file. Never guess.
                    return;
                }
                String recordedHash = Files.readString(hashFile).strip();
                String onDiskHash = sha256Hex(Files.readAllBytes(mappingsFile));
                if (!recordedHash.equals(onDiskHash)) {
                    // The file changed since we last wrote it -- an operator edited it.
                    return;
                }
                if (recordedHash.equals(bundledHash)) {
                    // Ours and current. Leave alone, silently -- no per-boot log noise.
                    return;
                }
                // Ours, but from an older plugin version. Falls through to overwrite below.
            }

            Files.write(mappingsFile, bundled);
            Files.writeString(hashFile, bundledHash);
        } catch (IOException e) {
            logger.warning("Failed to install Geyser custom item mappings at " + mappingsFile
                    + ": " + e);
        }
    }

    // ---------------------------------------------------------------------
    // packs/redstone-stuff-<version>.mcpack
    // ---------------------------------------------------------------------

    private static void installPack(Path geyserDir, String pluginVersion, Logger logger) {
        Path packsDir = geyserDir.resolve("packs");
        String targetFilename = MCPACK_PREFIX + pluginVersion + MCPACK_SUFFIX;
        Path targetFile = packsDir.resolve(targetFilename);

        try {
            Files.createDirectories(packsDir);

            if (Files.exists(targetFile)) {
                // Version-stamped filename already present: ours and current. Leave alone.
                return;
            }

            byte[] packBytes = buildMcpackBytes();
            removeStalePacks(packsDir, targetFilename, logger);
            Files.write(targetFile, packBytes);
        } catch (IOException e) {
            logger.warning("Failed to install Bedrock resource pack at " + targetFile + ": " + e);
        }
    }

    private static void removeStalePacks(Path packsDir, String currentFilename, Logger logger)
            throws IOException {
        try (DirectoryStream<Path> stream =
                Files.newDirectoryStream(packsDir, MCPACK_PREFIX + "*" + MCPACK_SUFFIX)) {
            for (Path candidate : stream) {
                if (!candidate.getFileName().toString().equals(currentFilename)) {
                    try {
                        Files.delete(candidate);
                    } catch (IOException e) {
                        logger.warning("Failed to remove stale Bedrock resource pack " + candidate
                                + ": " + e);
                    }
                }
            }
        }
    }

    private static byte[] buildMcpackBytes() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            for (String entryName : BEDROCK_PACK_ENTRIES) {
                byte[] data = readResource("/bedrock/" + entryName);
                zip.putNextEntry(new ZipEntry(entryName));
                zip.write(data);
                zip.closeEntry();
            }
        }
        return buffer.toByteArray();
    }

    // ---------------------------------------------------------------------
    // enable-custom-content detection
    // ---------------------------------------------------------------------

    /**
     * Warns, with the exact remedy, if Geyser's own {@code config.yml} is readable, parses, and
     * has {@code enable-custom-content} absent or {@code false} -- the single most likely reason a
     * correct install still shows no Bedrock texture (Geyser ignores custom items entirely without
     * it). Never edits the file. Says nothing if the file cannot be found, read, or parsed: we
     * never warn about a file we failed to understand.
     */
    private static void checkEnableCustomContent(Path geyserDir, Logger logger) {
        Path configPath = geyserDir.resolve("config.yml");
        if (!Files.isRegularFile(configPath)) {
            return;
        }

        String content;
        try {
            content = Files.readString(configPath);
        } catch (IOException e) {
            return;
        }

        YamlConfiguration config = new YamlConfiguration();
        try {
            config.loadFromString(content);
        } catch (InvalidConfigurationException e) {
            return;
        }

        boolean enabled = config.getBoolean(ENABLE_CUSTOM_CONTENT_KEY, false);
        if (!enabled) {
            logger.warning("Geyser's config.yml at " + configPath + " does not have '"
                    + ENABLE_CUSTOM_CONTENT_KEY + ": true'. Without it, Geyser ignores all custom "
                    + "items -- including the Redstone Sword's Bedrock texture -- silently. Set '"
                    + ENABLE_CUSTOM_CONTENT_KEY + ": true' in that file and restart Geyser.");
        }
    }

    // ---------------------------------------------------------------------
    // shared helpers
    // ---------------------------------------------------------------------

    private static byte[] readResource(String resourcePath) throws IOException {
        try (InputStream in = GeyserAssetInstaller.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IOException("Bundled resource not found on classpath: " + resourcePath);
            }
            return in.readAllBytes();
        }
    }

    private static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is guaranteed by the JDK spec on every conforming implementation.
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", e);
        }
    }
}
