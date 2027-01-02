/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Automated tests for {@link UiVisualBaselines} CLI argument parsing, PNG
 * directory comparison, and Headless Glass 1280x800 gallery capture.
 */
class UiVisualBaselinesTest {

    @TempDir
    Path tempDir;

    @Test
    void parseArgsHandlesDefaultsCustomOutputCompareInEitherOrderAndRejectsInvalidFlags() {
        Path defaultDir = Path.of("build", "ui-visual-baselines");

        UiVisualBaselines.Options defaults = UiVisualBaselines.parseArgs(new String[]{}, defaultDir);
        UiVisualBaselines.Options customOut = UiVisualBaselines.parseArgs(
                new String[]{"build/custom-gallery"}, defaultDir);
        UiVisualBaselines.Options compareOnly = UiVisualBaselines.parseArgs(
                new String[]{"--compare", "build/reference-gallery"}, defaultDir);
        UiVisualBaselines.Options outputThenCompare = UiVisualBaselines.parseArgs(
                new String[]{"build/candidate", "--compare", "build/reference"}, defaultDir);
        UiVisualBaselines.Options compareThenOutput = UiVisualBaselines.parseArgs(
                new String[]{"--compare", "build/reference", "build/candidate"}, defaultDir);

        assertAll(
                () -> assertEquals(defaultDir, defaults.outputDirectory()),
                () -> assertEquals(Optional.empty(), defaults.compareDirectory()),
                () -> assertEquals(Path.of("build/custom-gallery"), customOut.outputDirectory()),
                () -> assertEquals(Optional.empty(), customOut.compareDirectory()),
                () -> assertEquals(defaultDir, compareOnly.outputDirectory()),
                () -> assertEquals(Optional.of(Path.of("build/reference-gallery")), compareOnly.compareDirectory()),
                () -> assertEquals(Path.of("build/candidate"), outputThenCompare.outputDirectory()),
                () -> assertEquals(Optional.of(Path.of("build/reference")), outputThenCompare.compareDirectory()),
                () -> assertEquals(Path.of("build/candidate"), compareThenOutput.outputDirectory()),
                () -> assertEquals(Optional.of(Path.of("build/reference")), compareThenOutput.compareDirectory()),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> UiVisualBaselines.parseArgs(new String[]{"--compare"}, defaultDir)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> UiVisualBaselines.parseArgs(new String[]{"--unknown"}, defaultDir)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> UiVisualBaselines.parseArgs(new String[]{"dir1", "dir2"}, defaultDir)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> UiVisualBaselines.parseArgs(
                                new String[]{"--compare", "ref1", "--compare", "ref2"}, defaultDir)));
    }

    @Test
    void compareDirectoriesReportsExactMatchPixelDiffsDimensionMismatchesAndMissingFiles() throws IOException {
        Path baselineDir = Files.createDirectories(tempDir.resolve("baseline"));
        Path identicalDir = Files.createDirectories(tempDir.resolve("identical"));
        Path changedDir = Files.createDirectories(tempDir.resolve("changed"));

        writeSolidPng(baselineDir.resolve("light/primary-ships.png"), 16, 12, Color.BLUE);
        writeSolidPng(baselineDir.resolve("dark/ship-usage.png"), 16, 12, Color.DARK_GRAY);

        writeSolidPng(identicalDir.resolve("light/primary-ships.png"), 16, 12, Color.BLUE);
        writeSolidPng(identicalDir.resolve("dark/ship-usage.png"), 16, 12, Color.DARK_GRAY);

        UiVisualBaselines.ComparisonResult exact = UiVisualBaselines.compareDirectories(identicalDir, baselineDir);
        assertAll(
                () -> assertTrue(exact.matches()),
                () -> assertEquals(2, exact.comparedCount()),
                () -> assertTrue(exact.mismatches().isEmpty()));

        // Mutate 3 pixels in one image, change dimensions in another, add an extra, and omit one baseline image
        BufferedImage threePixelsChanged = solidImage(16, 12, Color.BLUE);
        threePixelsChanged.setRGB(0, 0, Color.RED.getRGB());
        threePixelsChanged.setRGB(1, 0, Color.RED.getRGB());
        threePixelsChanged.setRGB(2, 0, Color.RED.getRGB());
        writePng(changedDir.resolve("light/primary-ships.png"), threePixelsChanged);
        writeSolidPng(changedDir.resolve("dark/ship-usage.png"), 20, 12, Color.DARK_GRAY);
        writeSolidPng(changedDir.resolve("light/extra-only.png"), 8, 8, Color.GREEN);
        writeSolidPng(baselineDir.resolve("dark/missing-in-candidate.png"), 8, 8, Color.YELLOW);

        UiVisualBaselines.ComparisonResult diff = UiVisualBaselines.compareDirectories(changedDir, baselineDir);
        String summary = diff.formatSummary();
        assertAll(
                () -> assertFalse(diff.matches()),
                () -> assertEquals(4, diff.mismatches().size()),
                () -> assertTrue(summary.contains("light/primary-ships.png") && summary.contains("3 / 192")),
                () -> assertTrue(summary.contains("dark/ship-usage.png") && summary.contains("16x12")
                        && summary.contains("20x12")),
                () -> assertTrue(summary.contains("light/extra-only.png")),
                () -> assertTrue(summary.contains("dark/missing-in-candidate.png")));
    }

    @FxTest
    @Test
    void captureGalleryWritesLightAndDark1280x800ViewsDialogsAndLiveSwapWithoutTouchingArchives() throws Exception {
        Path outputDir = Files.createDirectories(tempDir.resolve("gallery-out"));
        byte[] sentinel = {1, 2, 3, 4};
        Path legacyArchive = Files.write(outputDir.resolve("icons.zip"), sentinel);
        Path v2Archive = Files.write(outputDir.resolve("ship-artwork-v2.zip"), sentinel);

        UiVisualBaselines.captureGalleryOnActiveToolkit(outputDir);

        List<String> fullWindowNames = List.of(
                "primary-ships.png",
                "primary-ships-filter-expanded.png",
                "one-time-ships.png",
                "assignments-1slot-solved.png",
                "assignments-3slot-solved.png",
                "assignments-numeric-editor.png",
                "roster-starship-traits.png",
                "gamedata-starship-traits.png",
                "ship-usage.png",
                "empty-admirals.png");
        List<String> dialogNames = List.of(
                "dialog-add-active-ships.png",
                "dialog-add-onetime-ships.png",
                "dialog-remove-roster-cards.png",
                "dialog-about.png",
                "dialog-error-collapsed.png",
                "dialog-error-expanded.png",
                "dialog-confirm-delete-admiral.png",
                "dialog-confirm-clear-usage.png");

        for (String theme : List.of("light", "dark")) {
            for (String file : fullWindowNames) {
                Path png = outputDir.resolve(theme).resolve(file);
                assertTrue(Files.isRegularFile(png), "Missing capture: " + png);
                BufferedImage img = ImageIO.read(png.toFile());
                assertNotNull(img, "Unreadable PNG: " + png);
                assertEquals(1280, img.getWidth(), "Width clipped on " + png);
                assertEquals(800, img.getHeight(), "Height clipped on " + png);
            }
            for (String file : dialogNames) {
                Path png = outputDir.resolve(theme).resolve(file);
                assertTrue(Files.isRegularFile(png), "Missing dialog capture: " + png);
                BufferedImage img = ImageIO.read(png.toFile());
                assertNotNull(img, "Unreadable dialog PNG: " + png);
                assertTrue(img.getWidth() > 0 && img.getHeight() > 0, "Empty dialog PNG: " + png);
            }
        }

        // Light vs Dark must actually render distinct theme polarities
        BufferedImage lightPrimary = ImageIO.read(outputDir.resolve("light/primary-ships.png").toFile());
        BufferedImage darkPrimary = ImageIO.read(outputDir.resolve("dark/primary-ships.png").toFile());
        assertNotEquals(lightPrimary.getRGB(640, 12), darkPrimary.getRGB(640, 12),
                "Light and Dark HeaderBar surface pixels must differ");

        // Expanded inline numeric editor capture must visibly differ from collapsed 1-slot view
        BufferedImage collapsed1Slot = ImageIO.read(outputDir.resolve("light/assignments-1slot-solved.png").toFile());
        BufferedImage expandedNumeric = ImageIO.read(outputDir.resolve("light/assignments-numeric-editor.png").toFile());
        assertFalse(imagesIdentical(collapsed1Slot, expandedNumeric),
                "assignments-numeric-editor.png must visibly expand the inline 7-field numeric editor");

        // Live swap pair must differ strictly within a 64x64 artwork region
        Path liveBeforePath = outputDir.resolve("live/live-before.png");
        Path liveAfterPath = outputDir.resolve("live/live-after.png");
        assertTrue(Files.isRegularFile(liveBeforePath));
        assertTrue(Files.isRegularFile(liveAfterPath));
        BufferedImage before = ImageIO.read(liveBeforePath.toFile());
        BufferedImage after = ImageIO.read(liveAfterPath.toFile());
        assertEquals(before.getWidth(), after.getWidth());
        assertEquals(before.getHeight(), after.getHeight());
        int changed = 0;
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int y = 0; y < before.getHeight(); y++) {
            for (int x = 0; x < before.getWidth(); x++) {
                if (before.getRGB(x, y) != after.getRGB(x, y)) {
                    changed++;
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        int diffPixels = changed;
        int diffWidth = maxX - minX + 1;
        int diffHeight = maxY - minY + 1;
        assertAll(
                () -> assertTrue(diffPixels > 0, "Live artwork swap must change rendered artwork pixels"),
                () -> assertTrue(diffPixels <= 64 * 64, "Live artwork swap changed too many pixels: " + diffPixels),
                () -> assertTrue(diffWidth <= 64 && diffHeight <= 64,
                        "Live artwork swap changed pixels outside a 64x64 bounds: " + diffWidth + "x" + diffHeight),
                () -> assertArrayEquals(sentinel, Files.readAllBytes(legacyArchive)),
                () -> assertArrayEquals(sentinel, Files.readAllBytes(v2Archive)),
                () -> assertTrue(UiVisualBaselines.compareDirectories(outputDir, outputDir).matches()));
    }

    private static BufferedImage solidImage(int width, int height, Color color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try {
            g.setColor(color);
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void writeSolidPng(Path target, int width, int height, Color color) throws IOException {
        writePng(target, solidImage(width, height, color));
    }

    private static void writePng(Path target, BufferedImage image) throws IOException {
        Files.createDirectories(target.getParent());
        assertTrue(ImageIO.write(image, "png", target.toFile()));
    }

    private static boolean imagesIdentical(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return false;
        }
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }
}
