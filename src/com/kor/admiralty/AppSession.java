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

import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.io.AdmiralsStore;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.GameDataRefresh;
import com.kor.admiralty.io.GameDataRefreshOutcome;
import com.kor.admiralty.ui.artwork.ShipArtwork;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Owns one application launch's resolved data directory, loaded GameData,
 * Admirals state, Admirals persistence callback, Ship Artwork lifetime, and
 * optional background GameData Refresh executor.
 */
public final class AppSession implements AutoCloseable {

    private static final System.Logger LOGGER = System.getLogger(AppSession.class.getName());
    private static final Consumer<GameDataRefreshOutcome> NO_OP_REFRESH_OUTCOME_LISTENER = outcome -> {
    };

    private final Path dataDirectory;
    private final GameData gameData;
    private final Admirals admirals;
    private final AdmiralsSaver admiralsSaver;
    private final ShipArtwork shipArtwork;
    private final Supplier<ExecutorService> refreshExecutorFactory;
    private final Consumer<GameDataRefreshOutcome> refreshOutcomeListener;
    private final Object lifecycleLock = new Object();
    private volatile boolean closed;
    private ExecutorService refreshExecutor;

    /**
     * Creates a session owning the loaded application dependencies and using a
     * lazily created single-thread daemon executor for background GameData Refresh.
     *
     * @param dataDirectory resolved application data directory
     * @param gameData      loaded canonical reference data
     * @param admirals      loaded or newly created Admirals state
     * @param admiralsStore initialized Admirals persistence store
     * @param shipArtwork   opened application-owned Ship Artwork
     */
    AppSession(
            Path dataDirectory,
            GameData gameData,
            Admirals admirals,
            AdmiralsStore admiralsStore,
            ShipArtwork shipArtwork) {
        this(
                dataDirectory,
                gameData,
                admirals,
                admiralsStore,
                shipArtwork,
                NO_OP_REFRESH_OUTCOME_LISTENER);
    }

    /**
     * Creates a session owning the loaded application dependencies, using the
     * default daemon refresh executor and invoking {@code refreshOutcomeListener}
     * after any scheduled background GameData Refresh produces an outcome.
     *
     * @param dataDirectory          resolved application data directory
     * @param gameData               loaded canonical reference data
     * @param admirals               loaded or newly created Admirals state
     * @param admiralsStore          initialized Admirals persistence store
     * @param shipArtwork            opened application-owned Ship Artwork
     * @param refreshOutcomeListener callback invoked with each completed refresh outcome
     */
    AppSession(
            Path dataDirectory,
            GameData gameData,
            Admirals admirals,
            AdmiralsStore admiralsStore,
            ShipArtwork shipArtwork,
            Consumer<GameDataRefreshOutcome> refreshOutcomeListener) {
        this(
                dataDirectory,
                gameData,
                admirals,
                Objects.requireNonNull(admiralsStore, "admiralsStore")::save,
                shipArtwork,
                AppSession::createRefreshExecutor,
                refreshOutcomeListener);
    }

    /**
     * Creates a session with a replaceable background refresh executor factory for
     * deterministic lifecycle tests.
     *
     * @param dataDirectory          resolved application data directory
     * @param gameData               loaded canonical reference data
     * @param admirals               loaded or newly created Admirals state
     * @param admiralsStore          initialized Admirals persistence store
     * @param shipArtwork            opened application-owned Ship Artwork
     * @param refreshExecutorFactory factory lazily invoked only if a GameData Refresh is scheduled
     */
    AppSession(
            Path dataDirectory,
            GameData gameData,
            Admirals admirals,
            AdmiralsStore admiralsStore,
            ShipArtwork shipArtwork,
            Supplier<ExecutorService> refreshExecutorFactory) {
        this(
                dataDirectory,
                gameData,
                admirals,
                Objects.requireNonNull(admiralsStore, "admiralsStore")::save,
                shipArtwork,
                refreshExecutorFactory,
                NO_OP_REFRESH_OUTCOME_LISTENER);
    }

