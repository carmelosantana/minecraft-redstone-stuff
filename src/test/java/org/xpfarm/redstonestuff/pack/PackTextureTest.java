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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies every shipped PNG -- Java pack and Bedrock pack alike -- is square with a power-of-two
 * side, and that the item texture specifically is 16x16.
 *
 * <h2>Why this matters</h2>
 *
 * <p>A single non-power-of-two texture in a resource pack degrades or disables mipmapping
 * game-wide, not just for the offending item -- a real, silent, pack-wide regression that nothing
 * else in this pipeline checks. Maven copies PNGs into the JAR unfiltered and never inspects them.
 *
 * <h2>Why raw header bytes instead of an image library</h2>
 *
 * <p>The task brief asks for no new Maven dependency. {@code javax.imageio} (JDK-bundled) would
 * also work, but a PNG's width and height live at a fixed byte offset in the IHDR chunk that heads
 * every valid PNG file, so reading them directly needs no library at all: bytes 16-19 are the
 * width and bytes 20-23 are the height, both big-endian 32-bit integers.
 */
final class PackTextureTest {

    private static final Path PACK_ROOT = Path.of("src", "main", "resources", "pack");
    private static final Path BEDROCK_ROOT = Path.of("src", "main", "resources", "bedrock");

    private static final Path ITEM_TEXTURE = PACK_ROOT.resolve("assets").resolve("redstone_stuff")
            .resolve("textures").resolve("item").resolve("redstone_sword.png");

    private record Dimensions(int width, int height) {}

    /**
     * Reads width and height straight out of a PNG's IHDR chunk, which always starts at byte 16
     * of a well-formed PNG (8-byte signature + 4-byte length + 4-byte "IHDR" type).
     */
    private static Dimensions pngDimensions(Path png) throws IOException {
        byte[] header = new byte[24];
        try (InputStream in = Files.newInputStream(png)) {
            int read = in.readNBytes(header, 0, header.length);
            assertEquals(header.length, read, png + " is too short to be a valid PNG");
        }

        assertEquals((byte) 0x89, header[0], png + " does not start with the PNG signature");
        assertEquals('P', (char) header[1]);
        assertEquals('N', (char) header[2]);
        assertEquals('G', (char) header[3]);

        int width = readBigEndianInt(header, 16);
        int height = readBigEndianInt(header, 20);
        return new Dimensions(width, height);
    }

    private static int readBigEndianInt(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }

    private static boolean isPowerOfTwo(int n) {
        return n > 0 && (n & (n - 1)) == 0;
    }

    private static List<Path> findPngs(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".png"))
                    .sorted()
                    .toList();
        }
    }

    @Test
    void everyJavaPackTextureIsSquareAndPowerOfTwo() throws IOException {
        List<Path> pngs = findPngs(PACK_ROOT);
        assertFalse(pngs.isEmpty(), "no PNGs found under " + PACK_ROOT + " -- did the pack move?");
        for (Path png : pngs) {
            assertSquarePowerOfTwo(png);
        }
    }

    @Test
    void everyBedrockPackTextureIsSquareAndPowerOfTwo() throws IOException {
        List<Path> pngs = findPngs(BEDROCK_ROOT);
        assertFalse(pngs.isEmpty(), "no PNGs found under " + BEDROCK_ROOT + " -- did the pack move?");
        for (Path png : pngs) {
            assertSquarePowerOfTwo(png);
        }
    }

    private static void assertSquarePowerOfTwo(Path png) throws IOException {
        Dimensions dims = pngDimensions(png);
        assertEquals(dims.width(), dims.height(), png + " is not square: " + dims);
        assertTrue(isPowerOfTwo(dims.width()),
                png + " has non-power-of-two dimensions " + dims
                        + " -- this degrades or disables mipmapping game-wide");
    }

    @Test
    void itemTextureIs16x16() throws IOException {
        Dimensions dims = pngDimensions(ITEM_TEXTURE);
        assertEquals(16, dims.width(), ITEM_TEXTURE + " width must be 16");
        assertEquals(16, dims.height(), ITEM_TEXTURE + " height must be 16");
    }
}
