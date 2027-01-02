/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.io.GameData;

import javax.swing.ImageIcon;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Collection;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/** Swing Ship Artwork presentation facade delegating headless composition, caching, and acquisition to ShipArtworkCore. */
public final class ShipArtwork implements AutoCloseable {
    /** Explicit card presentation; generic artwork never requests a Ship-specific source. */
    public enum Presentation { GENERIC, SPECIFIC }

    private final ShipArtworkCore core;
    private final Map<Ship, EnumMap<Presentation, ArtworkHandle>> handles = new IdentityHashMap<>();

    /** Wraps one headless core lifetime with live Swing handle delivery. */
    ShipArtwork(ShipArtworkCore core) {
        this.core = Objects.requireNonNull(core, "core");
        this.core.setPixelUpdateListener(this::onSpecificUpdated);
    }

    /**
     * Opens immediate artwork before Swing views are constructed, acquiring missing sources asynchronously.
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
        return new ShipArtwork(ShipArtworkCore.open(dataDirectory, gameData, initialRosterShips));
    }

    /**
     * Returns stable 64-pixel artwork immediately, without filesystem or network I/O.
     * Safe on any thread, including Swing's event thread. Previously returned handles remain
     * paintable after close, but the closed lifetime no longer accepts lookups.
     *
     * @throws NullPointerException     if either argument is null
     * @throws IllegalArgumentException if the Ship is not canonical to this lifetime
     * @throws IllegalStateException    if this lifetime is closed
     */
    public ImageIcon forShip(Ship ship, Presentation presentation) {
        synchronized (core) {
            core.requireCanonical(ship);
            Objects.requireNonNull(presentation, "presentation");
            core.requireOpen();
            var presentations = handles.computeIfAbsent(ship, ignored -> new EnumMap<>(Presentation.class));
            ArtworkHandle handle = presentations.get(presentation);
            if (handle == null) {
                BufferedImage pixels = presentation == Presentation.SPECIFIC
                        ? core.currentSpecificPixels(ship)
                        : core.genericArtwork(ship);
                handle = new ArtworkHandle(pixels);
                // Publish the stable identity before an adapter is allowed to complete synchronously.
                presentations.put(presentation, handle);
            }
            if (presentation == Presentation.SPECIFIC) {
                core.requestSpecific(ship);
            }
            return handle;
        }
    }

    /** Publishes newly composed pixels on the EDT while this lifetime remains open. */
    private void onSpecificUpdated(Ship ship, BufferedImage pixels) {
        var presentations = handles.get(ship);
        ArtworkHandle handle = presentations == null ? null : presentations.get(Presentation.SPECIFIC);
        if (handle != null) {
            SwingUtilities.invokeLater(() -> core.runIfOpen(() -> handle.replace(pixels)));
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
