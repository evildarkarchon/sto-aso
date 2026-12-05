/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the standalone diagnostic loads GameData headlessly and prints the
 * complete canonical projection.
 */
class ShipFilterDiagnosticTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

    private static final List<String> EXPECTED_FIXTURE_OUTPUT = List.of(
            "1: Class F Shuttle",
            "2: Danube Runabout",
            "3: R.R.W. Dhelan",
            "4: I.K.S. Bortas",
            "5: Jem'Hadar Vanguard Carrier",
            "6: U.S.S. Enterprise",
            "6/6 ships.");

    @TempDir
    Path directory;

    /**
     * Verifies headless diagnostics succeed via {@link AppBootstrap#loadGameData()}
     * when {@code admirals.xml} is missing without creating Admirals state,
     * opening Ship Artwork, or scheduling GameData Refresh.
     *
     * @throws Exception if fixture setup or headless diagnostic execution fails
     */
    @Test
    void headlessDiagnosticSucceedsWhenAdmiralsFileIsMissing() throws Exception {
        Path executableDirectory = Files.createDirectory(directory.resolve("executable"));
        Path dataDirectory = Files.createDirectory(directory.resolve("data"));
        copyGameData(dataDirectory);
        Set<String> initialEntries = directoryEntries(dataDirectory);
        Set<Long> refreshThreadsBefore = activeRefreshThreadIds();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (PrintStream output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ShipFilterDiagnostic.run(new AppBootstrap(executableDirectory, dataDirectory), output);
        }

        assertAll(
                () -> assertEquals(EXPECTED_FIXTURE_OUTPUT,
                        bytes.toString(StandardCharsets.UTF_8).lines().toList()),
                () -> assertTrue(Files.notExists(dataDirectory.resolve("admirals.xml")),
                        "Headless diagnostic must not create admirals.xml"),
                () -> assertEquals(initialEntries, directoryEntries(dataDirectory),
                        "Headless diagnostic must not create Ship Artwork or GameData Refresh files"),
                () -> assertTrue(refreshThreadsBefore.containsAll(activeRefreshThreadIds()),
                        "Headless diagnostic must not start a GameData Refresh executor thread"));
    }

    /**
     * Verifies headless diagnostics succeed via {@link AppBootstrap#loadGameData()}
     * even when {@code admirals.xml} is corrupt, proving JAXB/Admirals loading,
     * Ship Artwork opening, and GameData Refresh scheduling are bypassed.
     *
     * @throws Exception if fixture setup or headless diagnostic execution fails
     */
    @Test
    void headlessDiagnosticSucceedsWhenAdmiralsFileIsCorrupt() throws Exception {
        Path executableDirectory = Files.createDirectory(directory.resolve("executable"));
        Path dataDirectory = Files.createDirectory(directory.resolve("data"));
        copyGameData(dataDirectory);
        Path admiralsFile = Files.writeString(
                dataDirectory.resolve("admirals.xml"),
                "<<<corrupt admirals xml>>>",
                StandardCharsets.UTF_8);
        Set<String> initialEntries = directoryEntries(dataDirectory);
        Set<Long> refreshThreadsBefore = activeRefreshThreadIds();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (PrintStream output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ShipFilterDiagnostic.run(new AppBootstrap(executableDirectory, dataDirectory), output);
        }

        assertAll(
                () -> assertEquals(EXPECTED_FIXTURE_OUTPUT,
                        bytes.toString(StandardCharsets.UTF_8).lines().toList()),
                () -> assertEquals("<<<corrupt admirals xml>>>",
                        Files.readString(admiralsFile, StandardCharsets.UTF_8)),
                () -> assertEquals(initialEntries, directoryEntries(dataDirectory),
                        "Headless diagnostic must not create Ship Artwork or GameData Refresh files"),
                () -> assertTrue(refreshThreadsBefore.containsAll(activeRefreshThreadIds()),
                        "Headless diagnostic must not start a GameData Refresh executor thread"));
    }

    /**
     * Catches skipped first entries and output that follows input rather than
     * canonical Ship ordering.
     */
    @Test
    void printsEveryShipInCanonicalOrderAndTheTotal() {
        Ship high = ship("Alpha", Tier.Tier6);
        Ship low = ship("Zulu", Tier.Tier1);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (PrintStream output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ShipFilterDiagnostic.printShips(List.of(high, low), output);
        }

        assertEquals(List.of("1: Zulu", "2: Alpha", "2/2 ships."),
                bytes.toString(StandardCharsets.UTF_8).lines().toList());
    }

    /**
     * Verifies the standalone diagnostic also reports an empty input cleanly.
     */
    @Test
    void printsZeroTotalForNoShips() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (PrintStream output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ShipFilterDiagnostic.printShips(List.of(), output);
        }

        assertEquals(List.of("0/0 ships."),
                bytes.toString(StandardCharsets.UTF_8).lines().toList());
    }

    /**
     * Creates real canonical Ship facts whose tier determines diagnostic order.
     *
     * @param name displayed canonical Ship name
     * @param tier ordering dimension
     * @return canonical Ship with fixed remaining dimensions
     */
    private static Ship ship(String name, Tier tier) {
        return new Ship(ShipFaction.Federation, tier, Rarity.Common, Role.Eng,
                name, 10, 20, 30, SpecialAbility.none(), StarshipTrait.none());
    }

    /**
     * Copies the complete small GameData fixture into a temporary directory.
     *
     * @param destination directory receiving the fixture files
     * @throws IOException if a fixture is absent or cannot be copied
     */
    private void copyGameData(Path destination) throws IOException {
        for (String filename : GAME_DATA_FILES) {
            try (InputStream fixture = getClass().getResourceAsStream("/gamedata/" + filename)) {
                if (fixture == null) {
                    throw new IOException("Missing test fixture: " + filename);
                }
                Files.copy(fixture, destination.resolve(filename));
            }
        }
    }

    /**
     * Captures the filenames directly inside one temporary data directory.
     *
     * @param dataDirectory directory to list
     * @return immutable set of entry filenames
     * @throws IOException if the directory cannot be listed
     */
    private static Set<String> directoryEntries(Path dataDirectory) throws IOException {
        try (Stream<Path> entries = Files.list(dataDirectory)) {
            return entries.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    /**
     * Collects thread IDs for any live GameData Refresh executor threads so tests
     * verify headless diagnostics do not spawn a new refresh worker.
     *
     * @return active refresh thread IDs
     */
    private static Set<Long> activeRefreshThreadIds() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> "aso-gamedata-refresh".equals(thread.getName()))
                .map(Thread::threadId)
                .collect(Collectors.toSet());
    }
}