    /**
     * Creates a session with replaceable persistence and background refresh
     * boundaries for deterministic lifecycle tests.
     *
     * @param dataDirectory          resolved application data directory
     * @param gameData               loaded canonical reference data
     * @param admirals               loaded or newly created Admirals state
     * @param admiralsSaver          persistence callback invoked by {@link #saveAndClose()}
     * @param shipArtwork            opened application-owned Ship Artwork
     * @param refreshExecutorFactory factory lazily invoked only if a GameData Refresh is scheduled
     */
    AppSession(
            Path dataDirectory,
            GameData gameData,
            Admirals admirals,
            AdmiralsSaver admiralsSaver,
            ShipArtwork shipArtwork,
            Supplier<ExecutorService> refreshExecutorFactory) {
        this(
                dataDirectory,
                gameData,
                admirals,
                admiralsSaver,
                shipArtwork,
                refreshExecutorFactory,
                NO_OP_REFRESH_OUTCOME_LISTENER);
    }

    /**
     * Creates a session with replaceable persistence, background refresh, and
     * refresh-outcome listener boundaries for deterministic lifecycle tests.
     *
     * @param dataDirectory          resolved application data directory
     * @param gameData               loaded canonical reference data
     * @param admirals               loaded or newly created Admirals state
     * @param admiralsSaver          persistence callback invoked by {@link #saveAndClose()}
     * @param shipArtwork            opened application-owned Ship Artwork
     * @param refreshExecutorFactory factory lazily invoked only if a GameData Refresh is scheduled
     * @param refreshOutcomeListener callback invoked with each completed refresh outcome
     */
    AppSession(
            Path dataDirectory,
            GameData gameData,
            Admirals admirals,
            AdmiralsSaver admiralsSaver,
            ShipArtwork shipArtwork,
            Supplier<ExecutorService> refreshExecutorFactory,
            Consumer<GameDataRefreshOutcome> refreshOutcomeListener) {
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
        this.gameData = Objects.requireNonNull(gameData, "gameData");
        this.admirals = Objects.requireNonNull(admirals, "admirals");
        this.admiralsSaver = Objects.requireNonNull(admiralsSaver, "admiralsSaver");
        this.shipArtwork = Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.refreshExecutorFactory = Objects.requireNonNull(
                refreshExecutorFactory,
                "refreshExecutorFactory");
        this.refreshOutcomeListener = Objects.requireNonNull(
                refreshOutcomeListener,
                "refreshOutcomeListener");
    }

    /**
     * Creates the single-thread daemon executor used for optional background
     * GameData Refresh work so background threads never prevent JVM exit.
     *
     * @return single-thread daemon executor service
     */
    static ExecutorService createRefreshExecutor() {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "aso-gamedata-refresh");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Returns the resolved directory used for all application data files.
     *
     * @return resolved data directory
     * @throws IllegalStateException if this session has been closed
     */
    public Path dataDirectory() {
        requireOpen();
        return dataDirectory;
    }

    /**
     * Returns the loaded canonical GameData for this session.
     *
     * @return loaded GameData
     * @throws IllegalStateException if this session has been closed
     */
    public GameData gameData() {
        requireOpen();
        return gameData;
    }

    /**
     * Returns the loaded or newly created Admirals container for this session.
     *
     * @return session Admirals
     * @throws IllegalStateException if this session has been closed
     */
    public Admirals admirals() {
        requireOpen();
        return admirals;
    }

    /**
     * Returns the Ship Artwork lifetime owned by this session.
     *
     * @return session ShipArtwork
     * @throws IllegalStateException if this session has been closed
     */
    public ShipArtwork shipArtwork() {
        requireOpen();
        return shipArtwork;
    }

