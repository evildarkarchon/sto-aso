/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.GameDataLoadException;
import com.kor.admiralty.io.GameDataRefresh;
import com.kor.admiralty.io.GameDataRefreshOutcome;
import com.kor.admiralty.io.GameDataRefreshOutcome.FailureCategory;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static com.kor.admiralty.io.GameDataRefreshOutcomeTestFixture.current;
import static com.kor.admiralty.io.GameDataRefreshOutcomeTestFixture.failed;
import static com.kor.admiralty.io.GameDataRefreshOutcomeTestFixture.refreshed;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies ordered application startup, session creation, headless GameData
 * loading, and ADR-0001 data-directory resolution through {@link AppBootstrap}.
 */
class AppBootstrapTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

    @TempDir
    Path tempDir;

    /**
     * Verifies the executable directory wins when it contains the required Ships
     * marker file.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void executableDirectoryContainingShipsFileWins() throws Exception {
        Path executableDirectory = Files.createDirectory(tempDir.resolve("executable"));
        Path workingDirectory = Files.createDirectory(tempDir.resolve("working"));
        copyGameData(executableDirectory);
        copyGameData(workingDirectory);

        try (AppSession session = new AppBootstrap(
                executableDirectory, workingDirectory, new RecordingRefreshScheduler()).openSession()) {
            assertEquals(executableDirectory, session.dataDirectory());
        }
    }

    /**
     * Verifies startup falls back to the working directory when no Ships marker is
     * beside the executable.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void executableDirectoryWithoutShipsFileFallsBackToWorkingDirectory() throws Exception {
        Path executableDirectory = Files.createDirectory(tempDir.resolve("executable"));
        Path workingDirectory = Files.createDirectory(tempDir.resolve("working"));
        copyGameData(workingDirectory);

        try (AppSession session = new AppBootstrap(
                executableDirectory, workingDirectory, new RecordingRefreshScheduler()).openSession()) {
            assertEquals(workingDirectory, session.dataDirectory());
        }
    }

    /**
     * Verifies an IDE launch from the repository root finds GameData in its data
     * subdirectory when no Ships marker is beside the classes or in the root.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void repositoryWorkingDirectoryUsesDataSubdirectory() throws Exception {
        Path executableDirectory = Files.createDirectory(tempDir.resolve("classes"));
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);

        try (AppSession session = new AppBootstrap(
                executableDirectory, tempDir, new RecordingRefreshScheduler()).openSession()) {
            assertEquals(dataDirectory, session.dataDirectory());
        }
    }

    /**
     * Verifies candidateExecutableDirectory handles null validation, runtime code
     * source resolution, JAR file parent resolution, directory resolution, and
     * null code-source fallback.
     *
     * @throws Exception if fixture setup or resolution unexpectedly fails
     */
    @Test
    void candidateExecutableDirectoryResolvesRuntimeFileDirectoryAndFallback() throws Exception {
        Path workingDirectory = Files.createDirectory(tempDir.resolve("working"));
        Path jarDir = Files.createDirectory(tempDir.resolve("jar-dir"));
        Path fakeJar = Files.writeString(jarDir.resolve("aso.jar"), "jar-placeholder");
        Path classesDir = Files.createDirectory(tempDir.resolve("classes-dir"));

        Path runtimeCandidate = AppBootstrap.candidateExecutableDirectory(workingDirectory);

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> AppBootstrap.candidateExecutableDirectory(null)),
                () -> assertTrue(Files.isDirectory(runtimeCandidate),
                        "Runtime candidate executable location must resolve to a directory"),
                () -> assertEquals(workingDirectory,
                        AppBootstrap.candidateExecutableDirectory(null, workingDirectory)),
                () -> assertEquals(jarDir,
                        AppBootstrap.candidateExecutableDirectory(fakeJar.toUri().toURL(), workingDirectory)),
                () -> assertEquals(classesDir,
                        AppBootstrap.candidateExecutableDirectory(classesDir.toUri().toURL(), workingDirectory)),
                () -> assertThrows(AppBootstrapException.class,
                        () -> AppBootstrap.candidateExecutableDirectory(
                                URI.create("https://example.invalid/aso.jar").toURL(),
                                workingDirectory)));
    }

    /**
     * Verifies forRuntime() creates a bootstrap instance configured for the
     * running process.
     *
     * @throws Exception if runtime bootstrap creation fails
     */
    @Test
    void forRuntimeCreatesBootstrap() throws Exception {
        assertNotNull(AppBootstrap.forRuntime());
    }

    /**
     * Verifies loadGameData() follows ADR-0001 directory resolution and loads only
     * GameData without initializing Admirals, opening Ship Artwork, or consulting
     * GameData Refresh, even when admirals.xml is missing or corrupt.
     *
     * @throws Exception if fixture setup or GameData loading unexpectedly fails
     */
    @Test
    void loadGameDataResolvesDirectoryAndSkipsAdmiralsArtworkAndRefresh() throws Exception {
        Path executableDirectory = Files.createDirectory(tempDir.resolve("classes"));
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        Files.writeString(dataDirectory.resolve("admirals.xml"), "not valid xml at all <<<");

        AtomicInteger artworkOpens = new AtomicInteger();
        AtomicInteger freshnessCalls = new AtomicInteger();
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();
        AppBootstrap bootstrap = new AppBootstrap(
                executableDirectory,
                tempDir,
                scheduler,
                refresh -> {
                    freshnessCalls.incrementAndGet();
                    return true;
                },
                (directory, data, rosterShips) -> {
                    artworkOpens.incrementAndGet();
                    return ShipArtwork.open(directory, data, List.of());
                });

        GameData gameData = bootstrap.loadGameData();

        assertAll(
                () -> assertNotNull(gameData.ship("U.S.S. Enterprise")),
                () -> assertEquals(0, artworkOpens.get(), "loadGameData() must not open Ship Artwork"),
                () -> assertEquals(0, freshnessCalls.get(), "loadGameData() must not check refresh freshness"),
                () -> assertTrue(scheduler.scheduledRefreshes.isEmpty(),
                        "loadGameData() must not schedule GameData Refresh"));
    }

    /**
     * Verifies loadGameData() wraps GameDataLoadException in AppBootstrapException
     * when required GameData files are missing.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void loadGameDataWrapsGameDataLoadExceptionInBootstrapException() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("incomplete-data"));
        copyGameData(dataDirectory);
        Files.delete(dataDirectory.resolve("ships.csv"));

        AppBootstrap bootstrap = new AppBootstrap(tempDir.resolve("executable"), dataDirectory);

        AppBootstrapException failure = assertThrows(AppBootstrapException.class, bootstrap::loadGameData);
        assertInstanceOf(GameDataLoadException.class, failure.getCause());
    }

    /**
     * Verifies startup receives canonically restored Admirals that are ready for
     * immediate Roster lookup.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void admiralsLoadReadyForUseThroughConstructionSafePath() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        copyResource("/admirals/existing-admirals.xml", dataDirectory.resolve("admirals.xml"));

        try (AppSession session = new AppBootstrap(
                tempDir.resolve("executable"), dataDirectory, new RecordingRefreshScheduler()).openSession()) {
            Admiral admiral = session.admirals().getAdmirals().stream()
                    .filter(candidate -> "Existing Admiral".equals(candidate.getName()))
                    .findFirst()
                    .orElse(null);
            assertNotNull(admiral);
            assertTrue(admiral.getRoster().getOneTimeCards().isEmpty());
            assertEquals(
                    List.of("Class F Shuttle"),
                    admiral.getRoster().getActiveCards().stream()
                            .map(card -> card.getShip().getName())
                            .collect(Collectors.toList()));
        }
    }

    /**
     * Verifies corrupt Admiral restoration throws AppBootstrapException without
     * opening Ship Artwork or scheduling GameData Refresh.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void corruptAdmiralRestorationFailsBeforeArtworkAndScheduling() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        Files.writeString(
                dataDirectory.resolve("admirals.xml"),
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<admirals><admiral prioritizeActive=\"true\">"
                        + "<name>Valid Name</name><faction>Federation</faction>"
                        + "<usage><entry><key>Class F Shuttle</key><value>-1</value></entry></usage>"
                        + "</admiral></admirals>");
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();
        AtomicInteger artworkOpens = new AtomicInteger();
        AppBootstrap bootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                dataDirectory,
                scheduler,
                new RecordingFreshnessChecks(),
                (directory, data, rosterShips) -> {
                    artworkOpens.incrementAndGet();
                    return ShipArtwork.open(directory, data, List.of());
                });

        AppBootstrapException failure = assertThrows(AppBootstrapException.class, bootstrap::openSession);

        assertAll(
                () -> assertInstanceOf(AdmiralsStoreException.class, failure.getCause()),
                () -> assertEquals(0, artworkOpens.get()),
                () -> assertTrue(scheduler.scheduledRefreshes.isEmpty()));
    }

    /**
     * Verifies an old hashes file schedules one GameData Refresh through the
     * opened session.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void staleHashesFileSchedulesOneGameDataRefresh() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        Path hashesFile = Files.writeString(dataDirectory.resolve("hashes.md5"), "ships.csv=stale");
        Files.setLastModifiedTime(
                hashesFile,
                FileTime.from(Instant.now().minus(8, ChronoUnit.DAYS)));
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();

        try (AppSession session = new AppBootstrap(
                tempDir.resolve("executable"), dataDirectory, scheduler).openSession()) {
            assertEquals(1, scheduler.scheduledRefreshes.size());
            assertSame(session, scheduler.scheduledSessions.getFirst());
        }
    }

    /**
     * Verifies a missing hashes file schedules one GameData Refresh through the
     * opened session.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void missingHashesFileSchedulesOneGameDataRefresh() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();

        try (AppSession session = new AppBootstrap(
                tempDir.resolve("executable"), dataDirectory, scheduler).openSession()) {
            assertEquals(1, scheduler.scheduledRefreshes.size());
            assertSame(session, scheduler.scheduledSessions.getFirst());
        }
    }

    /**
     * Verifies a recent hashes file does not schedule a GameData Refresh.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void freshHashesFileSchedulesNoGameDataRefresh() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        writeFreshHashes(dataDirectory);
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();

        try (AppSession session = new AppBootstrap(
                tempDir.resolve("executable"), dataDirectory, scheduler).openSession()) {
            assertTrue(scheduler.scheduledRefreshes.isEmpty());
            assertEquals(dataDirectory, session.dataDirectory());
        }
    }

    /**
     * Verifies openSessionWithoutRefresh() performs full session startup without
     * consulting freshness or scheduling GameData Refresh even when hashes.md5 is
     * missing.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void openSessionWithoutRefreshSkipsFreshnessAndScheduling() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        writeMultipleAdmiralsFixture(dataDirectory);
        AtomicInteger freshnessCalls = new AtomicInteger();
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();
        AppBootstrap bootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                dataDirectory,
                scheduler,
                refresh -> {
                    freshnessCalls.incrementAndGet();
                    return true;
                },
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()));

        try (AppSession session = bootstrap.openSessionWithoutRefresh()) {
            assertAll(
                    () -> assertEquals(dataDirectory, session.dataDirectory()),
                    () -> assertTrue(session.admirals().getAdmirals().stream()
                            .anyMatch(admiral -> "First Admiral".equals(admiral.getName()))),
                    () -> assertNotNull(session.shipArtwork()),
                    () -> assertEquals(0, freshnessCalls.get(),
                            "openSessionWithoutRefresh() must not consult freshness"),
                    () -> assertTrue(scheduler.scheduledRefreshes.isEmpty(),
                            "openSessionWithoutRefresh() must not schedule refresh"));
        }
    }

    /**
     * Verifies openSession() consults and schedules the exact same
     * GameDataRefresh instance through the newly opened session.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void scheduledGameDataRefreshIsSameInstanceConsultedForFreshness() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();
        RecordingFreshnessChecks freshnessChecks = new RecordingFreshnessChecks();

        try (AppSession session = new AppBootstrap(
                tempDir.resolve("executable"),
                dataDirectory,
                scheduler,
                freshnessChecks).openSession()) {
            assertSame(session, scheduler.scheduledSessions.getFirst());
            assertSame(freshnessChecks.consultedRefresh, scheduler.scheduledRefreshes.getFirst());
        }
    }

    /**
     * Verifies openSession() opens Ship Artwork once with resolved data and
     * canonical current-Roster Ship types before constructing AppSession.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void opensOwnedArtworkAfterLoadingAdmirals() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        writeMultipleAdmiralsFixture(dataDirectory);
        AtomicReference<ShipArtwork> opened = new AtomicReference<>();
        AtomicReference<List<Ship>> initialShips = new AtomicReference<>();

        try (AppSession session = new AppBootstrap(
                tempDir.resolve("executable"),
                dataDirectory,
                new RecordingRefreshScheduler(),
                new RecordingFreshnessChecks(),
                (directory, data, rosterShips) -> {
                    assertNull(opened.get(), "bootstrap must open Ship Artwork only once");
                    assertEquals(dataDirectory, directory);
                    initialShips.set(List.copyOf(rosterShips));
                    for (Ship ship : rosterShips) {
                        assertSame(data.ship(ship.getName()), ship);
                    }
                    ShipArtwork artwork = ShipArtwork.open(directory, data, List.of());
                    opened.set(artwork);
                    return artwork;
                }).openSession()) {
            assertSame(opened.get(), session.shipArtwork());
            assertEquals(Set.of("Class F Shuttle", "Danube Runabout", "U.S.S. Enterprise"),
                    initialShips.get().stream().map(Ship::getName).collect(Collectors.toSet()));
        }
    }

    /**
     * Verifies IOException and SecurityException during GameData Refresh freshness
     * inspection log a WARNING and remain non-fatal.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void gameDataFreshnessIoAndSecurityFailuresLogWarningAndRemainNonfatal() throws Exception {
        Path ioDir = Files.createDirectory(tempDir.resolve("io-freshness"));
        Path securityDir = Files.createDirectory(tempDir.resolve("security-freshness"));
        copyGameData(ioDir);
        copyGameData(securityDir);
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();

        Logger logger = Logger.getLogger(AppBootstrap.class.getName());
        List<LogRecord> warnings = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(capture);
        try {
            AppBootstrap ioBootstrap = new AppBootstrap(
                    tempDir.resolve("executable"),
                    ioDir,
                    scheduler,
                    new FailingFreshnessChecks());
            try (AppSession session = assertDoesNotThrow(ioBootstrap::openSession)) {
                assertEquals(ioDir, session.dataDirectory());
                assertNotNull(session.shipArtwork());
            }

            AppBootstrap securityBootstrap = new AppBootstrap(
                    tempDir.resolve("executable"),
                    securityDir,
                    scheduler,
                    refresh -> {
                        throw new SecurityException("simulated restricted manifest metadata");
                    });
            try (AppSession session = assertDoesNotThrow(securityBootstrap::openSession)) {
                assertEquals(securityDir, session.dataDirectory());
                assertNotNull(session.shipArtwork());
            }
        } finally {
            logger.removeHandler(capture);
        }

        assertAll(
                () -> assertTrue(scheduler.scheduledRefreshes.isEmpty()),
                () -> assertEquals(2, warnings.size(), "Both IOException and SecurityException must log WARNING"),
                () -> assertInstanceOf(IOException.class, warnings.getFirst().getThrown()),
                () -> assertInstanceOf(SecurityException.class, warnings.get(1).getThrown()));
    }

    /**
     * Verifies a failure during freshness inspection after AppSession construction
     * closes the opened AppSession and Ship Artwork before propagating.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void failureDuringFreshnessCheckClosesOpenedSessionAndArtwork() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("freshness-runtime-failure"));
        copyGameData(dataDirectory);
        AtomicReference<ShipArtwork> openedArtwork = new AtomicReference<>();
        AtomicReference<Ship> sampleShip = new AtomicReference<>();
        RuntimeException freshnessBug = new IllegalStateException("unexpected freshness failure");

        AppBootstrap bootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                dataDirectory,
                new RecordingRefreshScheduler(),
                refresh -> {
                    throw freshnessBug;
                },
                (directory, data, rosterShips) -> {
                    sampleShip.set(data.ships().iterator().next());
                    ShipArtwork artwork = ShipArtwork.open(directory, data, List.of());
                    openedArtwork.set(artwork);
                    return artwork;
                });

        IllegalStateException thrown = assertThrows(IllegalStateException.class, bootstrap::openSession);

        assertAll(
                () -> assertSame(freshnessBug, thrown),
                () -> assertNotNull(openedArtwork.get()),
                () -> assertThrows(IllegalStateException.class,
                        () -> openedArtwork.get().forShip(sampleShip.get(), ShipArtwork.Presentation.GENERIC),
                        "Ship Artwork must be closed when post-construction freshness check fails"));
    }

    /**
     * Verifies a failure during refresh scheduling after AppSession construction
     * closes the opened AppSession and Ship Artwork before propagating.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void failureDuringRefreshSchedulingClosesOpenedSessionAndArtwork() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("schedule-failure"));
        copyGameData(dataDirectory);
        AtomicReference<AppSession> openedSession = new AtomicReference<>();
        AtomicReference<ShipArtwork> openedArtwork = new AtomicReference<>();
        AtomicReference<Ship> sampleShip = new AtomicReference<>();
        RuntimeException scheduleFailure = new IllegalStateException("simulated scheduling failure");

        AppBootstrap bootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                dataDirectory,
                (session, refresh) -> {
                    openedSession.set(session);
                    throw scheduleFailure;
                },
                new RecordingFreshnessChecks(),
                (directory, data, rosterShips) -> {
                    sampleShip.set(data.ships().iterator().next());
                    ShipArtwork artwork = ShipArtwork.open(directory, data, List.of());
                    openedArtwork.set(artwork);
                    return artwork;
                });

        IllegalStateException thrown = assertThrows(IllegalStateException.class, bootstrap::openSession);

        assertAll(
                () -> assertSame(scheduleFailure, thrown),
                () -> assertNotNull(openedSession.get()),
                () -> assertThrows(IllegalStateException.class, () -> openedSession.get().dataDirectory(),
                        "Opened AppSession must be closed when scheduling fails"),
                () -> assertThrows(IllegalStateException.class,
                        () -> openedArtwork.get().forShip(sampleShip.get(), ShipArtwork.Presentation.GENERIC),
                        "Opened Ship Artwork must be closed when scheduling fails"));
    }

    /**
     * Verifies partial-open cleanup closes either an opened AppSession or raw
     * Ship Artwork and attaches any teardown exception as suppressed on the
     * primary failure.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void partialOpenCleanupAttachesTeardownFailureAsSuppressed() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("suppressed-cleanup"));
        copyGameData(dataDirectory);
        GameData gameData = GameData.load(dataDirectory);
        Ship sampleShip = gameData.ships().iterator().next();

        // Case 1: failure before AppSession construction closes Ship Artwork directly.
        ShipArtwork rawArtwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        RuntimeException preSessionFailure = new IllegalStateException("before session");
        AppBootstrap.closePartiallyOpened(null, rawArtwork, preSessionFailure);
        assertThrows(IllegalStateException.class,
                () -> rawArtwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC));

        // Case 2: failure after AppSession construction attaches teardown failure as suppressed.
        ShipArtwork sessionArtwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        RuntimeException teardownFailure = new IllegalStateException("executor shutdown boom");
        AppSession session = new AppSession(
                dataDirectory,
                gameData,
                new com.kor.admiralty.beans.Admirals(gameData),
                new com.kor.admiralty.io.AdmiralsStore(),
                sessionArtwork,
                () -> new FailingShutdownExecutorService(teardownFailure));
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));

        RuntimeException primaryFailure = new IllegalStateException("primary startup failure");
        AppBootstrap.closePartiallyOpened(session, sessionArtwork, primaryFailure);

        assertAll(
                () -> assertArrayEquals(new Throwable[]{teardownFailure}, primaryFailure.getSuppressed()),
                () -> assertThrows(IllegalStateException.class, session::dataDirectory),
                () -> assertThrows(IllegalStateException.class,
                        () -> sessionArtwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    /**
     * Verifies optional unreadable legacy artwork cannot prevent startup or alter
     * the preserved rollback archive.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void corruptLegacyArtworkRemainsUntouchedAndStartupSucceeds() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        copyResource("/admirals/existing-admirals.xml", dataDirectory.resolve("admirals.xml"));
        writeFreshHashes(dataDirectory);
        Path cacheFile = Files.writeString(dataDirectory.resolve("icons.zip"), "not a zip archive");
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();
        AppBootstrap bootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                dataDirectory,
                scheduler,
                new RecordingFreshnessChecks(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()));

        try (AppSession session = assertDoesNotThrow(bootstrap::openSession)) {
            assertEquals("not a zip archive", Files.readString(cacheFile));
            assertEquals(dataDirectory, session.dataDirectory());
            assertNotNull(session.shipArtwork());
        }
    }

    /**
     * Verifies missing required Ships data aborts session opening before
     * scheduling any GameData Refresh.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void missingShipsFileRaisesBootstrapExceptionAndSchedulesNoJobs() throws Exception {
        Path dataDirectory = Files.createDirectory(tempDir.resolve("data"));
        copyGameData(dataDirectory);
        Files.delete(dataDirectory.resolve("ships.csv"));
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();
        AppBootstrap bootstrap = new AppBootstrap(tempDir.resolve("executable"), dataDirectory, scheduler);

        assertThrows(AppBootstrapException.class, bootstrap::openSession);

        assertTrue(scheduler.scheduledRefreshes.isEmpty());
    }

    /**
     * Verifies Tier 1 explicit overrides take precedence over every launch mode:
     * {@code -Daso.data.dir} beats {@code ASO_DATA_DIR}, non-blank
     * {@code ASO_DATA_DIR} beats jpackage and ADR-0001 directories, and blank
     * override values fall through cleanly.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void explicitOverrideSystemPropertyBeatsEnvironmentVariableAndAllOtherTiers() throws Exception {
        Path executableDirectory = Files.createDirectory(tempDir.resolve("executable"));
        Path workingDirectory = Files.createDirectory(tempDir.resolve("working"));
        Path propertyOverride = tempDir.resolve("prop-override");
        Path envOverride = tempDir.resolve("env-override");
        copyGameData(executableDirectory);
        copyGameData(workingDirectory);

        AppBootstrap propertyWins = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", propertyOverride.toString(),
                                "jpackage.app-path", "/opt/sto-aso/bin/STO-ASO",
                                "os.name", "Linux",
                                "user.home", tempDir.resolve("home").toString()),
                        Map.of("ASO_DATA_DIR", envOverride.toString())));

        AppBootstrap envWinsWhenPropertyBlank = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", "   ",
                                "jpackage.app-path", "/opt/sto-aso/bin/STO-ASO",
                                "os.name", "Linux",
                                "user.home", tempDir.resolve("home").toString()),
                        Map.of("ASO_DATA_DIR", envOverride.toString())));

        AppBootstrap blankOverridesFallThroughToAdr0001 = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of("aso.data.dir", ""),
                        Map.of("ASO_DATA_DIR", "  \t ")));

        assertAll(
                () -> assertEquals(propertyOverride, propertyWins.resolveDataDirectory()),
                () -> assertEquals(envOverride, envWinsWhenPropertyBlank.resolveDataDirectory()),
                () -> assertEquals(executableDirectory, blankOverridesFallThroughToAdr0001.resolveDataDirectory()));
    }

    /**
     * Verifies jpackage launches resolve OS-standard per-user data directories
     * across Windows, macOS, and Linux, while non-jpackage launches preserve
     * ADR-0001 fallback order.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void jpackageLaunchesResolveOsPerUserDirectoriesAndNonJpackagePreservesAdr0001() throws Exception {
        Path executableDirectory = Files.createDirectory(tempDir.resolve("executable"));
        Path workingDirectory = Files.createDirectory(tempDir.resolve("working"));
        copyGameData(executableDirectory);
        Path localAppData = tempDir.resolve("win-local-appdata");
        Path userHome = tempDir.resolve("user-home");
        Path xdgDataHome = tempDir.resolve("xdg-data");

        AppBootstrap windowsLocalAppData = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "C:\\Program Files\\STO-ASO\\STO-ASO.exe",
                                "os.name", "Windows 11",
                                "user.home", userHome.toString()),
                        Map.of("LOCALAPPDATA", localAppData.toString())));

        AppBootstrap windowsBlankLocalAppDataFallback = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "C:\\Program Files\\STO-ASO\\STO-ASO.exe",
                                "os.name", "Windows 11",
                                "user.home", userHome.toString()),
                        Map.of("LOCALAPPDATA", "   ")));

        AppBootstrap macOsDefault = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "/Applications/STO-ASO.app/Contents/MacOS/STO-ASO",
                                "os.name", "Mac OS X",
                                "user.home", userHome.toString()),
                        Map.of()));

        AppBootstrap linuxXdgDataHome = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "/opt/sto-aso/bin/STO-ASO",
                                "os.name", "Linux",
                                "user.home", userHome.toString()),
                        Map.of("XDG_DATA_HOME", xdgDataHome.toString())));

        AppBootstrap linuxBlankXdgFallback = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "/opt/sto-aso/bin/STO-ASO",
                                "os.name", "Linux",
                                "user.home", userHome.toString()),
                        Map.of("XDG_DATA_HOME", "  ")));

        AppBootstrap linuxHomeEnvFallback = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "/opt/sto-aso/bin/STO-ASO",
                                "os.name", "Linux"),
                        Map.of("HOME", userHome.toString())));

        AppBootstrap nonJpackageIgnoresPerUserEnv = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "   ",
                                "os.name", "Windows 11",
                                "user.home", userHome.toString()),
                        Map.of("LOCALAPPDATA", localAppData.toString())));

        assertAll(
                () -> assertEquals(localAppData.resolve("STO-ASO"), windowsLocalAppData.resolveDataDirectory()),
                () -> assertEquals(
                        userHome.resolve("AppData").resolve("Local").resolve("STO-ASO"),
                        windowsBlankLocalAppDataFallback.resolveDataDirectory()),
                () -> assertEquals(
                        userHome.resolve("Library").resolve("Application Support").resolve("STO-ASO"),
                        macOsDefault.resolveDataDirectory()),
                () -> assertEquals(xdgDataHome.resolve("sto-aso"), linuxXdgDataHome.resolveDataDirectory()),
                () -> assertEquals(
                        userHome.resolve(".local").resolve("share").resolve("sto-aso"),
                        linuxBlankXdgFallback.resolveDataDirectory()),
                () -> assertEquals(
                        userHome.resolve(".local").resolve("share").resolve("sto-aso"),
                        linuxHomeEnvFallback.resolveDataDirectory()),
                () -> assertEquals(executableDirectory, nonJpackageIgnoresPerUserEnv.resolveDataDirectory()));
    }

    /**
     * Verifies Windows and Linux jpackage bundles support opt-in portable mode
     * via {@code portable.marker} (taking precedence over legacy
     * {@code ships.csv}) and legacy {@code $ROOTDIR/ships.csv}, while macOS
     * always ignores portable markers and Tier 1 overrides beat portable mode.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void jpackagePortableModeAppliesOnlyOnWindowsAndLinuxAndNeverOnMacOs() throws Exception {
        Path executableDirectory = Files.createDirectory(tempDir.resolve("executable"));
        Path workingDirectory = Files.createDirectory(tempDir.resolve("working"));
        Path userHome = tempDir.resolve("user-home");
        Path localAppData = tempDir.resolve("local-appdata");
        Path xdgDataHome = tempDir.resolve("xdg-data");

        Path bothMarkersRoot = Files.createDirectory(tempDir.resolve("root-both-markers"));
        Files.writeString(bothMarkersRoot.resolve("portable.marker"), "");
        copyGameData(bothMarkersRoot);

        Path legacyShipsRoot = Files.createDirectory(tempDir.resolve("root-legacy-ships"));
        copyGameData(legacyShipsRoot);

        Path emptyRoot = Files.createDirectory(tempDir.resolve("root-empty"));
        Path explicitOverride = tempDir.resolve("explicit-override");

        AppBootstrap winPortableMarker = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", bothMarkersRoot.resolve("STO-ASO.exe").toString(),
                                "aso.app.root", bothMarkersRoot.toString(),
                                "os.name", "Windows 11",
                                "user.home", userHome.toString()),
                        Map.of("LOCALAPPDATA", localAppData.toString())));

        AppBootstrap winLegacyShips = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", legacyShipsRoot.resolve("STO-ASO.exe").toString(),
                                "aso.app.root", legacyShipsRoot.toString(),
                                "os.name", "Windows 11",
                                "user.home", userHome.toString()),
                        Map.of("LOCALAPPDATA", localAppData.toString())));

        AppBootstrap linuxPortableMarker = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", bothMarkersRoot.resolve("bin/STO-ASO").toString(),
                                "aso.app.root", bothMarkersRoot.toString(),
                                "os.name", "Linux",
                                "user.home", userHome.toString()),
                        Map.of("XDG_DATA_HOME", xdgDataHome.toString())));

        AppBootstrap linuxLegacyShips = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", legacyShipsRoot.resolve("bin/STO-ASO").toString(),
                                "aso.app.root", legacyShipsRoot.toString(),
                                "os.name", "Linux",
                                "user.home", userHome.toString()),
                        Map.of("XDG_DATA_HOME", xdgDataHome.toString())));

        AppBootstrap macIgnoresBothPortableMarkers = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "/Applications/STO-ASO.app/Contents/MacOS/STO-ASO",
                                "aso.app.root", bothMarkersRoot.toString(),
                                "os.name", "Mac OS X",
                                "user.home", userHome.toString()),
                        Map.of()));

        AppBootstrap macIgnoresLegacyShips = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "/Applications/STO-ASO.app/Contents/MacOS/STO-ASO",
                                "aso.app.root", legacyShipsRoot.toString(),
                                "os.name", "Darwin",
                                "user.home", userHome.toString()),
                        Map.of()));

        AppBootstrap winWithoutMarkersUsesDefault = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", emptyRoot.resolve("STO-ASO.exe").toString(),
                                "aso.app.root", emptyRoot.toString(),
                                "os.name", "Windows 11",
                                "user.home", userHome.toString()),
                        Map.of("LOCALAPPDATA", localAppData.toString())));

        AppBootstrap explicitBeatsPortable = new AppBootstrap(
                executableDirectory,
                workingDirectory,
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", bothMarkersRoot.resolve("STO-ASO.exe").toString(),
                                "aso.app.root", bothMarkersRoot.toString(),
                                "os.name", "Windows 11",
                                "user.home", userHome.toString()),
                        Map.of(
                                "LOCALAPPDATA", localAppData.toString(),
                                "ASO_DATA_DIR", explicitOverride.toString())));

        Path expectedMacDefault = userHome.resolve("Library").resolve("Application Support").resolve("STO-ASO");
        assertAll(
                () -> assertEquals(bothMarkersRoot.resolve("data"), winPortableMarker.resolveDataDirectory()),
                () -> assertEquals(legacyShipsRoot, winLegacyShips.resolveDataDirectory()),
                () -> assertEquals(bothMarkersRoot.resolve("data"), linuxPortableMarker.resolveDataDirectory()),
                () -> assertEquals(legacyShipsRoot, linuxLegacyShips.resolveDataDirectory()),
                () -> assertEquals(expectedMacDefault, macIgnoresBothPortableMarkers.resolveDataDirectory()),
                () -> assertEquals(expectedMacDefault, macIgnoresLegacyShips.resolveDataDirectory()),
                () -> assertEquals(localAppData.resolve("STO-ASO"), winWithoutMarkersUsesDefault.resolveDataDirectory()),
                () -> assertEquals(explicitOverride, explicitBeatsPortable.resolveDataDirectory()));
    }

    /**
     * Verifies first-launch seeding in both {@link AppBootstrap#openSession()} and
     * {@link AppBootstrap#openSessionWithoutRefresh()} creates the target
     * directory, copies the four non-marker CSVs and {@code hashes.md5} before
     * {@code ships.csv} last, writes {@code .bundled-seed.md5} after
     * {@code ships.csv}, and leaves newly seeded data fresh.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void openSessionAndOpenSessionWithoutRefreshSeedAtomicallyWithShipsLast() throws Exception {
        Path bundledSeed = Files.createDirectory(tempDir.resolve("bundled-data"));
        copyGameData(bundledSeed);
        String bundledHashes = "#bundled\nships.csv=11111111111111111111111111111111\n";
        Files.writeString(bundledSeed.resolve("hashes.md5"), bundledHashes, StandardCharsets.UTF_8);

        Path perUserLocalAppData = tempDir.resolve("local-appdata");
        Path expectedPerUserDir = perUserLocalAppData.resolve("STO-ASO");
        List<String> copiedInOrder = new ArrayList<>();
        AtomicReference<Boolean> markerAbsentDuringShipsCopy = new AtomicReference<>();
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();

        AppBootstrap openSessionBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                scheduler,
                refresh -> refresh.isDue(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "C:\\Program Files\\STO-ASO\\STO-ASO.exe",
                                "aso.bundled.data.dir", bundledSeed.toString(),
                                "os.name", "Windows 11"),
                        Map.of("LOCALAPPDATA", perUserLocalAppData.toString())),
                (source, target) -> {
                    String name = target.getFileName().toString();
                    copiedInOrder.add(name);
                    if ("ships.csv".equals(name)) {
                        markerAbsentDuringShipsCopy.set(
                                Files.notExists(target.getParent().resolve(".bundled-seed.md5")));
                    }
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                });

        try (AppSession session = openSessionBootstrap.openSession()) {
            assertAll(
                    () -> assertEquals(expectedPerUserDir, session.dataDirectory()),
                    () -> assertNotNull(session.gameData().ship("U.S.S. Enterprise")),
                    () -> assertEquals("ships.csv", copiedInOrder.getLast(),
                            "ships.csv must be copied last during atomic seeding"),
                    () -> assertEquals(
                            Set.of("renamed.csv", "traits.csv", "events.csv", "assignments.csv", "hashes.md5"),
                            Set.copyOf(copiedInOrder.subList(0, copiedInOrder.size() - 1)),
                            "Four non-marker CSVs and hashes.md5 must be copied before ships.csv"),
                    () -> assertEquals(Boolean.TRUE, markerAbsentDuringShipsCopy.get(),
                            ".bundled-seed.md5 must not be written before ships.csv is installed"),
                    () -> assertEquals(
                            bundledHashes,
                            Files.readString(expectedPerUserDir.resolve(".bundled-seed.md5"), StandardCharsets.UTF_8)),
                    () -> assertTrue(scheduler.scheduledRefreshes.isEmpty(),
                            "Freshly seeded directory must not trigger an immediate refresh"));
        }

        // Also verify openSessionWithoutRefresh() seeds an empty explicit override directory.
        Path emptyOverrideDir = tempDir.resolve("nested/override-data");
        AppBootstrap withoutRefreshBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                new RecordingRefreshScheduler(),
                refresh -> true,
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", emptyOverrideDir.toString(),
                                "aso.bundled.data.dir", bundledSeed.toString()),
                        Map.of()),
                (source, target) -> Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING));

        try (AppSession session = withoutRefreshBootstrap.openSessionWithoutRefresh()) {
            assertAll(
                    () -> assertEquals(emptyOverrideDir, session.dataDirectory()),
                    () -> assertTrue(GameData.hasDataDirectoryMarker(emptyOverrideDir)),
                    () -> assertEquals(
                            bundledHashes,
                            Files.readString(emptyOverrideDir.resolve(".bundled-seed.md5"), StandardCharsets.UTF_8)));
        }
    }

    /**
     * Verifies an interrupted seed failure before {@code ships.csv} completes
     * throws {@link AppBootstrapException} without installing {@code ships.csv} or
     * {@code .bundled-seed.md5}, and a subsequent launch retries cleanly while
     * overwriting partial leftovers.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void interruptedSeedRetriesCleanlyOnNextLaunchAndOverwritesPartialLeftovers() throws Exception {
        Path bundledSeed = Files.createDirectory(tempDir.resolve("bundled-retry"));
        copyGameData(bundledSeed);
        String bundledHashes = "#bundled\nships.csv=22222222222222222222222222222222\n";
        Files.writeString(bundledSeed.resolve("hashes.md5"), bundledHashes, StandardCharsets.UTF_8);

        Path targetDir = tempDir.resolve("portable-root").resolve("data");
        Path portableRoot = targetDir.getParent();
        Files.createDirectories(portableRoot);
        Files.writeString(portableRoot.resolve("portable.marker"), "");

        AppBootstrap.RuntimeEnvironment env = mapEnvironment(
                Map.of(
                        "jpackage.app-path", portableRoot.resolve("STO-ASO.exe").toString(),
                        "aso.app.root", portableRoot.toString(),
                        "aso.bundled.data.dir", bundledSeed.toString(),
                        "os.name", "Windows 11"),
                Map.of());
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();

        AppBootstrap failingBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                scheduler,
                refresh -> refresh.isDue(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                env,
                (source, target) -> {
                    String name = target.getFileName().toString();
                    if ("events.csv".equals(name)) {
                        throw new IOException("simulated disk full during events.csv");
                    }
                    // Write corrupted partial bytes for earlier files to verify retry overwrites them.
                    Files.writeString(target, "CORRUPT PARTIAL CONTENT", StandardCharsets.UTF_8);
                });

        AppBootstrapException failure = assertThrows(AppBootstrapException.class, failingBootstrap::openSession);
        assertAll(
                () -> assertInstanceOf(IOException.class, failure.getCause()),
                () -> assertFalse(GameData.hasDataDirectoryMarker(targetDir),
                        "Interrupted seed must not install ships.csv"),
                () -> assertTrue(Files.notExists(targetDir.resolve(".bundled-seed.md5")),
                        "Interrupted seed must not write .bundled-seed.md5"),
                () -> assertTrue(scheduler.scheduledRefreshes.isEmpty()));

        // Also verify failure while copying ships.csv specifically leaves ships.csv and marker absent.
        Path shipsFailTarget = tempDir.resolve("ships-fail-target");
        AppBootstrap shipsFailBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                scheduler,
                refresh -> refresh.isDue(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", shipsFailTarget.toString(),
                                "aso.bundled.data.dir", bundledSeed.toString()),
                        Map.of()),
                (source, target) -> {
                    if ("ships.csv".equals(target.getFileName().toString())) {
                        throw new IOException("simulated failure installing ships.csv");
                    }
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                });
        AppBootstrapException shipsFailure = assertThrows(AppBootstrapException.class, shipsFailBootstrap::openSession);
        assertAll(
                () -> assertInstanceOf(IOException.class, shipsFailure.getCause()),
                () -> assertFalse(GameData.hasDataDirectoryMarker(shipsFailTarget),
                        "Failure while copying ships.csv must leave ships.csv absent"),
                () -> assertTrue(Files.notExists(shipsFailTarget.resolve(".bundled-seed.md5")),
                        "Failure while copying ships.csv must not write .bundled-seed.md5"));

        // Second launch uses the real atomic copier and retries cleanly.
        Files.setLastModifiedTime(
                bundledSeed.resolve("hashes.md5"),
                FileTime.from(Instant.now().minus(30, ChronoUnit.DAYS)));
        AppBootstrap retryBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                scheduler,
                refresh -> refresh.isDue(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                env);

        try (AppSession session = retryBootstrap.openSession()) {
            assertAll(
                    () -> assertEquals(targetDir, session.dataDirectory()),
                    () -> assertNotNull(session.gameData().ship("U.S.S. Enterprise")),
                    () -> assertEquals(
                            Files.readString(bundledSeed.resolve("renamed.csv"), StandardCharsets.UTF_8),
                            Files.readString(targetDir.resolve("renamed.csv"), StandardCharsets.UTF_8),
                            "Retry must overwrite partial leftovers from interrupted seed"),
                    () -> assertEquals(
                            bundledHashes,
                            Files.readString(targetDir.resolve(".bundled-seed.md5"), StandardCharsets.UTF_8)),
                    () -> assertTrue(scheduler.scheduledRefreshes.isEmpty(),
                            "Atomic seed copy must produce fresh hashes.md5 even when bundled hashes.md5 has an old timestamp"));
        }
    }

    /**
     * Verifies existing user CSVs are never overwritten from {@code $APPDIR/data}
     * on subsequent launches when {@code ships.csv} already exists.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void existingUserCsvFilesAreNeverOverwrittenByBundledSeed() throws Exception {
        Path bundledSeed = Files.createDirectory(tempDir.resolve("bundled-upgrade"));
        copyGameData(bundledSeed);
        // Append a valid extra renamed entry only in the bundled seed to distinguish bytes.
        Path bundledRenamed = bundledSeed.resolve("renamed.csv");
        Files.writeString(
                bundledRenamed,
                Files.readString(bundledRenamed, StandardCharsets.UTF_8) + "\nOld Bundled Ship,Class F Shuttle\n",
                StandardCharsets.UTF_8);
        Files.writeString(bundledSeed.resolve("hashes.md5"), "ships.csv=33333333333333333333333333333333\n");

        Path userDataDir = Files.createDirectory(tempDir.resolve("existing-user-data"));
        copyGameData(userDataDir);
        String originalUserRenamed = Files.readString(userDataDir.resolve("renamed.csv"), StandardCharsets.UTF_8);
        writeFreshHashes(userDataDir);

        AtomicInteger copyCalls = new AtomicInteger();
        AppBootstrap bootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                new RecordingRefreshScheduler(),
                refresh -> false,
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", userDataDir.toString(),
                                "aso.bundled.data.dir", bundledSeed.toString()),
                        Map.of()),
                (source, target) -> {
                    copyCalls.incrementAndGet();
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                });

        try (AppSession session = bootstrap.openSession()) {
            assertAll(
                    () -> assertEquals(userDataDir, session.dataDirectory()),
                    () -> assertEquals(0, copyCalls.get(),
                            "Existing directory with ships.csv must never copy seed CSVs"),
                    () -> assertEquals(
                            originalUserRenamed,
                            Files.readString(userDataDir.resolve("renamed.csv"), StandardCharsets.UTF_8)));
        }
    }

    /**
     * Verifies an upgraded bundled {@code hashes.md5} treats GameData Refresh as
     * due once when {@code .bundled-seed.md5} and live {@code hashes.md5} differ,
     * updates {@code .bundled-seed.md5} once refresh returns {@code REFRESHED} or
     * {@code CURRENT}, and does not loop on subsequent launches even when live
     * {@code hashes.md5} later advances past the bundled manifest.
     *
     * @throws Exception if fixture setup or background refresh coordination fails
     */
    @Test
    void bundledUpgradeTriggersRefreshOnceAndAcknowledgesOnSuccessWithoutLooping() throws Exception {
        assertUpgradeRefreshAcknowledgesAndStopsLooping(
                "upgrade-refreshed",
                refreshed(Set.of("ships.csv")));
        assertUpgradeRefreshAcknowledgesAndStopsLooping(
                "upgrade-current",
                current());
    }

    /**
     * Verifies a failed upgrade-triggered GameData Refresh leaves
     * {@code .bundled-seed.md5} un-updated so the next launch retries.
     *
     * @throws Exception if fixture setup or background refresh coordination fails
     */
    @Test
    void failedUpgradeRefreshDoesNotAcknowledgeBundledSeedAndRetriesNextLaunch() throws Exception {
        Path bundledSeed = Files.createDirectory(tempDir.resolve("bundled-fail-retry"));
        copyGameData(bundledSeed);
        String v1Manifest = "#v1\nships.csv=11111111111111111111111111111111\n";
        String v2Manifest = "#v2\nships.csv=22222222222222222222222222222222\n";
        Files.writeString(bundledSeed.resolve("hashes.md5"), v2Manifest, StandardCharsets.UTF_8);

        Path userDataDir = Files.createDirectory(tempDir.resolve("user-fail-retry"));
        copyGameData(userDataDir);
        Files.writeString(userDataDir.resolve("hashes.md5"), v1Manifest, StandardCharsets.UTF_8);
        Files.writeString(userDataDir.resolve(".bundled-seed.md5"), v1Manifest, StandardCharsets.UTF_8);

        AppBootstrap.RuntimeEnvironment env = mapEnvironment(
                Map.of(
                        "aso.data.dir", userDataDir.toString(),
                        "aso.bundled.data.dir", bundledSeed.toString()),
                Map.of());

        AtomicInteger scheduledCount = new AtomicInteger();
        runUpgradeSessionWithOutcome(
                userDataDir,
                env,
                scheduledCount,
                failed(FailureCategory.REMOTE_ACQUISITION, new IOException("offline"), null));

        assertAll(
                () -> assertEquals(1, scheduledCount.get(), "First launch must schedule upgrade refresh"),
                () -> assertEquals(
                        v1Manifest,
                        Files.readString(userDataDir.resolve(".bundled-seed.md5"), StandardCharsets.UTF_8),
                        "Failed refresh must leave .bundled-seed.md5 un-updated"));

        // Second launch must retry because .bundled-seed.md5 still disagrees with bundled hashes.md5.
        RecordingRefreshScheduler secondScheduler = new RecordingRefreshScheduler();
        AppBootstrap secondLaunch = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                secondScheduler,
                refresh -> refresh.isDue(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                env);
        try (AppSession ignored = secondLaunch.openSession()) {
            assertEquals(1, secondScheduler.scheduledRefreshes.size(),
                    "Next launch must retry after a failed upgrade refresh");
        }
    }

    /**
     * Verifies that when live {@code hashes.md5} already matches the upgraded
     * bundled {@code hashes.md5} (ignoring comment timestamps, key order, and
     * digest casing), {@code .bundled-seed.md5} is acknowledged without forcing an
     * extra refresh.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void matchingLiveManifestAcknowledgesBundledSeedWithoutForcingRefresh() throws Exception {
        Path bundledSeed = Files.createDirectory(tempDir.resolve("bundled-match"));
        copyGameData(bundledSeed);
        String bundledManifest = """
                #
                #Tue Jan 22 12:54:47 SGT 2019
                ships.csv=fb09692365f5837dec4a11f703eb7235
                events.csv=183b54d851486b46616e5756d63fa942
                """;
        Files.writeString(bundledSeed.resolve("hashes.md5"), bundledManifest, StandardCharsets.UTF_8);

        Path userDataDir = Files.createDirectory(tempDir.resolve("user-match"));
        copyGameData(userDataDir);
        // Same digests in different order, different timestamp comment, uppercase hex.
        String liveManifest = """
                #Sat Jan 02 10:15:00 UTC 2027
                events.csv=183B54D851486B46616E5756D63FA942
                ships.csv=FB09692365F5837DEC4A11F703EB7235
                """;
        Files.writeString(userDataDir.resolve("hashes.md5"), liveManifest, StandardCharsets.UTF_8);

        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();
        AppBootstrap bootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                scheduler,
                refresh -> refresh.isDue(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", userDataDir.toString(),
                                "aso.bundled.data.dir", bundledSeed.toString()),
                        Map.of()));

        try (AppSession ignored = bootstrap.openSession()) {
            assertAll(
                    () -> assertTrue(scheduler.scheduledRefreshes.isEmpty(),
                            "Matching live hashes.md5 must not force an extra refresh"),
                    () -> assertEquals(
                            bundledManifest,
                            Files.readString(userDataDir.resolve(".bundled-seed.md5"), StandardCharsets.UTF_8),
                            "Matching live hashes.md5 must acknowledge .bundled-seed.md5"));
        }
    }

    /**
     * Verifies pointing the resolved data directory directly at the bundled seed
     * directory never writes {@code .bundled-seed.md5} into the read-only seed
     * folder, and a malformed bundled manifest logs a warning without failing
     * startup.
     *
     * @throws Exception if fixture setup or session opening unexpectedly fails
     */
    @Test
    void sameDirectoryGuardAndMalformedBundledManifestRemainSafeAndNonfatal() throws Exception {
        Path bundledDir = Files.createDirectory(tempDir.resolve("bundled-self"));
        copyGameData(bundledDir);
        Files.writeString(bundledDir.resolve("hashes.md5"), "ships.csv=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\n");

        AppBootstrap sameDirBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                new RecordingRefreshScheduler(),
                refresh -> false,
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", bundledDir.toString(),
                                "aso.bundled.data.dir", bundledDir.toString()),
                        Map.of()));
        try (AppSession ignored = sameDirBootstrap.openSession()) {
            assertTrue(Files.notExists(bundledDir.resolve(".bundled-seed.md5")),
                    "Must not write .bundled-seed.md5 into the bundled seed directory itself");
        }

        // Malformed bundled hashes.md5 must log WARNING and not force refresh or crash startup.
        Path malformedBundled = Files.createDirectory(tempDir.resolve("bundled-malformed"));
        copyGameData(malformedBundled);
        Files.writeString(malformedBundled.resolve("hashes.md5"), "ships.csv=\\uZZZZ", StandardCharsets.UTF_8);

        Path userDataDir = Files.createDirectory(tempDir.resolve("user-malformed-bundled"));
        copyGameData(userDataDir);
        writeFreshHashes(userDataDir);
        RecordingRefreshScheduler scheduler = new RecordingRefreshScheduler();

        Logger logger = Logger.getLogger(AppBootstrap.class.getName());
        List<LogRecord> warnings = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(capture);
        try {
            AppBootstrap malformedBootstrap = new AppBootstrap(
                    tempDir.resolve("executable"),
                    tempDir.resolve("working"),
                    scheduler,
                    refresh -> refresh.isDue(),
                    (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                    mapEnvironment(
                            Map.of(
                                    "aso.data.dir", userDataDir.toString(),
                                    "aso.bundled.data.dir", malformedBundled.toString()),
                            Map.of()));
            try (AppSession ignored = assertDoesNotThrow(malformedBootstrap::openSession)) {
                assertTrue(scheduler.scheduledRefreshes.isEmpty());
                assertFalse(warnings.isEmpty(), "Malformed bundled hashes.md5 must log a WARNING");
            }
        } finally {
            logger.removeHandler(capture);
        }
    }

    /**
     * Verifies {@link AppBootstrap#loadGameData()} follows ADR-0006 resolution
     * precedence while remaining strictly read-only: it never creates missing
     * directories, never seeds files from {@code $APPDIR/data}, and never writes
     * {@code .bundled-seed.md5}.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void loadGameDataRemainsStrictlyReadOnlyUnderAdr0006() throws Exception {
        Path bundledSeed = Files.createDirectory(tempDir.resolve("bundled-readonly"));
        copyGameData(bundledSeed);
        String bundledManifest = "ships.csv=44444444444444444444444444444444\n";
        Files.writeString(bundledSeed.resolve("hashes.md5"), bundledManifest, StandardCharsets.UTF_8);

        // Case 1: missing target dir with bundled seed available -> fails without creating dir or copying files.
        Path nonexistentTarget = tempDir.resolve("never-created-per-user").resolve("STO-ASO");
        AtomicInteger copyCalls = new AtomicInteger();
        AppBootstrap missingTargetBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                new RecordingRefreshScheduler(),
                refresh -> true,
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                mapEnvironment(
                        Map.of(
                                "jpackage.app-path", "C:\\Program Files\\STO-ASO\\STO-ASO.exe",
                                "aso.bundled.data.dir", bundledSeed.toString(),
                                "os.name", "Windows 11"),
                        Map.of("LOCALAPPDATA", nonexistentTarget.getParent().toString())),
                (source, target) -> {
                    copyCalls.incrementAndGet();
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                });

        AppBootstrapException failure = assertThrows(AppBootstrapException.class, missingTargetBootstrap::loadGameData);
        assertAll(
                () -> assertInstanceOf(GameDataLoadException.class, failure.getCause()),
                () -> assertTrue(Files.notExists(nonexistentTarget),
                        "loadGameData() must never create missing target directories"),
                () -> assertEquals(0, copyCalls.get(),
                        "loadGameData() must never seed files from bundled GameData"));

        // Case 2: existing target dir with matching live hashes.md5 and no .bundled-seed.md5 -> loads without writing marker.
        Path existingTarget = Files.createDirectory(tempDir.resolve("existing-readonly"));
        copyGameData(existingTarget);
        Files.writeString(existingTarget.resolve("hashes.md5"), bundledManifest, StandardCharsets.UTF_8);

        AppBootstrap existingTargetBootstrap = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", existingTarget.toString(),
                                "aso.bundled.data.dir", bundledSeed.toString()),
                        Map.of()));

        GameData loaded = existingTargetBootstrap.loadGameData();
        assertAll(
                () -> assertNotNull(loaded.ship("U.S.S. Enterprise")),
                () -> assertTrue(Files.notExists(existingTarget.resolve(".bundled-seed.md5")),
                        "loadGameData() must never write .bundled-seed.md5"));
    }

    /**
     * Verifies AppBootstrap resolves accompanying {@code icons/} directories in exact
     * precedence order, deduplicates normalized paths, and passes them to Ship Artwork.
     */
    @Test
    void resolvesLocalIconDirectoriesInPrecedenceOrderAndPassesThemToShipArtwork() throws Exception {
        Path appRoot = Files.createDirectory(tempDir.resolve("app-root"));
        Path appDir = Files.createDirectory(appRoot.resolve("app"));
        Path bundledData = Files.createDirectory(appDir.resolve("data"));
        Path bundledIcons = Files.createDirectory(appDir.resolve("icons"));
        copyGameData(bundledData);
        Path userData = Files.createDirectory(tempDir.resolve("user-data"));
        copyGameData(userData);
        Path explicitPropIcons = Files.createDirectory(tempDir.resolve("explicit-prop-icons"));
        Path explicitEnvIcons = Files.createDirectory(tempDir.resolve("explicit-env-icons"));
        Path workingDir = Files.createDirectory(tempDir.resolve("working-dir"));

        AppBootstrap.RuntimeEnvironment env = mapEnvironment(
                Map.of(
                        "aso.data.dir", userData.toString(),
                        "aso.icons.dir", explicitPropIcons.toString(),
                        "jpackage.app-path", appRoot.resolve("STO-ASO.exe").toString(),
                        "aso.app.root", appRoot.toString(),
                        "aso.bundled.data.dir", bundledData.toString(),
                        "aso.bundled.icons.dir", bundledIcons.toString()),
                Map.of("ASO_ICONS_DIR", explicitEnvIcons.toString()));

        AtomicReference<List<Path>> capturedIconDirs = new AtomicReference<>();
        AppBootstrap bootstrap = new AppBootstrap(
                appDir,
                workingDir,
                new RecordingRefreshScheduler(),
                refresh -> false,
                new AppBootstrap.ArtworkOpener() {
                    @Override
                    public ShipArtwork open(Path dataDirectory, GameData gameData,
                                            java.util.Collection<? extends Ship> initialRosterShips) {
                        throw new AssertionError("Expected 4-arg ArtworkOpener overload");
                    }

                    @Override
                    public ShipArtwork open(Path dataDirectory, GameData gameData,
                                            java.util.Collection<? extends Ship> initialRosterShips,
                                            List<Path> localIconDirectories) {
                        capturedIconDirs.set(localIconDirectories);
                        return ShipArtwork.open(dataDirectory, gameData, List.of(), localIconDirectories);
                    }
                },
                env);

        try (AppSession ignored = bootstrap.openSessionWithoutRefresh()) {
            List<Path> expected = List.of(
                    explicitPropIcons.toAbsolutePath().normalize(),
                    explicitEnvIcons.toAbsolutePath().normalize(),
                    userData.resolve("icons").toAbsolutePath().normalize(),
                    appRoot.resolve("icons").toAbsolutePath().normalize(),
                    bundledIcons.toAbsolutePath().normalize(),
                    workingDir.resolve("icons").toAbsolutePath().normalize());
            assertEquals(expected, capturedIconDirs.get(),
                    "Local icons directories must follow documented priority order without duplicating $APPDIR/icons");
        }

        // Without explicit -Daso.bundled.icons.dir, sibling $APPDIR/icons of -Daso.bundled.data.dir is inferred.
        AppBootstrap inferredBundled = new AppBootstrap(
                appDir,
                appRoot,
                mapEnvironment(
                        Map.of(
                                "aso.data.dir", userData.toString(),
                                "aso.app.root", appRoot.toString(),
                                "aso.bundled.data.dir", bundledData.toString()),
                        Map.of()));
        assertEquals(
                List.of(
                        userData.resolve("icons").toAbsolutePath().normalize(),
                        appRoot.resolve("icons").toAbsolutePath().normalize(),
                        bundledIcons.toAbsolutePath().normalize()),
                inferredBundled.resolveLocalIconDirectories(userData, bundledData),
                "Sibling $APPDIR/icons must be inferred from bundled data dir and duplicate appRoot/workingDir collapsed");
    }

    private void assertUpgradeRefreshAcknowledgesAndStopsLooping(
            String folderPrefix,
            GameDataRefreshOutcome outcome) throws Exception {
        Path bundledSeed = Files.createDirectory(tempDir.resolve(folderPrefix + "-bundled"));
        copyGameData(bundledSeed);
        String v1Manifest = "#v1\nships.csv=11111111111111111111111111111111\n";
        String v2Manifest = "#v2\nships.csv=22222222222222222222222222222222\n";
        String v3Manifest = "#v3\nships.csv=33333333333333333333333333333333\n";
        Files.writeString(bundledSeed.resolve("hashes.md5"), v2Manifest, StandardCharsets.UTF_8);

        Path userDataDir = Files.createDirectory(tempDir.resolve(folderPrefix + "-user"));
        copyGameData(userDataDir);
        Files.writeString(userDataDir.resolve("hashes.md5"), v1Manifest, StandardCharsets.UTF_8);
        Files.writeString(userDataDir.resolve(".bundled-seed.md5"), v1Manifest, StandardCharsets.UTF_8);

        AppBootstrap.RuntimeEnvironment env = mapEnvironment(
                Map.of(
                        "aso.data.dir", userDataDir.toString(),
                        "aso.bundled.data.dir", bundledSeed.toString()),
                Map.of());

        AtomicInteger scheduledCount = new AtomicInteger();
        runUpgradeSessionWithOutcome(userDataDir, env, scheduledCount, outcome);

        assertAll(
                () -> assertEquals(1, scheduledCount.get(),
                        "Upgrade with differing hashes.md5 must treat GameData Refresh as due once"),
                () -> assertEquals(
                        v2Manifest,
                        Files.readString(userDataDir.resolve(".bundled-seed.md5"), StandardCharsets.UTF_8),
                        "Successful refresh must acknowledge bundled manifest in .bundled-seed.md5"));

        // Even if live hashes.md5 is newer (v3) than bundled (v2), next launch must not loop.
        Files.writeString(userDataDir.resolve("hashes.md5"), v3Manifest, StandardCharsets.UTF_8);
        RecordingRefreshScheduler secondScheduler = new RecordingRefreshScheduler();
        AppBootstrap secondLaunch = new AppBootstrap(
                tempDir.resolve("executable"),
                tempDir.resolve("working"),
                secondScheduler,
                refresh -> refresh.isDue(),
                (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                env);
        try (AppSession ignored = secondLaunch.openSession()) {
            assertTrue(secondScheduler.scheduledRefreshes.isEmpty(),
                    "Subsequent launch after acknowledgement must return to normal 7-day cadence without looping");
        }
    }

    private void runUpgradeSessionWithOutcome(
            Path userDataDir,
            AppBootstrap.RuntimeEnvironment env,
            AtomicInteger scheduledCount,
            GameDataRefreshOutcome outcome) throws Exception {
        CountDownLatch outcomeLogged = new CountDownLatch(1);
        Logger sessionLogger = Logger.getLogger(AppSession.class.getName());
        Handler waitHandler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                outcomeLogged.countDown();
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        sessionLogger.addHandler(waitHandler);
        try {
            AppBootstrap bootstrap = new AppBootstrap(
                    tempDir.resolve("executable"),
                    tempDir.resolve("working"),
                    (session, refresh) -> {
                        scheduledCount.incrementAndGet();
                        session.scheduleGameDataRefresh(() -> outcome);
                    },
                    refresh -> refresh.isDue(),
                    (directory, data, rosterShips) -> ShipArtwork.open(directory, data, List.of()),
                    env);
            try (AppSession session = bootstrap.openSession()) {
                assertEquals(userDataDir, session.dataDirectory());
                assertTrue(outcomeLogged.await(5, TimeUnit.SECONDS),
                        "Scheduled GameData Refresh outcome must complete promptly");
            }
        } finally {
            sessionLogger.removeHandler(waitHandler);
        }
    }

    /**
     * Verifies AppBootstrap retires the legacy bootstrap() and BackgroundJobs
     * compatibility surface while keeping its test seams package-private.
     */
    @Test
    void retiresLegacyBootstrapSurfaceAndKeepsSeamsPackagePrivate() {
        Class<?> bootstrapClass = AppBootstrap.class;
        Set<Class<?>> expectedSeams = Set.of(
                AppBootstrap.RefreshScheduler.class,
                AppBootstrap.FreshnessChecks.class,
                AppBootstrap.ArtworkOpener.class,
                AppBootstrap.RuntimeEnvironment.class,
                AppBootstrap.SeedFileCopier.class);

        assertAll(
                () -> assertTrue(
                        Arrays.stream(bootstrapClass.getDeclaredMethods())
                                .noneMatch(method -> "bootstrap".equals(method.getName())),
                        "AppBootstrap must not declare legacy bootstrap()"),
                () -> assertTrue(
                        Arrays.stream(bootstrapClass.getDeclaredClasses())
                                .noneMatch(nested -> "BackgroundJobs".equals(nested.getSimpleName())),
                        "AppBootstrap must not declare BackgroundJobs"),
                () -> assertEquals(
                        List.of(List.of(Path.class, Path.class)),
                        Arrays.stream(bootstrapClass.getConstructors())
                                .map(constructor -> List.of(constructor.getParameterTypes()))
                                .toList(),
                        "AppBootstrap must expose only the two-Path public constructor"),
                () -> assertEquals(
                        expectedSeams,
                        Set.of(bootstrapClass.getDeclaredClasses()),
                        "AppBootstrap should declare only its package-private startup seams"),
                () -> assertTrue(
                        expectedSeams.stream().allMatch(seam -> {
                            int modifiers = seam.getModifiers();
                            return !Modifier.isPublic(modifiers)
                                    && !Modifier.isProtected(modifiers)
                                    && !Modifier.isPrivate(modifiers);
                        }),
                        "FreshnessChecks, ArtworkOpener, and RefreshScheduler must stay package-private"));
    }

    /**
     * Copies the complete small GameData fixture into a temporary directory.
     *
     * @param destination directory receiving the fixture files
     * @throws IOException if a fixture is absent or cannot be copied
     */
    private void copyGameData(Path destination) throws IOException {
        for (String filename : GAME_DATA_FILES) {
            copyResource("/gamedata/" + filename, destination.resolve(filename));
        }
    }

    /**
     * Copies one classpath fixture to a caller-selected filesystem path.
     *
     * @param resourceName absolute classpath resource name
     * @param destination  filesystem path receiving the fixture
     * @throws IOException if the fixture is absent or cannot be copied
     */
    private void copyResource(String resourceName, Path destination) throws IOException {
        try (InputStream fixture = getClass().getResourceAsStream(resourceName)) {
            if (fixture == null) {
                throw new IOException("Missing test fixture: " + resourceName);
            }
            Files.copy(fixture, destination);
        }
    }

    /**
     * Writes a recent hash manifest for GameData Refresh freshness tests.
     *
     * @param dataDirectory directory receiving {@code hashes.md5}
     * @throws IOException if the manifest cannot be written
     */
    private void writeFreshHashes(Path dataDirectory) throws IOException {
        Files.writeString(dataDirectory.resolve("hashes.md5"), "ships.csv=current");
    }

    /**
     * Writes two Admirals whose current Rosters overlap while one additional Ship
     * appears only in usage history.
     *
     * @param dataDirectory directory receiving {@code admirals.xml}
     * @throws IOException if the fixture cannot be written
     */
    private void writeMultipleAdmiralsFixture(Path dataDirectory) throws IOException {
        Files.writeString(
                dataDirectory.resolve("admirals.xml"),
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<admirals>"
                        + "<admiral prioritizeActive=\"true\">"
                        + "<name>First Admiral</name><faction>Federation</faction>"
                        + "<active>Class F Shuttle</active>"
                        + "<onetime>U.S.S. Enterprise</onetime>"
                        + "<usage><entry><key>I.K.S. Bortas</key><value>7</value></entry></usage>"
                        + "</admiral>"
                        + "<admiral prioritizeActive=\"false\">"
                        + "<name>Second Admiral</name><faction>Klingon</faction>"
                        + "<active>Class F Shuttle</active>"
                        + "<maintenance>Danube Runabout</maintenance>"
                        + "<onetime>U.S.S. Enterprise</onetime>"
                        + "</admiral>"
                        + "</admirals>");
    }

    private static AppBootstrap.RuntimeEnvironment mapEnvironment(
            Map<String, String> properties,
            Map<String, String> environmentVariables) {
        return new AppBootstrap.RuntimeEnvironment() {
            @Override
            public String property(String key) {
                return properties.get(key);
            }

            @Override
            public String env(String key) {
                return environmentVariables.get(key);
            }
        };
    }

    /**
     * Records requested session refreshes without starting threads or touching the
     * network.
     */
    private static final class RecordingRefreshScheduler implements AppBootstrap.RefreshScheduler {

        private final List<AppSession> scheduledSessions = new ArrayList<>();
        private final List<GameDataRefresh> scheduledRefreshes = new ArrayList<>();

        @Override
        public void scheduleGameDataRefresh(AppSession session, GameDataRefresh refresh) {
            scheduledSessions.add(session);
            scheduledRefreshes.add(refresh);
        }
    }

    /**
     * Records the GameData Refresh whose policy bootstrap consults.
     */
    private static final class RecordingFreshnessChecks implements AppBootstrap.FreshnessChecks {

        private GameDataRefresh consultedRefresh;

        @Override
        public boolean isGameDataRefreshDue(GameDataRefresh refresh) {
            consultedRefresh = refresh;
            return true;
        }
    }

    /**
     * Simulates unreadable optional GameData Refresh metadata at startup.
     */
    private static final class FailingFreshnessChecks implements AppBootstrap.FreshnessChecks {

        @Override
        public boolean isGameDataRefreshDue(GameDataRefresh refresh) throws IOException {
            throw new IOException("simulated unreadable GameData freshness metadata");
        }
    }

    /**
     * Simulates an executor whose shutdownNow() throws during startup rollback.
     */
    private static final class FailingShutdownExecutorService extends java.util.concurrent.AbstractExecutorService {

        private final RuntimeException shutdownFailure;

        private FailingShutdownExecutorService(RuntimeException shutdownFailure) {
            this.shutdownFailure = shutdownFailure;
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            throw shutdownFailure;
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, java.util.concurrent.TimeUnit unit) {
            return false;
        }

        @Override
        public void execute(Runnable command) {
        }
    }
}
