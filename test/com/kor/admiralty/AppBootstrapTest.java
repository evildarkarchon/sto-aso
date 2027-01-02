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
import com.kor.admiralty.ui.artwork.ShipArtwork;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;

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
     * Verifies AppBootstrap retires the legacy bootstrap() and BackgroundJobs
     * compatibility surface while keeping its test seams package-private.
     */
    @Test
    void retiresLegacyBootstrapSurfaceAndKeepsSeamsPackagePrivate() {
        Class<?> bootstrapClass = AppBootstrap.class;
        Set<Class<?>> expectedSeams = Set.of(
                AppBootstrap.RefreshScheduler.class,
                AppBootstrap.FreshnessChecks.class,
                AppBootstrap.ArtworkOpener.class);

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
