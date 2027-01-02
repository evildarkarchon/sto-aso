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
import com.kor.admiralty.io.AtomicFileReplacement;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.GameDataLoadException;
import com.kor.admiralty.io.GameDataRefresh;
import com.kor.admiralty.io.GameDataRefreshOutcome;
import com.kor.admiralty.ui.artwork.ShipArtwork;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Resolves the application data directory per ADR-0006, seeds bundled read-only
 * GameData when needed, and loads application state in one explicit order
 * before the JavaFX UI is mounted.
 */
public final class AppBootstrap {

    private static final System.Logger LOGGER = System.getLogger(AppBootstrap.class.getName());
    private static final String PROP_DATA_DIR = "aso.data.dir";
    private static final String PROP_ICONS_DIR = "aso.icons.dir";
    private static final String PROP_JPACKAGE_APP_PATH = "jpackage.app-path";
    private static final String PROP_BUNDLED_DATA_DIR = "aso.bundled.data.dir";
    private static final String PROP_BUNDLED_ICONS_DIR = "aso.bundled.icons.dir";
    private static final String PROP_APP_ROOT = "aso.app.root";
    private static final String PROP_OS_NAME = "os.name";
    private static final String PROP_USER_HOME = "user.home";
    private static final String ENV_DATA_DIR = "ASO_DATA_DIR";
    private static final String ENV_ICONS_DIR = "ASO_ICONS_DIR";
    private static final String ENV_LOCAL_APP_DATA = "LOCALAPPDATA";
    private static final String ENV_XDG_DATA_HOME = "XDG_DATA_HOME";
    private static final String ENV_HOME = "HOME";
    private static final String ENV_USER_PROFILE = "USERPROFILE";
    private static final String APP_DIR_NAME_WINDOWS_MAC = "STO-ASO";
    private static final String APP_DIR_NAME_LINUX = "sto-aso";
    private static final String DIR_ICONS = "icons";
    private static final String FILE_PORTABLE_MARKER = "portable.marker";
    private static final String FILE_SHIPS = "ships.csv";
    private static final String FILE_HASHES = "hashes.md5";
    private static final String FILE_BUNDLED_SEED_MARKER = ".bundled-seed.md5";
    private static final List<String> NON_MARKER_SEED_CSV_FILES = List.of(
            "renamed.csv",
            "traits.csv",
            "events.csv",
            "assignments.csv");
    private static final RefreshScheduler SESSION_REFRESH_SCHEDULER = AppSession::scheduleGameDataRefresh;
    private static final ArtworkOpener PRODUCTION_ARTWORK_OPENER = new ArtworkOpener() {
        @Override
        public ShipArtwork open(Path dataDirectory, GameData gameData,
                                Collection<? extends Ship> initialRosterShips) {
            return ShipArtwork.open(dataDirectory, gameData, initialRosterShips);
        }

        @Override
        public ShipArtwork open(Path dataDirectory, GameData gameData,
                                Collection<? extends Ship> initialRosterShips,
                                List<Path> localIconDirectories) {
            return ShipArtwork.open(dataDirectory, gameData, initialRosterShips, localIconDirectories);
        }
    };
    private static final SeedFileCopier ATOMIC_SEED_FILE_COPIER = (source, target) ->
            AtomicFileReplacement.replace(target, output -> Files.copy(source, output));
    private static final RuntimeEnvironment SYSTEM_ENVIRONMENT = new RuntimeEnvironment() {
        @Override
        public String property(String key) {
            return System.getProperty(key);
        }

        @Override
        public String env(String key) {
            return System.getenv(key);
        }
    };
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
    private final RefreshScheduler refreshScheduler;
    private final FreshnessChecks freshnessChecks;
    private final ArtworkOpener artworkOpener;
    private final RuntimeEnvironment environment;
    private final SeedFileCopier seedFileCopier;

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
                SESSION_REFRESH_SCHEDULER,
                FILE_FRESHNESS_CHECKS,
                PRODUCTION_ARTWORK_OPENER);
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
                refreshScheduler,
                FILE_FRESHNESS_CHECKS,
                PRODUCTION_ARTWORK_OPENER);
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
                refreshScheduler,
                freshnessChecks,
                PRODUCTION_ARTWORK_OPENER);
    }

    /**
     * Creates startup orchestration with a replaceable runtime environment
     * boundary for deterministic data-directory resolution tests.
     *
     * @param candidateExecutableDirectory directory containing the running jar, EXE, or classes
     * @param workingDirectory             process working directory used as the fallback
     * @param environment                  system property and environment variable lookup
     * @throws NullPointerException if any dependency is null
     */
    AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            RuntimeEnvironment environment) {
        this(
                candidateExecutableDirectory,
                workingDirectory,
                SESSION_REFRESH_SCHEDULER,
                FILE_FRESHNESS_CHECKS,
                PRODUCTION_ARTWORK_OPENER,
                environment);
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
                refreshScheduler,
                freshnessChecks,
                artworkOpener,
                SYSTEM_ENVIRONMENT);
    }

    /**
     * Creates startup orchestration with replaceable refresh scheduling, freshness
     * inspection, Ship Artwork opening, and runtime environment boundaries for
     * deterministic tests.
     *
     * @param candidateExecutableDirectory directory containing the running application
     * @param workingDirectory             process working directory used as the fallback
     * @param refreshScheduler             scheduler invoked when GameData Refresh is due
     * @param freshnessChecks              GameData Refresh freshness check
     * @param artworkOpener                opens the single session-owned Ship Artwork lifetime
     * @param environment                  system property and environment variable lookup
     * @throws NullPointerException if any dependency is null
     */
    AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            RefreshScheduler refreshScheduler,
            FreshnessChecks freshnessChecks,
            ArtworkOpener artworkOpener,
            RuntimeEnvironment environment) {
        this(
                candidateExecutableDirectory,
                workingDirectory,
                refreshScheduler,
                freshnessChecks,
                artworkOpener,
                environment,
                ATOMIC_SEED_FILE_COPIER);
    }

    /**
     * Creates startup orchestration with replaceable refresh scheduling, freshness
     * inspection, Ship Artwork opening, runtime environment, and seed-copy
     * boundaries for deterministic tests.
     *
     * @param candidateExecutableDirectory directory containing the running application
     * @param workingDirectory             process working directory used as the fallback
     * @param refreshScheduler             scheduler invoked when GameData Refresh is due
     * @param freshnessChecks              GameData Refresh freshness check
     * @param artworkOpener                opens the single session-owned Ship Artwork lifetime
     * @param environment                  system property and environment variable lookup
     * @param seedFileCopier               file copier used when seeding bundled GameData
     * @throws NullPointerException if any dependency is null
     */
    AppBootstrap(
            Path candidateExecutableDirectory,
            Path workingDirectory,
            RefreshScheduler refreshScheduler,
            FreshnessChecks freshnessChecks,
            ArtworkOpener artworkOpener,
            RuntimeEnvironment environment,
            SeedFileCopier seedFileCopier) {
        this.candidateExecutableDirectory = Objects.requireNonNull(
                candidateExecutableDirectory,
                "candidateExecutableDirectory");
        this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory");
        this.refreshScheduler = Objects.requireNonNull(refreshScheduler, "refreshScheduler");
        this.freshnessChecks = Objects.requireNonNull(freshnessChecks, "freshnessChecks");
        this.artworkOpener = Objects.requireNonNull(artworkOpener, "artworkOpener");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.seedFileCopier = Objects.requireNonNull(seedFileCopier, "seedFileCopier");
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
     * @return candidate executable directory for non-jpackage data-directory fallback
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
     * Resolves the data directory per ADR-0006, seeds bundled GameData when
     * needed, loads GameData, initializes AdmiralsStore and Admirals, opens Ship
     * Artwork with current-Roster Ship types, constructs {@link AppSession},
     * checks GameData Refresh freshness and bundled-seed upgrade status
     * non-fatally, and schedules the exact consulted refresh through the session
     * when due.
     *
     * @return opened application session owning all loaded dependencies
     * @throws AppBootstrapException if seeding, GameData, or Admirals loading fails
     * @throws IllegalStateException if a required bundled composition resource is unavailable
     */
    public AppSession openSession() throws AppBootstrapException {
        return openSession(true);
    }

    /**
     * Opens a complete {@link AppSession} using the same resolution, atomic
     * seeding, and startup order as {@link #openSession()} without consulting or
     * scheduling GameData Refresh.
     *
     * @return opened application session without background refresh activity
     * @throws AppBootstrapException if seeding, GameData, or Admirals loading fails
     * @throws IllegalStateException if a required bundled composition resource is unavailable
     */
    public AppSession openSessionWithoutRefresh() throws AppBootstrapException {
        return openSession(false);
    }

    /**
     * Resolves the data directory per ADR-0006 and loads only {@link GameData} in
     * strictly read-only mode, avoiding directory creation, bundled seeding,
     * {@code .bundled-seed.md5} writes, Admirals persistence, Ship Artwork
     * opening, and GameData Refresh.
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
     * Executes ordered session creation and optional non-fatal refresh scheduling,
     * cleaning up any already-opened session or Ship Artwork on failure.
     *
     * @param checkAndScheduleRefresh whether to consult and schedule GameData Refresh
     * @return opened application session
     * @throws AppBootstrapException if GameData or Admirals cannot be loaded completely
     */
    private AppSession openSession(boolean checkAndScheduleRefresh) throws AppBootstrapException {
        Path dataDirectory = resolveDataDirectory();
        Path bundledDataDirectory = resolveBundledDataDirectory();
        List<Path> localIconDirectories = resolveLocalIconDirectories(dataDirectory, bundledDataDirectory);
        boolean seeded = seedDataDirectoryIfNeeded(dataDirectory, bundledDataDirectory);
        try {
            GameData gameData = GameData.load(dataDirectory);
            AdmiralsStore admiralsStore = new AdmiralsStore();
            Admirals admirals = admiralsStore.loadOrCreate(dataDirectory, gameData);
            ShipArtwork shipArtwork = Objects.requireNonNull(
                    artworkOpener.open(
                            dataDirectory,
                            gameData,
                            admirals.getCurrentRosterShipTypes(),
                            localIconDirectories),
                    "shipArtwork");

            AppSession session = null;
            try {
                AtomicReference<byte[]> pendingBundledSeed = new AtomicReference<>();
                Consumer<GameDataRefreshOutcome> onRefreshOutcome = outcome -> {
                    if (outcome.status() == GameDataRefreshOutcome.Status.CURRENT
                            || outcome.status() == GameDataRefreshOutcome.Status.REFRESHED) {
                        byte[] bundledManifest = pendingBundledSeed.getAndSet(null);
                        if (bundledManifest != null) {
                            acknowledgeBundledSeedNonFatally(dataDirectory, bundledManifest);
                        }
                    }
                };
                session = new AppSession(
                        dataDirectory,
                        gameData,
                        admirals,
                        admiralsStore,
                        shipArtwork,
                        onRefreshOutcome);
                if (checkAndScheduleRefresh) {
                    GameDataRefresh gameDataRefresh = new GameDataRefresh(dataDirectory);
                    boolean refreshDue = isGameDataRefreshDue(gameDataRefresh);
                    byte[] unacknowledgedBundledManifest = seeded
                            ? null
                            : checkBundledSeedUpgradeNonFatally(dataDirectory, bundledDataDirectory);
                    if (unacknowledgedBundledManifest != null) {
                        pendingBundledSeed.set(unacknowledgedBundledManifest);
                        refreshDue = true;
                    }
                    if (refreshDue) {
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
            LOGGER.log(System.Logger.Level.WARNING,
                    "Unable to inspect GameData freshness; startup will skip this refresh.",
                    cause);
            return false;
        }
    }

    /**
     * Resolves the single writable application data directory per ADR-0006:
     * explicit override ({@code -Daso.data.dir}, then {@code ASO_DATA_DIR}),
     * {@code jpackage} bundle resolution (Windows/Linux opt-in portable mode or
     * OS-standard per-user default, always per-user on macOS), and legacy
     * non-{@code jpackage} fallback order (candidate executable directory,
     * working directory, then {@code ./data}).
     *
     * @return resolved data directory path
     */
    Path resolveDataDirectory() {
        String explicitProperty = nonBlank(environment.property(PROP_DATA_DIR));
        if (explicitProperty != null) {
            return Path.of(explicitProperty);
        }
        String explicitEnvironment = nonBlank(environment.env(ENV_DATA_DIR));
        if (explicitEnvironment != null) {
            return Path.of(explicitEnvironment);
        }
        if (isJpackageLaunch()) {
            return resolveJpackageDataDirectory();
        }
        if (GameData.hasDataDirectoryMarker(candidateExecutableDirectory)) {
            return candidateExecutableDirectory;
        }
        if (GameData.hasDataDirectoryMarker(workingDirectory)) {
            return workingDirectory;
        }
        Path developmentDataDirectory = workingDirectory.resolve("data");
        // IDE launches use the repository root as CWD, while bundled CSVs live in data/.
        if (GameData.hasDataDirectoryMarker(developmentDataDirectory)) {
            return developmentDataDirectory;
        }
        return workingDirectory;
    }

    private boolean isJpackageLaunch() {
        return nonBlank(environment.property(PROP_JPACKAGE_APP_PATH)) != null;
    }

    private Path resolveJpackageDataDirectory() {
        String osName = nonBlank(environment.property(PROP_OS_NAME));
        String normalizedOs = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        boolean isMacOs = normalizedOs.contains("mac") || normalizedOs.contains("darwin");
        if (isMacOs) {
            return resolveUserHome(ENV_HOME)
                    .resolve("Library")
                    .resolve("Application Support")
                    .resolve(APP_DIR_NAME_WINDOWS_MAC);
        }
        Path portableDirectory = resolvePortableDirectory();
        if (portableDirectory != null) {
            return portableDirectory;
        }
        if (normalizedOs.contains("win")) {
            String localAppData = nonBlank(environment.env(ENV_LOCAL_APP_DATA));
            if (localAppData != null) {
                return Path.of(localAppData).resolve(APP_DIR_NAME_WINDOWS_MAC);
            }
            return resolveUserHome(ENV_USER_PROFILE)
                    .resolve("AppData")
                    .resolve("Local")
                    .resolve(APP_DIR_NAME_WINDOWS_MAC);
        }
        String xdgDataHome = nonBlank(environment.env(ENV_XDG_DATA_HOME));
        if (xdgDataHome != null) {
            return Path.of(xdgDataHome).resolve(APP_DIR_NAME_LINUX);
        }
        return resolveUserHome(ENV_HOME)
                .resolve(".local")
                .resolve("share")
                .resolve(APP_DIR_NAME_LINUX);
    }

    private Path resolvePortableDirectory() {
        String appRootValue = nonBlank(environment.property(PROP_APP_ROOT));
        if (appRootValue == null) {
            return null;
        }
        Path appRoot = Path.of(appRootValue);
        if (Files.exists(appRoot.resolve(FILE_PORTABLE_MARKER))) {
            return appRoot.resolve("data");
        }
        if (GameData.hasDataDirectoryMarker(appRoot)) {
            return appRoot;
        }
        return null;
    }

    private Path resolveUserHome(String fallbackEnvVar) {
        String userHome = nonBlank(environment.property(PROP_USER_HOME));
        if (userHome != null) {
            return Path.of(userHome);
        }
        String fallbackHome = nonBlank(environment.env(fallbackEnvVar));
        if (fallbackHome != null) {
            return Path.of(fallbackHome);
        }
        return workingDirectory;
    }

    private Path resolveBundledDataDirectory() {
        String bundledValue = nonBlank(environment.property(PROP_BUNDLED_DATA_DIR));
        return bundledValue == null ? null : Path.of(bundledValue);
    }

    /**
     * Resolves prioritized candidate directories for accompanying local raw Ship PNGs:
     * explicit {@code -Daso.icons.dir} / {@code ASO_ICONS_DIR}, {@code <dataDirectory>/icons},
     * {@code $ROOTDIR/icons} beside a packaged launcher, bundled {@code $APPDIR/icons}
     * ({@code -Daso.bundled.icons.dir} or sibling of {@code -Daso.bundled.data.dir}),
     * {@code <candidateExecutableDirectory>/icons}, and {@code <workingDirectory>/icons}.
     *
     * @param dataDirectory        resolved writable application data directory
     * @param bundledDataDirectory bundled seed GameData directory, or {@code null}
     * @return deduplicated candidate local icon directories in priority order
     */
    List<Path> resolveLocalIconDirectories(Path dataDirectory, Path bundledDataDirectory) {
        Set<Path> seen = new LinkedHashSet<>();
        addIconCandidate(seen, nonBlankPath(environment.property(PROP_ICONS_DIR)));
        addIconCandidate(seen, nonBlankPath(environment.env(ENV_ICONS_DIR)));
        addIconCandidate(seen, dataDirectory.resolve(DIR_ICONS));
        Path appRoot = nonBlankPath(environment.property(PROP_APP_ROOT));
        if (appRoot != null) {
            addIconCandidate(seen, appRoot.resolve(DIR_ICONS));
        }
        Path bundledIcons = nonBlankPath(environment.property(PROP_BUNDLED_ICONS_DIR));
        if (bundledIcons != null) {
            addIconCandidate(seen, bundledIcons);
        } else if (bundledDataDirectory != null && bundledDataDirectory.getParent() != null) {
            addIconCandidate(seen, bundledDataDirectory.getParent().resolve(DIR_ICONS));
        }
        addIconCandidate(seen, candidateExecutableDirectory.resolve(DIR_ICONS));
        addIconCandidate(seen, workingDirectory.resolve(DIR_ICONS));
        return List.copyOf(new ArrayList<>(seen));
    }

    private static void addIconCandidate(Set<Path> target, Path candidate) {
        if (candidate != null) {
            target.add(candidate.toAbsolutePath().normalize());
        }
    }

    private static Path nonBlankPath(String rawValue) {
        String value = nonBlank(rawValue);
        return value == null ? null : Path.of(value);
    }

    /**
     * Atomically seeds a target data directory lacking {@code ships.csv} from the
     * bundled read-only seed directory when present. Copies the four non-marker
     * CSVs and {@code hashes.md5} first, {@code ships.csv} last, and records
     * {@code .bundled-seed.md5} last so any interrupted seed retries cleanly.
     *
     * @param dataDirectory        resolved writable target data directory
     * @param bundledDataDirectory bundled seed GameData directory, or {@code null}
     * @return {@code true} if bundled GameData was seeded into {@code dataDirectory}
     * @throws AppBootstrapException if creating the directory or seeding files fails
     */
    private boolean seedDataDirectoryIfNeeded(Path dataDirectory, Path bundledDataDirectory)
            throws AppBootstrapException {
        if (GameData.hasDataDirectoryMarker(dataDirectory)
                || bundledDataDirectory == null
                || !GameData.hasDataDirectoryMarker(bundledDataDirectory)) {
            return false;
        }
        try {
            Files.createDirectories(dataDirectory);
            for (String filename : NON_MARKER_SEED_CSV_FILES) {
                seedFileCopier.copy(bundledDataDirectory.resolve(filename), dataDirectory.resolve(filename));
            }
            Path bundledHashes = bundledDataDirectory.resolve(FILE_HASHES);
            byte[] bundledManifestBytes = null;
            if (Files.isRegularFile(bundledHashes)) {
                bundledManifestBytes = Files.readAllBytes(bundledHashes);
                seedFileCopier.copy(bundledHashes, dataDirectory.resolve(FILE_HASHES));
            }
            // Install ships.csv last so any interrupted seed still lacks the marker and retries cleanly.
            seedFileCopier.copy(bundledDataDirectory.resolve(FILE_SHIPS), dataDirectory.resolve(FILE_SHIPS));
            if (bundledManifestBytes != null) {
                writeBundledSeedMarker(dataDirectory, bundledManifestBytes);
            }
            return true;
        } catch (IOException cause) {
            throw new AppBootstrapException("Unable to seed GameData into " + dataDirectory, cause);
        }
    }

    /**
     * Checks whether a bundled seed manifest represents an unacknowledged upgrade
     * that should treat GameData Refresh as due once without overwriting user CSVs.
     *
     * @param dataDirectory        resolved writable user data directory
     * @param bundledDataDirectory read-only bundled seed directory, or {@code null}
     * @return bundled manifest bytes to acknowledge after a successful refresh, or
     *         {@code null} when no upgrade refresh trigger is needed
     */
    private byte[] checkBundledSeedUpgradeNonFatally(Path dataDirectory, Path bundledDataDirectory) {
        if (bundledDataDirectory == null || isSameDirectory(dataDirectory, bundledDataDirectory)) {
            return null;
        }
        Path bundledHashes = bundledDataDirectory.resolve(FILE_HASHES);
        if (!Files.isRegularFile(bundledHashes)) {
            return null;
        }
        try {
            byte[] bundledBytes = Files.readAllBytes(bundledHashes);
            Map<String, String> bundledDigests = parseManifestDigests(bundledBytes);
            if (bundledDigests == null) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "Bundled seed manifest is empty or malformed; skipping upgrade refresh trigger: "
                                + bundledHashes);
                return null;
            }
            Map<String, String> acknowledgedDigests = readManifestDigestsIfPresent(
                    dataDirectory.resolve(FILE_BUNDLED_SEED_MARKER));
            if (bundledDigests.equals(acknowledgedDigests)) {
                return null;
            }
            Map<String, String> liveDigests = readManifestDigestsIfPresent(
                    dataDirectory.resolve(FILE_HASHES));
            if (bundledDigests.equals(liveDigests)) {
                acknowledgeBundledSeedNonFatally(dataDirectory, bundledBytes);
                return null;
            }
            return bundledBytes;
        } catch (IOException | SecurityException cause) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Unable to inspect bundled seed manifest; skipping upgrade refresh trigger.",
                    cause);
            return null;
        }
    }

    private void acknowledgeBundledSeedNonFatally(Path dataDirectory, byte[] bundledManifestBytes) {
        try {
            writeBundledSeedMarker(dataDirectory, bundledManifestBytes);
        } catch (IOException | SecurityException cause) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Unable to update bundled seed acknowledgement marker in " + dataDirectory,
                    cause);
        }
    }

    private static Map<String, String> readManifestDigestsIfPresent(Path manifestPath) throws IOException {
        if (!Files.isRegularFile(manifestPath)) {
            return null;
        }
        return parseManifestDigests(Files.readAllBytes(manifestPath));
    }

    private static Map<String, String> parseManifestDigests(byte[] manifestBytes) {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                new ByteArrayInputStream(manifestBytes),
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException cause) {
            return null;
        }
        if (properties.isEmpty()) {
            return null;
        }
        Map<String, String> digests = new HashMap<>();
        for (String key : properties.stringPropertyNames()) {
            String value = properties.getProperty(key);
            digests.put(key, value == null ? "" : value.trim().toLowerCase(Locale.ROOT));
        }
        return Map.copyOf(digests);
    }

    private static boolean isSameDirectory(Path first, Path second) {
        try {
            if (Files.exists(first) && Files.exists(second)) {
                return Files.isSameFile(first, second);
            }
        } catch (IOException | SecurityException ignored) {
            // Fall back to normalized absolute path equality.
        }
        return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
    }

    private static void writeBundledSeedMarker(Path dataDirectory, byte[] bundledManifestBytes) throws IOException {
        AtomicFileReplacement.replace(
                dataDirectory.resolve(FILE_BUNDLED_SEED_MARKER),
                output -> output.write(bundledManifestBytes));
    }

    private static String nonBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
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

        /**
         * Opens one module with prioritized accompanying local {@code icons/} directories.
         *
         * @param dataDirectory        resolved application data directory
         * @param gameData             loaded canonical reference data
         * @param initialRosterShips   Ship types in current Rosters
         * @param localIconDirectories prioritized candidate local icon directories
         * @return owned Ship Artwork lifetime
         */
        default ShipArtwork open(Path dataDirectory, GameData gameData,
                                 Collection<? extends Ship> initialRosterShips,
                                 List<Path> localIconDirectories) {
            return open(dataDirectory, gameData, initialRosterShips);
        }
    }

    /**
     * Package-private boundary for reading JVM system properties and environment
     * variables during ADR-0006 data-directory resolution and bundled seed discovery.
     */
    interface RuntimeEnvironment {

        /**
         * Returns the value of a JVM system property, or {@code null} when unset.
         *
         * @param key system property name
         * @return property value, or {@code null}
         */
        String property(String key);

        /**
         * Returns the value of an environment variable, or {@code null} when unset.
         *
         * @param key environment variable name
         * @return variable value, or {@code null}
         */
        String env(String key);
    }

    /**
     * Package-private boundary for copying one bundled seed GameData file into a
     * target data directory during first-launch seeding.
     */
    @FunctionalInterface
    interface SeedFileCopier {

        /**
         * Copies one bundled seed file into the target data directory.
         *
         * @param source read-only bundled seed file
         * @param target writable destination file inside the resolved data directory
         * @throws IOException if the copy cannot be completed
         */
        void copy(Path source, Path target) throws IOException;
    }
}
