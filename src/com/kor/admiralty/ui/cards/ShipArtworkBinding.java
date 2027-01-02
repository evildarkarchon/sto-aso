/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.Objects;

/**
 * Centralizes logical 64x64 {@link ImageView} artwork binding for card views and
 * pooled list cells. Rebinds {@code imageView.imageProperty()} only when the
 * {@code (Ship, Presentation)} pair changes by identity, and always unbinds and
 * clears the image on empty, null, clear, or dispose transitions.
 */
final class ShipArtworkBinding {

    static final double LOGICAL_ARTWORK_SIZE = 64.0;
    private static final double ARTWORK_FRAME_SIZE = 70.0;

    private final ShipArtwork artwork;
    private final ImageView imageView;
    private final StackPane frame;
    private Ship boundShip;
    private ShipArtwork.Presentation boundPresentation;

    /**
     * Allocates one logical 64x64 {@link ImageView} inside an Always-Dark artwork frame.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @throws NullPointerException if {@code artwork} is null
     */
    ShipArtworkBinding(ShipArtwork artwork) {
        this.artwork = Objects.requireNonNull(artwork, "artwork");
        this.imageView = new ImageView();
        this.imageView.setFitWidth(LOGICAL_ARTWORK_SIZE);
        this.imageView.setFitHeight(LOGICAL_ARTWORK_SIZE);
        this.imageView.setPreserveRatio(true);
        this.imageView.setSmooth(true);

        this.frame = new StackPane(this.imageView);
        this.frame.getStyleClass().add("aso-artwork-frame");
        this.frame.setMinSize(ARTWORK_FRAME_SIZE, ARTWORK_FRAME_SIZE);
        this.frame.setPrefSize(ARTWORK_FRAME_SIZE, ARTWORK_FRAME_SIZE);
        this.frame.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
    }

    /** Returns the framed 64x64 artwork container node. */
    StackPane frame() {
        return frame;
    }

    /** Returns the managed logical 64x64 {@link ImageView}. */
    ImageView imageView() {
        return imageView;
    }

    /**
     * Binds the managed {@link ImageView} to {@code (ship, presentation)}, skipping
     * redundant rebinding when the exact identity pair is already active. Passing a
     * {@code null} {@code ship} delegates to {@link #clear()}.
     *
     * @param ship         canonical Ship, or {@code null} to unbind and clear
     * @param presentation explicit generic or specific presentation
     */
    void bind(Ship ship, ShipArtwork.Presentation presentation) {
        if (ship == null) {
            clear();
            return;
        }
        Objects.requireNonNull(presentation, "presentation");
        if (boundShip == ship && boundPresentation == presentation) {
            return;
        }
        imageView.imageProperty().unbind();
        imageView.imageProperty().bind(artwork.forShip(ship, presentation));
        boundShip = ship;
        boundPresentation = presentation;
    }

    /**
     * Unbinds {@code imageView.imageProperty()} and clears the displayed image.
     */
    void clear() {
        imageView.imageProperty().unbind();
        imageView.setImage(null);
        boundShip = null;
        boundPresentation = null;
    }
}
