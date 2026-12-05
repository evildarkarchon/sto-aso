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
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.workers.UpdateDataFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies the lifecycle, persistence, and background GameData Refresh
 * ownership of {@link AppSession}.
 */
class AppSessionTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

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
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        RecordingExecutorService executor = new RecordingExecutorService(null);

        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork, () -> executor);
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
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        AtomicInteger factoryCalls = new AtomicInteger();

        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork, () -> {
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
     * Verifies scheduling submits an UpdateDataFiles worker and close() calls
     * shutdownNow() without calling SwingWorker.cancel(true).
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void schedulingSubmitsUpdateDataFilesAndCloseNeverCancelsSwingWorker() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("submit-worker");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());
        RecordingExecutorService executor = new RecordingExecutorService(null);

        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork, () -> executor);
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));

        assertEquals(1, executor.submittedTasks.size());
        UpdateDataFiles worker = assertInstanceOf(UpdateDataFiles.class, executor.submittedTasks.getFirst());
        assertFalse(worker.isCancelled());

        session.close();

        assertAll(
                () -> assertEquals(1, executor.shutdownNowCalls.get()),
                () -> assertFalse(worker.isCancelled(),
                        "Closing AppSession must use shutdownNow(), never SwingWorker.cancel(true)"));
    }

    /**
     * Verifies the production refresh executor runs on a single daemon thread,
     * interrupts in-flight work on close(), and drops queued refreshes before
     * they start without cancelling the SwingWorker.
     *
     * @throws Exception if fixture setup or synchronization unexpectedly fails
     */
    @Test
    void defaultRefreshExecutorIsDaemonInterruptsInFlightAndDropsQueuedRefreshOnClose() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("daemon-shutdown");
        GameData gameData = GameData.load(dataDirectory);
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(gameData);
        ShipArtwork artwork = ShipArtwork.open(dataDirectory, gameData, List.of());

        ExecutorService realDaemonExecutor = AppSession.createRefreshExecutor();
        CountDownLatch blockerStarted = new CountDownLatch(1);
        CountDownLatch blockerInterrupted = new CountDownLatch(1);
        AtomicBoolean workerThreadIsDaemon = new AtomicBoolean(false);
        AtomicReference<UpdateDataFiles> queuedWorker = new AtomicReference<>();

        realDaemonExecutor.submit(() -> {
            workerThreadIsDaemon.set(Thread.currentThread().isDaemon());
            blockerStarted.countDown();
            try {
                Thread.sleep(TimeUnit.SECONDS.toMillis(30));
            } catch (InterruptedException interrupted) {
                blockerInterrupted.countDown();
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(blockerStarted.await(5, TimeUnit.SECONDS));

        ExecutorService spyingDelegate = new DelegatingExecutorService(realDaemonExecutor, task -> {
            if (task instanceof UpdateDataFiles worker) {
                queuedWorker.set(worker);
            }
        });

        AppSession session = new AppSession(dataDirectory, gameData, admirals, store, artwork, () -> spyingDelegate);
        session.scheduleGameDataRefresh(new GameDataRefresh(dataDirectory));
        session.close();

        assertAll(
                () -> assertTrue(workerThreadIsDaemon.get(), "Refresh executor must use a daemon thread"),
                () -> assertTrue(blockerInterrupted.await(5, TimeUnit.SECONDS),
                        "close() must interrupt in-flight refresh work via shutdownNow()"),
                () -> assertTrue(realDaemonExecutor.isShutdown(), "Refresh executor must be shut down"),
                () -> assertTrue(realDaemonExecutor.awaitTermination(5, TimeUnit.SECONDS),
                        "Daemon refresh executor must terminate promptly"),
                () -> assertNotNull(queuedWorker.get()),
                () -> assertEquals(SwingWorker.StateValue.PENDING, queuedWorker.get().getState(),
                        "Queued refresh must be dropped before starting"),
                () -> assertFalse(queuedWorker.get().isCancelled(),
                        "Queued SwingWorker must never be cancelled via cancel(true)"));
    }

    /**
     * Verifies an in-flight UpdateDataFiles interrupted via thread interruption
     * completes normally through GameDataRefresh's interruption contract without
     * triggering CancellationException on the EDT.
     *
     * @throws Exception if fixture setup or EDT synchronization fails
     */
    @Test
    void interruptedInFlightUpdateDataFilesCompletesNormallyWithoutEdtCancellationException() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("inflight-interrupt");
        ExecutorService daemonExecutor = AppSession.createRefreshExecutor();
        try {
            UpdateDataFiles worker = new UpdateDataFiles(new GameDataRefresh(dataDirectory));
            Future<?> submitted = daemonExecutor.submit(() -> {
                Thread.currentThread().interrupt();
                worker.run();
            });
            submitted.get(5, TimeUnit.SECONDS);
            // Flush the EDT so UpdateDataFiles.done() executes completely.
            SwingUtilities.invokeAndWait(() -> {
            });

            GameDataRefreshOutcome outcome = worker.get(5, TimeUnit.SECONDS);
            assertAll(
                    () -> assertFalse(worker.isCancelled()),
                    () -> assertEquals(GameDataRefreshOutcome.Status.FAILED, outcome.status()),
                    () -> assertEquals(
                            GameDataRefreshOutcome.FailureCategory.INSTALLATION,
                            outcome.failureCategory().orElseThrow()),
                    () -> assertInstanceOf(InterruptedException.class, outcome.diagnosticCause().orElseThrow()));
        } finally {
            daemonExecutor.shutdownNow();
        }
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
     * Captures submitted tasks and shutdownNow() calls without starting threads or
     * touching the network.
     */
    private static final class RecordingExecutorService extends AbstractExecutorService {

        private final List<Runnable> submittedTasks = new ArrayList<>();
        private final AtomicInteger shutdownNowCalls = new AtomicInteger();
        private final RuntimeException shutdownFailure;
        private volatile boolean shutdown;

        private RecordingExecutorService(RuntimeException shutdownFailure) {
            this.shutdownFailure = shutdownFailure;
        }

        @Override
        public Future<?> submit(Runnable task) {
            submittedTasks.add(task);
            return super.submit(task);
        }

        @Override
        public void execute(Runnable command) {
            // Recorded via submit(Runnable); intentionally does not run network work.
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
            return List.copyOf(submittedTasks);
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
     * Delegates execution to a real ExecutorService while observing submitted
     * tasks prior to FutureTask wrapping.
     */
    private static final class DelegatingExecutorService extends AbstractExecutorService {

        private final ExecutorService delegate;
        private final java.util.function.Consumer<Runnable> onSubmit;

        private DelegatingExecutorService(
                ExecutorService delegate,
                java.util.function.Consumer<Runnable> onSubmit) {
            this.delegate = delegate;
            this.onSubmit = onSubmit;
        }

        @Override
        public Future<?> submit(Runnable task) {
            onSubmit.accept(task);
            return delegate.submit(task);
        }

        @Override
        public void execute(Runnable command) {
            delegate.execute(command);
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
}
