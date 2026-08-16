/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.pack;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Verifies the four-way naming contract that has to hold for a Bedrock item texture to resolve at
 * all, plus the Bedrock pack manifest's UUID hygiene.
 *
 * <h2>The four-way contract</h2>
 *
 * <p>A Bedrock texture only shows up if all four of these independently-authored files agree on
 * the same name:
 *
 * <ol>
 *   <li>{@code bedrock_options.icon} in {@code geyser/redstone-stuff.json}
 *   <li>the key under {@code texture_data} in {@code bedrock/textures/item_texture.json}
 *   <li>the {@code textures} path nested under that key
 *   <li>the actual PNG file on disk that path names
 * </ol>
 *
 * <p>Any single mismatch yields the purple/black missing-texture checkerboard on Bedrock, with
 * nothing in any log pointing at which of the four files is wrong. Nothing else in this pipeline
 * checks this; Maven copies both packs verbatim and Geyser only discovers a mismatch at runtime,
 * in front of a player.
 */
final class BedrockNameContractTest {

    private static final Path GEYSER_MAPPING =
            Path.of("src", "main", "resources", "geyser", "redstone-stuff.json");
    private static final Path ITEM_TEXTURE_JSON =
            Path.of("src", "main", "resources", "bedrock", "textures", "item_texture.json");
    private static final Path BEDROCK_ROOT = Path.of("src", "main", "resources", "bedrock");
    private static final Path MANIFEST = BEDROCK_ROOT.resolve("manifest.json");

    private static Map<String, Object> parseJson(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = (Map<String, Object>) new Yaml().load(in);
            return parsed;
        }
    }

    @Test
    void bedrockIconNameLinksAllFourFilesToTheSamePng() throws IOException {
        // 1. bedrock_options.icon in the Geyser mapping.
        Map<String, Object> mapping = parseJson(GEYSER_MAPPING);
        @SuppressWarnings("unchecked")
        Map<String, Object> items = (Map<String, Object>) mapping.get("items");
        @SuppressWarnings("unchecked")
        List<Object> entries = (List<Object>) items.get("minecraft:diamond_sword");
        @SuppressWarnings("unchecked")
        Map<String, Object> entry = (Map<String, Object>) entries.get(0);
        @SuppressWarnings("unchecked")
        Map<String, Object> bedrockOptions = (Map<String, Object>) entry.get("bedrock_options");
        String icon = (String) bedrockOptions.get("icon");
        assertNotNull(icon, "geyser mapping must declare bedrock_options.icon");

        // 2. the key under texture_data in item_texture.json.
        Map<String, Object> itemTexture = parseJson(ITEM_TEXTURE_JSON);
        @SuppressWarnings("unchecked")
        Map<String, Object> textureData = (Map<String, Object>) itemTexture.get("texture_data");
        assertNotNull(textureData, "item_texture.json must declare texture_data");
        assertTrue(textureData.containsKey(icon),
                "texture_data has no entry for icon \"" + icon + "\" declared in the geyser mapping");

        // 3. the textures path nested under that key.
        @SuppressWarnings("unchecked")
        Map<String, Object> textureEntry = (Map<String, Object>) textureData.get(icon);
        String texturePath = (String) textureEntry.get("textures");
        assertNotNull(texturePath, "texture_data entry \"" + icon + "\" must declare a textures path");

        // 4. the actual PNG on disk that path names, relative to the bedrock pack root.
        Path png = BEDROCK_ROOT.resolve(texturePath + ".png");
        assertTrue(Files.exists(png),
                "texture_data entry \"" + icon + "\" points at " + png + " which does not exist");
    }

    @Test
    void manifestParsesWithFormatVersion2() throws IOException {
        Map<String, Object> manifest = parseJson(MANIFEST);
        assertEquals(2, manifest.get("format_version"));
    }

    @Test
    void headerAndModuleUuidsAreValidAndDistinct() throws IOException {
        Map<String, Object> manifest = parseJson(MANIFEST);

        @SuppressWarnings("unchecked")
        Map<String, Object> header = (Map<String, Object>) manifest.get("header");
        assertNotNull(header, "manifest must declare a header object");
        String headerUuid = (String) header.get("uuid");
        assertNotNull(headerUuid, "header.uuid is required");

        @SuppressWarnings("unchecked")
        List<Object> modules = (List<Object>) manifest.get("modules");
        assertNotNull(modules, "manifest must declare a modules array");
        assertTrue(!modules.isEmpty(), "manifest must declare at least one module");
        @SuppressWarnings("unchecked")
        Map<String, Object> module = (Map<String, Object>) modules.get(0);
        String moduleUuid = (String) module.get("uuid");
        assertNotNull(moduleUuid, "modules[0].uuid is required");

        // UUID.fromString throws IllegalArgumentException on anything syntactically invalid.
        assertDoesNotThrow(() -> UUID.fromString(headerUuid), "header.uuid is not a valid UUID: " + headerUuid);
        assertDoesNotThrow(() -> UUID.fromString(moduleUuid), "modules[0].uuid is not a valid UUID: " + moduleUuid);

        // Two identical UUIDs is a classic Bedrock pack error that makes the pack fail to load.
        assertNotEquals(headerUuid, moduleUuid, "header and module UUIDs must be different");
    }
}
