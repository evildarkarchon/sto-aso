/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.io.GameData;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/** Opens headless ShipArtworkCore and presentation ShipArtwork lifetimes for tests without a remote transport. */
public final class ShipArtworkTestFixture {
    private ShipArtworkTestFixture() { }

    /**
     * Test-only headless bridge exposing composed 64-pixel artwork from package-private
     * {@code ShipArtworkCore} to characterization and baseline classes in sibling test packages
     * without widening {@code ShipArtworkCore} to public visibility.
     */
    public static final class HeadlessArtwork implements AutoCloseable {
        private final ShipArtworkCore core;

        private HeadlessArtwork(ShipArtworkCore core) {
            this.core = core;
        }

        /** Returns generic 64-pixel artwork directly from the headless core. */
        public BufferedImage genericArtwork(Ship ship) {
            return core.genericArtwork(ship);
        }

        /** Returns specific 64-pixel artwork directly from the headless core. */
        public BufferedImage specificArtwork(Ship ship) {
            return core.specificArtwork(ship);
        }

        @Override
        public void close() {
            core.close();
        }
    }

    /**
     * Opens a headless artwork bridge for exactly the canonical Ships supplied by the test.
     *
     * @param directory temporary artwork directory
     * @param ships     canonical Ships to include in test GameData
     * @return a headless artwork bridge the test must close
     */
    public static HeadlessArtwork offlineHeadless(Path directory, Collection<? extends Ship> ships) {
        return new HeadlessArtwork(offlineCore(directory, ships));
    }

    /**
     * Opens a headless artwork bridge with deterministic test-only bundled Ship images while
     * retaining required production composition resources and enforcing an offline boundary.
     *
     * @param directory          isolated artwork directory
     * @param gameData           canonical reference data
     * @param initialRosterShips canonical Ships owned by the current Roster
     * @param bundledSources     source-image filenames mapped to complete image bytes
     * @return a headless artwork bridge the caller must close
     */
    public static HeadlessArtwork offlineHeadless(Path directory, GameData gameData,
                                                  Collection<? extends Ship> initialRosterShips,
                                                  Map<String, byte[]> bundledSources) {
        return new HeadlessArtwork(offlineCore(directory, gameData, initialRosterShips, bundledSources));
    }

    /**
     * Opens headless ShipArtworkCore for exactly the canonical Ships supplied by the test.
     * Missing remote images complete as failures without using the network.
     */
    static ShipArtworkCore offlineCore(Path directory, Collection<? extends Ship> ships) {
        return offlineCore(directory, GameData.builder().ships(ships).build());
    }

    /** Opens headless ShipArtworkCore for an existing GameData while enforcing offline acquisition. */
    static ShipArtworkCore offlineCore(Path directory, GameData gameData) {
        return offlineCore(directory, gameData, List.of(), Map.of());
    }

    /** Opens headless ShipArtworkCore with the same current-Roster bootstrap input as production. */
    static ShipArtworkCore offlineCore(Path directory, GameData gameData,
                                       Collection<? extends Ship> initialRosterShips) {
        return offlineCore(directory, gameData, initialRosterShips, Map.of());
    }

    /**
     * Opens headless ShipArtworkCore with deterministic test-only bundled Ship images while
     * retaining required production composition resources and enforcing an offline boundary.
     */
    static ShipArtworkCore offlineCore(Path directory, GameData gameData,
                                       Collection<? extends Ship> initialRosterShips,
                                       Map<String, byte[]> bundledSources) {
        return new ShipArtworkCore(directory, gameData, initialRosterShips,
                bundledResources(bundledSources), (name, completed) -> completed.accept(null));
    }

    /** Opens headless ShipArtworkCore with a deterministic source callback. */
    static ShipArtworkCore scriptedCore(Path directory, Collection<? extends Ship> ships,
                                        BiConsumer<String, Consumer<BufferedImage>> acquisition) {
        return scriptedCore(directory, GameData.builder().ships(ships).build(), acquisition);
    }

