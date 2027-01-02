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
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises headless ShipArtworkCore through its creation, lookup, listener, and lifetime boundary. */
class ShipArtworkCoreTest {
    @TempDir
    Path directory;

    /** Catches lazy classpath access during lookup, including after startup prewarming. */
    @Test
    void lookupDoesNoResourceIoAndUnreadableOptionalArtworkFallsBack() throws Exception {
        Ship bundled = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        Ship broken = ship("broken", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(bundled, broken)).build();
        AtomicBoolean opened = new AtomicBoolean();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, data, List.of(bundled), name -> {
            assertFalse(opened.get(), "Resource I/O after construction: " + name);
            return name.equals("broken.png") ? new ByteArrayInputStream(new byte[]{1, 2, 3}) : resource(name);
        })) {
            opened.set(true);
            assertPixels(baseline("bundled-shuttle.png"), core.specificArtwork(bundled));
            BufferedImage generic = baseline("generic.png").getSubimage(9 * 64, 64, 64, 64);
            assertPixels(generic, core.specificArtwork(broken));
            assertPixels(generic, core.genericArtwork(bundled));
            assertPixels(generic, core.genericArtwork(broken));
        }
        try (var entries = Files.list(directory)) {
            assertEquals(0, entries.count(), "Offline artwork must not create an archive");
        }
    }

    /** Catches opening resources before the entire startup request has been validated. */
    @Test
    void invalidStartupRosterIsRejectedBeforeResourceAccess() {
        Ship ship = ship("Cruiser", ShipFaction.Federation, Role.Eng, Rarity.Epic);
        Ship foreign = ship("Cruiser", ShipFaction.Federation, Role.Eng, Rarity.Epic);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        assertThrows(IllegalArgumentException.class, () -> new ShipArtworkCore(directory, data,
                List.of(ship, foreign), name -> { throw new AssertionError("Resource opened: " + name); }));
        assertThrows(NullPointerException.class, () -> new ShipArtworkCore(directory, data,
                Arrays.asList(ship, null), name -> { throw new AssertionError("Resource opened: " + name); }));
    }

    /** Catches silently accepting broken distributions, including decoder failures. */
    @Test
    void missingOrUnreadableRequiredResourcesFailOpeningWithTheirName() {
        GameData data = GameData.builder().build();
        List<String> required = List.of("lobi.png", "fed_bkg.png", "kdf_bkg.png", "rom_bkg.png", "jh_bkg.png",
                "fed_eng.png", "fed_tac.png", "fed_sci.png", "fed_smc.png",
                "kdf_eng.png", "kdf_tac.png", "kdf_sci.png", "kdf_smc.png",
                "rom_eng.png", "rom_tac.png", "rom_sci.png", "rom_smc.png",
                "jh_eng.png", "jh_tac.png", "jh_sci.png", "jh_smc.png",
                "eng.png", "tac.png", "sci.png", "frame_eng.png", "frame_tac.png", "frame_sci.png",
                "frame_smc.png", "frame_uncommon.png", "frame_rare.png", "frame_veryrare.png",
                "frame_ultrarare.png", "frame_epic.png");
        for (String name : required) {
            for (boolean missing : List.of(true, false)) {
                IllegalStateException failure = assertThrows(IllegalStateException.class,
                        () -> new ShipArtworkCore(directory, data, List.of(), resource -> resource.equals(name)
                                ? missing ? null : new ByteArrayInputStream(new byte[]{1, 2, 3})
                                : resource(resource)));
                assertTrue(failure.getMessage().contains(name), failure.getMessage());
            }
        }
    }

    /** Catches treating bundled specific pixels as missing or changing source scaling. */
    @Test
    void bundledSpecificIsAvailableImmediatelyButGenericRemainsGeneric() throws Exception {
        Ship ship = ship("Class F Shuttle", ShipFaction.Federation, Role.Smc, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        try (ShipArtworkCore core = ShipArtworkCore.open(directory, data, List.of())) {
            assertPixels(baseline("bundled-shuttle.png"), core.specificArtwork(ship));
            assertPixels(baseline("generic.png").getSubimage(9 * 64, 64, 64, 64),
                    core.genericArtwork(ship));
        }
    }

    /** Catches accepting equal-but-foreign Ships, null arguments, and lookups after close. */
    @Test
    void rejectsNoncanonicalShipsNullArgumentsAndClosedLookups() {
        Ship ship = ship("Cruiser", ShipFaction.Federation, Role.Eng, Rarity.Epic);
        Ship foreign = ship("Cruiser", ShipFaction.Federation, Role.Eng, Rarity.Epic);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        assertThrows(NullPointerException.class, () -> ShipArtworkCore.open(null, data, List.of()));
        assertThrows(NullPointerException.class, () -> ShipArtworkCore.open(directory, null, List.of()));
        assertThrows(NullPointerException.class, () -> ShipArtworkCore.open(directory, data, null));
        assertThrows(IllegalArgumentException.class, () -> ShipArtworkCore.open(directory, data, List.of(foreign)));
        try (ShipArtworkCore core = ShipArtworkCore.open(directory, data, List.of())) {
            assertThrows(NullPointerException.class, () -> core.genericArtwork(null));
            assertThrows(NullPointerException.class, () -> core.specificArtwork(null));
            assertThrows(NullPointerException.class, () -> core.setPixelUpdateListener(null));
            assertThrows(IllegalArgumentException.class, () -> core.genericArtwork(foreign));
            assertThrows(IllegalArgumentException.class, () -> core.specificArtwork(foreign));
            assertNotNull(core.genericArtwork(ship));
            core.close();
            core.close();
            assertThrows(IllegalStateException.class, () -> core.genericArtwork(ship));
            assertThrows(IllegalStateException.class, () -> core.specificArtwork(ship));
        }
    }

    /** Catches changed generic composition across all 210 faction, role, and rarity combinations. */
    @Test
    void genericAndMissingSpecificRetainRecordedPixels() throws Exception {
        List<ShipFaction> factions = List.of(ShipFaction.None, ShipFaction.Federation,
                ShipFaction.Klingon, ShipFaction.Romulan, ShipFaction.JemHadar, ShipFaction.Universal);
        List<Role> roles = List.of(Role.None, Role.Eng, Role.Sci, Role.Tac, Role.Smc);
        List<Rarity> rarities = List.of(Rarity.None, Rarity.Common, Rarity.Uncommon,
                Rarity.Rare, Rarity.VeryRare, Rarity.UltraRare, Rarity.Epic);
        BufferedImage atlas = baseline("generic.png");
        for (ShipFaction faction : factions) {
            for (Role role : roles) {
                for (Rarity rarity : rarities) {
                    Ship ship = ship("__missing_artwork__", faction, role, rarity);
                    GameData data = GameData.builder().ships(List.of(ship)).build();
                    try (ShipArtworkCore core = new ShipArtworkCore(directory, data, List.of(ship),
                            ShipArtworkCoreTest::resource)) {
                        BufferedImage expected = atlas.getSubimage(
                                (factions.indexOf(faction) * 5 + roles.indexOf(role)) * 64,
                                rarities.indexOf(rarity) * 64, 64, 64);
                        assertPixels(expected, core.genericArtwork(ship));
                        assertPixels(expected, core.specificArtwork(ship));
                    }
                }
            }
        }
    }

    /** Verifies the package-private pixel-update listener seam delivers composed pixels on completion. */
    @Test
    void pixelUpdateListenerReceivesComposedSpecificPixelsWhenAcquisitionCompletes() {
        Ship ship = ship("Listener Probe", ShipFaction.Federation, Role.None, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        List<Ship> notifiedShips = new ArrayList<>();
        List<BufferedImage> notifiedPixels = new ArrayList<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, data, List.of(),
                ShipArtworkCoreTest::resource, (name, done) -> completion.set(done))) {
            core.setPixelUpdateListener((updatedShip, pixels) -> {
                notifiedShips.add(updatedShip);
                notifiedPixels.add(pixels);
            });
            BufferedImage fallback = core.specificArtwork(ship);
            assertNotEquals(Color.MAGENTA.getRGB(), fallback.getRGB(32, 32));
            assertTrue(notifiedShips.isEmpty());

            BufferedImage source = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    source.setRGB(x, y, Color.MAGENTA.getRGB());
                }
            }
            completion.get().accept(source);

            assertEquals(1, notifiedShips.size());
            assertSame(ship, notifiedShips.getFirst());
            assertEquals(Color.MAGENTA.getRGB(), notifiedPixels.getFirst().getRGB(32, 32));
            assertEquals(Color.MAGENTA.getRGB(), core.currentSpecificPixels(ship).getRGB(32, 32));
        }
    }

    /** Verifies an unbundled Ship loads immediately from dataDirectory/icons without network or cache writes. */
    @Test
    void loadsUnbundledShipFromDataIconsDirectoryOfflineWithoutWritingCache() throws Exception {
        Ship ship = ship("Local Icon Cruiser", ShipFaction.Federation, Role.None, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        Path iconsDir = Files.createDirectory(directory.resolve("icons"));
        writeSolidPng(iconsDir.resolve(ship.getIconName()), Color.CYAN);

        List<String> requested = new ArrayList<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, data, List.of(ship),
                ShipArtworkCoreTest::resource, (name, done) -> {
                    requested.add(name);
                    done.accept(null);
                })) {
            assertEquals(Color.CYAN.getRGB(), core.currentSpecificPixels(ship).getRGB(32, 32));
            assertEquals(Color.CYAN.getRGB(), core.specificArtwork(ship).getRGB(32, 32));
            assertNotEquals(Color.CYAN.getRGB(), core.genericArtwork(ship).getRGB(32, 32));
            assertEquals(List.of(), requested, "Local icons/ source must not trigger remote acquisition");
        }
        assertFalse(Files.exists(directory.resolve(ShipArtworkArchive.FILENAME)),
                "Local icons/ artwork must not create ship-artwork-v2.zip");
    }

    /**
     * Verifies explicit prioritized local icon directories override lower-priority directories and
     * classpath-bundled PNGs, while corrupt files fall back cleanly down the priority chain.
     */
    @Test
    void prioritizedLocalIconDirectoriesOverrideBundledAndFallBackPastCorruptFiles() throws Exception {
        Ship bundledShip = ship("Class F Shuttle", ShipFaction.Federation, Role.None, Rarity.Common);
        Ship fallbackShip = ship("Fallback Local Ship", ShipFaction.Federation, Role.None, Rarity.Common);
        Ship unrecoverableShip = ship("Corrupt Everywhere Ship", ShipFaction.Federation, Role.None, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(bundledShip, fallbackShip, unrecoverableShip)).build();

        Path primaryIcons = Files.createDirectory(directory.resolve("primary-icons"));
        Path secondaryIcons = Files.createDirectory(directory.resolve("secondary-icons"));
        writeSolidPng(primaryIcons.resolve(bundledShip.getIconName()), Color.GREEN);
        writeSolidPng(secondaryIcons.resolve(bundledShip.getIconName()), Color.BLUE);

        // Corrupt file in primaryIcons must fall back to valid PNG in secondaryIcons.
        Files.write(primaryIcons.resolve(fallbackShip.getIconName()), new byte[]{1, 2, 3, 4});
        writeSolidPng(secondaryIcons.resolve(fallbackShip.getIconName()), Color.ORANGE);

        // Corrupt file in primaryIcons with no lower fallback must fall back to remote/generic.
        Files.write(primaryIcons.resolve(unrecoverableShip.getIconName()), new byte[]{9, 8, 7});

        List<String> requested = new ArrayList<>();
        try (ShipArtworkCore core = new ShipArtworkCore(
                directory,
                data,
                List.of(bundledShip, fallbackShip, unrecoverableShip),
                ShipArtworkCoreTest::resource,
                (name, done) -> {
                    requested.add(name);
                    done.accept(null);
                },
                Instant::now,
                Files::move,
                new ArtworkTiming(),
                List.of(primaryIcons, secondaryIcons))) {
            assertEquals(Color.GREEN.getRGB(), core.specificArtwork(bundledShip).getRGB(32, 32),
                    "Higher-priority local icon must override lower-priority directory and bundled PNG");
            assertEquals(Color.ORANGE.getRGB(), core.specificArtwork(fallbackShip).getRGB(32, 32),
                    "Corrupt primary local icon must fall back to valid secondary local icon");
            assertEquals(List.of(unrecoverableShip.getIconName()), requested,
                    "Only ships missing valid local/bundled icons may request remote acquisition");
        }
    }

    /**
     * Verifies local PNGs containing a harmless trailing NUL byte after IEND (matching legacy
     * repository exports such as Herald_Baltim_Heavy_Raider_T6.png) decode cleanly.
     */
    @Test
    void loadsLocalPngWithTrailingNullByteAfterIend() throws Exception {
        Ship ship = ship("Trailing Byte Cruiser", ShipFaction.Federation, Role.None, Rarity.Common);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        Path iconsDir = Files.createDirectory(directory.resolve("icons"));

        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        BufferedImage source = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                source.setRGB(x, y, Color.YELLOW.getRGB());
            }
        }
        assertTrue(ImageIO.write(source, "png", encoded));
        byte[] validPng = encoded.toByteArray();
        byte[] withTrailingNull = Arrays.copyOf(validPng, validPng.length + 1);
        withTrailingNull[validPng.length] = 0;
        Files.write(iconsDir.resolve(ship.getIconName()), withTrailingNull);

        try (ShipArtworkCore core = new ShipArtworkCore(directory, data, List.of(),
                ShipArtworkCoreTest::resource, (name, done) -> {
                    throw new AssertionError("Should not hit remote acquisition for local icon: " + name);
                })) {
            assertEquals(Color.YELLOW.getRGB(), core.specificArtwork(ship).getRGB(32, 32));
        }
    }

    private static void writeSolidPng(Path target, Color color) throws IOException {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                image.setRGB(x, y, color.getRGB());
            }
        }
        assertTrue(ImageIO.write(image, "png", target.toFile()));
    }

    /** Reads bundled bytes through the same local resource boundary as production. */
    private static InputStream resource(String name) {
        return ShipArtworkCoreTest.class.getResourceAsStream("/com/kor/admiralty/ui/resources/" + name);
    }

    /** Builds a canonical reference value without using process-global application state. */
    private static Ship ship(String name, ShipFaction faction, Role role, Rarity rarity) {
        return new Ship(faction, Tier.Tier1, rarity, role, name, 0, 0, 0,
                SpecialAbility.none(), StarshipTrait.none());
    }

    /** Loads immutable pre-migration pixel evidence. */
    private static BufferedImage baseline(String name) throws Exception {
        return ImageIO.read(ShipArtworkCoreTest.class.getResource("/ship-artwork/composition/" + name));
    }

    /** Compares exact 64x64 ARGB pixels. */
    private static void assertPixels(BufferedImage expected, BufferedImage actual) {
        assertEquals(64, actual.getWidth());
        assertEquals(64, actual.getHeight());
        assertArrayEquals(expected.getRGB(0, 0, 64, 64, null, 0, 64),
                actual.getRGB(0, 0, 64, 64, null, 0, 64));
    }
}
