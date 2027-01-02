/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import atlantafx.base.theme.Styles;
import atlantafx.base.theme.ThemeManager;
import atlantafx.decorations.Decoration;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.Strings;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.net.URL;
import java.util.Locale;
import java.util.Objects;

/**
 * Coordinates AtlantaFX 3.0.0 ({@link PrimerLight}/{@link PrimerDark}),
 * {@code fluent-overrides.css}, {@link Scene.Preferences#setColorScheme(ColorScheme)},
 * live OS accent tracking with WCAG contrast guarding and Fluent blue fallback,
 * Linux CSD decoration stylesheets, reduced motion queries, and clean platform
 * listener disposal (ADR-0004, #127).
 */
final class FluentThemeController {

    private static final Color FLUENT_BLUE_LIGHT = Color.web("#0067C0");
    private static final Color FLUENT_BLUE_DARK = Color.web("#60CDFF");
    private static final Color LIGHT_SURFACE = Color.web("#FFFFFF");
    private static final Color DARK_SURFACE = Color.web("#2B2B2B");
    private static final double MIN_ACCENT_CONTRAST = 3.2;
    private static final double ADJUSTED_ACCENT_CONTRAST = 3.5;
    private static final double MIN_WHITE_ON_ACCENT_CONTRAST = 3.5;
    private static final double MIN_ADJUSTABLE_SATURATION = 0.05;

    private final Scene scene;
    private final boolean linuxCsdActive;
    private final PlatformPreferences platformPreferences;
    private final String overridesCssUrl;
    private final ChangeListener<ColorScheme> colorSchemeListener = (obs, oldVal, newVal) -> handleColorSchemeChange();
    private final ChangeListener<Color> accentColorListener = (obs, oldVal, newVal) -> handleAccentColorChange();

    private ThemeMode themeMode;
    private String dynamicAccentStylesheet;
    private String currentDecorationStylesheet;
    private boolean disposed;

    /**
     * Attaches Fluent theme management to {@code scene} using live
     * {@link Platform#getPreferences()}.
     *
     * @param scene          target JavaFX scene
     * @param initialMode    initial persisted or default theme mode
     * @param linuxCsdActive {@code true} when Linux {@code HeaderButtonGroup} CSD chrome is active
     */
    FluentThemeController(Scene scene, ThemeMode initialMode, boolean linuxCsdActive) {
        this(scene, initialMode, linuxCsdActive, PlatformPreferences.platform());
    }

    /**
     * Package-private constructor injecting platform preference properties for
     * deterministic Headless Glass tests.
     */
    FluentThemeController(
            Scene scene,
            ThemeMode initialMode,
            boolean linuxCsdActive,
            PlatformPreferences platformPreferences) {
        FxThread.requireApplicationThread("construct FluentThemeController");
        this.scene = Objects.requireNonNull(scene, "scene");
        this.themeMode = Objects.requireNonNull(initialMode, "initialMode");
        this.linuxCsdActive = linuxCsdActive;
        this.platformPreferences = Objects.requireNonNull(platformPreferences, "platformPreferences");

        URL overridesResource = Objects.requireNonNull(
                Strings.class.getResource("fluent-overrides.css"),
                "fluent-overrides.css missing");
        this.overridesCssUrl = overridesResource.toExternalForm();
        if (!scene.getStylesheets().contains(overridesCssUrl)) {
            scene.getStylesheets().add(overridesCssUrl);
        }

        platformPreferences.colorSchemeProperty().addListener(colorSchemeListener);
        platformPreferences.accentColorProperty().addListener(accentColorListener);

        applyAll();
    }

    /** Returns the currently configured {@link ThemeMode}. */
    ThemeMode themeMode() {
        return themeMode;
    }

    /**
     * Updates the active {@link ThemeMode} and immediately reapplies scene
     * preferences, AtlantaFX theme, root classes, optional Linux CSD stylesheet,
     * and dynamic accent tokens.
     *
     * @param mode non-null replacement theme mode
     */
    void setThemeMode(ThemeMode mode) {
        FxThread.requireApplicationThread("set theme mode");
        Objects.requireNonNull(mode, "mode");
        if (disposed) {
            return;
        }
        this.themeMode = mode;
        applyAll();
    }

    /** Reports whether the effective resolved polarity is Dark. */
    boolean isEffectiveDark() {
        return switch (themeMode) {
            case LIGHT -> false;
            case DARK -> true;
            case SYSTEM -> platformPreferences.colorSchemeProperty().get() == ColorScheme.DARK;
        };
    }

