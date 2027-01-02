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
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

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
                ReadOnlyObjectProperty<Image> localSpecific = artwork.forShip(missing, ShipArtwork.Presentation.LOCAL_SPECIFIC);
                ReadOnlyObjectProperty<Image> specific = artwork.forShip(missing, ShipArtwork.Presentation.SPECIFIC);
                assertPixels(expected, generic.get());
                assertPixels(expected, localSpecific.get());
                assertPixels(expected, specific.get());
                assertSame(generic, artwork.forShip(missing, ShipArtwork.Presentation.GENERIC));
                assertSame(localSpecific, artwork.forShip(missing, ShipArtwork.Presentation.LOCAL_SPECIFIC));
                assertSame(specific, artwork.forShip(missing, ShipArtwork.Presentation.SPECIFIC));
                assertNotSame(generic, localSpecific);
                assertNotSame(generic, specific);
                assertNotSame(localSpecific, specific);
            });
        }
    }

    /**
     * Verifies LOCAL_SPECIFIC renders local icons/ without network requests, falls back to
     * generic offline when absent, and updates live if SPECIFIC subsequently acquires the image.
     */
    @Test
    void localSpecificUsesLocalIconsOfflineAndUpdatesLiveWhenSpecificAcquires() throws Exception {
        Ship localShip = ship("Local Only Cruiser", ShipFaction.Federation, Role.None, Rarity.Common);
        Ship remoteShip = ship("Remote Acquired Cruiser", ShipFaction.Federation, Role.None, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(localShip, remoteShip)).build();
        Path iconsDir = Files.createDirectory(directory.resolve("icons"));
        BufferedImage cyan = solid(Color.CYAN);
        assertTrue(ImageIO.write(cyan, "png", iconsDir.resolve(localShip.getIconName()).toFile()));

        List<String> requested = new ArrayList<>();
        AtomicReference<Consumer<BufferedImage>> remoteCompletion = new AtomicReference<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, data, (name, done) -> {
            requested.add(name);
            remoteCompletion.set(done);
        })) {
            AtomicReference<ReadOnlyObjectProperty<Image>> remoteGenericRef = new AtomicReference<>();
            AtomicReference<ReadOnlyObjectProperty<Image>> remoteLocalRef = new AtomicReference<>();
            AtomicReference<ReadOnlyObjectProperty<Image>> remoteSpecificRef = new AtomicReference<>();
            FxToolkitExtension.fxRunAndWait(() -> {
                ReadOnlyObjectProperty<Image> localProp =
                        artwork.forShip(localShip, ShipArtwork.Presentation.LOCAL_SPECIFIC);
                assertEquals(Color.CYAN.getRGB(), localProp.get().getPixelReader().getArgb(32, 32));

                ReadOnlyObjectProperty<Image> remoteGeneric =
                        artwork.forShip(remoteShip, ShipArtwork.Presentation.GENERIC);
                ReadOnlyObjectProperty<Image> remoteLocal =
                        artwork.forShip(remoteShip, ShipArtwork.Presentation.LOCAL_SPECIFIC);
                assertEquals(remoteGeneric.get().getPixelReader().getArgb(32, 32),
                        remoteLocal.get().getPixelReader().getArgb(32, 32));
                assertEquals(List.of(), requested, "LOCAL_SPECIFIC must never initiate network requests");

                remoteGenericRef.set(remoteGeneric);
                remoteLocalRef.set(remoteLocal);
                remoteSpecificRef.set(artwork.forShip(remoteShip, ShipArtwork.Presentation.SPECIFIC));
            });

            assertEquals(List.of(remoteShip.getIconName()), requested);
            assertNotNull(remoteCompletion.get());
            remoteCompletion.get().accept(solid(Color.MAGENTA));
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                assertEquals(Color.MAGENTA.getRGB(),
                        remoteSpecificRef.get().get().getPixelReader().getArgb(32, 32));
                assertEquals(Color.MAGENTA.getRGB(),
                        remoteLocalRef.get().get().getPixelReader().getArgb(32, 32),
                        "LOCAL_SPECIFIC handle must stay synchronized once SPECIFIC acquires pixels");
                assertNotEquals(Color.MAGENTA.getRGB(),
                        remoteGenericRef.get().get().getPixelReader().getArgb(32, 32),
                        "GENERIC handle must remain untouched");
            });
        }
    }

    /** Verifies 4-arg ShipArtwork.open validates localIconDirectories and loads from accompanying folders. */
    @Test
    void openWithLocalIconDirectoriesValidatesArgumentsAndLoadsAccompanyingIcons() throws Exception {
        Ship unbundled = ship("Accompanying Icon Ship", ShipFaction.Federation, Role.None, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(unbundled)).build();
        Path accompanyingIcons = Files.createDirectory(directory.resolve("accompanying-icons"));
        assertTrue(ImageIO.write(solid(Color.GREEN), "png",
                accompanyingIcons.resolve(unbundled.getIconName()).toFile()));

        assertThrows(NullPointerException.class, () -> ShipArtwork.open(directory, data, List.of(), null));
        assertThrows(NullPointerException.class,
                () -> ShipArtwork.open(directory, data, List.of(), Arrays.asList((Path) null)));

        try (ShipArtwork artwork = ShipArtwork.open(directory, data, List.of(), List.of(accompanyingIcons))) {
            FxToolkitExtension.fxRunAndWait(() -> {
                Image localImg = artwork.forShip(unbundled, ShipArtwork.Presentation.LOCAL_SPECIFIC).get();
                Image specificImg = artwork.forShip(unbundled, ShipArtwork.Presentation.SPECIFIC).get();
                Image genericImg = artwork.forShip(unbundled, ShipArtwork.Presentation.GENERIC).get();
                assertEquals(Color.GREEN.getRGB(), localImg.getPixelReader().getArgb(32, 32));
                assertEquals(Color.GREEN.getRGB(), specificImg.getPixelReader().getArgb(32, 32));
                assertNotEquals(Color.GREEN.getRGB(), genericImg.getPixelReader().getArgb(32, 32));
            });
        }
        assertFalse(Files.exists(directory.resolve(ShipArtworkArchive.FILENAME)));
    }

    private static BufferedImage solid(Color color) {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                image.setRGB(x, y, color.getRGB());
            }
        }
        return image;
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
