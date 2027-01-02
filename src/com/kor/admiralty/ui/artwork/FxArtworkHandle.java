/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.image.Image;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

import java.awt.image.BufferedImage;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Objects;

/**
 * Package-private JavaFX handle holder for one Ship Artwork presentation (ADR-0008).
 * Keeping JavaFX property and {@link PixelBuffer} state isolated here ensures
 * headless {@link ShipArtwork#open} prewarming never eagerly loads JavaFX image
 * classes or initializes the toolkit.
 */
final class FxArtworkHandle {

    private final ReadOnlyObjectWrapper<Image> property;
    private int[] lastScheduledArgb;

    /**
     * Creates one read-only JavaFX artwork property initialized from private composed pixels.
     * Must be called on the JavaFX Application Thread while the owning core monitor is held.
     */
    FxArtworkHandle(BufferedImage initialPixels) {
        Objects.requireNonNull(initialPixels, "initialPixels");
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Artwork handle creation requires the JavaFX Application Thread");
        }
        int width = initialPixels.getWidth();
        int height = initialPixels.getHeight();
        int[] argb = extractArgb(initialPixels);
        int[] premultiplied = premultiplyArgb(argb);
        this.lastScheduledArgb = argb;
        this.property = new ReadOnlyObjectWrapper<>(toReadOnlyImage(width, height, premultiplied));
    }

    /** Returns the read-only property view without exposing the writable wrapper. */
    ReadOnlyObjectProperty<Image> readOnlyProperty() {
        return property.getReadOnlyProperty();
    }

    /**
     * Extracts ARGB pixels and premultiplies them off the FX Application Thread.
     * Returns {@code null} when the incoming pixels match the last scheduled pixels,
     * allowing the caller to skip {@link Platform#runLater(Runnable)} entirely.
     * Caller holds the owning core monitor.
     */
    int[] prepareUpdate(BufferedImage pixels) {
        Objects.requireNonNull(pixels, "pixels");
        int[] argb = extractArgb(pixels);
        if (Arrays.equals(argb, lastScheduledArgb)) {
            return null;
        }
        lastScheduledArgb = argb;
        return premultiplyArgb(argb);
    }

    /**
     * Wraps precomputed premultiplied pixels in a read-only {@link PixelBuffer}-backed
     * {@link WritableImage} and updates the property on the JavaFX Application Thread.
     */
    void publish(int width, int height, int[] premultipliedArgb) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Artwork publication requires the JavaFX Application Thread");
        }
        property.set(toReadOnlyImage(width, height, premultipliedArgb));
    }

    /** Extracts straight {@code INT_ARGB} pixels off the FX Application Thread. */
    static int[] extractArgb(BufferedImage source) {
        Objects.requireNonNull(source, "source");
        int width = source.getWidth();
        int height = source.getHeight();
        return source.getRGB(0, 0, width, height, null, 0, width);
    }

    /**
     * Premultiplies straight {@code INT_ARGB} into {@code INT_ARGB_PRE} off the FX thread.
     * Opaque pixels ({@code a == 0xFF}) are preserved bit-exact; transparent pixels
     * ({@code a == 0}) normalize to {@code 0}.
     */
    static int[] premultiplyArgb(int[] argb) {
        Objects.requireNonNull(argb, "argb");
        int[] premultiplied = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int pixel = argb[i];
            int a = (pixel >>> 24) & 0xFF;
            if (a == 0xFF) {
                premultiplied[i] = pixel;
            } else if (a == 0) {
                premultiplied[i] = 0;
            } else {
                int r = (((pixel >>> 16) & 0xFF) * a + 127) / 255;
                int g = (((pixel >>> 8) & 0xFF) * a + 127) / 255;
                int b = ((pixel & 0xFF) * a + 127) / 255;
                premultiplied[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return premultiplied;
    }

    /**
     * Creates a {@link WritableImage} backed by a private {@link PixelBuffer} whose
     * reference is immediately discarded so {@code getPixelWriter()} throws
     * {@link UnsupportedOperationException}.
     */
    static Image toReadOnlyImage(int width, int height, int[] premultipliedArgb) {
        PixelBuffer<IntBuffer> buffer = new PixelBuffer<>(
                width,
                height,
                IntBuffer.wrap(premultipliedArgb),
                PixelFormat.getIntArgbPreInstance());
        return new WritableImage(buffer);
    }
}
