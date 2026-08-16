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
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.stream.Collectors;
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
 *   <li>Mappings file present, no sidecar, and its content's hash does not match the bundled
 *       resource's hash -&gt; provenance is unknown (predates this mechanism, or an operator
 *       dropped in their own file); left alone rather than guessed at.
 *   <li>Mappings file present, no sidecar, but its content's hash <em>does</em> match the bundled
 *       resource's hash -&gt; almost certainly our own previous write that succeeded on the
 *       mappings file but failed, or was interrupted, before the sidecar was written. The content
 *       needs no change; only the sidecar is (re)written, restoring the pairing so future runs
 *       stop treating this as unknown provenance.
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

    /**
     * Every path the {@code enable-custom-content} flag is known to live at, most current first.
     *
     * <p>Geyser 2.11 nests it under the top-level {@code gameplay:} section. Older configs had it
     * at the root. Checking only the root produced a WARNING on every boot of a correctly
     * configured 2.11 server -- found at runtime on a real Geyser 2.11.1 stack, where Geyser
     * logged {@code Registered 2 custom items} immediately after we had warned that it would
     * ignore them. The flag counts as set if it is true at ANY known path; a stale extra path can
     * only ever suppress a false warning, never cause one.
     */
    private static final String[] ENABLE_CUSTOM_CONTENT_PATHS = {
        "gameplay." + ENABLE_CUSTOM_CONTENT_KEY,
        ENABLE_CUSTOM_CONTENT_KEY,
    };

    private GeyserAssetInstaller() {}

    /**
     * Installs the Geyser mappings JSON and the Bedrock {@code .mcpack} into Geyser's data folder,
     * if one is found under {@code pluginsDirectory}. Does nothing, at INFO not WARNING, if no
     * Geyser installation is detected -- a Java-only server must never see a warning about a
     * Bedrock feature it does not use.
     *
     * <p>Never throws, for any input, including {@code null} arguments. Every failure is caught,
     * logged as a WARNING with the offending path, and swallowed so a Bedrock-asset problem can
     * never fail plugin or server startup. If {@code logger} itself is {@code null} there is
     * nothing safe to log to, so this method does nothing at all rather than throw.
     *
     * @param pluginsDirectory the server's {@code plugins/} directory -- our own plugin's data
     *     folder's parent -- searched for a Geyser data folder next to our own
     * @param pluginVersion this plugin's version string, used to version-stamp the {@code
     *     .mcpack} filename
     * @param logger where INFO and WARNING messages are written
     */
    public static void install(Path pluginsDirectory, String pluginVersion, Logger logger) {
        if (logger == null) {
            // No safe place to report the problem -- and this method must never throw -- so do
            // nothing.
            return;
        }
        if (pluginsDirectory == null || pluginVersion == null) {
            logger.warning("GeyserAssetInstaller.install() called with a null argument "
                    + "(pluginsDirectory=" + pluginsDirectory + ", pluginVersion=" + pluginVersion
                    + "); skipping Bedrock asset installation.");
            return;
        }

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
            // The enable-custom-content advisory deliberately does NOT run here.
            // See verifyCustomContentEnabled(Path, Logger), which the plugin calls from onEnable().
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
                    // No sidecar. Rather than assume "unknown provenance" outright, check whether
                    // the on-disk content already byte-matches what we would write: if it does,
                    // this is almost certainly our own previous run, which wrote the mappings file
                    // successfully but then failed (or was interrupted) before writing the
                    // sidecar. In that case the content needs no change -- only the sidecar is
                    // missing -- so we restore just the sidecar and stop, instead of leaving this
                    // pairing broken forever. If the content does not match, we genuinely cannot
                    // tell whether this is an operator's own file, so it is left alone.
                    String onDiskHash = sha256Hex(Files.readAllBytes(mappingsFile));
                    if (onDiskHash.equals(bundledHash)) {
                        Files.writeString(hashFile, bundledHash);
                    }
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
        String safeVersion = sanitizePluginVersion(pluginVersion, logger);
        String targetFilename = MCPACK_PREFIX + safeVersion + MCPACK_SUFFIX;
        Path targetFile = packsDir.resolve(targetFilename);

        try {
            Files.createDirectories(packsDir);

            if (Files.exists(targetFile)) {
                // Version-stamped filename already present: ours and current. Leave alone.
                return;
            }

            byte[] packBytes = buildMcpackBytes();

            // Write the new pack to a temp file in the same directory first, and only move it
            // into place -- atomically, where the filesystem supports it -- once the write is
            // confirmed to have succeeded. This guarantees Geyser (which just scans packs/) never
            // sees a partially written .mcpack, and that stale packs are only removed once the
            // replacement has actually landed: if the write fails, the previous, working pack (if
            // any) is untouched.
            Path tempFile = Files.createTempFile(packsDir, MCPACK_PREFIX, ".mcpack.tmp");
            try {
                Files.write(tempFile, packBytes);
                try {
                    Files.move(tempFile, targetFile, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    // Filesystem doesn't support an atomic rename (e.g. across filesystem
                    // boundaries) -- fall back to a plain move rather than letting this propagate.
                    Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                // Best-effort cleanup only: after a successful move above, tempFile no longer
                // exists (it was renamed to targetFile), so this is a harmless no-op. But a
                // finally block runs even when the try above completed successfully, so letting a
                // cleanup IOException escape from here would replace a *successful* install with
                // a caught exception below reporting install failure, and skip removeStalePacks()
                // for an install that actually succeeded. Cleanup failure is swallowed -- logged,
                // not propagated -- so it can never masquerade as an install failure.
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException e) {
                    logger.warning("Failed to clean up temporary file " + tempFile
                            + " after installing the Bedrock resource pack: " + e);
                }
            }

            // Only remove older-versioned packs now that the new one is confirmed on disk.
            removeStalePacks(packsDir, targetFilename, logger);
        } catch (IOException e) {
            logger.warning("Failed to install Bedrock resource pack at " + targetFile + ": " + e);
        }
    }

    /**
     * Guards against a version string that would otherwise be interpolated verbatim into a
     * filename. Not attacker-controlled today -- {@code pluginVersion} comes from build metadata
     * -- but this is a cheap, defensive check. Path separators or a null byte would let the
     * "filename" escape {@code packs/}; anything else outside a conservative allow-list is
     * replaced rather than risking an invalid or surprising filename on any target filesystem.
     */
    private static String sanitizePluginVersion(String pluginVersion, Logger logger) {
        if (pluginVersion.chars().allMatch(GeyserAssetInstaller::isSafeVersionChar)
                && !pluginVersion.isEmpty()
                && !pluginVersion.equals(".")
                && !pluginVersion.equals("..")) {
            return pluginVersion;
        }

        String sanitized = pluginVersion.chars()
                .mapToObj(c -> isSafeVersionChar(c) ? String.valueOf((char) c) : "_")
                .collect(Collectors.joining());
        if (sanitized.isEmpty() || sanitized.equals(".") || sanitized.equals("..")) {
            sanitized = "unknown";
        }
        logger.warning("Plugin version \"" + pluginVersion + "\" contains characters unsafe for a "
                + "filename; sanitised to \"" + sanitized + "\" for the Bedrock pack filename.");
        return sanitized;
    }

    private static boolean isSafeVersionChar(int c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '.' || c == '-' || c == '_' || c == '+';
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
    /**
     * Warns if Geyser will ignore our custom items, and <b>must be called from {@code onEnable},
     * never {@code onLoad}</b>.
     *
     * <p>Geyser writes and upgrades its own {@code config.yml} during <em>its</em> enable. Our
     * asset installation has to run in {@code onLoad} (Geyser reads {@code custom_mappings/}
     * during its enable, so writing later is too late) -- but at that moment Geyser's config may
     * not exist yet, or may not yet have been upgraded to contain this key. Running the advisory
     * there races Geyser's own config generation.
     *
     * <p>That race is not theoretical. On a full-roster fresh-volume stack this warned at
     * 12:27:35 that Geyser would ignore all custom items; Geyser enabled at 12:27:39, and logged
     * {@code Registered 2 custom items} at 12:27:42 with {@code enable-custom-content: true}
     * plainly present in the config. The single-plugin stack, with a different load order, did not
     * reproduce it -- which is exactly what makes it worth pinning here in prose.
     *
     * <p>{@code onEnable} has no such problem: this plugin declares no dependency on Geyser, but
     * Paper runs every {@code onLoad} before any {@code onEnable}, and Geyser's config is written
     * by the time any plugin is enabling. Reading it there is stable regardless of plugin order.
     *
     * @param pluginsDirectory the plugins directory, as passed to
     *     {@link #install(Path, String, Logger)}
     */
    public static void verifyCustomContentEnabled(Path pluginsDirectory, Logger logger) {
        if (logger == null) {
            return;
        }
        if (pluginsDirectory == null) {
            return;
        }
        try {
            locateGeyserDirectory(pluginsDirectory)
                    .ifPresent(geyserDir -> checkEnableCustomContent(geyserDir, logger));
        } catch (RuntimeException e) {
            // Same fail-safe posture as install(): an advisory must never break enabling.
            logger.warning("Unexpected failure checking Geyser's enable-custom-content setting: " + e);
        }
    }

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

        for (String path : ENABLE_CUSTOM_CONTENT_PATHS) {
            if (config.getBoolean(path, false)) {
                return;
            }
        }

        logger.warning("Geyser's config.yml at " + configPath + " does not have '"
                + ENABLE_CUSTOM_CONTENT_KEY + ": true' (checked " + String.join(" and ",
                        ENABLE_CUSTOM_CONTENT_PATHS) + "). Without it, Geyser ignores all custom "
                + "items -- including the Redstone Sword's Bedrock texture -- silently. Set '"
                + ENABLE_CUSTOM_CONTENT_KEY + ": true' under the 'gameplay:' section of that file "
                + "and restart Geyser.");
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
