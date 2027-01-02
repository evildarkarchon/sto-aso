/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import java.awt.Color;
import java.awt.MediaTracker;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the Swing ShipArtwork facade, handle stability, and read-only handle immutability. */
class ShipArtworkTest {
    @TempDir
    Path directory;

    /** Catches ImageIcon setters and exposed pixel buffers changing shared artwork. */
    @Test
    void imageHandlesRejectMutationAndDoNotExposeTheirPixels() throws Exception {
        Ship ship = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        try (ShipArtwork artwork = ShipArtwork.open(directory, data, List.of(ship))) {
            ImageIcon icon = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
            assertThrows(UnsupportedOperationException.class,
                    () -> icon.setImage(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)));
            assertThrows(UnsupportedOperationException.class, () -> icon.setDescription("changed"));
            assertThrows(UnsupportedOperationException.class,
                    () -> icon.setImageObserver((img, flags, x, y, w, h) -> false));
            var copy = icon.getImage();
            var graphics = copy.getGraphics();
            try {
                graphics.setColor(Color.MAGENTA);
                graphics.fillRect(0, 0, 64, 64);
            } finally {
                graphics.dispose();
            }
            copy.flush();
            assertPixels(baseline("bundled-shuttle.png"), icon);
            assertEquals(MediaTracker.COMPLETE, icon.getImageLoadStatus());
        }
    }

    /** Catches treating bundled specific pixels as missing or breaking handle stability. */
    @Test
    void bundledSpecificIsAvailableImmediatelyWithStableHandleAndGenericRemainsGeneric() throws Exception {
        Ship ship = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        try (ShipArtwork artwork = ShipArtwork.open(directory, data, List.of())) {
            ImageIcon specific = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
            ImageIcon generic = artwork.forShip(ship, ShipArtwork.Presentation.GENERIC);
            assertPixels(baseline("bundled-shuttle.png"), specific);
            assertSame(specific, artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            assertPixels(baseline("generic.png").getSubimage(9 * 64, 64, 64, 64), generic);
            assertSame(generic, artwork.forShip(ship, ShipArtwork.Presentation.GENERIC));
            assertNotSame(specific, generic);
        }
    }

    /** Catches accepting equal-but-foreign Ships, null arguments, and closed lookups on the public facade. */
    @Test
    void rejectsNoncanonicalShipsAndNullArgumentsAndRetainsPaintableHandlesAfterClose() throws Exception {
        Ship ship = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        Ship foreign = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        assertThrows(NullPointerException.class, () -> ShipArtwork.open(null, data, List.of()));
        assertThrows(NullPointerException.class, () -> ShipArtwork.open(directory, null, List.of()));
        assertThrows(NullPointerException.class, () -> ShipArtwork.open(directory, data, null));
        assertThrows(IllegalArgumentException.class, () -> ShipArtwork.open(directory, data, List.of(foreign)));
        ImageIcon retained;
        try (ShipArtwork artwork = ShipArtwork.open(directory, data, List.of())) {
            assertThrows(NullPointerException.class, () -> artwork.forShip(null, ShipArtwork.Presentation.GENERIC));
            assertThrows(NullPointerException.class, () -> artwork.forShip(ship, null));
            assertThrows(IllegalArgumentException.class,
                    () -> artwork.forShip(foreign, ShipArtwork.Presentation.GENERIC));
            retained = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
            assertSame(retained, artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            artwork.close();
            artwork.close();
            assertThrows(IllegalStateException.class, () -> artwork.forShip(ship, ShipArtwork.Presentation.GENERIC));
            assertThrows(IllegalStateException.class, () -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
        }
        assertPixels(baseline("bundled-shuttle.png"), retained);
    }

    /** Catches missing specific handles failing to return stable independent generic and specific instances. */
    @Test
    void missingSpecificAndGenericReturnDistinctStableHandles() throws Exception {
        Ship missing = ship("__missing_artwork__", ShipFaction.Federation, Role.Eng, Rarity.Epic);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, List.of(missing))) {
            ImageIcon generic = artwork.forShip(missing, ShipArtwork.Presentation.GENERIC);
            ImageIcon specific = artwork.forShip(missing, ShipArtwork.Presentation.SPECIFIC);
            BufferedImage expected = baseline("generic.png").getSubimage(6 * 64, 6 * 64, 64, 64);
            assertPixels(expected, generic);
            assertPixels(expected, specific);
            assertSame(generic, artwork.forShip(missing, ShipArtwork.Presentation.GENERIC));
            assertSame(specific, artwork.forShip(missing, ShipArtwork.Presentation.SPECIFIC));
            assertNotSame(generic, specific);
        }
    }

    /** Builds a canonical reference value without using process-global application state. */
    private static Ship ship(String name, ShipFaction faction, Role role, Rarity rarity) {
        return new Ship(faction, Tier.Tier1, rarity, role, name, 0, 0, 0,
                SpecialAbility.none(), StarshipTrait.none());
    }

    /** Loads immutable pre-migration pixel evidence. */
    private static BufferedImage baseline(String name) throws Exception {
        return ImageIO.read(ShipArtworkTest.class.getResource("/ship-artwork/composition/" + name));
    }

    /** Compares actual paint output, including fixed dimensions and alpha. */
    private static void assertPixels(BufferedImage expected, ImageIcon icon) {
        assertEquals(64, icon.getIconWidth());
        assertEquals(64, icon.getIconHeight());
        BufferedImage painted = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        var graphics = painted.createGraphics();
        try {
            icon.paintIcon(null, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        assertArrayEquals(expected.getRGB(0, 0, 64, 64, null, 0, 64),
                painted.getRGB(0, 0, 64, 64, null, 0, 64));
    }
}
