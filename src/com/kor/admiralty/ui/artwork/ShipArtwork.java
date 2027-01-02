/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.io.GameData;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.scene.image.Image;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Collection;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * JavaFX Ship Artwork presentation facade delegating headless composition,
 * caching, migration, and acquisition to {@link ShipArtworkCore} (ADR-0008).
 */
public final class ShipArtwork implements AutoCloseable {
    /**
     * Explicit card presentation:
     * <ul>
     *   <li>{@link #GENERIC} always returns canonical generic artwork and never initiates network work.</li>
     *   <li>{@link #LOCAL_SPECIFIC} returns Ship-specific artwork whenever locally available
     *       (accompanying {@code icons/} directory, classpath-bundled PNGs, or cached artwork)
     *       with generic fallback, and never initiates network work.</li>
     *   <li>{@link #SPECIFIC} returns Ship-specific artwork from local sources first and
     *       asynchronously acquires missing or stale non-local artwork from GitHub.</li>
     * </ul>
     */
    public enum Presentation { GENERIC, LOCAL_SPECIFIC, SPECIFIC }

    private final ShipArtworkCore core;
    private final Map<Ship, EnumMap<Presentation, FxArtworkHandle>> handles = new IdentityHashMap<>();

    /** Wraps one headless core lifetime with lazy JavaFX handle delivery. */
    ShipArtwork(ShipArtworkCore core) {
        this.core = Objects.requireNonNull(core, "core");
        this.core.setPixelUpdateListener(this::onSpecificUpdated);
    }

    /**
     * Opens immediate artwork before JavaFX views are constructed, prewarming missing
     * sources asynchronously without initializing the JavaFX toolkit.
     *
     * @param dataDirectory      already resolved application data directory
     * @param gameData           canonical reference data for this lifetime
     * @param initialRosterShips canonical Ship types in the current Roster
     * @return application-owned artwork
     * @throws NullPointerException     if an argument or initial Ship is null
     * @throws IllegalArgumentException if an initial Ship is foreign to GameData
     * @throws IllegalStateException    if a required bundled composition resource is unavailable
     */
    public static ShipArtwork open(Path dataDirectory, GameData gameData,
                                   Collection<? extends Ship> initialRosterShips) {
        return open(dataDirectory, gameData, initialRosterShips, List.of());
    }

    /**
     * Opens immediate artwork before JavaFX views are constructed, checking the supplied
     * prioritized local {@code icons/} directories (plus {@code dataDirectory/icons}) before
     * classpath resources and GitHub, and prewarming remaining missing Roster sources
     * asynchronously without initializing the JavaFX toolkit.
     *
     * @param dataDirectory        already resolved application data directory
     * @param gameData             canonical reference data for this lifetime
     * @param initialRosterShips   canonical Ship types in the current Roster
     * @param localIconDirectories prioritized local icon directories to check when present
     * @return application-owned artwork
     * @throws NullPointerException     if an argument, initial Ship, or icon directory is null
     * @throws IllegalArgumentException if an initial Ship is foreign to GameData
     * @throws IllegalStateException    if a required bundled composition resource is unavailable
     */
    public static ShipArtwork open(Path dataDirectory, GameData gameData,
                                   Collection<? extends Ship> initialRosterShips,
                                   List<Path> localIconDirectories) {
        return new ShipArtwork(ShipArtworkCore.open(
                dataDirectory, gameData, initialRosterShips, localIconDirectories));
    }

    /**
     * Returns one stable read-only 64-pixel {@link Image} property immediately, without
     * filesystem or network I/O. Validates arguments and closed/closing state before
     * checking the JavaFX Application Thread so post-close headless checks stay FX-free.
     * Previously returned properties retain their last renderable image after {@link #close()}.
     *
     * @param ship         canonical Ship for this lifetime
     * @param presentation explicit generic, local-only specific, or specific presentation
     * @return stable read-only JavaFX image property
     * @throws NullPointerException     if either argument is null
     * @throws IllegalArgumentException if the Ship is not canonical to this lifetime
     * @throws IllegalStateException    if this lifetime is closing/closed or called off the FX Application Thread
     */
    public ReadOnlyObjectProperty<Image> forShip(Ship ship, Presentation presentation) {
        synchronized (core) {
            core.requireCanonical(ship);
            Objects.requireNonNull(presentation, "presentation");
            core.requireOpen();
            if (!Platform.isFxApplicationThread()) {
                throw new IllegalStateException("Ship Artwork lookup requires the JavaFX Application Thread");
            }
            var presentations = handles.computeIfAbsent(ship, ignored -> new EnumMap<>(Presentation.class));
            FxArtworkHandle handle = presentations.get(presentation);
            if (handle == null) {
                BufferedImage pixels = presentation == Presentation.GENERIC
                        ? core.genericArtwork(ship)
                        : core.currentSpecificPixels(ship);
                handle = new FxArtworkHandle(pixels);
                // Publish the stable identity before an adapter is allowed to complete synchronously.
                presentations.put(presentation, handle);
            }
            if (presentation == Presentation.SPECIFIC) {
                core.requestSpecific(ship);
            }
            return handle.readOnlyProperty();
        }
    }

    /**
     * Converts newly composed specific pixels off the FX thread, deduplicates unchanged
     * pixels before scheduling, and publishes on the FX Application Thread while open
     * for both {@link Presentation#SPECIFIC} and {@link Presentation#LOCAL_SPECIFIC} handles.
     */
    private void onSpecificUpdated(Ship ship, BufferedImage pixels) {
        var presentations = handles.get(ship);
        if (presentations == null) {
            return;
        }
        notifyHandle(presentations.get(Presentation.SPECIFIC), pixels);
        notifyHandle(presentations.get(Presentation.LOCAL_SPECIFIC), pixels);
    }

    private void notifyHandle(FxArtworkHandle handle, BufferedImage pixels) {
        if (handle == null) {
            return;
        }
        int width = pixels.getWidth();
        int height = pixels.getHeight();
        int[] premultiplied = handle.prepareUpdate(pixels);
        if (premultiplied == null) {
            return;
        }
        try {
            Platform.runLater(() -> core.runIfOpen(() -> handle.publish(width, height, premultiplied)));
        } catch (IllegalStateException ignored) {
            // Ignore late background updates if the JavaFX toolkit has already exited.
        }
    }

    /**
     * Rejects demand, gives active acquisition at most two seconds, then cancels and flushes.
     * Concurrent closes share one shutdown; interruption skips further waiting and is preserved.
     */
    @Override
    public void close() {
        core.close();
    }
}
