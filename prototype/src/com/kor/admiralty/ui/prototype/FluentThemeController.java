/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Exercises ADR-0004: AtlantaFX 3.0.0 ThemeManager + Scene.Preferences ColorScheme
 * + live OS accentColorProperty with WCAG contrast guard + Fluent CSS overrides.
 */
package com.kor.admiralty.ui.prototype;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import atlantafx.base.theme.Styles;
import atlantafx.base.theme.ThemeManager;
import atlantafx.decorations.Decoration;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;

import java.util.Objects;

/**
 * Coordinates AtlantaFX 3.0.0 base theme, {@link Scene.Preferences}, live OS
 * accent tracking, decoration stylesheet, and Ship Card polarity classes.
 */
public final class FluentThemeController {

    private static final Color FLUENT_BLUE_LIGHT = Color.web("#0067C0");
    private static final Color FLUENT_BLUE_DARK = Color.web("#60CDFF");

    private final PrototypeState state;
    private final Scene scene;
    private final String overridesCssUrl;
    private String dynamicAccentStylesheet;
    private String currentDecorationStylesheet;

    public FluentThemeController(PrototypeState state, Scene scene) {
        this.state = Objects.requireNonNull(state, "state");
        this.scene = Objects.requireNonNull(scene, "scene");
        this.overridesCssUrl = Objects.requireNonNull(
                FluentThemeController.class.getResource("fluent-overrides.css"),
                "fluent-overrides.css missing").toExternalForm();

        if (!scene.getStylesheets().contains(overridesCssUrl)) {
            scene.getStylesheets().add(overridesCssUrl);
        }

        state.themeModeProperty().addListener((_, _, _) -> applyAll());
        state.cardPolarityProperty().addListener((_, _, _) -> applyAll());
        state.accentSourceProperty().addListener((_, _, _) -> applyAll());
        state.chromeModeProperty().addListener((_, _, _) -> applyAll());
        Platform.getPreferences().colorSchemeProperty().addListener((_, _, _) -> applyAll());
        Platform.getPreferences().accentColorProperty().addListener((_, _, _) -> applyAll());

        applyAll();
    }

    public boolean isEffectiveDark() {
        return switch (state.getThemeMode()) {
            case LIGHT -> false;
            case DARK -> true;
            case SYSTEM -> Platform.getPreferences().getColorScheme() == ColorScheme.DARK;
        };
    }

    public void applyAll() {
        ColorScheme override = switch (state.getThemeMode()) {
            case LIGHT -> ColorScheme.LIGHT;
            case DARK -> ColorScheme.DARK;
            case SYSTEM -> null;
        };
        scene.getPreferences().setColorScheme(override);

        boolean dark = isEffectiveDark();
        state.effectiveSchemeReadoutProperty().set(dark ? "Dark" : "Light");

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
        if (state.getChromeMode() == PrototypeState.ChromeMode.ATLANTAFX_CSD) {
            Decoration dec = dark ? Decoration.FLUENT_DARK : Decoration.FLUENT_LIGHT;
            currentDecorationStylesheet = dec.getStylesheet();
            scene.getStylesheets().add(currentDecorationStylesheet);
        }
    }

    private void applyRootStyleClasses(boolean dark) {
        Parent root = scene.getRoot();
        if (root == null) {
            return;
        }
        root.getStyleClass().removeAll("theme-light", "theme-dark", "cards-adaptive", "cards-always-dark");
        root.getStyleClass().add(dark ? "theme-dark" : "theme-light");
        root.getStyleClass().add(
                state.getCardPolarity() == PrototypeState.CardPolarity.ALWAYS_DARK
                        ? "cards-always-dark"
                        : "cards-adaptive");
    }

    private void applyAccentStylesheet(boolean dark) {
        if (dynamicAccentStylesheet != null) {
            scene.getStylesheets().remove(dynamicAccentStylesheet);
            dynamicAccentStylesheet = null;
        }

        Color fallback = dark ? FLUENT_BLUE_DARK : FLUENT_BLUE_LIGHT;
        Color resolved = fallback;
        String sourceTag = "Fluent Blue";

        if (state.getAccentSource() == PrototypeState.AccentSource.OS_LIVE) {
            Color osAccent = Platform.getPreferences().getAccentColor();
            if (osAccent != null) {
                Color candidate = ensureAccessibleAccent(osAccent, dark);
                if (candidate != null) {
                    resolved = candidate;
                    sourceTag = "OS Live";
                } else {
                    sourceTag = "Fluent Fallback (contrast)";
                }
            } else {
                sourceTag = "Fluent Fallback (no OS accent)";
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
        String accentFgText = contrastRatio(resolved, Color.WHITE) >= contrastRatio(resolved, Color.web("#111111"))
                ? "#FFFFFF"
                : "#111111";
        String accentHover = toHex(dark ? resolved.brighter() : resolved.darker());
        String accentSubtle = toRgba(resolved, dark ? 0.24 : 0.12);
        String accentMuted = toRgba(resolved, dark ? 0.42 : 0.28);

        state.activeAccentReadoutProperty().set(accentHex + " (" + sourceTag + ")");

        String css = """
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
                """.formatted(
                accentTextHex, accentHex, accentMuted, accentSubtle,
                accentHex, accentTextHex, accentHover, accentFgText, accentSubtle, accentMuted);

        dynamicAccentStylesheet = Styles.encode(css, "text/css");
        scene.getStylesheets().add(dynamicAccentStylesheet);
    }

    private static Color ensureAccessibleAccent(Color raw, boolean dark) {
        Color surface = dark ? Color.web("#2B2B2B") : Color.web("#FFFFFF");
        if (contrastRatio(raw, surface) >= 3.2) {
            return raw;
        }
        // Adjust brightness softly toward readable contrast while keeping OS hue.
        Color adjusted = raw;
        for (int step = 0; step < 6; step++) {
            adjusted = dark ? adjusted.deriveColor(0, 0.92, 1.18, 1.0)
                    : adjusted.deriveColor(0, 1.05, 0.84, 1.0);
            if (contrastRatio(adjusted, surface) >= 3.5) {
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
        return String.format("#%02X%02X%02X",
                Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255),
                Math.round(c.getBlue() * 255));
    }

    private static String toRgba(Color c, double alpha) {
        return String.format("rgba(%d, %d, %d, %.2f)",
                Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255),
                Math.round(c.getBlue() * 255),
                alpha);
    }
}
