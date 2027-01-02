/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.resources;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.kor.admiralty.ui.resources.ShipArtworkBaseline.*;
import static org.junit.jupiter.api.Assertions.*;

/** Retains the recorded artwork pixels through the canonical headless Ship Artwork seam. */
class ShipArtworkCharacterizationTest {

    @TempDir
    Path directory;

    /**
     * Capture output archives remain untouched because the module uses a separate temporary directory.
     *
     * @throws IOException if fixture or capture I/O fails
     */
    @Test
    void captureDestinationDoesNotBecomeArtworkState() throws IOException {
        byte[] existing = {1, 2, 3, 4};
        Path legacy = Files.write(directory.resolve("icons.zip"), existing);
        Path versioned = Files.write(directory.resolve("ship-artwork-v2.zip"), existing);

        ShipArtworkBaseline.main(new String[]{directory.toString()});

        assertArrayEquals(existing, Files.readAllBytes(legacy));
        assertArrayEquals(existing, Files.readAllBytes(versioned));
        assertTrue(Files.isRegularFile(directory.resolve("specific-smooth.png")));
    }

    /**
     * Checks every canonical faction, role, and rarity combination against the fixed generic atlas.
     *
     * @throws IOException if a checked-in image cannot be read
     */
    @Test
    void genericArtworkMatchesRecordedPixels() throws IOException {
        try (ShipArtworkBaseline.BaselineSet baseline = open(directory, read("source.png"))) {
            assertAtlas("generic.png", false, baseline);
        }
    }

    /**
     * Checks the headless core's smooth-scaled specific pixels for all combinations.
     * The retained specific.png recorded a direct helper that skipped production source scaling.
     *
     * @throws IOException if a checked-in image cannot be read
     */
    @Test
    void specificArtworkMatchesRecordedPixels() throws IOException {
        try (ShipArtworkBaseline.BaselineSet baseline = open(directory, read("source.png"))) {
            assertAtlas("specific-smooth.png", true, baseline);
        }
    }

    /**
     * Checks the bundled source lookup and smooth scaling through the owned module.
     *
     * @throws IOException if a checked-in image cannot be read
     */
    @Test
    void bundledSpecificArtworkMatchesRecordedPixels() throws IOException {
        try (ShipArtworkBaseline.BaselineSet baseline = open(directory, read("source.png"))) {
            assertPixels(read("bundled-shuttle.png"),
                    baseline.artwork().specificArtwork(baseline.shuttle()));
        }
    }

    /**
     * A missing specific image stays immediately usable with the canonical generic pixels.
     *
     * @throws IOException if the checked-in generic atlas cannot be read
     */
    @Test
    void missingSpecificArtworkUsesGenericPixels() throws IOException {
        Ship missing = ship("Absent Characterization Ship", ShipFaction.Romulan, Role.Sci, Rarity.VeryRare);
        try (ShipArtworkTestFixture.HeadlessArtwork artwork =
                     ShipArtworkTestFixture.offlineHeadless(directory, List.of(missing))) {
            assertTile(read("generic.png"), ShipFaction.Romulan, Role.Sci, Rarity.VeryRare,
                    artwork.specificArtwork(missing));
        }
    }

    /**
     * Generic One-Time presentation ignores available bundled specific pixels.
     *
     * @throws IOException if a checked-in image cannot be read
     */
    @Test
    void oneTimePresentationIgnoresSpecificPixelsEvenWhenAvailable() throws IOException {
        try (ShipArtworkBaseline.BaselineSet baseline = open(directory, read("source.png"))) {
            Ship shuttle = baseline.shuttle();
            BufferedImage specific = baseline.artwork().specificArtwork(shuttle);
            BufferedImage generic = baseline.artwork().genericArtwork(shuttle);
            assertPixels(read("bundled-shuttle.png"), specific);
            assertTile(read("generic.png"), ShipFaction.Federation, Role.Smc, Rarity.Common, generic);
            assertPixels(generic, baseline.artwork().genericArtwork(shuttle));
        }
    }

    /**
     * Reads each fixed atlas once and checks all 210 canonical presentation combinations.
     *
     * @throws IOException if the selected atlas cannot be read
     */
    private static void assertAtlas(String file, boolean specific,
                                    ShipArtworkBaseline.BaselineSet baseline) throws IOException {
        BufferedImage atlas = read(file);
        for (ShipFaction faction : FACTIONS) {
            for (Role role : ROLES) {
                for (Rarity rarity : RARITIES) {
                    Ship target = baseline.ship(faction, role, rarity);
                    assertTile(atlas, faction, role, rarity, specific
                            ? baseline.artwork().specificArtwork(target)
                            : baseline.artwork().genericArtwork(target));
                }
            }
        }
    }

    /** Creates one canonical Ship whose unavailable icon must use the generic fallback. */
    private static Ship ship(String name, ShipFaction faction, Role role, Rarity rarity) {
        return new Ship(faction, Tier.Tier6, rarity, role, name, 0, 0, 0,
                SpecialAbility.none(), StarshipTrait.none());
    }

    /** Compares one fixed atlas tile without rebuilding its expected composition. */
    private static void assertTile(BufferedImage atlas, ShipFaction faction, Role role, Rarity rarity,
                                   BufferedImage actual) {
        assertPixels(atlas.getSubimage(column(faction, role) * SIZE,
                RARITIES.indexOf(rarity) * SIZE, SIZE, SIZE), actual);
    }

    /** Checks fixed dimensions and every composed ARGB pixel. */
    private static void assertPixels(BufferedImage expected, BufferedImage actual) {
        assertEquals(64, actual.getWidth());
        assertEquals(64, actual.getHeight());
        assertArrayEquals(expected.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE),
                actual.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE));
    }

    /** Loads a checked-in PNG and fails clearly when a baseline is missing or unreadable. */
    private static BufferedImage read(String name) throws IOException {
        var resource = ShipArtworkCharacterizationTest.class.getResource("/ship-artwork/composition/" + name);
        assertNotNull(resource, "Missing recorded baseline: " + name);
        BufferedImage image = ImageIO.read(resource);
        assertNotNull(image, "Unreadable recorded baseline: " + name);
        return image;
    }
}
