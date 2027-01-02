/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.resources;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lazy JavaFX {@link Image} accessors for retained application and STO stat
 * bitmap assets. Class initialization performs no {@link Image} decoding or
 * toolkit initialization.
 */
public final class UiImages {

    private static final String FILE_APP_ICON = "aso.png";
    private static final String FILE_ENG = "eng.png";
    private static final String FILE_TAC = "tac.png";
    private static final String FILE_SCI = "sci.png";

    private static final Map<String, Image> CACHE = new ConcurrentHashMap<>();

    private UiImages() {
    }

    /**
     * Lazily loads and returns the bundled ASO application icon image ({@code aso.png}).
     *
     * @return cached JavaFX image
     */
    public static Image appImage() {
        return load(FILE_APP_ICON);
    }

    /**
     * Lazily loads and returns the STO Engineering stat bitmap ({@code eng.png}).
     *
     * @return cached JavaFX image
     */
    public static Image engImage() {
        return load(FILE_ENG);
    }

    /**
     * Lazily loads and returns the STO Tactical stat bitmap ({@code tac.png}).
     *
     * @return cached JavaFX image
     */
    public static Image tacImage() {
        return load(FILE_TAC);
    }

    /**
     * Lazily loads and returns the STO Science stat bitmap ({@code sci.png}).
     *
     * @return cached JavaFX image
     */
    public static Image sciImage() {
        return load(FILE_SCI);
    }

    /**
     * Lazily loads and returns one STO stat bitmap by canonical key
     * ({@code "eng"}, {@code "tac"}, or {@code "sci"}, case-insensitive).
     *
     * @param statName stat identifier
     * @return cached JavaFX image
     * @throws NullPointerException     if {@code statName} is null
     * @throws IllegalArgumentException if {@code statName} is unrecognized
     */
    public static Image statImage(String statName) {
        Objects.requireNonNull(statName, "statName");
        return switch (statName.toLowerCase(Locale.ROOT)) {
            case "eng" -> engImage();
            case "tac" -> tacImage();
            case "sci" -> sciImage();
            default -> throw new IllegalArgumentException("Unknown STO stat icon: " + statName);
        };
    }

    /**
     * Creates a sized {@link ImageView} for the bundled ASO application icon.
     *
     * @param size positive finite target span in logical pixels
     * @return configured {@link ImageView}
     * @throws IllegalArgumentException if {@code size} is not finite and positive
     */
    public static ImageView appIcon(double size) {
        return sizedView(appImage(), size);
    }

    /**
     * Creates a sized {@link ImageView} for one STO stat bitmap.
     *
     * @param statName stat identifier ({@code "eng"}, {@code "tac"}, or {@code "sci"})
     * @param size     positive finite target span in logical pixels
     * @return configured {@link ImageView}
     * @throws NullPointerException     if {@code statName} is null
     * @throws IllegalArgumentException if {@code statName} is unrecognized or {@code size} is invalid
     */
    public static ImageView statIcon(String statName, double size) {
        return sizedView(statImage(statName), size);
    }

    private static ImageView sizedView(Image image, double size) {
        if (!Double.isFinite(size) || size <= 0) {
            throw new IllegalArgumentException("Icon size must be finite and positive: " + size);
        }
        ImageView view = new ImageView(image);
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        return view;
    }

    private static Image load(String filename) {
        return CACHE.computeIfAbsent(filename, UiImages::readImage);
    }

    private static Image readImage(String filename) {
        try (InputStream stream = UiImages.class.getResourceAsStream(filename)) {
            if (stream == null) {
                throw new IllegalStateException("Missing UI image resource: " + filename);
            }
            Image image = new Image(stream);
            if (image.isError()) {
                throw new IllegalStateException("Unreadable UI image resource: " + filename, image.getException());
            }
            return image;
        } catch (IOException cause) {
            throw new IllegalStateException("Failed to load UI image resource: " + filename, cause);
        }
    }
}
