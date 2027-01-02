/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the committed cross-platform native bundle icons under
 * {@code packaging/icons/} ({@code aso.png}, {@code aso.ico}, {@code aso.icns})
 * against PNG, Windows ICO, and Apple ICNS container specifications (ADR-0007).
 */
class PackagingIconsTest {

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'
    };
    private static final Path ICONS_DIR = Path.of("packaging", "icons");
    private static final Path SOURCE_PNG = Path.of("src", "com", "kor", "admiralty", "ui", "resources", "aso.png");

    @Test
    void linuxPngMatchesBundled256x256ApplicationIcon() throws IOException {
        Path pngPath = ICONS_DIR.resolve("aso.png");
        assertTrue(Files.isRegularFile(pngPath), "Missing Linux icon: " + pngPath);

        byte[] sourceBytes = Files.readAllBytes(SOURCE_PNG);
        byte[] packagedBytes = Files.readAllBytes(pngPath);
        BufferedImage decoded = decodePng(packagedBytes, "aso.png");

        assertAll(
                () -> assertArrayEquals(sourceBytes, packagedBytes,
                        "packaging/icons/aso.png should match src/com/kor/admiralty/ui/resources/aso.png"),
                () -> assertEquals(256, decoded.getWidth()),
                () -> assertEquals(256, decoded.getHeight()));
    }

    @Test
    void windowsIcoContainsValidMultiResolutionPngFrames() throws IOException {
        Path icoPath = ICONS_DIR.resolve("aso.ico");
        assertTrue(Files.isRegularFile(icoPath), "Missing Windows icon: " + icoPath);

        byte[] bytes = Files.readAllBytes(icoPath);
        assertTrue(bytes.length >= 6, "ICO file too small");
        ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int reserved = Short.toUnsignedInt(header.getShort());
        int type = Short.toUnsignedInt(header.getShort());
        int count = Short.toUnsignedInt(header.getShort());

        List<Integer> expectedSizes = List.of(16, 24, 32, 48, 64, 128, 256);
        assertAll(
                () -> assertEquals(0, reserved, "ICO reserved header field must be 0"),
                () -> assertEquals(1, type, "ICO type must be 1 (icon)"),
                () -> assertEquals(expectedSizes.size(), count, "Unexpected ICO image count"));

        Map<Integer, BufferedImage> frames = new LinkedHashMap<>();
        for (int index = 0; index < count; index++) {
            int entryOffset = 6 + index * 16;
            assertTrue(entryOffset + 16 <= bytes.length, "Truncated ICO directory entry " + index);
            int width = Byte.toUnsignedInt(bytes[entryOffset]);
            int height = Byte.toUnsignedInt(bytes[entryOffset + 1]);
            int expectedWidth = width == 0 ? 256 : width;
            int expectedHeight = height == 0 ? 256 : height;
            int dataSize = header.getInt(entryOffset + 8);
            int dataOffset = header.getInt(entryOffset + 12);

            assertEquals(expectedWidth, expectedHeight, "ICO frame must be square");
            assertTrue(dataSize > PNG_SIGNATURE.length, "ICO frame payload too small for " + expectedWidth);
            assertTrue(dataOffset >= 6 + count * 16 && dataOffset + dataSize <= bytes.length,
                    "ICO frame payload out of bounds for " + expectedWidth);

            byte[] frameBytes = Arrays.copyOfRange(bytes, dataOffset, dataOffset + dataSize);
            BufferedImage decoded = decodePng(frameBytes, "aso.ico@" + expectedWidth);
            assertEquals(expectedWidth, decoded.getWidth(), "ICO frame width mismatch");
            assertEquals(expectedHeight, decoded.getHeight(), "ICO frame height mismatch");
            assertNull(frames.put(expectedWidth, decoded), "Duplicate ICO frame size " + expectedWidth);
        }

        assertEquals(expectedSizes, List.copyOf(frames.keySet()), "ICO sizes must cover standard Windows set");
    }

    @Test
    void macOsIcnsContainsValidMultiResolutionPngChunks() throws IOException {
        Path icnsPath = ICONS_DIR.resolve("aso.icns");
        assertTrue(Files.isRegularFile(icnsPath), "Missing macOS icon: " + icnsPath);

        byte[] bytes = Files.readAllBytes(icnsPath);
        assertTrue(bytes.length >= 8, "ICNS file too small");
        String magic = new String(bytes, 0, 4, StandardCharsets.US_ASCII);
        int declaredLength = ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.BIG_ENDIAN).getInt();

        assertAll(
                () -> assertEquals("icns", magic, "ICNS header magic must be 'icns'"),
                () -> assertEquals(bytes.length, declaredLength, "ICNS length header must match file size"));

        Map<String, Integer> expectedChunks = new LinkedHashMap<>();
        expectedChunks.put("icp4", 16);
        expectedChunks.put("icp5", 32);
        expectedChunks.put("icp6", 64);
        expectedChunks.put("ic07", 128);
        expectedChunks.put("ic08", 256);

        Map<String, BufferedImage> decodedChunks = new LinkedHashMap<>();
        int offset = 8;
        while (offset < bytes.length) {
            assertTrue(offset + 8 <= bytes.length, "Truncated ICNS chunk header at offset " + offset);
            String chunkType = new String(bytes, offset, 4, StandardCharsets.US_ASCII);
            int chunkLength = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.BIG_ENDIAN).getInt();
            assertTrue(chunkLength > 8 && offset + chunkLength <= bytes.length,
                    "Invalid ICNS chunk length for " + chunkType);

            Integer expectedSize = expectedChunks.get(chunkType);
            assertNotNull(expectedSize, "Unexpected ICNS chunk type: " + chunkType);

            byte[] payload = Arrays.copyOfRange(bytes, offset + 8, offset + chunkLength);
            BufferedImage decoded = decodePng(payload, "aso.icns:" + chunkType);
            assertEquals(expectedSize, decoded.getWidth(), "ICNS width mismatch for " + chunkType);
            assertEquals(expectedSize, decoded.getHeight(), "ICNS height mismatch for " + chunkType);
            assertNull(decodedChunks.put(chunkType, decoded), "Duplicate ICNS chunk " + chunkType);

            offset += chunkLength;
        }

        assertEquals(bytes.length, offset, "ICNS chunks must consume entire file");
        assertEquals(expectedChunks.keySet(), decodedChunks.keySet(), "ICNS must include 16..256px PNG chunks");
    }

    private static BufferedImage decodePng(byte[] bytes, String label) throws IOException {
        assertTrue(bytes.length >= PNG_SIGNATURE.length, label + " shorter than PNG signature");
        assertArrayEquals(PNG_SIGNATURE, Arrays.copyOf(bytes, PNG_SIGNATURE.length),
                label + " must begin with PNG signature");
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertNotNull(image, "ImageIO could not decode " + label);
        return image;
    }
}