    /** Opens headless ShipArtworkCore with an existing GameData and deterministic source callback. */
    static ShipArtworkCore scriptedCore(Path directory, GameData gameData,
                                        BiConsumer<String, Consumer<BufferedImage>> acquisition) {
        return new ShipArtworkCore(directory, gameData, List.of(),
                ShipArtworkTestFixture::packagedResource, acquisition);
    }

    /**
     * Opens artwork for exactly the canonical Ships supplied by the test.
     * Missing remote images complete as failures without using the network.
     *
     * @param directory temporary artwork directory
     * @param ships canonical Ships to include in test GameData
     * @return an artwork lifetime the test must close
     */
    public static ShipArtwork offline(Path directory, Collection<? extends Ship> ships) {
        return offline(directory, GameData.builder().ships(ships).build());
    }

    /**
     * Opens artwork for an existing GameData while enforcing offline acquisition.
     *
     * @param directory temporary artwork directory
     * @param gameData GameData containing every Ship that the test will render
     * @return an artwork lifetime the test must close
     */
    public static ShipArtwork offline(Path directory, GameData gameData) {
        return offline(directory, gameData, List.of(), Map.of());
    }

    /**
     * Opens one offline lifetime with the same current-Roster bootstrap input as production.
     *
     * @param directory isolated artwork directory
     * @param gameData canonical reference data
     * @param initialRosterShips canonical Ships owned by the current Roster
     * @return an artwork lifetime the caller must close
     */
    public static ShipArtwork offline(Path directory, GameData gameData,
                                      Collection<? extends Ship> initialRosterShips) {
        return offline(directory, gameData, initialRosterShips, Map.of());
    }

    /**
     * Supplies deterministic test-only bundled Ship images while retaining the required
     * production composition resources and enforcing an offline acquisition boundary.
     *
     * @param directory isolated artwork directory
     * @param gameData canonical reference data
     * @param initialRosterShips canonical Ships owned by the current Roster
     * @param bundledSources source-image filenames mapped to complete image bytes
     * @return an artwork lifetime the caller must close
     */
    public static ShipArtwork offline(Path directory, GameData gameData,
                                      Collection<? extends Ship> initialRosterShips,
                                      Map<String, byte[]> bundledSources) {
        return new ShipArtwork(offlineCore(directory, gameData, initialRosterShips, bundledSources));
    }

    /**
     * Opens artwork with a deterministic source callback for live presentation tests.
     * The callback must return immediately and complete every request eventually.
     *
     * @param directory temporary artwork directory
     * @param ships canonical Ships to include in test GameData
     * @param acquisition callback receiving the source name and completion
     * @return an artwork lifetime the test must close
     */
    public static ShipArtwork scripted(Path directory, Collection<? extends Ship> ships,
            BiConsumer<String, Consumer<BufferedImage>> acquisition) {
        return scripted(directory, GameData.builder().ships(ships).build(), acquisition);
    }

    /**
     * Opens artwork with an existing GameData and deterministic source callback.
     * The callback must return immediately and complete every request eventually.
     *
     * @param directory temporary artwork directory
     * @param gameData GameData containing every Ship that the test will render
     * @param acquisition callback receiving the source name and completion
     * @return an artwork lifetime the test must close
     */
    public static ShipArtwork scripted(Path directory, GameData gameData,
            BiConsumer<String, Consumer<BufferedImage>> acquisition) {
        return new ShipArtwork(scriptedCore(directory, gameData, acquisition));
    }

    /**
     * Lists direct child entry names in sorted order so artwork tests can verify
     * no sibling temporary or backup files remain.
     *
     * @param directory directory to inspect
     * @return sorted direct child filenames
     * @throws IOException if the directory cannot be listed
     */
    static List<String> directoryEntryNames(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    private static Function<String, InputStream> bundledResources(Map<String, byte[]> bundledSources) {
        return name -> {
            byte[] source = bundledSources.get(name);
            return source == null ? packagedResource(name) : new ByteArrayInputStream(source);
        };
    }

    private static InputStream packagedResource(String name) {
        return ShipArtworkTestFixture.class.getResourceAsStream("/com/kor/admiralty/ui/resources/" + name);
    }
}