    /**
     * Schedules the exact GameData Refresh instance consulted during startup on a
     * lazily created single-thread daemon executor.
     *
     * @param refresh exact GameData Refresh instance due for background work
     * @throws NullPointerException  if {@code refresh} is null
     * @throws IllegalStateException if this session has been closed
     */
    void scheduleGameDataRefresh(GameDataRefresh refresh) {
        Objects.requireNonNull(refresh, "refresh");
        scheduleGameDataRefresh(refresh::refresh);
    }

    /**
     * Schedules one synchronous GameData Refresh operation on a lazily created
     * single-thread daemon executor.
     *
     * @param refreshOperation operation producing one immutable refresh outcome
     * @throws NullPointerException  if {@code refreshOperation} is null
     * @throws IllegalStateException if this session has been closed
     */
    void scheduleGameDataRefresh(Supplier<GameDataRefreshOutcome> refreshOperation) {
        Objects.requireNonNull(refreshOperation, "refreshOperation");
        synchronized (lifecycleLock) {
            if (closed) {
                throw new IllegalStateException("AppSession is closed");
            }
            if (refreshExecutor == null) {
                refreshExecutor = Objects.requireNonNull(
                        refreshExecutorFactory.get(),
                        "refreshExecutor");
            }
            refreshExecutor.execute(() -> runGameDataRefresh(refreshOperation));
        }
    }

