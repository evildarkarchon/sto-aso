/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.io.AtomicFileReplacement;
import com.kor.admiralty.io.GameData;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Headless Ship Artwork engine owning composition, acquisition, caching, migration, and lifecycle. */
final class ShipArtworkCore implements AutoCloseable {
    private static final System.Logger LOGGER = System.getLogger(ShipArtworkCore.class.getName());
    private static final String ICONS_DIRECTORY_NAME = "icons";
    private static final long MAX_LOCAL_ICON_BYTES = 2L * 1024L * 1024L;
    private static final int MAX_LOCAL_ICON_DIMENSION = 2048;
    private static final PixelUpdateListener NO_OP_LISTENER = (ship, pixels) -> {
        // Headless callers without a presentation adapter do not observe live pixel updates.
    };

    private final ArtworkComposition composition;
    private final BiConsumer<String, Consumer<BufferedImage>> acquisition;
    private final Supplier<Instant> now;
    private final ShipArtworkArchive archive;
    private final ArtworkTiming timing;
    private final Set<Ship> canonicalShips = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Ship, BufferedImage> localIcons = new IdentityHashMap<>();
    private final Map<Ship, BufferedImage> bundled = new IdentityHashMap<>();
    private final Map<Ship, BufferedImage> legacy = new IdentityHashMap<>();
    private final Map<ShipArtworkArchive.LegacyIdentity, BufferedImage> legacyStored = new HashMap<>();
    private LegacyArtworkMigration.Outcome migrationOutcome = LegacyArtworkMigration.Outcome.empty();
    private final Map<String, Object> pending = new HashMap<>();
    private final Map<String, RemoteImage> acquired = new HashMap<>();
    // A failed forced refresh retains acquired pixels, so reporting must track the last attempt separately.
    private final Map<String, Boolean> lastAttemptSucceeded = new HashMap<>();
    private final Map<ShipArtworkArchive.Identity, BufferedImage> persisted = new HashMap<>();
    private final Map<String, Instant> successfulAt = new HashMap<>();
    private final Set<String> refreshDue = new HashSet<>();
    private final Map<String, Retry> retries = new HashMap<>();
    private final ArrayDeque<String> queued = new ArrayDeque<>();
    private final Set<String> startupPending = new HashSet<>();
    private boolean collectingStartup;
    private boolean startupChanged;
    private ShipArtworkArchive.State startupBaseline;
    private final Set<String> deferredStartupSources = new HashSet<>();
    private int active;
    private boolean draining;
    private boolean archiveChanged;
    private boolean persistenceEnabled = true;
    private IOException persistenceFailure;
    private long revision;
    private long saveTicket;
    private Runnable cancelSave;
    private Long firstUnsavedSuccess;
    private final Object writer = new Object();
    private final Object shutdown = new Object();
    private boolean closing;
    private boolean closed;
    private PixelUpdateListener pixelUpdateListener = NO_OP_LISTENER;
    private Runnable closeAcquisition = () -> {
        // Scripted and offline adapters own no transport resources.
    };

    /** Receives newly composed 64-pixel specific artwork when remote acquisition changes it. */
    @FunctionalInterface
    interface PixelUpdateListener {
        /**
         * Notifies a presentation adapter while this core's lifetime monitor is held.
         *
         * @param ship   canonical Ship whose specific artwork changed
         * @param pixels newly composed 64-pixel ARGB artwork
         */
        void onSpecificUpdated(Ship ship, BufferedImage pixels);
    }

    /** Keeps acquired source pixels separate from each composed presentation identity. */
    private record RemoteImage(BufferedImage pixels) { }

    /** In-process failure state is deliberately independent of successful freshness. */
    private record Retry(int failures, Instant dueAt) { }

    /** Completed explicit refresh sources and their successful timestamps for operator verification. */
    record RefreshOutcome(Set<String> requestedSources, Map<String, Instant> succeededAt) {
        RefreshOutcome {
            requestedSources = Set.copyOf(requestedSources);
            succeededAt = Map.copyOf(succeededAt);
        }

        /** Counts distinct remote sources selected after bundled images were excluded. */
        int requested() { return requestedSources.size(); }

        /** Counts source images validated and composed in this lifetime. */
        int succeeded() { return succeededAt.size(); }

        /** Counts attempted sources that reached a non-success terminal outcome. */
        int failed() { return requested() - succeeded(); }
    }

