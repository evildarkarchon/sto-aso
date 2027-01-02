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
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxToolkitExtension;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.WritableObjectValue;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the JavaFX ShipArtwork facade, handle stability, validation order, and read-only PixelBuffer images. */
@FxTest
class ShipArtworkTest {
    @TempDir
    Path directory;

    /** Catches exposing a writable property or mutable PixelWriter on shared Ship Artwork. */
    @Test
    void returnedPropertyIsReadOnlyAndPixelBufferImageRejectsPixelWriterMutation() throws Exception {
        Ship ship = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        BufferedImage expected = baseline("bundled-shuttle.png");
        try (ShipArtwork artwork = ShipArtwork.open(directory, data, List.of(ship))) {
            FxToolkitExtension.fxRunAndWait(() -> {
                ReadOnlyObjectProperty<Image> property = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
                assertFalse(property instanceof WritableObjectValue<?>,
                        "forShip must return wrapper.getReadOnlyProperty(), never a writable wrapper");
                Image image = property.get();
                assertNotNull(image);
                assertInstanceOf(WritableImage.class, image);
                WritableImage writable = (WritableImage) image;
                assertThrows(UnsupportedOperationException.class, writable::getPixelWriter,
                        "PixelBuffer-backed WritableImage must reject getPixelWriter()");
                assertPixels(expected, image);
            });
        }
    }

    /** Catches treating bundled specific pixels as missing or breaking stable property identity. */
    @Test
    void bundledSpecificIsAvailableImmediatelyWithStablePropertyAndGenericRemainsGeneric() throws Exception {
        Ship ship = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        BufferedImage expectedSpecific = baseline("bundled-shuttle.png");
        BufferedImage expectedGeneric = baseline("generic.png").getSubimage(9 * 64, 64, 64, 64);
        try (ShipArtwork artwork = ShipArtwork.open(directory, data, List.of())) {
            FxToolkitExtension.fxRunAndWait(() -> {
                ReadOnlyObjectProperty<Image> specific = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
                ReadOnlyObjectProperty<Image> generic = artwork.forShip(ship, ShipArtwork.Presentation.GENERIC);
                assertPixels(expectedSpecific, specific.get());
                assertSame(specific, artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
                assertPixels(expectedGeneric, generic.get());
                assertSame(generic, artwork.forShip(ship, ShipArtwork.Presentation.GENERIC));
                assertNotSame(specific, generic);
            });
        }
    }

    /**
     * Enforces ADR-0008's exact validation order: null/canonical Ship & null Presentation
     * first, then closed/closing state, then FX Application Thread confinement, while
     * retaining renderable images on previously returned properties after close().
     */
    @Test
    void enforcesValidationOrderAndRetainsRenderableImagesAfterClose() throws Exception {
        Ship ship = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        Ship foreign = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        BufferedImage expected = baseline("bundled-shuttle.png");

        assertThrows(NullPointerException.class, () -> ShipArtwork.open(null, data, List.of()));
        assertThrows(NullPointerException.class, () -> ShipArtwork.open(directory, null, List.of()));
        assertThrows(NullPointerException.class, () -> ShipArtwork.open(directory, data, null));
        assertThrows(IllegalArgumentException.class, () -> ShipArtwork.open(directory, data, List.of(foreign)));

        ReadOnlyObjectProperty<Image> retained;
        try (ShipArtwork artwork = ShipArtwork.open(directory, data, List.of())) {
            // Off-FX: argument validation runs BEFORE FX thread check.
            assertThrows(NullPointerException.class, () -> artwork.forShip(null, ShipArtwork.Presentation.GENERIC));
            assertThrows(IllegalArgumentException.class,
                    () -> artwork.forShip(foreign, ShipArtwork.Presentation.GENERIC));
            assertThrows(NullPointerException.class, () -> artwork.forShip(ship, null));
            // Off-FX on an open lifetime: FX-thread confinement triggers IllegalStateException.
            IllegalStateException offFx = assertThrows(IllegalStateException.class,
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.GENERIC));
            assertTrue(offFx.getMessage().contains("JavaFX Application Thread"),
                    () -> "Expected FX-thread diagnostic but got: " + offFx.getMessage());

            retained = FxToolkitExtension.fxCall(() -> {
                assertThrows(NullPointerException.class, () -> artwork.forShip(null, ShipArtwork.Presentation.GENERIC));
                assertThrows(NullPointerException.class, () -> artwork.forShip(ship, null));
                assertThrows(IllegalArgumentException.class,
                        () -> artwork.forShip(foreign, ShipArtwork.Presentation.GENERIC));
                ReadOnlyObjectProperty<Image> property = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
                assertSame(property, artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
                return property;
            });

            artwork.close();
            artwork.close();

            // Off-FX on a closed lifetime: argument validation first, then closed ISE BEFORE FX thread check.
            assertThrows(NullPointerException.class, () -> artwork.forShip(null, ShipArtwork.Presentation.GENERIC));
            assertThrows(IllegalArgumentException.class,
                    () -> artwork.forShip(foreign, ShipArtwork.Presentation.GENERIC));
            assertThrows(NullPointerException.class, () -> artwork.forShip(ship, null));
            IllegalStateException closedOffFx = assertThrows(IllegalStateException.class,
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.GENERIC));
            assertTrue(closedOffFx.getMessage().contains("closed"),
                    () -> "Closed check must precede FX-thread check: " + closedOffFx.getMessage());

            FxToolkitExtension.fxRunAndWait(() -> {
                assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(ship, ShipArtwork.Presentation.GENERIC));
                assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            });
        }

