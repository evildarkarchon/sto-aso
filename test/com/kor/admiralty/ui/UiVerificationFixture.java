/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppSession;
import com.kor.admiralty.OfflineAppSessionFixture;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.GameDataLoadException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic isolated fixture shared by {@link UiVisualBaselines} and
 * {@link NativeUiSmoke}. Copies the stable {@code test/resources/gamedata}
 * CSVs into a temporary directory, appends canonical STO trait and ship rows
 * covering {@code Enhanced Power Condensers} ({@code ##} ATX heading
 * normalization) and {@code Delphic Phasing} (2-level nested bullets), and
 * populates Admirals with Active, Maintenance, One-Time Ships, Assignments,
 * and Ship Usage counts without touching user files or performing network I/O.
 */
final class UiVerificationFixture implements AutoCloseable {

    private static final List<String> BASE_GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

    private static final String EXTRA_TRAITS = """
            Enhanced Power Condensers,,"Energy Siphon or Tachyon Beam: Self +Max Shield HP, +Max Power.$$##Applies Enhanced Power Condensers:$ * to self: +5 Max All Power Subsystems (does not stack with other Max increases) for 15 sec$ * to self: +10% Maximum Shield Capacity for 15 sec$ * Locks out Enhanced Power Condensers for 30 sec"
            Delphic Phasing,,"Criticals grant +Energy Res, Delayed Immunity.$$When you critically hit gain 1 stack of **Partial Delphic Phasing** (once per 2 seconds):$$ * Self+ +5 All Energy Damage Resistance Rating per stack of **Partial Delphic Phasing** for 15 sec (Max 10 stacks)$$ * At 10 stacks of **Partial Delphic Phasing**:$$   * Self: Immunity to All Energy Damage for 5 sec$$   * Self: Clears all stacks of **Partial Delphic Phasing** and prevents new stacks for 45 sec"
            Cryonic Siphon,,Energy Siphon reduces Shield Hardness and Damage Resistance.$$ * Foe: to target: -15 All Damage Resistance Rating for 10 sec$$ * Foe: Increases Damage to Target's Shields by 20% for 10 sec
            """;

    private static final String EXTRA_SHIPS = """
            Federation,5,Odyssey Star Cruiser,Common,Eng,46,13,16,-5% Maintenance per Ship,
            Klingon,5,Bortas Battle Cruiser,Common,Eng,38,24,13,-5% Maintenance per Any Ship,
            Romulan,2,Dhelan Warbird,Common,Tac,8,13,9,1.5x Critical Rating from ENG and SCI,
            Universal,5,Risian Luxury Cruiser,Ultra Rare,Eng,64,25,16,+8 ENG per SciShip or TacShip,
            Universal,6,Breen Rezreth Dreadnought Cruiser (T6),Ultra Rare,Eng,62,33,31,Ignores +/- TAC from Events,Enhanced Power Condensers
            Universal,6,Sphere Builder Edoulg Science Vessel [T6],Ultra Rare,Sci,24,44,58,2.5x Critical Rating from SCI,Delphic Phasing
            Universal,6,Breen Chel Boalg Warship (T6),Ultra Rare,Tac,40,53,33,+10 TAC per EngShip,Cryonic Siphon
            """;

    private static final String EXTRA_ASSIGNMENTS = """
            Patrol the Neutral Zone,Rare,50,45,25,1,45
            Survey the Badlands,VeryRare,45,45,45,3,0
            """;

    private static final String EXTRA_EVENTS = """
            Dilithium Bonus,10,0,10,10,None
            """;

    private final Path tempRoot;
    private final Path dataDirectory;
    private final Path artworkDirectory;
    private final AppSession session;

    private UiVerificationFixture(Path tempRoot, Path dataDirectory, Path artworkDirectory, AppSession session) {
        this.tempRoot = tempRoot;
        this.dataDirectory = dataDirectory;
        this.artworkDirectory = artworkDirectory;
        this.session = session;
    }

    /** Opens a fully populated deterministic offline session in a fresh temp directory. */
    static UiVerificationFixture openPopulated() throws IOException {
        return open(false);
    }

    /** Opens an offline session with zero Admirals for empty-state verification. */
    static UiVerificationFixture openEmptyAdmirals() throws IOException {
        return open(true);
    }

    private static UiVerificationFixture open(boolean emptyAdmirals) throws IOException {
        Path root = Files.createTempDirectory("aso-ui-verify-");
        try {
            Path dataDir = Files.createDirectories(root.resolve("data"));
            Path artworkDir = Files.createDirectories(root.resolve("artwork"));
            stageFixtureGameData(dataDir);
            GameData gameData;
            try {
                gameData = GameData.load(dataDir);
            } catch (GameDataLoadException cause) {
                throw new IOException("Unable to load verification fixture GameData", cause);
            }
            Admirals admirals;
            if (emptyAdmirals) {
                admirals = new Admirals(gameData);
                for (Admiral existing : List.copyOf(admirals.getAdmirals())) {
                    admirals.removeAdmiral(existing);
                }
            } else {
                admirals = createPopulatedAdmirals(gameData);
            }
            AppSession session = OfflineAppSessionFixture.open(dataDir, artworkDir, gameData, admirals);
            return new UiVerificationFixture(root, dataDir, artworkDir, session);
        } catch (RuntimeException | IOException | Error failure) {
            deleteQuietly(root);
            throw failure;
        }
    }

    AppSession session() {
        return session;
    }

    Path dataDirectory() {
        return dataDirectory;
    }

    Path artworkDirectory() {
        return artworkDirectory;
    }

    @Override
    public void close() {
        try {
            session.close();
        } finally {
            deleteQuietly(tempRoot);
        }
    }

    static void stageFixtureGameData(Path targetDirectory) throws IOException {
        Objects.requireNonNull(targetDirectory, "targetDirectory");
        Files.createDirectories(targetDirectory);
        for (String filename : BASE_GAME_DATA_FILES) {
            try (InputStream resource = UiVerificationFixture.class.getResourceAsStream("/gamedata/" + filename)) {
                if (resource == null) {
                    throw new IOException("Missing stable fixture resource: /gamedata/" + filename);
                }
                Files.copy(resource, targetDirectory.resolve(filename));
            }
        }
        appendLines(targetDirectory.resolve("traits.csv"), EXTRA_TRAITS);
        appendLines(targetDirectory.resolve("ships.csv"), EXTRA_SHIPS);
        appendLines(targetDirectory.resolve("assignments.csv"), EXTRA_ASSIGNMENTS);
        appendLines(targetDirectory.resolve("events.csv"), EXTRA_EVENTS);
    }

    private static void appendLines(Path file, String extraLines) throws IOException {
        String existing = Files.readString(file, StandardCharsets.UTF_8);
        String separator = existing.endsWith("\n") ? "" : "\n";
        Files.writeString(file, existing + separator + extraLines, StandardCharsets.UTF_8);
    }

    private static Admirals createPopulatedAdmirals(GameData gameData) {
        Ship enterprise = requiredShip(gameData, "U.S.S. Enterprise");
        Ship shuttle = requiredShip(gameData, "Class F Shuttle");
        Ship runabout = requiredShip(gameData, "Danube Runabout");
        Ship odyssey = requiredShip(gameData, "Odyssey Star Cruiser");
        Ship rezreth = requiredShip(gameData, "Breen Rezreth Dreadnought Cruiser (T6)");
        Ship edoulg = requiredShip(gameData, "Sphere Builder Edoulg Science Vessel [T6]");
        Ship chelBoalg = requiredShip(gameData, "Breen Chel Boalg Warship (T6)");
        Ship risian = requiredShip(gameData, "Risian Luxury Cruiser");
        Ship bortas = requiredShip(gameData, "Bortas Battle Cruiser");
        Ship dhelan = requiredShip(gameData, "Dhelan Warbird");
        Ship iksBortas = requiredShip(gameData, "I.K.S. Bortas");
        Ship rrwDhelan = requiredShip(gameData, "R.R.W. Dhelan");

        Map<Ship, Integer> picardUsage = new LinkedHashMap<>();
        picardUsage.put(rezreth, 42);
        picardUsage.put(odyssey, 27);
        picardUsage.put(edoulg, 19);
        picardUsage.put(enterprise, 15);
        picardUsage.put(iksBortas, 11); // historical (not in reusable roster)

        // 5 Active reusable + 2 Maintenance + 3 One-Time ships so 3-slot solutions combine
        // SPECIFIC Active cards and GENERIC "(1x)" One-Time Ship cards cleanly.
        Admiral picard = Admiral.restore(
                gameData,
                "Fleet Admiral Picard",
                PlayerFaction.Federation,
                List.of(rezreth, edoulg, odyssey, runabout, shuttle),
                List.of(bortas, dhelan),
                List.of(enterprise, risian, chelBoalg),
                picardUsage,
                true);
        configureInitialAssignments(picard, gameData);

        Map<Ship, Integer> selaUsage = new LinkedHashMap<>();
        selaUsage.put(rrwDhelan, 18);
        selaUsage.put(chelBoalg, 9);
        Admiral sela = Admiral.restore(
                gameData,
                "Commander Sela",
                PlayerFaction.RomulanKDF,
                List.of(rrwDhelan, chelBoalg, dhelan),
                List.of(bortas),
                List.of(risian),
                selaUsage,
                true);
        return Admirals.restore(gameData, List.of(picard, sela));
    }

    private static void configureInitialAssignments(Admiral admiral, GameData gameData) {
        AssignmentTemplate btran = requiredTemplate(gameData, "Chart the B'Tran Cluster");
        AssignmentTemplate neutralZone = requiredTemplate(gameData, "Patrol the Neutral Zone");
        AssignmentTemplate badlands = requiredTemplate(gameData, "Survey the Badlands");
        Event firstContact = requiredEvent(gameData, "First Contact Day");
        Event dilithium = requiredEvent(gameData, "Dilithium Bonus");

        admiral.setAssignment(0, new Assignment(
                btran.eng(), btran.tac(), btran.sci(),
                firstContact.eng(), firstContact.tac(), firstContact.sci(), firstContact.critRate(),
                10, btran.duration()));
        admiral.setAssignment(1, new Assignment(
                neutralZone.eng(), neutralZone.tac(), neutralZone.sci(),
                dilithium.eng(), dilithium.tac(), dilithium.sci(), dilithium.critRate(),
                10, neutralZone.duration()));
        admiral.setAssignment(2, new Assignment(
                badlands.eng(), badlands.tac(), badlands.sci(),
                0, 0, 0, 0,
                5, badlands.duration()));
        admiral.setAssignmentCount(1);
    }

    private static Ship requiredShip(GameData gameData, String name) {
        Ship ship = gameData.ship(name);
        if (ship == null) {
            throw new IllegalStateException("Missing fixture ship: " + name);
        }
        return ship;
    }

    private static AssignmentTemplate requiredTemplate(GameData gameData, String name) {
        return gameData.assignmentTemplates().stream()
                .filter(template -> name.equals(template.name()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing fixture assignment template: " + name));
    }

    private static Event requiredEvent(GameData gameData, String name) {
        return gameData.events().stream()
                .filter(event -> name.equals(event.name()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing fixture event: " + name));
    }

    static void deleteQuietly(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return;
        }
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup of temp verification directory.
        }
    }
}