    /**
     * Persists Admirals to this session's data directory and closes session-owned
     * resources once. Repeated calls, or calls after {@link #close()}, are no-ops.
     * Session resources are still closed if persistence fails, with any teardown
     * failure attached as suppressed on the primary failure.
     *
     * @throws AdmiralsStoreException if Admirals persistence fails
     */
    public void saveAndClose() throws AdmiralsStoreException {
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            AdmiralsStoreException saveFailure = null;
            RuntimeException runtimeFailure = null;
            Error errorFailure = null;
            try {
                admiralsSaver.save(dataDirectory, admirals);
            } catch (AdmiralsStoreException cause) {
                saveFailure = cause;
            } catch (RuntimeException cause) {
                runtimeFailure = cause;
            } catch (Error cause) {
                errorFailure = cause;
            } finally {
                Throwable primaryFailure = saveFailure != null
                        ? saveFailure
                        : (runtimeFailure != null ? runtimeFailure : errorFailure);
                closeResources(primaryFailure);
            }
            if (saveFailure != null) {
                throw saveFailure;
            }
            if (runtimeFailure != null) {
                throw runtimeFailure;
            }
            if (errorFailure != null) {
                throw errorFailure;
            }
        }
    }

    /**
     * Closes session-owned resources once without writing {@code admirals.xml}.
     * Repeated calls, or calls after {@link #saveAndClose()}, are no-ops.
     */
    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            closeResources(null);
        }
    }

    /**
     * Rejects post-close dependency access so closed sessions fail loudly.
     */
    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("AppSession is closed");
        }
    }

    /**
     * Shuts down any lazily created refresh executor via {@code shutdownNow()}
     * and closes Ship Artwork, ensuring both steps run even if one throws.
     *
     * @param primaryFailure failure already thrown by {@code saveAndClose()}, or
     *                       {@code null} if no prior failure occurred
     */
    private void closeResources(Throwable primaryFailure) {
        ExecutorService executor = refreshExecutor;
        refreshExecutor = null;
        Throwable teardownFailure = primaryFailure;

        if (executor != null) {
            try {
                executor.shutdownNow();
            } catch (RuntimeException | Error failure) {
                if (teardownFailure == null) {
                    teardownFailure = failure;
                } else {
                    teardownFailure.addSuppressed(failure);
                }
            }
        }

        try {
            shipArtwork.close();
        } catch (RuntimeException | Error failure) {
            if (teardownFailure == null) {
                teardownFailure = failure;
            } else {
                teardownFailure.addSuppressed(failure);
            }
        }

        if (primaryFailure == null && teardownFailure != null) {
            if (teardownFailure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (teardownFailure instanceof Error errorFailure) {
                throw errorFailure;
            }
        }
    }

    /**
     * Runs one background GameData Refresh operation and logs its immutable
     * outcome on the daemon executor thread. Programming failures
     * ({@link RuntimeException} or a {@code null} outcome) are logged at
     * {@link System.Logger.Level#ERROR} without propagating; fatal {@link Error}s
     * are logged at {@link System.Logger.Level#ERROR} and rethrown.
     *
     * @param refreshOperation synchronous GameData Refresh operation
     */
    private void runGameDataRefresh(Supplier<GameDataRefreshOutcome> refreshOperation) {
        GameDataRefreshOutcome outcome;
        try {
            outcome = Objects.requireNonNull(refreshOperation.get(), "outcome");
        } catch (RuntimeException cause) {
            LOGGER.log(System.Logger.Level.ERROR, "GameData Refresh execution failure.", cause);
            return;
        } catch (Error cause) {
            LOGGER.log(System.Logger.Level.ERROR, "GameData Refresh execution failure.", cause);
            throw cause;
        }
        notifyRefreshOutcome(outcome);
        reportRefreshOutcome(outcome);
    }

    /**
     * Notifies the session's post-refresh listener without allowing listener
     * runtime failures to obscure the logged GameData Refresh outcome.
     *
     * @param outcome completed GameData Refresh outcome
     */
    private void notifyRefreshOutcome(GameDataRefreshOutcome outcome) {
        try {
            refreshOutcomeListener.accept(outcome);
        } catch (RuntimeException cause) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Post-refresh bookkeeping failed; the primary outcome remains " + outcome.status() + ".",
                    cause);
        }
    }

    /**
     * Logs one immutable GameData Refresh outcome and any separate non-fatal
     * cleanup diagnostics in order.
     *
     * @param outcome completed GameData Refresh outcome
     */
    private static void reportRefreshOutcome(GameDataRefreshOutcome outcome) {
        switch (outcome.status()) {
            case CURRENT -> LOGGER.log(
                    System.Logger.Level.INFO,
                    "GameData Refresh found the installed GameData current.");
            case REFRESHED -> LOGGER.log(
                    System.Logger.Level.INFO,
                    "GameData Refresh replaced " + outcome.changedFiles()
                            + "; restart ASO to apply the refreshed files.");
            case FAILED -> reportRefreshFailure(outcome);
        }

        for (Throwable cleanupDiagnostic : outcome.cleanupDiagnostics()) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "GameData Refresh cleanup warning; the primary outcome remains " + outcome.status() + ".",
                    cleanupDiagnostic);
        }
    }

    /**
     * Logs stable operational failure evidence without inventing a successful or
     * refreshed state.
     *
     * @param outcome failed outcome carrying its category and optional evidence
     */
    private static void reportRefreshFailure(GameDataRefreshOutcome outcome) {
        String message = "GameData Refresh failed during " + outcome.failureCategory().orElseThrow().name() + ".";
        if (outcome.recoveryDirectory().isPresent()) {
            message += " Recovery files remain in " + outcome.recoveryDirectory().orElseThrow() + ".";
        }

        if (outcome.diagnosticCause().isPresent()) {
            LOGGER.log(System.Logger.Level.WARNING, message, outcome.diagnosticCause().orElseThrow());
        } else {
            LOGGER.log(System.Logger.Level.WARNING, message);
        }
    }

    /**
     * Persists Admirals state to one resolved application data directory during
     * session shutdown.
     */
    @FunctionalInterface
    interface AdmiralsSaver {

        /**
         * Writes {@code admirals} to {@code directory}.
         *
         * @param directory resolved application data directory
         * @param admirals  Admirals state to persist
         * @throws AdmiralsStoreException if persistence fails
         */
        void save(Path directory, Admirals admirals) throws AdmiralsStoreException;
    }
}