    /** Reports whether the host OS requests reduced UI motion. */
    boolean isReducedMotion() {
        return platformPreferences.isReducedMotion();
    }

    /**
     * Propagates stylesheets, root polarity class, and JavaFX 27
     * {@link Scene.Preferences} color scheme from {@code owner} to a modal dialog
     * {@code targetScene} so modal chrome matches the active shell theme.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    static void propagateTheme(Window owner, Scene targetScene) {
        FxThread.requireApplicationThread("propagate theme");
        Objects.requireNonNull(targetScene, "targetScene");
        if (owner != null && owner.getScene() != null) {
            Scene ownerScene = owner.getScene();
            if (!ownerScene.getStylesheets().isEmpty()) {
                for (String stylesheet : ownerScene.getStylesheets()) {
                    if (!targetScene.getStylesheets().contains(stylesheet)) {
                        targetScene.getStylesheets().add(stylesheet);
                    }
                }
            } else {
                addDefaultOverridesStylesheet(targetScene);
            }
            if (ownerScene.getRoot() != null && targetScene.getRoot() != null) {
                targetScene.getRoot().getStyleClass().removeAll("theme-dark", "theme-light");
                if (ownerScene.getRoot().getStyleClass().contains("theme-dark")) {
                    targetScene.getRoot().getStyleClass().add("theme-dark");
                } else if (ownerScene.getRoot().getStyleClass().contains("theme-light")) {
                    targetScene.getRoot().getStyleClass().add("theme-light");
                }
            }
            targetScene.getPreferences().setColorScheme(ownerScene.getPreferences().getColorScheme());
        } else {
            addDefaultOverridesStylesheet(targetScene);
        }
    }

    private static void addDefaultOverridesStylesheet(Scene scene) {
        URL overrides = Strings.class.getResource("fluent-overrides.css");
        if (overrides != null && !scene.getStylesheets().contains(overrides.toExternalForm())) {
            scene.getStylesheets().add(overrides.toExternalForm());
        }
    }

    /**
     * Idempotently detaches {@code Platform.getPreferences()} listeners and
     * removes dynamically added accent and decoration stylesheets.
     */
    void dispose() {
        FxThread.requireApplicationThread("dispose FluentThemeController");
        if (disposed) {
            return;
        }
        disposed = true;
        platformPreferences.colorSchemeProperty().removeListener(colorSchemeListener);
        platformPreferences.accentColorProperty().removeListener(accentColorListener);
        if (dynamicAccentStylesheet != null) {
            scene.getStylesheets().remove(dynamicAccentStylesheet);
            dynamicAccentStylesheet = null;
        }
        if (currentDecorationStylesheet != null) {
            scene.getStylesheets().remove(currentDecorationStylesheet);
            currentDecorationStylesheet = null;
        }
    }

    private void handleColorSchemeChange() {
        if (!disposed && themeMode == ThemeMode.SYSTEM) {
            applyAll();
        }
    }

    private void handleAccentColorChange() {
        if (!disposed) {
            applyAccentStylesheet(isEffectiveDark());
        }
    }

    private void applyAll() {
        ColorScheme override = switch (themeMode) {
            case LIGHT -> ColorScheme.LIGHT;
            case DARK -> ColorScheme.DARK;
            case SYSTEM -> null;
        };
        scene.getPreferences().setColorScheme(override);

        boolean dark = isEffectiveDark();
        ThemeManager.instance().setTheme(dark ? new PrimerDark() : new PrimerLight());
        applyDecorationStylesheet(dark);
        applyRootStyleClasses(dark);
        applyAccentStylesheet(dark);
    }

    private void applyDecorationStylesheet(boolean dark) {
        if (currentDecorationStylesheet != null) {
            scene.getStylesheets().remove(currentDecorationStylesheet);
            currentDecorationStylesheet = null;
        }
        if (linuxCsdActive) {
            Decoration decoration = dark ? Decoration.FLUENT_DARK : Decoration.FLUENT_LIGHT;
            currentDecorationStylesheet = decoration.getStylesheet();
            scene.getStylesheets().add(currentDecorationStylesheet);
        }
    }

    private void applyRootStyleClasses(boolean dark) {
        Parent root = scene.getRoot();
        if (root == null) {
            return;
        }
        root.getStyleClass().removeAll("theme-light", "theme-dark");
        root.getStyleClass().add(dark ? "theme-dark" : "theme-light");
    }

