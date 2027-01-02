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
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.io.AdmiralsStore;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.GameDataRefresh;
import com.kor.admiralty.io.GameDataRefreshOutcome;
import com.kor.admiralty.io.GameDataRefreshOutcome.FailureCategory;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static com.kor.admiralty.io.GameDataRefreshOutcomeTestFixture.current;
import static com.kor.admiralty.io.GameDataRefreshOutcomeTestFixture.failed;
import static com.kor.admiralty.io.GameDataRefreshOutcomeTestFixture.refreshed;
import static com.kor.admiralty.io.GameDataRefreshOutcomeTestFixture.withCleanupDiagnostics;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies the lifecycle, persistence, and background GameData Refresh
 * ownership of {@link AppSession}.
 */
class AppSessionTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");
    private static final Logger SESSION_LOGGER = Logger.getLogger(AppSession.class.getName());

    @TempDir
    Path tempDir;

    /**
     * Enforces that AppSession is a final AutoCloseable with no public
     * constructors and no public static mutable fields.
     */
    @Test
    void sessionTypeContractIsClosedAndStateless() {
        Class<?> sessionClass = AppSession.class;

        assertAll(
                () -> assertTrue(Modifier.isFinal(sessionClass.getModifiers()),
                        "AppSession must be final"),
                () -> assertTrue(AutoCloseable.class.isAssignableFrom(sessionClass),
                        "AppSession must implement AutoCloseable"),
                () -> assertTrue(
                        Arrays.stream(sessionClass.getDeclaredConstructors())
                                .noneMatch(constructor -> Modifier.isPublic(constructor.getModifiers())),
                        "AppSession must not expose public constructors"),
                () -> assertTrue(
                        Arrays.stream(sessionClass.getDeclaredFields())
                                .noneMatch(field -> Modifier.isPublic(field.getModifiers())
                                        && Modifier.isStatic(field.getModifiers())
                                        && !Modifier.isFinal(field.getModifiers())),
                        "AppSession must not expose public static mutable fields"),
                () -> assertTrue(
                        Arrays.stream(sessionClass.getDeclaredMethods())
                                .noneMatch(method -> "admiralsStore".equals(method.getName())),
                        "AppSession must not expose admiralsStore()"));
    }

    /**
     * Verifies open accessors expose the exact session-owned dependencies and
     * close() rejects subsequent reads, closes Ship Artwork, and does not write
     * admirals.xml.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void closeTransitionsAccessorsToClosedClosesArtworkWithoutWritingAdmirals() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("close-only");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        Ship sampleShip = gameData.ships().iterator().next();

        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork);

        assertAll(
                () -> assertSame(dataDirectory, session.dataDirectory()),
                () -> assertSame(gameData, session.gameData()),
                () -> assertSame(admirals, session.admirals()),
                () -> assertSame(artwork, session.shipArtwork()));

        session.close();
        session.close();

        assertAll(
                () -> assertFalse(Files.exists(dataDirectory.resolve(Globals.FILENAME_ADMIRALS)),
                        "close() must not create admirals.xml"),
                () -> assertThrows(IllegalStateException.class, session::dataDirectory),
                () -> assertThrows(IllegalStateException.class, session::gameData),
                () -> assertThrows(IllegalStateException.class, session::admirals),
                () -> assertThrows(IllegalStateException.class, session::shipArtwork),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC),
                        "close() must close owned Ship Artwork"));
    }

    /**
     * Verifies saveAndClose() persists Admirals to the session data directory,
     * closes Ship Artwork, and marks the session closed.
     *
     * @throws Exception if fixture setup or save unexpectedly fails
     */
    @Test
    void saveAndClosePersistsAdmiralsClosesArtworkAndMarksSessionClosed() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("save-and-close");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        Admiral savedAdmiral = admirals.addAdmiral();
        savedAdmiral.setName("Saved Admiral");
        savedAdmiral.setFaction(PlayerFaction.Federation);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        Ship sampleShip = gameData.ships().iterator().next();

        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork);
        session.saveAndClose();

        Admirals reloaded = store.loadOrCreate(dataDirectory, gameData);
        assertAll(
                () -> assertTrue(Files.isRegularFile(dataDirectory.resolve(Globals.FILENAME_ADMIRALS))),
                () -> assertTrue(reloaded.getAdmirals().stream()
                        .anyMatch(admiral -> "Saved Admiral".equals(admiral.getName()))),
                () -> assertThrows(IllegalStateException.class, session::dataDirectory),
                () -> assertThrows(IllegalStateException.class, session::gameData),
                () -> assertThrows(IllegalStateException.class, session::admirals),
                () -> assertThrows(IllegalStateException.class, session::shipArtwork),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    /**
     * Verifies mixed close() followed by saveAndClose() is a strict no-op and
     * never writes admirals.xml.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void closeThenSaveAndCloseIsNoOpWithoutWritingAdmirals() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("close-then-save");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        Admiral unsavedAdmiral = admirals.addAdmiral();
        unsavedAdmiral.setName("Unsaved Admiral");
        unsavedAdmiral.setFaction(PlayerFaction.Klingon);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());

        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork);
        session.close();
        session.saveAndClose();

        assertFalse(Files.exists(dataDirectory.resolve(Globals.FILENAME_ADMIRALS)),
                "saveAndClose() after close() must be a no-op");
    }

    /**
     * Verifies repeated saveAndClose() and trailing close() calls are strict
     * no-ops that never double-save or double-shutdown.
     *
     * @throws Exception if fixture setup or initial save unexpectedly fails
     */
    @Test
    void repeatedSaveAndCloseAndTrailingCloseAreNoOps() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("save-idempotent");
        RecordingExecutorService executor = new RecordingExecutorService(null);

        AppSession session = openSession(dataDirectory, () -> executor);
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));

        session.saveAndClose();
        Path admiralsFile = dataDirectory.resolve(Globals.FILENAME_ADMIRALS);
        assertTrue(Files.isRegularFile(admiralsFile));
        Files.delete(admiralsFile);

        session.saveAndClose();
        session.close();

        assertAll(
                () -> assertFalse(Files.exists(admiralsFile),
                        "Repeated saveAndClose() must not re-save admirals.xml"),
                () -> assertEquals(1, executor.shutdownNowCalls.get(),
                        "Refresh executor must be shut down exactly once"));
    }

    /**
     * Verifies concurrent close() and saveAndClose() calls share one thread-safe
     * close transition so teardown runs exactly once.
     *
     * @throws Exception if fixture setup or thread coordination unexpectedly fails
     */
    @Test
    void concurrentCloseAndSaveAndCloseRunTeardownOnce() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("concurrent-close");
        GameData gameData = GameData.load(dataDirectory);
        AtomicInteger saveCalls = new AtomicInteger();
        AdmiralsStore store = new AdmiralsStore();
        AppSession.AdmiralsSaver countingSaver = (directory, targetAdmirals) -> {
            saveCalls.incrementAndGet();
            store.save(directory, targetAdmirals);
        };
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        RecordingExecutorService executor = new RecordingExecutorService(null);
        AppSession session = new AppSession(dataDirectory, gameData, admirals, countingSaver, artwork, () -> executor);
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));

        int callers = 8;
        CountDownLatch ready = new CountDownLatch(callers);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int index = 0; index < callers; index++) {
                boolean shouldSave = (index % 2) == 0;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        if (shouldSave) {
                            session.saveAndClose();
                        } else {
                            session.close();
                        }
                    } catch (Exception failure) {
                        throw new RuntimeException(failure);
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertAll(
                () -> assertTrue(saveCalls.get() <= 1, "save() must run at most once"),
                () -> assertEquals(1, executor.shutdownNowCalls.get(),
                        "shutdownNow() must run exactly once across concurrent callers"),
                () -> assertThrows(IllegalStateException.class, session::gameData));
    }

    /**
     * Verifies saveAndClose() still shuts down the refresh executor and closes
     * Ship Artwork when AdmiralsStore.save() throws AdmiralsStoreException,
     * attaching any teardown error as suppressed on the primary exception.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void saveFailureStillClosesResourcesAndAttachesTeardownSuppressed() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("save-failure");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        Ship sampleShip = gameData.ships().iterator().next();
        // A directory at admirals.xml forces a real JAXB write failure -> AdmiralsStoreException.
        Files.createDirectory(dataDirectory.resolve(Globals.FILENAME_ADMIRALS));

        RuntimeException shutdownFailure = new IllegalStateException("simulated refresh executor shutdown failure");
        RecordingExecutorService executor = new RecordingExecutorService(shutdownFailure);
        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork, () -> executor);
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));

        AdmiralsStoreException failure = assertThrows(AdmiralsStoreException.class, session::saveAndClose);

        // Subsequent calls remain strict no-ops even after a failed saveAndClose().
        assertDoesNotThrow(session::saveAndClose);
        assertDoesNotThrow(session::close);

        assertAll(
                () -> assertEquals(1, executor.shutdownNowCalls.get(),
                        "Refresh executor must be shut down even when save fails"),
                () -> assertEquals(List.of(shutdownFailure), Arrays.asList(failure.getSuppressed()),
                        "Teardown failure must be attached as suppressed on AdmiralsStoreException"),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC),
                        "Ship Artwork must still close even when save and executor shutdown fail"),
                () -> assertThrows(IllegalStateException.class, session::admirals));
    }

    /**
     * Verifies close() still closes Ship Artwork when shutting down the refresh
     * executor throws an unchecked failure.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void closeStillClosesArtworkWhenExecutorShutdownThrows() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("close-executor-failure");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        Ship sampleShip = gameData.ships().iterator().next();

        RuntimeException shutdownFailure = new IllegalStateException("simulated shutdown failure");
        RecordingExecutorService executor = new RecordingExecutorService(shutdownFailure);
        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork, () -> executor);
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));

        IllegalStateException failure = assertThrows(IllegalStateException.class, session::close);

        assertAll(
                () -> assertSame(shutdownFailure, failure),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC),
                        "Ship Artwork must close even when executor shutdown throws"),
                () -> assertThrows(IllegalStateException.class, session::shipArtwork));
    }

    /**
     * Verifies the refresh executor is lazily created only when a refresh is
     * scheduled and scheduling on a closed session is rejected without creating
     * an executor.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void refreshExecutorIsLazyAndClosedSessionRejectsScheduling() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("lazy-executor");
        AtomicInteger factoryCalls = new AtomicInteger();

        AppSession session = openSession(dataDirectory, () -> {
            factoryCalls.incrementAndGet();
            return new RecordingExecutorService(null);
        });

        assertEquals(0, factoryCalls.get(), "Executor must not be created eagerly");
        session.close();
        assertEquals(0, factoryCalls.get(), "Closing without scheduled refresh must not create an executor");
        assertThrows(
                IllegalStateException.class,
                () -> session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory)));
        assertEquals(0, factoryCalls.get(), "Closed session must reject scheduling before creating an executor");
    }

    /**
     * Verifies both scheduling overloads validate non-null arguments before
     * checking closed state, and closed sessions reject Supplier scheduling
     * without creating an executor.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void scheduleGameDataRefreshRejectsNullBeforeClosedStateCheck() throws Exception {
        AtomicInteger factoryCalls = new AtomicInteger();

        AppSession session = openSession("null-validation", () -> {
            factoryCalls.incrementAndGet();
            return new RecordingExecutorService(null);
        });

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> session.scheduleGameDataRefresh((GameDataRefresh) null)),
                () -> assertThrows(NullPointerException.class,
                        () -> session.scheduleGameDataRefresh((Supplier<GameDataRefreshOutcome>) null)),
                () -> assertEquals(0, factoryCalls.get(),
                        "Rejected null arguments must not create an executor"));

        session.close();

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> session.scheduleGameDataRefresh((GameDataRefresh) null),
                        "Null GameDataRefresh must fail with NullPointerException even when closed"),
                () -> assertThrows(NullPointerException.class,
                        () -> session.scheduleGameDataRefresh((Supplier<GameDataRefreshOutcome>) null),
                        "Null Supplier must fail with NullPointerException even when closed"),
                () -> assertThrows(IllegalStateException.class,
                        () -> session.scheduleGameDataRefresh(() -> {
                            throw new AssertionError("Closed session must not run supplier");
                        })),
                () -> assertEquals(0, factoryCalls.get(),
                        "Closed session must not create an executor"));
    }

    /**
     * Verifies scheduling dispatches directly via ExecutorService.execute(...)
     * rather than submit(...) and close() shuts down the executor once.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void schedulingDispatchesViaExecuteAndCloseShutsDownExecutor() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("execute-dispatch");
        RecordingExecutorService executor = new RecordingExecutorService(null);

        AppSession session = openSession(dataDirectory, () -> executor);
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));

        assertAll(
                () -> assertEquals(1, executor.executedTasks.size(),
                        "Scheduling must dispatch one task through execute(...)"),
                () -> assertEquals(0, executor.submitCalls.get(),
                        "Scheduling must not wrap refresh work in submit(...)"));

        session.close();

        assertEquals(1, executor.shutdownNowCalls.get());
    }

    /**
     * Verifies the production refresh executor runs off-EDT on a single daemon
     * thread, interrupts in-flight work on close(), and drops queued refreshes
     * before they start.
     *
     * @throws Exception if fixture setup or synchronization unexpectedly fails
     */
    @Test
    void defaultRefreshExecutorIsDaemonInterruptsInFlightAndDropsQueuedRefreshOnClose() throws Exception {
        ExecutorService realDaemonExecutor = AppSession.createRefreshExecutor();
        CountDownLatch blockerStarted = new CountDownLatch(1);
        CountDownLatch blockerInterrupted = new CountDownLatch(1);
        AtomicBoolean workerThreadIsDaemon = new AtomicBoolean(false);
        AtomicBoolean workerThreadIsUiThread = new AtomicBoolean(true);
        AtomicReference<String> workerThreadName = new AtomicReference<>();
        AtomicBoolean queuedRefreshInvoked = new AtomicBoolean(false);
        AtomicReference<Runnable> queuedTask = new AtomicReference<>();
        Thread testThread = Thread.currentThread();

        realDaemonExecutor.execute(() -> {
            Thread current = Thread.currentThread();
            workerThreadIsDaemon.set(current.isDaemon());
            workerThreadIsUiThread.set(current == testThread || isUiEventThread(current));
            workerThreadName.set(current.getName());
            blockerStarted.countDown();
            try {
                Thread.sleep(TimeUnit.SECONDS.toMillis(30));
            } catch (InterruptedException interrupted) {
                blockerInterrupted.countDown();
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(blockerStarted.await(5, TimeUnit.SECONDS));

        ExecutorService spyingDelegate = new DelegatingExecutorService(
                realDaemonExecutor,
                (delegate, command) -> {
                    queuedTask.set(command);
                    delegate.execute(command);
                });

        AppSession session = openSession("daemon-shutdown", () -> spyingDelegate);
        session.scheduleGameDataRefresh(() -> {
            queuedRefreshInvoked.set(true);
            return null;
        });
        session.close();

        assertAll(
                () -> assertTrue(workerThreadIsDaemon.get(), "Refresh executor must use a daemon thread"),
                () -> assertFalse(workerThreadIsUiThread.get(), "Refresh executor must run off any UI thread"),
                () -> assertEquals("aso-gamedata-refresh", workerThreadName.get(),
                        "Refresh executor must retain its canonical daemon thread name"),
                () -> assertTrue(blockerInterrupted.await(5, TimeUnit.SECONDS),
                        "close() must interrupt in-flight refresh work via shutdownNow()"),
                () -> assertTrue(realDaemonExecutor.isShutdown(), "Refresh executor must be shut down"),
                () -> assertTrue(realDaemonExecutor.awaitTermination(5, TimeUnit.SECONDS),
                        "Daemon refresh executor must terminate promptly"),
                () -> assertNotNull(queuedTask.get(), "Queued refresh task must be dispatched to execute(...)"),
                () -> assertFalse(queuedRefreshInvoked.get(),
                        "Queued refresh must be dropped before starting"));
    }

    /**
     * Verifies a CURRENT outcome runs once off-EDT and logs at INFO level on the
     * refresh daemon thread through AppSession's logger.
     *
     * @throws Exception if fixture setup or background execution fails
     */
    @Test
    void currentOutcomeLogsInfoOffEdtOnRefreshDaemonThread() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean invokedOnUiThread = new AtomicBoolean(true);
        Thread testThread = Thread.currentThread();

        RecordingHandler handler = scheduleAndRecord("outcome-current", () -> {
            calls.incrementAndGet();
            Thread current = Thread.currentThread();
            invokedOnUiThread.set(current == testThread || isUiEventThread(current));
            return current();
        }, 1);

        LogRecord record = handler.records().getFirst();
        assertAll(
                () -> assertEquals(1, calls.get()),
                () -> assertFalse(invokedOnUiThread.get(), "Refresh must run off any UI thread"),
                () -> assertEquals(Level.INFO, record.getLevel()),
                () -> assertEquals("GameData Refresh found the installed GameData current.", record.getMessage()),
                () -> assertNull(record.getThrown()),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies a REFRESHED outcome logs the changed files and restart guidance at
     * INFO level on the refresh daemon thread.
     *
     * @throws Exception if fixture setup or background execution fails
     */
    @Test
    void refreshedOutcomeLogsChangedFilesAndRestartGuidance() throws Exception {
        GameDataRefreshOutcome outcome = refreshed(Set.of("ships.csv", "events.csv"));

        RecordingHandler handler = scheduleAndRecord("outcome-refreshed", () -> outcome, 1);

        LogRecord record = handler.records().getFirst();
        assertAll(
                () -> assertEquals(Level.INFO, record.getLevel()),
                () -> assertTrue(record.getMessage().contains("ships.csv")),
                () -> assertTrue(record.getMessage().contains("events.csv")),
                () -> assertTrue(record.getMessage().contains("restart ASO")),
                () -> assertNull(record.getThrown()),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies a FAILED outcome with diagnostic cause and recovery directory logs
     * a WARNING preserving category, recovery location, and exact cause.
     *
     * @throws Exception if fixture setup or background execution fails
     */
    @Test
    void failedOutcomeLogsCategoryDiagnosticAndRecoveryDirectory() throws Exception {
        IllegalStateException diagnostic = new IllegalStateException("replacement rejected");
        Path recoveryDirectory = Path.of("retained-refresh-recovery");
        GameDataRefreshOutcome outcome = failed(FailureCategory.RECOVERY, diagnostic, recoveryDirectory);

        RecordingHandler handler = scheduleAndRecord("outcome-failed-full", () -> outcome, 1);

        LogRecord record = handler.records().getFirst();
        assertAll(
                () -> assertEquals(Level.WARNING, record.getLevel()),
                () -> assertTrue(record.getMessage().contains(FailureCategory.RECOVERY.name())),
                () -> assertTrue(record.getMessage().contains(recoveryDirectory.toString())),
                () -> assertSame(diagnostic, record.getThrown()),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies a FAILED outcome without diagnostic cause or recovery directory
     * logs a clean WARNING naming the category without placeholder text.
     *
     * @throws Exception if fixture setup or background execution fails
     */
    @Test
    void failedOutcomeWithoutCauseOrRecoveryDirectoryLogsCleanWarning() throws Exception {
        GameDataRefreshOutcome outcome = failed(FailureCategory.REMOTE_ACQUISITION, null, null);

        RecordingHandler handler = scheduleAndRecord("outcome-failed-minimal", () -> outcome, 1);

        LogRecord record = handler.records().getFirst();
        assertAll(
                () -> assertEquals(Level.WARNING, record.getLevel()),
                () -> assertEquals("GameData Refresh failed during REMOTE_ACQUISITION.", record.getMessage()),
                () -> assertFalse(record.getMessage().contains("Recovery files")),
                () -> assertFalse(record.getMessage().contains("null")),
                () -> assertNull(record.getThrown()),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies non-fatal cleanup diagnostics on a CURRENT outcome are logged
     * separately in order at WARNING level without misrepresenting the primary
     * INFO outcome as failed.
     *
     * @throws Exception if fixture setup or background execution fails
     */
    @Test
    void cleanupWarningsPreserveCurrentOutcomeAndLogInOrder() throws Exception {
        Exception firstCleanup = new Exception("first staging artifact retained");
        Exception secondCleanup = new Exception("second staging artifact retained");
        GameDataRefreshOutcome outcome = withCleanupDiagnostics(
                current(),
                List.of(firstCleanup, secondCleanup));

        RecordingHandler handler = scheduleAndRecord("outcome-current-cleanup", () -> outcome, 3);

        List<LogRecord> records = handler.records();
        assertAll(
                () -> assertEquals(Level.INFO, records.getFirst().getLevel()),
                () -> assertTrue(records.getFirst().getMessage().contains("current")),
                () -> assertFalse(records.getFirst().getMessage().contains("failed")),
                () -> assertCleanupWarning(records.get(1), GameDataRefreshOutcome.Status.CURRENT, firstCleanup),
                () -> assertCleanupWarning(records.get(2), GameDataRefreshOutcome.Status.CURRENT, secondCleanup),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies non-fatal cleanup diagnostics on a REFRESHED outcome remain
     * secondary to the primary INFO outcome and restart guidance.
     *
     * @throws Exception if fixture setup or background execution fails
     */
    @Test
    void cleanupWarningPreservesRefreshedOutcomeAndRestartGuidance() throws Exception {
        Exception cleanupDiagnostic = new Exception("staging directory retained");
        GameDataRefreshOutcome outcome = withCleanupDiagnostics(
                refreshed(Set.of("ships.csv")),
                List.of(cleanupDiagnostic));

        RecordingHandler handler = scheduleAndRecord("outcome-refreshed-cleanup", () -> outcome, 2);

        List<LogRecord> records = handler.records();
        assertAll(
                () -> assertEquals(Level.INFO, records.getFirst().getLevel()),
                () -> assertTrue(records.getFirst().getMessage().contains("ships.csv")),
                () -> assertTrue(records.getFirst().getMessage().contains("restart ASO")),
                () -> assertFalse(records.getFirst().getMessage().contains("failed")),
                () -> assertCleanupWarning(records.get(1), GameDataRefreshOutcome.Status.REFRESHED, cleanupDiagnostic),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies a RuntimeException from a scheduled refresh is logged at SEVERE
     * level with its cause without propagating out of the executed runnable.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runtimeExceptionDuringRefreshLogsSevereWithoutPropagating() throws Exception {
        IllegalArgumentException programmingFailure = new IllegalArgumentException("broken invariant");

        assertSevereRefreshFailure(
                "runtime-failure",
                () -> {
                    throw programmingFailure;
                },
                dispatched -> assertDoesNotThrow(dispatched::run),
                cause -> assertSame(programmingFailure, cause));
    }

    /**
     * Verifies a null outcome returned by a refresh supplier is treated as a
     * programming failure and logged at SEVERE level without propagating.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void nullOutcomeDuringRefreshLogsSevereWithoutPropagating() throws Exception {
        assertSevereRefreshFailure(
                "null-outcome",
                () -> null,
                dispatched -> assertDoesNotThrow(dispatched::run),
                cause -> assertInstanceOf(NullPointerException.class, cause));
    }

    /**
     * Verifies a fatal Error thrown during refresh is logged at SEVERE level with
     * its cause and rethrown out of the executed runnable.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void errorDuringRefreshLogsSevereAndRethrows() throws Exception {
        Error fatalError = new Error("fatal refresh error");

        assertSevereRefreshFailure(
                "fatal-error",
                () -> {
                    throw fatalError;
                },
                dispatched -> assertSame(fatalError, assertThrows(Error.class, dispatched::run)),
                cause -> assertSame(fatalError, cause));
    }

    /**
     * Verifies an in-flight refresh that finishes after close() or saveAndClose()
     * still logs its completed outcome and cleanup diagnostics uniformly.
     *
     * @throws Exception if fixture setup or thread coordination fails
     */
    @Test
    void inFlightRefreshCompletingAfterCloseOrSaveAndCloseStillLogsUniformly() throws Exception {
        assertPostCloseRefreshLogsOutcome("post-close-logging", false);
        assertPostCloseRefreshLogsOutcome("post-save-and-close-logging", true);
    }

    /**
     * Verifies an in-flight real GameDataRefresh interrupted by session close()
     * completes through GameDataRefresh's interruption contract and logs the
     * resulting INSTALLATION failure warning on the daemon thread without any EDT
     * synchronization.
     *
     * @throws Exception if fixture setup or synchronization fails
     */
    @Test
    void interruptedInFlightGameDataRefreshLogsFailureWithoutEdtWait() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("inflight-interrupt");
        ExecutorService realDaemonExecutor = AppSession.createRefreshExecutor();
        CountDownLatch taskInFlight = new CountDownLatch(1);
        CountDownLatch waitForClose = new CountDownLatch(1);
        AtomicBoolean interruptedByClose = new AtomicBoolean(false);
        ExecutorService interruptingDelegate = new DelegatingExecutorService(
                realDaemonExecutor,
                (delegate, command) -> delegate.execute(() -> {
                    taskInFlight.countDown();
                    try {
                        waitForClose.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        interruptedByClose.set(true);
                        Thread.currentThread().interrupt();
                        command.run();
                    }
                }));

        AppSession session = openSession(dataDirectory, () -> interruptingDelegate);
        RecordingHandler handler = new RecordingHandler(1);
        SESSION_LOGGER.addHandler(handler);
        try (session) {
            session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));
            assertTrue(taskInFlight.await(5, TimeUnit.SECONDS), "Refresh task must enter daemon thread");

            session.close();

            assertTrue(handler.await(), "Interrupted real GameDataRefresh must still log its outcome");
            assertTrue(realDaemonExecutor.awaitTermination(5, TimeUnit.SECONDS),
                    "Daemon refresh executor must terminate promptly");
        } finally {
            realDaemonExecutor.shutdownNow();
            SESSION_LOGGER.removeHandler(handler);
        }

        LogRecord record = handler.records().getFirst();
        assertAll(
                () -> assertTrue(interruptedByClose.get(),
                        "session.close() must interrupt the in-flight daemon thread via shutdownNow()"),
                () -> assertEquals(Level.WARNING, record.getLevel()),
                () -> assertTrue(record.getMessage().contains(FailureCategory.INSTALLATION.name())),
                () -> assertInstanceOf(InterruptedException.class, record.getThrown()),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies a session's post-refresh outcome listener receives each completed
     * outcome and a RuntimeException thrown by the listener is logged as a
     * WARNING without obscuring the primary outcome log.
     *
     * @throws Exception if fixture setup or background execution fails
     */
    @Test
    void refreshOutcomeListenerReceivesOutcomeAndRuntimeFailureRemainsNonfatal() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("outcome-listener");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        AtomicReference<GameDataRefreshOutcome> observed = new AtomicReference<>();
        IllegalStateException listenerFailure = new IllegalStateException("post-refresh hook failure");
        GameDataRefreshOutcome outcome = refreshed(Set.of("ships.csv"));
        RecordingExecutorService executor = new RecordingExecutorService(null);

        AppSession session = new AppSession(
                dataDirectory,
                gameData,
                admirals,
                store::save,
                artwork,
                () -> executor,
                received -> {
                    observed.set(received);
                    throw listenerFailure;
                });

        List<LogRecord> records = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        SESSION_LOGGER.addHandler(capture);
        try (session) {
            session.scheduleGameDataRefresh(() -> outcome);
            assertDoesNotThrow(() -> executor.executedTasks.getFirst().run());
        } finally {
            SESSION_LOGGER.removeHandler(capture);
        }

        assertAll(
                () -> assertSame(outcome, observed.get()),
                () -> assertEquals(2, records.size()),
                () -> assertEquals(Level.WARNING, records.getFirst().getLevel()),
                () -> assertSame(listenerFailure, records.getFirst().getThrown()),
                () -> assertEquals(Level.INFO, records.get(1).getLevel()),
                () -> assertTrue(records.get(1).getMessage().contains("ships.csv")));
    }

    /**
     * Starts a refresh on AppSession's default daemon executor, closes the
     * session while the refresh is in flight, then allows the refresh to return a
     * committed outcome and verifies all records still log uniformly.
     *
     * @param directoryName temporary fixture directory name
     * @param saveOnClose   whether to close via {@link AppSession#saveAndClose()} instead of {@link AppSession#close()}
     * @throws Exception if fixture setup, save, or synchronization fails
     */
    private void assertPostCloseRefreshLogsOutcome(String directoryName, boolean saveOnClose) throws Exception {
        AppSession session = openSession(directoryName);

        CountDownLatch refreshInFlight = new CountDownLatch(1);
        CountDownLatch sessionClosed = new CountDownLatch(1);
        Exception cleanupDiagnostic = new Exception("post-close staging artifact retained");
        GameDataRefreshOutcome committedOutcome = withCleanupDiagnostics(
                refreshed(Set.of("ships.csv")),
                List.of(cleanupDiagnostic));

        RecordingHandler handler = new RecordingHandler(2);
        SESSION_LOGGER.addHandler(handler);
        try (session) {
            session.scheduleGameDataRefresh(() -> {
                refreshInFlight.countDown();
                // Simulate an uninterruptible post-interrupt commit phase during shutdownNow()
                // so the refresh completes after close()/saveAndClose() while preserving interrupt status.
                boolean interrupted = false;
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (true) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        break;
                    }
                    try {
                        if (sessionClosed.await(remaining, TimeUnit.NANOSECONDS)) {
                            break;
                        }
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                }
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
                return committedOutcome;
            });

            assertTrue(refreshInFlight.await(5, TimeUnit.SECONDS), "Refresh must be in flight before closing");
            if (saveOnClose) {
                session.saveAndClose();
            } else {
                session.close();
            }
            sessionClosed.countDown();

            assertTrue(handler.await(), "Post-close completed refresh must still emit its outcome logs");
        } finally {
            SESSION_LOGGER.removeHandler(handler);
        }

        List<LogRecord> records = handler.records();
        assertAll(
                () -> assertThrows(IllegalStateException.class, session::gameData),
                () -> assertEquals(Level.INFO, records.getFirst().getLevel()),
                () -> assertTrue(records.getFirst().getMessage().contains("ships.csv")),
                () -> assertTrue(records.getFirst().getMessage().contains("restart ASO")),
                () -> assertCleanupWarning(records.get(1), GameDataRefreshOutcome.Status.REFRESHED, cleanupDiagnostic),
                () -> assertTrue(handler.allPublishedOffEventDispatchThread()),
                () -> assertTrue(handler.allPublishedOnRefreshDaemonThread()));
    }

    /**
     * Verifies one secondary cleanup warning preserves its primary outcome status
     * and diagnostic cause.
     *
     * @param record            logged warning record
     * @param primaryStatus     primary outcome status retained despite cleanup trouble
     * @param cleanupDiagnostic expected cleanup diagnostic cause
     */
    private static void assertCleanupWarning(
            LogRecord record,
            GameDataRefreshOutcome.Status primaryStatus,
            Throwable cleanupDiagnostic) {
        assertAll(
                () -> assertEquals(Level.WARNING, record.getLevel()),
                () -> assertTrue(record.getMessage().contains("cleanup")),
                () -> assertTrue(record.getMessage().contains(primaryStatus.name())),
                () -> assertSame(cleanupDiagnostic, record.getThrown()));
    }

    /**
     * Schedules one failing refresh on a recording executor, runs the caller's
     * dispatch assertion against the captured runnable, and verifies the single
     * {@link Level#SEVERE} log record and its attached cause.
     *
     * @param directoryName     temporary fixture directory name
     * @param refreshOperation  refresh operation expected to fail
     * @param dispatchAssertion assertion exercising the dispatched {@link Runnable}
     * @param causeAssertion    assertion verifying the cause attached to the log record
     * @throws Exception if fixture setup or log capture unexpectedly fails
     */
    private void assertSevereRefreshFailure(
            String directoryName,
            Supplier<GameDataRefreshOutcome> refreshOperation,
            Consumer<Runnable> dispatchAssertion,
            Consumer<Throwable> causeAssertion) throws Exception {
        RecordingExecutorService executor = new RecordingExecutorService(null);
        AppSession session = openSession(directoryName, () -> executor);

        RecordingHandler handler = new RecordingHandler(1);
        SESSION_LOGGER.addHandler(handler);
        try (session) {
            session.scheduleGameDataRefresh(refreshOperation);
            Runnable dispatched = executor.executedTasks.getFirst();
            dispatchAssertion.accept(dispatched);
            assertTrue(handler.await());
        } finally {
            SESSION_LOGGER.removeHandler(handler);
        }

        LogRecord record = handler.records().getFirst();
        assertAll(
                () -> assertEquals(Level.SEVERE, record.getLevel()),
                () -> assertEquals("GameData Refresh execution failure.", record.getMessage()),
                () -> causeAssertion.accept(record.getThrown()));
    }

    /**
     * Schedules one refresh supplier through AppSession's default daemon executor
     * and captures the expected number of log records published to AppSession's
     * logger.
     *
     * @param directoryName    temporary fixture directory name
     * @param refreshOperation refresh operation supplying one outcome
     * @param expectedRecords  number of log records expected before returning
     * @return handler holding the captured records
     * @throws Exception if fixture setup or logging times out
     */
    private RecordingHandler scheduleAndRecord(
            String directoryName,
            Supplier<GameDataRefreshOutcome> refreshOperation,
            int expectedRecords) throws Exception {
        AppSession session = openSession(directoryName);

        RecordingHandler handler = new RecordingHandler(expectedRecords);
        SESSION_LOGGER.addHandler(handler);
        try (session) {
            session.scheduleGameDataRefresh(refreshOperation);
            assertTrue(handler.await(), "Expected " + expectedRecords + " GameData Refresh log record(s)");
            return handler;
        } finally {
            SESSION_LOGGER.removeHandler(handler);
        }
    }

    /**
     * Opens a session backed by a fresh GameData fixture directory and
     * AppSession's default daemon refresh executor.
     *
     * @param directoryName temporary fixture directory name
     * @return opened session
     * @throws Exception if fixture setup fails
     */
    private AppSession openSession(String directoryName) throws Exception {
        Path dataDirectory = prepareGameDataDirectory(directoryName);
        GameData gameData = GameData.load(dataDirectory);
        return new AppSession(
                dataDirectory,
                gameData,
                new Admirals(gameData),
                new AdmiralsStore(),
                ShipArtwork.open(dataDirectory, gameData, List.of()));
    }

    /**
     * Opens a session backed by a fresh GameData fixture directory and a custom
     * refresh executor factory.
     *
     * @param directoryName          temporary fixture directory name
     * @param refreshExecutorFactory factory lazily supplying the refresh executor
     * @return opened session
     * @throws Exception if fixture setup fails
     */
    private AppSession openSession(
            String directoryName,
            Supplier<ExecutorService> refreshExecutorFactory) throws Exception {
        return openSession(prepareGameDataDirectory(directoryName), refreshExecutorFactory);
    }

    /**
     * Opens a session backed by an existing GameData fixture directory and a
     * custom refresh executor factory.
     *
     * @param dataDirectory          populated fixture directory
     * @param refreshExecutorFactory factory lazily supplying the refresh executor
     * @return opened session
     * @throws Exception if fixture setup fails
     */
    private static AppSession openSession(
            Path dataDirectory,
            Supplier<ExecutorService> refreshExecutorFactory) throws Exception {
        GameData gameData = GameData.load(dataDirectory);
        return new AppSession(
                dataDirectory,
                gameData,
                new Admirals(gameData),
                new AdmiralsStore(),
                ShipArtwork.open(dataDirectory, gameData, List.of()),
                refreshExecutorFactory);
    }

    /**
     * Creates a temporary directory populated with the small GameData fixture.
     *
     * @param name directory name beneath {@link #tempDir}
     * @return populated data directory
     * @throws IOException if any fixture cannot be copied
     */
    private Path prepareGameDataDirectory(String name) throws IOException {
        Path directory = Files.createDirectory(tempDir.resolve(name));
        for (String filename : GAME_DATA_FILES) {
            try (InputStream fixture = getClass().getResourceAsStream("/gamedata/" + filename)) {
                if (fixture == null) {
                    throw new IOException("Missing test fixture: " + filename);
                }
                Files.copy(fixture, directory.resolve(filename));
            }
        }
        return directory;
    }

    /**
     * Captures executed tasks and shutdownNow() calls without starting threads or
     * touching the network.
     */
    private static final class RecordingExecutorService extends AbstractExecutorService {

        private final List<Runnable> executedTasks = new ArrayList<>();
        private final AtomicInteger submitCalls = new AtomicInteger();
        private final AtomicInteger shutdownNowCalls = new AtomicInteger();
        private final RuntimeException shutdownFailure;
        private volatile boolean shutdown;

        private RecordingExecutorService(RuntimeException shutdownFailure) {
            this.shutdownFailure = shutdownFailure;
        }

        @Override
        public Future<?> submit(Runnable task) {
            submitCalls.incrementAndGet();
            return super.submit(task);
        }

        @Override
        public void execute(Runnable command) {
            executedTasks.add(command);
        }

        @Override
        public void shutdown() {
            shutdown = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            shutdown = true;
            shutdownNowCalls.incrementAndGet();
            if (shutdownFailure != null) {
                throw shutdownFailure;
            }
            return List.copyOf(executedTasks);
        }

        @Override
        public boolean isShutdown() {
            return shutdown;
        }

        @Override
        public boolean isTerminated() {
            return shutdown;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return shutdown;
        }
    }

    /**
     * Delegates execution to a real ExecutorService while observing or wrapping
     * tasks dispatched via execute(Runnable).
     */
    private static final class DelegatingExecutorService extends AbstractExecutorService {

        private final ExecutorService delegate;
        private final BiConsumer<ExecutorService, Runnable> dispatcher;

        private DelegatingExecutorService(
                ExecutorService delegate,
                BiConsumer<ExecutorService, Runnable> dispatcher) {
            this.delegate = delegate;
            this.dispatcher = dispatcher;
        }

        @Override
        public void execute(Runnable command) {
            dispatcher.accept(delegate, command);
        }

        @Override
        public void shutdown() {
            delegate.shutdown();
        }

        @Override
        public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        @Override
        public boolean isShutdown() {
            return delegate.isShutdown();
        }

        @Override
        public boolean isTerminated() {
            return delegate.isTerminated();
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }
    }

    /**
     * Captures log records emitted by AppSession's logger together with thread
     * characteristics at publication time.
     */
    private static final class RecordingHandler extends Handler {

        private final CountDownLatch expectedRecords;
        private final List<LogRecord> records = new ArrayList<>();
        private boolean allPublishedOffEventDispatchThread = true;
        private boolean allPublishedOnRefreshDaemonThread = true;

        private RecordingHandler(int expectedRecordCount) {
            this.expectedRecords = new CountDownLatch(expectedRecordCount);
        }

        @Override
        public synchronized void publish(LogRecord record) {
            Thread publisher = Thread.currentThread();
            records.add(record);
            allPublishedOffEventDispatchThread &= !isUiEventThread(publisher);
            allPublishedOnRefreshDaemonThread &= publisher.isDaemon()
                    && "aso-gamedata-refresh".equals(publisher.getName());
            expectedRecords.countDown();
        }

        @Override
        public void flush() {
            // Records are retained in memory and require no flushing.
        }

        @Override
        public void close() {
            // Handler registration is owned by each test's finally block.
        }

        private boolean await() throws InterruptedException {
            return expectedRecords.await(5, TimeUnit.SECONDS);
        }

        private synchronized List<LogRecord> records() {
            return List.copyOf(records);
        }

        private synchronized boolean allPublishedOffEventDispatchThread() {
            return allPublishedOffEventDispatchThread;
        }

        private synchronized boolean allPublishedOnRefreshDaemonThread() {
            return allPublishedOnRefreshDaemonThread;
        }
    }

    private static boolean isUiEventThread(Thread thread) {
        String name = thread.getName();
        return name != null && (name.startsWith("JavaFX Application Thread") || name.startsWith("AWT-EventQueue"));
    }
}
