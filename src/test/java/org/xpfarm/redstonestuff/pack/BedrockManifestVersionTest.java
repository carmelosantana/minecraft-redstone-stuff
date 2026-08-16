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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.yaml.snakeyaml.Yaml;

/**
 * Guards two release-time cache traps in the Bedrock pack that nothing else in the build catches.
 *
 * <h2>Manifest version must track {@code pom.xml}</h2>
 *
 * <p>Bedrock clients cache a resource pack by {@code header.uuid} + {@code header.version}. The
 * {@code .mcpack} filename {@link org.xpfarm.redstonestuff.geyser.GeyserAssetInstaller} writes is
 * version-stamped (from {@code pluginVersion}), but the {@code manifest.json} <em>inside</em> that
 * pack is not interpolated at build time -- {@code pack/**} and {@code bedrock/**} are deliberately
 * excluded from Maven resource filtering in {@code pom.xml} (filtering would corrupt the PNGs also
 * shipped there), so {@code ${project.version}} cannot be substituted into it. That means a plugin
 * version bump with unchanged art is harmless, but a plugin version bump that also changes the
 * Bedrock art -- with the manifest version left behind by mistake -- is not: returning Bedrock
 * players keep whatever texture their client already cached under that unchanged version, forever,
 * with no error anywhere. This test makes that mistake fail the build instead of a real Bedrock
 * player's client.
 *
 * <p>{@code pom.xml} is XML, not YAML, so it is parsed with the JDK's own {@link
 * DocumentBuilderFactory} rather than the SnakeYAML already used elsewhere in this package --
 * adding a dependency to parse it would violate the task brief's "no new Maven dependency" rule,
 * and the JDK's own XML parser needs nothing extra.
 *
 * <h2>Java and Bedrock item textures must stay byte-identical</h2>
 *
 * <p>{@code tools/generate_textures.py} writes both {@code
 * pack/assets/redstone_stuff/textures/item/redstone_sword.png} and {@code
 * bedrock/textures/items/redstone_sword.png} from the same source image, so the two are
 * byte-identical today -- but nothing enforces that after a hand-edit to just one tree. This test
 * does.
 */
final class BedrockManifestVersionTest {

    private static final Path POM = Path.of("pom.xml");
    private static final Path MANIFEST =
            Path.of("src", "main", "resources", "bedrock", "manifest.json");

    private static final Path JAVA_ITEM_TEXTURE = Path.of("src", "main", "resources", "pack",
            "assets", "redstone_stuff", "textures", "item", "redstone_sword.png");
    private static final Path BEDROCK_ITEM_TEXTURE = Path.of("src", "main", "resources", "bedrock",
            "textures", "items", "redstone_sword.png");

    /**
     * Reads the top-level {@code <project><version>} element from {@code pom.xml} -- never a
     * dependency's {@code <version>}, of which the file has several -- and returns it as {@code
     * [major, minor, patch]}, matching the {@code [int, int, int]} shape Bedrock manifests use.
     */
    private static int[] pomVersionParts() throws ParserConfigurationException, IOException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc;
        try (InputStream in = Files.newInputStream(POM)) {
            doc = builder.parse(in);
        }

        Element project = doc.getDocumentElement();
        String version = null;
        NodeList children = project.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE && "version".equals(child.getNodeName())) {
                version = child.getTextContent().strip();
                break;
            }
        }
        assertNotNull(version, POM + " has no top-level <project><version> element");

        String[] segments = version.split("\\.");
        assertEquals(3, segments.length,
                "pom.xml <version> \"" + version + "\" is not major.minor.patch");
        return new int[] {Integer.parseInt(segments[0]), Integer.parseInt(segments[1]),
                Integer.parseInt(segments[2])};
    }

    private static Map<String, Object> manifest() throws IOException {
        try (InputStream in = Files.newInputStream(MANIFEST)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = (Map<String, Object>) new Yaml().load(in);
            return parsed;
        }
    }

    private static int[] toIntArray(List<Object> versionList) {
        return versionList.stream().mapToInt(v -> ((Number) v).intValue()).toArray();
    }

    @Test
    void headerVersionMatchesPomVersion()
            throws IOException, ParserConfigurationException, SAXException {
        int[] pomVersion = pomVersionParts();

        Map<String, Object> manifest = manifest();
        @SuppressWarnings("unchecked")
        Map<String, Object> header = (Map<String, Object>) manifest.get("header");
        assertNotNull(header, "manifest must declare a header object");
        @SuppressWarnings("unchecked")
        List<Object> headerVersion = (List<Object>) header.get("version");
        assertNotNull(headerVersion, "header.version is required");

        assertArrayEquals(pomVersion, toIntArray(headerVersion),
                "bedrock/manifest.json header.version " + headerVersion + " must match pom.xml's "
                        + "<version> " + java.util.Arrays.toString(pomVersion) + " -- a version "
                        + "bump that forgets this leaves returning Bedrock players on a stale "
                        + "cached texture with no error");
    }

    @Test
    void moduleVersionMatchesPomVersion()
            throws IOException, ParserConfigurationException, SAXException {
        int[] pomVersion = pomVersionParts();

        Map<String, Object> manifest = manifest();
        @SuppressWarnings("unchecked")
        List<Object> modules = (List<Object>) manifest.get("modules");
        assertNotNull(modules, "manifest must declare a modules array");
        assertTrue(!modules.isEmpty(), "manifest must declare at least one module");
        @SuppressWarnings("unchecked")
        Map<String, Object> module = (Map<String, Object>) modules.get(0);
        @SuppressWarnings("unchecked")
        List<Object> moduleVersion = (List<Object>) module.get("version");
        assertNotNull(moduleVersion, "modules[0].version is required");

        assertArrayEquals(pomVersion, toIntArray(moduleVersion),
                "bedrock/manifest.json modules[0].version " + moduleVersion + " must match "
                        + "pom.xml's <version> " + java.util.Arrays.toString(pomVersion));
    }

    @Test
    void javaAndBedrockItemTexturesAreByteIdentical() throws IOException {
        byte[] javaBytes = Files.readAllBytes(JAVA_ITEM_TEXTURE);
        byte[] bedrockBytes = Files.readAllBytes(BEDROCK_ITEM_TEXTURE);

        assertArrayEquals(javaBytes, bedrockBytes,
                "Java pack texture " + JAVA_ITEM_TEXTURE + " and Bedrock pack texture "
                        + BEDROCK_ITEM_TEXTURE + " must stay byte-identical -- both are meant to "
                        + "come from the same source image via tools/generate_textures.py, and a "
                        + "hand-edit to only one tree would silently give the two editions "
                        + "different art");
    }
}