    private void applyAccentStylesheet(boolean dark) {
        if (dynamicAccentStylesheet != null) {
            scene.getStylesheets().remove(dynamicAccentStylesheet);
            dynamicAccentStylesheet = null;
        }

        Color fallback = dark ? FLUENT_BLUE_DARK : FLUENT_BLUE_LIGHT;
        Color resolved = fallback;
        Color osAccent = platformPreferences.accentColorProperty().get();
        if (osAccent != null) {
            Color candidate = ensureAccessibleAccent(osAccent, dark);
            if (candidate != null) {
                resolved = candidate;
            }
        }

        String accentHex = toHex(resolved);
        Color accentTextColor = dark
                ? ensureAccessibleAccent(resolved.deriveColor(0, 0.72, 1.45, 1.0), true)
                : resolved;
        if (accentTextColor == null) {
            accentTextColor = FLUENT_BLUE_DARK;
        }
        String accentTextHex = toHex(accentTextColor);
        String accentOnHex = contrastRatio(resolved, Color.WHITE) >= MIN_WHITE_ON_ACCENT_CONTRAST
                ? "#FFFFFF"
                : "#111111";
        String accentHoverHex = toHex(dark ? resolved.brighter() : resolved.darker());
        String accentSubtle = toRgba(resolved, dark ? 0.24 : 0.12);
        String accentBorder = toRgba(resolved, dark ? 0.42 : 0.28);

        String css = String.format(
                Locale.ROOT,
                """
                .root {
                    -color-accent-fg: %s;
                    -color-accent-emphasis: %s;
                    -color-accent-muted: %s;
                    -color-accent-subtle: %s;
                    -aso-accent: %s;
                    -aso-accent-text: %s;
                    -aso-accent-hover: %s;
                    -aso-accent-on: %s;
                    -aso-accent-subtle: %s;
                    -aso-accent-border: %s;
                }
                """,
                accentTextHex, accentHex, accentBorder, accentSubtle,
                accentHex, accentTextHex, accentHoverHex, accentOnHex, accentSubtle, accentBorder);

        dynamicAccentStylesheet = Styles.encode(css, "text/css");
        scene.getStylesheets().add(dynamicAccentStylesheet);
    }

    private static Color ensureAccessibleAccent(Color raw, boolean dark) {
        Color surface = dark ? DARK_SURFACE : LIGHT_SURFACE;
        if (contrastRatio(raw, surface) >= MIN_ACCENT_CONTRAST) {
            return raw;
        }
        if (raw.getSaturation() < MIN_ADJUSTABLE_SATURATION) {
            return null;
        }
        Color adjusted = raw;
        for (int step = 0; step < 6; step++) {
            adjusted = dark
                    ? adjusted.deriveColor(0, 0.92, 1.18, 1.0)
                    : adjusted.deriveColor(0, 1.05, 0.84, 1.0);
            if (contrastRatio(adjusted, surface) >= ADJUSTED_ACCENT_CONTRAST) {
                return adjusted;
            }
        }
        return null;
    }

    private static double contrastRatio(Color a, Color b) {
        double l1 = relativeLuminance(a);
        double l2 = relativeLuminance(b);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    private static double relativeLuminance(Color c) {
        double r = linearize(c.getRed());
        double g = linearize(c.getGreen());
        double b = linearize(c.getBlue());
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double channel) {
        return channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    private static String toHex(Color c) {
        return String.format(
                Locale.ROOT,
                "#%02X%02X%02X",
                Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255),
                Math.round(c.getBlue() * 255));
    }

    private static String toRgba(Color c, double alpha) {
        return String.format(
                Locale.ROOT,
                "rgba(%d, %d, %d, %.2f)",
                Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255),
                Math.round(c.getBlue() * 255),
                alpha);
    }

    /** Thin seam over {@link Platform.Preferences} for deterministic theme tests. */
    interface PlatformPreferences {
        ReadOnlyObjectProperty<ColorScheme> colorSchemeProperty();

        ReadOnlyObjectProperty<Color> accentColorProperty();

        boolean isReducedMotion();

        static PlatformPreferences platform() {
            Platform.Preferences prefs = Platform.getPreferences();
            return new PlatformPreferences() {
                @Override
                public ReadOnlyObjectProperty<ColorScheme> colorSchemeProperty() {
                    return prefs.colorSchemeProperty();
                }

                @Override
                public ReadOnlyObjectProperty<Color> accentColorProperty() {
                    return prefs.accentColorProperty();
                }

                @Override
                public boolean isReducedMotion() {
                    return prefs.isReducedMotion();
                }
            };
        }
    }
}
