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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.xpfarm.redstonestuff.item.RedstoneSword;
import org.yaml.snakeyaml.Yaml;

/**
 * Pins {@code geyser/redstone-stuff.json}, the Geyser custom-item mapping that gives the Redstone
 * Sword a Bedrock appearance, against the values Geyser and {@link RedstoneSword} both require.
 *
 * <p>See {@link org.xpfarm.redstonestuff.geyser.GeyserAssetInstaller} for how this file reaches a
 * running Geyser instance; this test only pins the shipped source file's content.
 */
final class GeyserMappingTest {

    private static final Path MAPPING_FILE =
            Path.of("src", "main", "resources", "geyser", "redstone-stuff.json");

    private static Map<String, Object> mapping() throws IOException {
        try (InputStream in = Files.newInputStream(MAPPING_FILE)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = (Map<String, Object>) new Yaml().load(in);
            return parsed;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstDiamondSwordEntry(Map<String, Object> parsed) {
        Map<String, Object> items = (Map<String, Object>) parsed.get("items");
        assertNotNull(items, "mapping must declare an \"items\" object");
        List<Object> diamondSwordEntries = (List<Object>) items.get("minecraft:diamond_sword");
        assertNotNull(diamondSwordEntries, "mapping must remap minecraft:diamond_sword");
        assertFalse(diamondSwordEntries.isEmpty());
        return (Map<String, Object>) diamondSwordEntries.get(0);
    }

    @Test
    void mappingParsesWithFormatVersion2() throws IOException {
        Map<String, Object> parsed = mapping();
        // v1 custom mappings are deprecated by Geyser; this pack must use v2.
        assertEquals(2, parsed.get("format_version"));
    }

    @Test
    void modelMatchesTheItemModelKeyRedstoneSwordSets() throws IOException {
        Map<String, Object> entry = firstDiamondSwordEntry(mapping());

        // RedstoneSword.ITEM_MODEL_KEY is a public constant and NamespacedKey#toString() is plain
        // regex validation with no CraftBukkit dependency, so it is safe and meaningful to read
        // directly from a plain JUnit test (no running server required).
        assertEquals(RedstoneSword.ITEM_MODEL_KEY.toString(), entry.get("model"));
        // Spelled out too, so a future accidental change to both sides together still fails loud.
        assertEquals("redstone_stuff:redstone_sword", entry.get("model"));
    }

    @Test
    void displayHandheldIsTrue() throws IOException {
        Map<String, Object> entry = firstDiamondSwordEntry(mapping());

        @SuppressWarnings("unchecked")
        Map<String, Object> bedrockOptions = (Map<String, Object>) entry.get("bedrock_options");
        assertNotNull(bedrockOptions, "mapping entry must declare bedrock_options");

        // Without this, the sword renders flat in a Bedrock player's hand instead of held at an
        // angle like a tool/weapon.
        assertEquals(Boolean.TRUE, bedrockOptions.get("display_handheld"));
    }

    @Test
    void bedrockIdentifierIsNotInTheMinecraftNamespace() throws IOException {
        Map<String, Object> entry = firstDiamondSwordEntry(mapping());
        String bedrockIdentifier = (String) entry.get("bedrock_identifier");
        assertNotNull(bedrockIdentifier);

        // Geyser forbids custom items from claiming the minecraft: namespace, which is reserved
        // for vanilla Bedrock items.
        assertFalse(bedrockIdentifier.startsWith("minecraft:"),
                "bedrock_identifier must not be in the minecraft namespace: " + bedrockIdentifier);
        assertTrue(bedrockIdentifier.startsWith("redstone_stuff:"),
                "bedrock_identifier must be in the redstone_stuff namespace: " + bedrockIdentifier);
    }
}
