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
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.io.AdmiralsStore;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.GameDataLoadException;
import com.kor.admiralty.io.GameDataRefresh;
import com.kor.admiralty.ui.artwork.ShipArtwork;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.Collection;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.kor.admiralty.Globals.FILENAME_SHIPCACHE;

/**
 * Resolves the application data directory per ADR-0001 and loads application
 * state in one explicit order before any Swing frame is constructed.
 */
public final class AppBootstrap {

    private static final Logger LOGGER = Logger.getLogger(AppBootstrap.class.getName());
    private static final RefreshScheduler SESSION_REFRESH_SCHEDULER = AppSession::scheduleGameDataRefresh;
    private static final FreshnessChecks FILE_FRESHNESS_CHECKS = new FreshnessChecks() {
        /**
         * Delegates startup policy to the application-owned GameData Refresh.
         *
         * @param refresh refresh whose manifest freshness is being consulted
         * @return whether the refresh is due
         * @throws IOException if freshness metadata cannot be inspected
         */
        @Override
        public boolean isGameDataRefreshDue(GameDataRefresh refresh) throws IOException {
            return refresh.isDue();
        }
    };

    private final Path candidateExecutableDirectory;
    private final Path workingDirectory;
    private final BackgroundJobs backgroundJobs;
    private final RefreshScheduler refreshScheduler;
    private final FreshnessChecks freshnessChecks;
    private final ArtworkOpener artworkOpener;

    /**
     * Creates startup orchestration for two candidate data directories using the
     * production session refresh scheduler, freshness check, and Ship Artwork opener.
     *
     * @param candidateExecutableDirectory directory containing the running jar, EXE, or classes
     * @param workingDirectory             process working directory used as the development fallback
     * @throws NullPointerException if either directory is null
     */
    public AppBootstrap(Path candidateExecutableDirectory, Path workingDirectory) {
        this(
                candidateExecutableDirectory,
                workingDirectory,
                null,
                SESSION_REFRESH_SCHEDULER,
                FILE_FRESHNESS_CHECKS,
                ShipArtwork::open);
    }

