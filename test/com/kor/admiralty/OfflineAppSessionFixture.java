/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty;

import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.io.AdmiralsStore;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Test-only factory constructing real {@link AppSession} instances backed by
 * offline {@link ShipArtwork} so visual and native verification harnesses never
 * trigger remote GitHub requests.
 */
public final class OfflineAppSessionFixture {

    private OfflineAppSessionFixture() {
    }

    /**
     * Opens an offline {@link AppSession} over {@code dataDirectory} with the
     * supplied {@code gameData} and {@code admirals}, keeping Ship Artwork
     * strictly offline inside {@code artworkDirectory}.
     *
     * @param dataDirectory    isolated data directory for preferences/admirals
     * @param artworkDirectory isolated artwork directory for offline Icon Cache
     * @param gameData         loaded reference GameData
     * @param admirals         populated Admirals container
     * @return opened offline application session
     */
    public static AppSession open(
            Path dataDirectory,
            Path artworkDirectory,
            GameData gameData,
            Admirals admirals) {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(artworkDirectory, "artworkDirectory");
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(admirals, "admirals");
        ShipArtwork artwork = ShipArtworkTestFixture.offline(
                artworkDirectory,
                gameData,
                admirals.getCurrentRosterShipTypes());
        try {
            return new AppSession(dataDirectory, gameData, admirals, new AdmiralsStore(), artwork);
        } catch (AdmiralsStoreException cause) {
            artwork.close();
            throw new IllegalStateException("Unable to initialize AdmiralsStore for offline fixture", cause);
        }
    }
}