    /**
     * Opens the same lifetime with an internal bundled-resource reader, allowing broken-package
     * failures to be exercised without altering the application classpath. The reader is not retained.
     */
    ShipArtworkCore(Path dataDirectory, GameData gameData, Collection<? extends Ship> initialRosterShips,
                    Function<String, InputStream> resources) {
        this(dataDirectory, gameData, initialRosterShips, resources, (name, completed) -> {
            // Internal offline opening completes missing sources without making a network request.
            completed.accept(null);
        });
    }

    /** Opens the production acquisition path with an internal HTTP client for scripted responses. */
    ShipArtworkCore(Path dataDirectory, GameData gameData, Collection<? extends Ship> initialRosterShips,
                    Function<String, InputStream> resources, HttpClient http) {
        this(dataDirectory, gameData, initialRosterShips, resources, new GithubArtwork(http)::acquire);
    }

    /**
     * Supplies the internal asynchronous source boundary. Requests must return immediately;
     * completion supplies decoded pixels on any thread, with null indicating any terminal
     * failure, cancellation or interruption. Adapters must signal termination even on failure;
     * synchronous start exceptions are treated as failure. Interrupt status is left untouched.
     * Neither the adapter nor its completion protocol is exposed to artwork callers.
     */
    ShipArtworkCore(Path dataDirectory, GameData gameData, Collection<? extends Ship> initialRosterShips,
                    Function<String, InputStream> resources,
                    BiConsumer<String, Consumer<BufferedImage>> acquisition) {
        this(dataDirectory, gameData, initialRosterShips, resources, acquisition, Instant::now);
    }

    /** Supplies controllable time for remote freshness and retry decisions inside this lifetime. */
    ShipArtworkCore(Path dataDirectory, GameData gameData, Collection<? extends Ship> initialRosterShips,
                    Function<String, InputStream> resources,
                    BiConsumer<String, Consumer<BufferedImage>> acquisition, Supplier<Instant> now) {
        this(dataDirectory, gameData, initialRosterShips, resources, acquisition, now, Files::move);
    }

    /** Supplies the narrow archive-move boundary for installation and quarantine fault tests. */
    ShipArtworkCore(Path dataDirectory, GameData gameData, Collection<? extends Ship> initialRosterShips,
                    Function<String, InputStream> resources,
                    BiConsumer<String, Consumer<BufferedImage>> acquisition, Supplier<Instant> now,
                    AtomicFileReplacement.FileMover fileMover) {
        this(dataDirectory, gameData, initialRosterShips, resources, acquisition, now, fileMover,
                new ArtworkTiming());
    }

    /**
     * Supplies internal monotonic scheduling and bounded waiting without exposing them to UI callers.
     * Corrupt archives are quarantined before acquisition; failed quarantine disables persistence
     * for this lifetime while keeping immediate artwork and acquisition available.
     */
    ShipArtworkCore(Path dataDirectory, GameData gameData, Collection<? extends Ship> initialRosterShips,
                    Function<String, InputStream> resources,
                    BiConsumer<String, Consumer<BufferedImage>> acquisition, Supplier<Instant> now,
                    AtomicFileReplacement.FileMover fileMover, ArtworkTiming timing) {
        this(dataDirectory, gameData, initialRosterShips, resources, acquisition, now, fileMover,
                timing, List.of());
    }