    /**
     * Creates startup orchestration for the temporary {@link #bootstrap()}
     * compatibility path while existing Swing entry points migrate to {@link AppSession}.
     *
     * @param candidateExecutableDirectory directory containing the running jar, EXE, or classes
     * @param workingDirectory             process working directory used as the development fallback
     * @param backgroundJobs               scheduler used after legacy App publication completes
     * @throws NullPointerException if any dependency is null
     */
    public AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            BackgroundJobs backgroundJobs) {
        this(
                candidateExecutableDirectory,
                workingDirectory,
                Objects.requireNonNull(backgroundJobs, "backgroundJobs"),
                SESSION_REFRESH_SCHEDULER,
                FILE_FRESHNESS_CHECKS,
                ShipArtwork::open);
    }

    /**
     * Creates startup orchestration with a replaceable session refresh scheduler.
     *
     * @param candidateExecutableDirectory directory containing the running jar, EXE, or classes
     * @param workingDirectory             process working directory used as the development fallback
     * @param refreshScheduler             scheduler invoked when GameData Refresh is due
     * @throws NullPointerException if any dependency is null
     */
    AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            RefreshScheduler refreshScheduler) {
        this(
                candidateExecutableDirectory,
                workingDirectory,
                null,
                refreshScheduler,
                FILE_FRESHNESS_CHECKS,
                ShipArtwork::open);
    }

    /**
     * Creates startup orchestration with replaceable refresh scheduling and
     * freshness metadata boundaries.
     *
     * @param candidateExecutableDirectory directory containing the running jar, EXE, or classes
     * @param workingDirectory             process working directory used as the development fallback
     * @param refreshScheduler             scheduler invoked when GameData Refresh is due
     * @param freshnessChecks              GameData Refresh metadata check
     * @throws NullPointerException if any dependency is null
     */
    AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            RefreshScheduler refreshScheduler,
            FreshnessChecks freshnessChecks) {
        this(
                candidateExecutableDirectory,
                workingDirectory,
                null,
                refreshScheduler,
                freshnessChecks,
                ShipArtwork::open);
    }

    /**
     * Creates startup orchestration with replaceable refresh scheduling, freshness
     * inspection, and Ship Artwork opening boundaries for deterministic tests.
     *
     * @param candidateExecutableDirectory directory containing the running application
     * @param workingDirectory             process working directory used as the fallback
     * @param refreshScheduler             scheduler invoked when GameData Refresh is due
     * @param freshnessChecks              GameData Refresh freshness check
     * @param artworkOpener                opens the single session-owned Ship Artwork lifetime
     * @throws NullPointerException if any dependency is null
     */
    AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            RefreshScheduler refreshScheduler,
            FreshnessChecks freshnessChecks,
            ArtworkOpener artworkOpener) {
        this(
                candidateExecutableDirectory,
                workingDirectory,
                null,
                refreshScheduler,
                freshnessChecks,
                artworkOpener);
    }

    private AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            BackgroundJobs backgroundJobs,
            RefreshScheduler refreshScheduler,
            FreshnessChecks freshnessChecks,
            ArtworkOpener artworkOpener) {
        this.candidateExecutableDirectory = Objects.requireNonNull(
                candidateExecutableDirectory,
                "candidateExecutableDirectory");
        this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory");
        this.backgroundJobs = backgroundJobs;
        this.refreshScheduler = Objects.requireNonNull(refreshScheduler, "refreshScheduler");
        this.freshnessChecks = Objects.requireNonNull(freshnessChecks, "freshnessChecks");
        this.artworkOpener = Objects.requireNonNull(artworkOpener, "artworkOpener");
    }

    /**
     * Creates startup orchestration using the runtime executable directory and the
     * current process working directory.
     *
     * @return bootstrap configured for the running process
     * @throws AppBootstrapException if the runtime executable location cannot be resolved
     */
    public static AppBootstrap forRuntime() throws AppBootstrapException {
        Path workingDirectory = Path.of(System.getProperty("user.dir"));
        return new AppBootstrap(candidateExecutableDirectory(workingDirectory), workingDirectory);
    }

    /**
     * Resolves the directory containing the running jar, packaged executable, or
     * exploded classes, falling back to {@code workingDirectory} when the runtime
     * exposes no code source.
     *
     * @param workingDirectory fallback directory when the runtime exposes no code source
     * @return candidate executable directory for ADR-0001 data-directory resolution
     * @throws NullPointerException  if {@code workingDirectory} is null
     * @throws AppBootstrapException if the runtime code-source URL cannot be converted to a path
     */
    public static Path candidateExecutableDirectory(Path workingDirectory) throws AppBootstrapException {
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        CodeSource codeSource = AppBootstrap.class.getProtectionDomain().getCodeSource();
        return candidateExecutableDirectory(
                codeSource == null ? null : codeSource.getLocation(),
                workingDirectory);
    }

    /**
     * Converts a runtime code-source URL into its containing directory or returns
     * {@code workingDirectory} when no location is available.
     *
     * @param codeSourceLocation runtime code-source URL, or {@code null}
     * @param workingDirectory   fallback directory when {@code codeSourceLocation} is null
     * @return resolved candidate executable directory
     * @throws AppBootstrapException if {@code codeSourceLocation} cannot be converted to a path
     */
    static Path candidateExecutableDirectory(URL codeSourceLocation, Path workingDirectory)
            throws AppBootstrapException {
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        if (codeSourceLocation == null) {
            return workingDirectory;
        }
        try {
            Path location = Path.of(codeSourceLocation.toURI());
            if (Files.isRegularFile(location) && location.getParent() != null) {
                return location.getParent();
            }
            return location;
        } catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException cause) {
            throw new AppBootstrapException("Unable to resolve the application data directory.", cause);
        }
    }

    /**
     * Resolves the data directory per ADR-0001, loads GameData, initializes
     * AdmiralsStore and Admirals, opens Ship Artwork with current-Roster Ship
     * types, constructs {@link AppSession}, checks GameData Refresh freshness
     * non-fatally, and schedules the exact consulted refresh through the session
     * when due.
     *
     * @return opened application session owning all loaded dependencies
     * @throws AppBootstrapException if GameData or Admirals cannot be loaded completely
     * @throws IllegalStateException if a required bundled composition resource is unavailable
     */
    public AppSession openSession() throws AppBootstrapException {
        return openSession(true);
    }

    /**
     * Opens a complete {@link AppSession} using the same startup order as
     * {@link #openSession()} without consulting or scheduling GameData Refresh.
     *
     * @return opened application session without background refresh activity
     * @throws AppBootstrapException if GameData or Admirals cannot be loaded completely
     * @throws IllegalStateException if a required bundled composition resource is unavailable
     */
    public AppSession openSessionWithoutRefresh() throws AppBootstrapException {
        return openSession(false);
    }

    /**
     * Resolves the data directory per ADR-0001 and loads only {@link GameData},
     * avoiding Admirals persistence, Ship Artwork opening, and GameData Refresh.
     *
     * @return loaded canonical GameData
     * @throws AppBootstrapException if GameData cannot be loaded completely
     */
    public GameData loadGameData() throws AppBootstrapException {
        Path dataDirectory = resolveDataDirectory();
        try {
            return GameData.load(dataDirectory);
        } catch (GameDataLoadException cause) {
            throw new AppBootstrapException("Unable to load GameData from " + dataDirectory, cause);
        }
    }

    /**
     * Resolves GameData and Admirals, opens one Ship Artwork lifetime with the current
     * Roster Ship types, then publishes complete state through {@link App}.
     * Retained temporarily until existing Swing entry points migrate to {@link AppSession}.
     *
     * @throws AppBootstrapException if GameData or Admirals cannot be loaded completely
     * @throws IllegalStateException if a required bundled composition resource is unavailable
     *                               or this bootstrap was not configured with {@link BackgroundJobs}
     */
    public void bootstrap() throws AppBootstrapException {
        if (backgroundJobs == null) {
            throw new IllegalStateException("Legacy bootstrap() requires BackgroundJobs");
        }
        Path dataDirectory = resolveDataDirectory();
        GameDataRefresh gameDataRefresh = new GameDataRefresh(dataDirectory);
        try {
            GameData gameData = GameData.load(dataDirectory);
            AdmiralsStore admiralsStore = new AdmiralsStore();
            Admirals admirals = admiralsStore.loadOrCreate(dataDirectory, gameData);
            ShipArtwork shipArtwork = Objects.requireNonNull(artworkOpener.open(
                    dataDirectory, gameData, admirals.getCurrentRosterShipTypes()), "shipArtwork");

            // Production schedulers may run immediately, so publish all shared application state first.
            try {
                App.initialize(gameData, admirals, dataDirectory, admiralsStore, shipArtwork);
            } catch (RuntimeException | Error failure) {
                // Publication can reject a repeated bootstrap; do not orphan the new lifetime.
                closePartiallyOpened(null, shipArtwork, failure);
                throw failure;
            }
            boolean gameDataRefreshDue = isGameDataRefreshDue(gameDataRefresh);
            if (gameDataRefreshDue) {
                backgroundJobs.scheduleGameDataRefresh(gameDataRefresh);
            }
        } catch (GameDataLoadException | AdmiralsStoreException cause) {
            throw new AppBootstrapException("Unable to load application data from " + dataDirectory, cause);
        }
    }

    /**
     * Executes ordered session creation and optional non-fatal refresh scheduling,
     * cleaning up any already-opened session or Ship Artwork on failure.
     *
     * @param checkAndScheduleRefresh whether to consult and schedule GameData Refresh
     * @return opened application session
     * @throws AppBootstrapException if GameData or Admirals cannot be loaded completely
     */
    private AppSession openSession(boolean checkAndScheduleRefresh) throws AppBootstrapException {
        Path dataDirectory = resolveDataDirectory();
        try {
            GameData gameData = GameData.load(dataDirectory);
            AdmiralsStore admiralsStore = new AdmiralsStore();
            Admirals admirals = admiralsStore.loadOrCreate(dataDirectory, gameData);
            ShipArtwork shipArtwork = Objects.requireNonNull(
                    artworkOpener.open(dataDirectory, gameData, admirals.getCurrentRosterShipTypes()),
                    "shipArtwork");

            AppSession session = null;
            try {
                session = new AppSession(dataDirectory, gameData, admirals, admiralsStore, shipArtwork);
                if (checkAndScheduleRefresh) {
                    GameDataRefresh gameDataRefresh = new GameDataRefresh(dataDirectory);
                    if (isGameDataRefreshDue(gameDataRefresh)) {
                        refreshScheduler.scheduleGameDataRefresh(session, gameDataRefresh);
                    }
                }
                return session;
            } catch (RuntimeException | Error failure) {
                closePartiallyOpened(session, shipArtwork, failure);
                throw failure;
            }
        } catch (GameDataLoadException | AdmiralsStoreException cause) {
            throw new AppBootstrapException("Unable to load application data from " + dataDirectory, cause);
        }
    }

    /**
     * Closes a partially opened session (or its Ship Artwork if the session was not
     * yet constructed), attaching any teardown error as suppressed on the primary failure.
     *
     * @param session     partially opened session, or {@code null} before construction
     * @param shipArtwork opened Ship Artwork to close if {@code session} is {@code null}
     * @param failure     primary startup failure being propagated
     */
    static void closePartiallyOpened(AppSession session, ShipArtwork shipArtwork, Throwable failure) {
        try {
            if (session != null) {
                session.close();
            } else {
                shipArtwork.close();
            }
        } catch (RuntimeException | Error closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    /**
     * Checks GameData freshness without making optional metadata a startup requirement.
     *
     * @param refresh application-owned refresh whose policy is being consulted
     * @return whether a background GameData Refresh should be scheduled
     */
    private boolean isGameDataRefreshDue(GameDataRefresh refresh) {
        try {
            return freshnessChecks.isGameDataRefreshDue(refresh);
        } catch (IOException | SecurityException cause) {
            LOGGER.log(Level.WARNING, "Unable to inspect GameData freshness; startup will skip this refresh.", cause);
            return false;
        }
    }

    /**
     * Resolves GameData beside the executable, in the working directory, or in a
     * repository's {@code data} directory, using {@code ships.csv} as the marker.
     *
     * @return the first marked directory, or the working directory so missing
     * data still produces a normal GameData load error
     */
    private Path resolveDataDirectory() {
        if (Files.isRegularFile(candidateExecutableDirectory.resolve(FILENAME_SHIPCACHE))) {
            return candidateExecutableDirectory;
        }
        if (Files.isRegularFile(workingDirectory.resolve(FILENAME_SHIPCACHE))) {
            return workingDirectory;
        }
        Path developmentDataDirectory = workingDirectory.resolve("data");
        // IDE launches use the repository root as CWD, while bundled CSVs live in data/.
        if (Files.isRegularFile(developmentDataDirectory.resolve(FILENAME_SHIPCACHE))) {
            return developmentDataDirectory;
        }
        return workingDirectory;
    }

    /**
     * Temporary boundary for optional GameData Refresh work on the retained
     * {@link #bootstrap()} compatibility path.
     */
    public interface BackgroundJobs {

        /**
         * Schedules the application-owned GameData Refresh instance already
         * consulted by bootstrap.
         *
         * @param refresh exact GameData Refresh instance due for background work
         */
        void scheduleGameDataRefresh(GameDataRefresh refresh);
    }

    /**
     * Package-private boundary for scheduling a due GameData Refresh through a
     * newly opened {@link AppSession}.
     */
    @FunctionalInterface
    interface RefreshScheduler {

        /**
         * Schedules the exact GameData Refresh instance already consulted during
         * startup through the newly opened session.
         *
         * @param session newly opened application session
         * @param refresh exact GameData Refresh instance due for background work
         */
        void scheduleGameDataRefresh(AppSession session, GameDataRefresh refresh);
    }

    /**
     * Boundary for GameData Refresh metadata that can fail independently of readable application data.
     */
    interface FreshnessChecks {

        /**
         * Reports whether GameData files need a background refresh.
         *
         * @param refresh application-owned refresh whose policy is being consulted
         * @return whether the refresh should be scheduled
         * @throws IOException if manifest metadata cannot be inspected
         */
        boolean isGameDataRefreshDue(GameDataRefresh refresh) throws IOException;
    }

    /** Opens Ship Artwork after data and Admirals are ready, before session creation. */
    @FunctionalInterface
    interface ArtworkOpener {

        /**
         * Opens one module and receives the exact canonical current-Roster Ship types.
         *
         * @param dataDirectory      resolved application data directory
         * @param gameData           loaded canonical reference data
         * @param initialRosterShips Ship types in current Rosters
         * @return owned Ship Artwork lifetime
         */
        ShipArtwork open(Path dataDirectory, GameData gameData,
                         Collection<? extends Ship> initialRosterShips);
    }
}