        FxToolkitExtension.fxRunAndWait(() -> assertPixels(expected, retained.get()));
    }

    /** Catches missing specific handles failing to return distinct stable generic and specific properties. */
    @Test
    void missingSpecificAndGenericReturnDistinctStableProperties() throws Exception {
        Ship missing = ship("__missing_artwork__", ShipFaction.Federation, Role.Eng, Rarity.Epic);
        BufferedImage expected = baseline("generic.png").getSubimage(6 * 64, 6 * 64, 64, 64);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, List.of(missing))) {
            FxToolkitExtension.fxRunAndWait(() -> {
                ReadOnlyObjectProperty<Image> generic = artwork.forShip(missing, ShipArtwork.Presentation.GENERIC);
                ReadOnlyObjectProperty<Image> specific = artwork.forShip(missing, ShipArtwork.Presentation.SPECIFIC);
                assertPixels(expected, generic.get());
                assertPixels(expected, specific.get());
                assertSame(generic, artwork.forShip(missing, ShipArtwork.Presentation.GENERIC));
                assertSame(specific, artwork.forShip(missing, ShipArtwork.Presentation.SPECIFIC));
                assertNotSame(generic, specific);
            });
        }
    }

    private static Ship ship(String name, ShipFaction faction, Role role, Rarity rarity) {
        return new Ship(faction, Tier.Tier1, rarity, role, name, 0, 0, 0,
                SpecialAbility.none(), StarshipTrait.none());
    }

    private static BufferedImage baseline(String name) throws Exception {
        return ImageIO.read(ShipArtworkTest.class.getResource("/ship-artwork/composition/" + name));
    }

    private static void assertPixels(BufferedImage expected, Image actual) {
        assertNotNull(actual);
        assertEquals(64.0, actual.getWidth());
        assertEquals(64.0, actual.getHeight());
        int[] actualArgb = new int[64 * 64];
        actual.getPixelReader().getPixels(0, 0, 64, 64, PixelFormat.getIntArgbInstance(), actualArgb, 0, 64);
        assertArrayEquals(expected.getRGB(0, 0, 64, 64, null, 0, 64), actualArgb);
    }
}