    /**
     * Supplies explicit prioritized local {@code icons/} directories checked before classpath-bundled
     * Ship PNGs and remote acquisition, alongside {@code dataDirectory/icons}.
     */
    ShipArtworkCore(Path dataDirectory, GameData gameData, Collection<? extends Ship> initialRosterShips,
                    Function<String, InputStream> resources,
                    BiConsumer<String, Consumer<BufferedImage>> acquisition, Supplier<Instant> now,
                    AtomicFileReplacement.FileMover fileMover, ArtworkTiming timing,
                    List<Path> localIconDirectories) {
        this.timing = Objects.requireNonNull(timing, "timing");
        this.acquisition = Objects.requireNonNull(acquisition, "acquisition");
        this.now = Objects.requireNonNull(now, "now");
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(initialRosterShips, "initialRosterShips");
        Objects.requireNonNull(resources, "resources");
        List<Path> resolvedIconDirectories = resolveLocalIconDirectories(
                dataDirectory,
                Objects.requireNonNull(localIconDirectories, "localIconDirectories"));
        archive = new ShipArtworkArchive(dataDirectory, fileMover);
        canonicalShips.addAll(gameData.ships());
        // Validate the whole startup request before loading resources or prewarming anything.
        initialRosterShips.forEach(this::requireCanonical);
        composition = new ArtworkComposition(resources);
        try {
            ShipArtworkArchive.State state = archive.load();
            persisted.putAll(state.artwork());
            legacyStored.putAll(state.legacy());
            successfulAt.putAll(state.freshness());
            refreshDue.addAll(state.refreshDue());
        } catch (IOException failure) {
            // Corrupt derived state must not prevent immediate generic or bundled artwork.
            LOGGER.log(System.Logger.Level.WARNING, "Cannot load persisted Ship Artwork", failure);
            try {
                archive.quarantine();
            } catch (IOException quarantineFailure) {
                // Never let a later success or final flush overwrite unquarantined evidence.
                persistenceEnabled = false;
                LOGGER.log(System.Logger.Level.WARNING,
                        "Cannot quarantine corrupt Ship Artwork", quarantineFailure);
            }
        }
        Map<String, Ship> uniqueLegacyShips = LegacyArtworkMigration.uniqueShips(gameData);
        Set<ShipArtworkArchive.LegacyIdentity> allowedLegacy = new HashSet<>();
        uniqueLegacyShips.values().forEach(ship ->
                allowedLegacy.add(ShipArtworkArchive.LegacyIdentity.from(ship)));
        // A later GameData can remove a Ship or introduce a filename collision; stale pixels
        // must not survive in v2 when they no longer identify this lifetime's canonical Ship.
        if (legacyStored.keySet().removeIf(identity -> !allowedLegacy.contains(identity))) {
            archiveChanged = true;
            revision++;
        }
        LegacyArtworkMigration.Result migration = LegacyArtworkMigration.migrate(
                dataDirectory.resolve("icons.zip"), gameData, persisted.keySet(), legacyStored.keySet());
        migrationOutcome = migration.outcome();
        if (!migration.artwork().isEmpty()) {
            legacyStored.putAll(migration.artwork());
            archiveChanged = true;
            revision++;
        }
        uniqueLegacyShips.values().forEach(ship -> {
            BufferedImage pixels = legacyStored.get(ShipArtworkArchive.LegacyIdentity.from(ship));
            if (pixels != null) legacy.put(ship, pixels);
        });
        // Resolve every local icons/ file and optional classpath resource now: later lookup performs no I/O.
        List<Path> existingIconDirs = resolvedIconDirectories.stream()
                .filter(Files::isDirectory)
                .toList();
        Map<String, BufferedImage> decodedLocalSources = new HashMap<>();
        Set<String> missingLocalSources = new HashSet<>();
        for (Ship ship : gameData.ships()) {
            if (!existingIconDirs.isEmpty()) {
                BufferedImage localSource = loadLocalIcon(
                        ship.getIconName(), existingIconDirs, decodedLocalSources, missingLocalSources);
                if (localSource != null) {
                    localIcons.put(ship, composition.specific(ship, localSource));
                    continue;
                }
            }
            try (InputStream input = resources.apply(ship.getIconName())) {
                if (input != null) {
                    BufferedImage source = ImageIO.read(input);
                    if (source != null) {
                        bundled.put(ship, composition.specific(ship, source));
                    }
                }
            } catch (IOException failure) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "Cannot read optional Ship artwork: " + ship.getIconName(), failure);
            }
        }
        synchronized (this) {
            startupBaseline = new ShipArtworkArchive.State(persisted, legacyStored, successfulAt, refreshDue);
            // Synchronous adapters may finish before the next startup Ship has been queued.
            collectingStartup = true;
            initialRosterShips.forEach(this::requestSpecificIfNeeded);
            collectingStartup = false;
            saveCompletedStartup();
        }
    }

    /**
     * Opens a production headless artwork engine without touching any UI toolkit,
     * prewarming missing sources for the initial Roster asynchronously.
     *
     * @param dataDirectory      already resolved application data directory
     * @param gameData           canonical reference data for this lifetime
     * @param initialRosterShips canonical Ship types in the current Roster
     * @return headless artwork engine owned by the caller
     * @throws NullPointerException     if an argument or initial Ship is null
     * @throws IllegalArgumentException if an initial Ship is foreign to GameData
     * @throws IllegalStateException    if a required bundled composition resource is unavailable
     */
    static ShipArtworkCore open(Path dataDirectory, GameData gameData,
                                Collection<? extends Ship> initialRosterShips) {
        return open(dataDirectory, gameData, initialRosterShips, List.of());
    }

    /**
     * Opens a production headless artwork engine with explicit prioritized local
     * {@code icons/} directories checked before classpath resources and GitHub.
     *
     * @param dataDirectory        already resolved application data directory
     * @param gameData             canonical reference data for this lifetime
     * @param initialRosterShips   canonical Ship types in the current Roster
     * @param localIconDirectories prioritized local icon directories to check when present
     * @return headless artwork engine owned by the caller
     * @throws NullPointerException     if an argument, initial Ship, or icon directory is null
     * @throws IllegalArgumentException if an initial Ship is foreign to GameData
     * @throws IllegalStateException    if a required bundled composition resource is unavailable
     */
    static ShipArtworkCore open(Path dataDirectory, GameData gameData,
                                Collection<? extends Ship> initialRosterShips,
                                List<Path> localIconDirectories) {
        List<Path> validatedIconDirs = List.copyOf(Objects.requireNonNull(localIconDirectories, "localIconDirectories"));
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        try {
            ShipArtworkCore core = new ShipArtworkCore(dataDirectory, gameData, initialRosterShips,
                    ShipArtworkCore::resource, new GithubArtwork(http)::acquire, Instant::now,
                    Files::move, new ArtworkTiming(), validatedIconDirs);
            core.closeAcquisition = http::shutdownNow;
            return core;
        } catch (RuntimeException | Error failure) {
            http.shutdownNow();
            throw failure;
        }
    }

    /** Registers the presentation adapter callback notified when specific artwork pixels change. */
    synchronized void setPixelUpdateListener(PixelUpdateListener listener) {
        this.pixelUpdateListener = Objects.requireNonNull(listener, "listener");
    }

    /**
     * Returns generic 64-pixel artwork immediately without filesystem or network I/O.
     *
     * @throws NullPointerException     if the Ship is null
     * @throws IllegalArgumentException if the Ship is not canonical to this lifetime
     * @throws IllegalStateException    if this lifetime is closing or closed
     */
    synchronized BufferedImage genericArtwork(Ship ship) {
        requireCanonical(ship);
        requireOpen();
        return composition.generic(ship);
    }

    /**
     * Requests specific artwork if needed and returns the current best 64-pixel composition immediately.
     *
     * @throws NullPointerException     if the Ship is null
     * @throws IllegalArgumentException if the Ship is not canonical to this lifetime
     * @throws IllegalStateException    if this lifetime is closing or closed
     */
    synchronized BufferedImage specificArtwork(Ship ship) {
        requireCanonical(ship);
        requireOpen();
        requestSpecificIfNeeded(ship);
        return resolveSpecificPixels(ship);
    }

    /**
     * Returns the current best immediate 64-pixel specific composition without starting acquisition.
     * Presentation adapters use this before publishing a handle and then calling {@link #requestSpecific(Ship)}.
     *
     * @throws NullPointerException     if the Ship is null
     * @throws IllegalArgumentException if the Ship is not canonical to this lifetime
     * @throws IllegalStateException    if this lifetime is closing or closed
     */
    synchronized BufferedImage currentSpecificPixels(Ship ship) {
        requireCanonical(ship);
        requireOpen();
        return resolveSpecificPixels(ship);
    }

    /**
     * Requests remote acquisition for an unbundled canonical Ship when freshness and backoff permit.
     *
     * @throws NullPointerException     if the Ship is null
     * @throws IllegalArgumentException if the Ship is not canonical to this lifetime
     * @throws IllegalStateException    if this lifetime is closing or closed
     */
    synchronized void requestSpecific(Ship ship) {
        requireCanonical(ship);
        requireOpen();
        requestSpecificIfNeeded(ship);
    }

    /** Checks reference identity because an equal Ship from another GameData is still foreign. */
    void requireCanonical(Ship ship) {
        Objects.requireNonNull(ship, "ship");
        if (!canonicalShips.contains(ship)) {
            throw new IllegalArgumentException("Ship does not belong to this GameData: " + ship.getName());
        }
    }

    /** Rejects operations once shutdown has begun; caller holds this lifetime monitor. */
    void requireOpen() {
        if (closing || closed) {
            throw new IllegalStateException("Ship Artwork is closed");
        }
    }

    /**
     * Runs a UI-thread presentation update under this lifetime monitor only while open.
     * A queued UI dispatch cannot advance handles once shutdown has started.
     */
    synchronized void runIfOpen(Runnable action) {
        if (!closing && !closed) {
            action.run();
        }
    }

    /** Resolves the highest-precedence currently available 64-pixel specific image without I/O. */
    private BufferedImage resolveSpecificPixels(Ship ship) {
        BufferedImage local = localIcons.get(ship);
        if (local != null) {
            return local;
        }
        BufferedImage packaged = bundled.get(ship);
        if (packaged != null) {
            return packaged;
        }
        RemoteImage remote = acquired.get(ship.getIconName());
        if (remote != null) {
            return composition.specific(ship, remote.pixels());
        }
        ShipArtworkArchive.Identity identity = ShipArtworkArchive.Identity.from(ship);
        if (persisted.containsKey(identity)) {
            return persisted.get(identity);
        }
        if (legacy.containsKey(ship)) {
            return legacy.get(ship);
        }
        return composition.generic(ship);
    }

    /** Schedules remote acquisition for an unbundled, non-local canonical Ship; caller holds this monitor. */
    private void requestSpecificIfNeeded(Ship ship) {
        if (!hasLocalOrBundled(ship)) {
            request(ship.getIconName(), false, persisted.containsKey(ShipArtworkArchive.Identity.from(ship)));
        }
    }

    /** Returns whether this Ship already has an immediate local-directory or classpath-bundled source. */
    private boolean hasLocalOrBundled(Ship ship) {
        return localIcons.containsKey(ship) || bundled.containsKey(ship);
    }

    /**
     * Joins remote source work while keeping each canonical Ship's composition independent.
     * The caller must hold this lifetime's monitor to serialize demand with completion.
     */
    private void request(String name, boolean force, boolean hasVersionedArtwork) {
        Retry retry = retries.get(name);
        // A failed explicit refresh must remain retryable even if the prior success was recent.
        Instant success = successfulAt.get(name);
        if (!force && retry == null && !refreshDue.contains(name) && hasVersionedArtwork && success != null
                && now.get().isBefore(success.plus(Duration.ofDays(7)))) {
            return;
        }
        if (pending.containsKey(name)) {
            return;
        }
        if (!force && retry != null && now.get().isBefore(retry.dueAt())) {
            return;
        }
        pending.put(name, new Object());
        if (collectingStartup) startupPending.add(name);
        queued.addLast(name);
        drain();
    }

    /**
     * Starts at most three remote attempts while the caller holds this lifetime's monitor.
     * Synchronous callbacks must not recurse through the queue.
     */
    private void drain() {
        if (draining) {
            return;
        }
        draining = true;
        try {
            while (!closing && !closed && active < 3 && !queued.isEmpty()) {
                String name = queued.removeFirst();
                Object attempt = pending.get(name);
                active++;
                try {
                    acquisition.accept(name, source -> finish(name, attempt, source));
                } catch (RuntimeException failure) {
                    // Optional transport startup, including cancellation, cannot strand the queue.
                    finish(name, attempt, null);
                } catch (Error failure) {
                    // An offline enforcement error must escape, but cannot leave an active slot
                    // behind if an operator catches it and closes this lifetime.
                    if (pending.remove(name, attempt)) {
                        startupPending.remove(name);
                        active--;
                    }
                    throw failure;
                }
            }
        } finally {
            draining = false;
        }
    }

    /** Completes one source for all waiting presentations, ignoring repeated adapter callbacks. */
    private synchronized void finish(String name, Object attempt, BufferedImage source) {
        if (pending.get(name) != attempt) {
            return;
        }
        pending.remove(name);
        boolean startup = startupPending.remove(name);
        active--;
        try {
            // An interrupted adapter has not completed a usable acquisition, even if it supplies pixels.
            if (!closed && source != null && !Thread.currentThread().isInterrupted()) {
                Instant succeededAt = now.get();
                acquired.put(name, new RemoteImage(source));
                lastAttemptSucceeded.put(name, true);
                successfulAt.put(name, succeededAt);
                refreshDue.remove(name);
                retries.remove(name);
                // Persist every canonical presentation sharing this source so identity remains complete.
                Map<Ship, BufferedImage> composedByShip = new IdentityHashMap<>();
                Map<Ship, BufferedImage> changed = new IdentityHashMap<>();
                for (Ship ship : canonicalShips) {
                    if (ship.getIconName().equals(name)) {
                        ShipArtworkArchive.Identity identity = ShipArtworkArchive.Identity.from(ship);
                        BufferedImage composed = composition.specific(ship, source);
                        composedByShip.put(ship, composed);
                        if (!hasLocalOrBundled(ship)) {
                            BufferedImage previous = persisted.get(identity);
                            if (previous == null || !samePixels(previous, composed)) {
                                changed.put(ship, composed);
                            }
                        }
                    }
                }
                composedByShip.forEach((ship, composed) ->
                        persisted.put(ShipArtworkArchive.Identity.from(ship), composed));
                archiveChanged = true;
                revision++;
                if (startup) {
                    startupChanged = true;
                    deferredStartupSources.add(name);
                } else {
                    deferredStartupSources.remove(name);
                    long completedAt = timing.nanoTime();
                    if (firstUnsavedSuccess == null) firstUnsavedSuccess = completedAt;
                    scheduleSave(Math.min(Duration.ofSeconds(2).toNanos(),
                            Math.max(0, Duration.ofSeconds(30).toNanos() - (completedAt - firstUnsavedSuccess))));
                }
                // Notify the presentation adapter for every canonical Ship whose composed pixels changed.
                changed.forEach(pixelUpdateListener::onSpecificUpdated);
            } else if (!closed) {
                lastAttemptSucceeded.put(name, false);
                Retry previous = retries.get(name);
                int failures = previous == null ? 1 : Math.min(3, previous.failures() + 1);
                int minutes = switch (failures) {
                    case 1 -> 1;
                    case 2 -> 5;
                    default -> 30;
                };
                retries.put(name, new Retry(failures, now.get().plus(Duration.ofMinutes(minutes))));
                // Persist only launch-time eligibility; exponential failure state remains lifetime-local.
                if (successfulAt.containsKey(name)) {
                    refreshDue.add(name);
                    archiveChanged = true;
                    revision++;
                }
                LOGGER.log(System.Logger.Level.WARNING,
                        "Cannot acquire Ship artwork: " + name + "; retry available in " + minutes + " minute(s)");
            }
        } finally {
            // Every terminal outcome releases capacity even if composition fails.
            drain();
            saveCompletedStartup();
            notifyAll();
        }
    }

    /**
     * Requests operator refresh, bypassing freshness and backoff but still coalescing active work.
     * This internal tooling entry point validates all canonical Ships before scheduling anything;
     * it throws the same argument/lifetime exceptions as lookup and never refreshes bundled sources.
     *
     * @return distinct unbundled source names selected for the refresh
     */
    synchronized Set<String> refreshOnline(Collection<? extends Ship> ships) {
        Objects.requireNonNull(ships, "ships");
        ships.forEach(this::requireCanonical);
        requireOpen();
        Set<String> requested = new LinkedHashSet<>();
        ships.stream().filter(ship -> !bundled.containsKey(ship)).map(Ship::getIconName)
                .forEach(requested::add);
        requested.forEach(name -> request(name, true, false));
        return requested;
    }

    /**
     * Waits for every forced operator request to finish before the application's bounded close can
     * cancel it. A thread interruption ends the wait so the caller can close and report failure.
     *
     * @return distinct requested sources and successful timestamps from this lifetime
     * @throws InterruptedException if the operator interrupts the refresh
     */
    synchronized RefreshOutcome refreshOnlineAndAwait(Collection<? extends Ship> ships)
            throws InterruptedException {
        Set<String> requested = refreshOnline(ships);
        while (requested.stream().anyMatch(pending::containsKey)) {
            timing.awaitCompletion(this);
        }
        Map<String, Instant> completed = new HashMap<>();
        for (String source : requested) {
            if (Boolean.TRUE.equals(lastAttemptSucceeded.get(source))) {
                completed.put(source, successfulAt.get(source));
            }
        }
        return new RefreshOutcome(requested, completed);
    }

    /** Returns the read-only legacy migration decisions for operator tooling in this package. */
    synchronized LegacyArtworkMigration.Outcome migrationOutcome() {
        return migrationOutcome;
    }

    /** Returns the last archive installation failure after an operator-owned close. */
    synchronized IOException persistenceFailure() {
        return persistenceFailure;
    }

    /** Opens only packaged artwork; remote acquisition is handled separately. */
    static InputStream resource(String name) {
        return ShipArtworkCore.class.getResourceAsStream("/com/kor/admiralty/ui/resources/" + name);
    }

    /**
     * Deduplicates prioritized local icon directories while ensuring {@code dataDirectory/icons}
     * is always consulted when not already supplied explicitly.
     */
    private static List<Path> resolveLocalIconDirectories(Path dataDirectory, List<Path> configuredDirectories) {
        Set<Path> seenNormalized = new HashSet<>();
        List<Path> ordered = new ArrayList<>(configuredDirectories.size() + 1);
        for (Path dir : configuredDirectories) {
            Path nonNullDir = Objects.requireNonNull(dir, "localIconDirectory");
            Path normalized = nonNullDir.toAbsolutePath().normalize();
            if (seenNormalized.add(normalized)) {
                ordered.add(normalized);
            }
        }
        Path dataIcons = dataDirectory.resolve(ICONS_DIRECTORY_NAME).toAbsolutePath().normalize();
        if (seenNormalized.add(dataIcons)) {
            ordered.add(dataIcons);
        }
        return List.copyOf(ordered);
    }

    /**
     * Loads and decodes one Ship image from the first prioritized local {@code icons/} directory
     * containing a valid readable image file, caching results across Ships that share a filename.
     */
    private static BufferedImage loadLocalIcon(
            String iconName,
            List<Path> iconDirectories,
            Map<String, BufferedImage> decodedSources,
            Set<String> missingSources) {
        if (!isSafeIconFilename(iconName) || missingSources.contains(iconName)) {
            return null;
        }
        BufferedImage cached = decodedSources.get(iconName);
        if (cached != null) {
            return cached;
        }
        for (Path directory : iconDirectories) {
            Path normalizedDir = directory.normalize();
            Path candidate = normalizedDir.resolve(iconName).normalize();
            if (!normalizedDir.equals(candidate.getParent()) || !Files.isRegularFile(candidate)) {
                continue;
            }
            try {
                long size = Files.size(candidate);
                if (size <= 0 || size > MAX_LOCAL_ICON_BYTES) {
                    LOGGER.log(System.Logger.Level.WARNING,
                            "Ignoring local Ship artwork with invalid size (" + size + " bytes): " + candidate);
                    continue;
                }
                BufferedImage decoded = decodeLocalImage(candidate);
                if (decoded != null) {
                    decodedSources.put(iconName, decoded);
                    return decoded;
                }
                LOGGER.log(System.Logger.Level.WARNING,
                        "Cannot decode local Ship artwork: " + candidate);
            } catch (IOException | RuntimeException failure) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "Cannot read local Ship artwork: " + candidate, failure);
            }
        }
        missingSources.add(iconName);
        return null;
    }

    /** Rejects path traversal or separator characters before resolving against local icon directories. */
    private static boolean isSafeIconFilename(String iconName) {
        return iconName != null
                && !iconName.isBlank()
                && !iconName.contains("/")
                && !iconName.contains("\\")
                && !iconName.contains("..")
                && iconName.indexOf('\0') < 0;
    }

    /**
     * Decodes a local Ship image file while validating dimensions before allocating pixels,
     * tolerating harmless trailing bytes present in legacy STO icon exports.
     */
    private static BufferedImage decodeLocalImage(Path file) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(file.toFile())) {
            if (input == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0
                        || width > MAX_LOCAL_ICON_DIMENSION || height > MAX_LOCAL_ICON_DIMENSION) {
                    throw new IOException("Invalid local artwork dimensions: " + width + "x" + height);
                }
                BufferedImage image = reader.read(0);
                if (image == null || image.getWidth() != width || image.getHeight() != height) {
                    return null;
                }
                return image;
            } finally {
                reader.dispose();
            }
        }
    }

    /** Compares two composed ARGB buffers for pixel-for-pixel equality. */
    private static boolean samePixels(BufferedImage first, BufferedImage second) {
        int width = first.getWidth();
        int height = first.getHeight();
        return width == second.getWidth()
                && height == second.getHeight()
                && Arrays.equals(
                        first.getRGB(0, 0, width, height, null, 0, width),
                        second.getRGB(0, 0, width, height, null, 0, width));
    }

    /** Schedules one background save after every startup source has reached a terminal outcome. */
    private void saveCompletedStartup() {
        if (!collectingStartup && startupPending.isEmpty()) {
            startupBaseline = null;
            deferredStartupSources.clear();
            if (startupChanged) {
                startupChanged = false;
                archiveChanged = true;
                revision++;
                scheduleSave(0);
            }
        }
    }

    /**
     * Keeps incomplete startup results visible in memory but out of on-demand installations.
     * Restoring the launch baseline also keeps prior pixels and their freshness paired until batch commit.
     * The caller holds the lifetime monitor; shutdown deliberately includes every completed result.
     */
    private ShipArtworkArchive.State persistenceSnapshot() {
        if (closed || startupBaseline == null || deferredStartupSources.isEmpty()) {
            return new ShipArtworkArchive.State(persisted, legacyStored, successfulAt, refreshDue);
        }
        var artwork = new HashMap<>(persisted);
        var freshness = new HashMap<>(successfulAt);
        var due = new HashSet<>(refreshDue);
        artwork.keySet().removeIf(identity -> deferredStartupSources.contains(identity.sourceImage()));
        startupBaseline.artwork().forEach((identity, pixels) -> {
            if (deferredStartupSources.contains(identity.sourceImage())) artwork.put(identity, pixels);
        });
        for (String name : deferredStartupSources) {
            freshness.remove(name);
            if (startupBaseline.freshness().containsKey(name)) {
                freshness.put(name, startupBaseline.freshness().get(name));
            }
            due.remove(name);
            if (startupBaseline.refreshDue().contains(name)) due.add(name);
        }
        return new ShipArtworkArchive.State(artwork, legacyStored, freshness, due);
    }

    /** Replaces a pending deadline; stale callbacks cannot overwrite a newer scheduling decision. */
    private void scheduleSave(long delayNanos) {
        if (closing || closed) return;
        if (cancelSave != null) cancelSave.run();
        long ticket = ++saveTicket;
        cancelSave = timing.schedule(() -> flush(ticket), delayNanos);
    }

    /**
     * Serializes complete archive installations, copying state under the lifetime monitor only.
     * A success during disk I/O remains dirty and is saved by its own timer or final close.
     */
    private void flush(long ticket) {
        synchronized (writer) {
            ShipArtworkArchive.State snapshot;
            long savedRevision;
            boolean omittedStartup;
            synchronized (this) {
                if (!persistenceEnabled || !archiveChanged || (ticket != 0 && (closed || ticket != saveTicket))) return;
                snapshot = persistenceSnapshot();
                omittedStartup = !closed && !deferredStartupSources.isEmpty();
                savedRevision = revision;
                firstUnsavedSuccess = null;
            }
            try {
                archive.save(snapshot);
                synchronized (this) {
                    // Close can change snapshot eligibility during I/O; use what this write actually included.
                    if (revision == savedRevision) archiveChanged = omittedStartup;
                    persistenceFailure = null;
                }
            } catch (IOException failure) {
                synchronized (this) {
                    persistenceFailure = failure;
                }
                // Optional derived persistence failure must not endanger application shutdown.
                LOGGER.log(System.Logger.Level.WARNING, "Cannot persist Ship Artwork", failure);
            }
        }
    }

    /**
     * Rejects demand, gives active acquisition at most two seconds, then cancels and flushes.
     * Concurrent closes share one shutdown; interruption skips further waiting and is preserved.
     * Disk installation is serialized separately so callbacks can complete during the grace period.
     */
    @Override
    public void close() {
        synchronized (shutdown) {
            synchronized (this) {
                if (closed) return;
                closing = true;
                if (cancelSave != null) cancelSave.run();
                ++saveTicket;
                long began = timing.nanoTime();
                long grace = Duration.ofSeconds(2).toNanos();
                while (active > 0) {
                    long remaining = grace - (timing.nanoTime() - began);
                    if (remaining <= 0) break;
                    try {
                        timing.await(this, remaining);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                // Freeze completion before cancelling transport, whose cancellation may call back inline.
                closed = true;
                // A cancelled explicit refresh can have recent last-known-good pixels; keep it due.
                for (String name : pending.keySet()) {
                    if (successfulAt.containsKey(name)) {
                        refreshDue.add(name);
                        archiveChanged = true;
                        revision++;
                    }
                }
                queued.clear();
                pending.clear();
            }
            closeAcquisition.run();
            flush(0);
            timing.close();
        }
    }
}
