/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.decorations.Decoration;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for {@link FluentThemeController}: Light/Dark/System
 * {@link Scene.Preferences} switching, live OS accent tracking with WCAG
 * contrast guard and Fluent blue fallback, dark-mode {@code -aso-accent-text},
 * Linux CSD decoration stylesheet switching, reduced motion, FX-thread
 * confinement, and clean listener disposal (#127, ADR-0004).
 */
@FxTest
class FluentThemeControllerTest {

    @Test
    void constructorAndMutationsRequireFxApplicationThread() {
        Scene scene = FxToolkitExtension.fxCall(() -> FxTestNodes.mountInScene(new StackPane(), 800, 600));
        assertThrows(IllegalStateException.class,
                () -> new FluentThemeController(scene, ThemeMode.SYSTEM, false));

        FluentThemeController controller = FxToolkitExtension.fxCall(
                () -> new FluentThemeController(scene, ThemeMode.LIGHT, false));
        try {
            assertThrows(IllegalStateException.class, () -> controller.setThemeMode(ThemeMode.DARK));
            assertThrows(IllegalStateException.class, controller::dispose);
            assertThrows(IllegalStateException.class, () -> FluentThemeController.propagateTheme(null, scene));
        } finally {
            FxToolkitExtension.fxRunAndWait(controller::dispose);
        }
    }

    @Test
    void propagateThemeCopiesLightAndDarkPolarityStylesheetsAndColorScheme() {
        FxToolkitExtension.fxRunAndWait(() -> {
            String overridesCss = com.kor.admiralty.ui.resources.Strings.class
                    .getResource("fluent-overrides.css").toExternalForm();

            // 1. Light owner -> theme-light + ColorScheme.LIGHT
            StackPane lightOwnerRoot = new StackPane();
            lightOwnerRoot.getStyleClass().add("theme-light");
            Stage lightOwner = FxToolkitExtension.trackStage(new Stage());
            Scene lightOwnerScene = new Scene(lightOwnerRoot, 400, 300);
            lightOwnerScene.getStylesheets().add(overridesCss);
            lightOwnerScene.getPreferences().setColorScheme(ColorScheme.LIGHT);
            lightOwner.setScene(lightOwnerScene);

            StackPane targetRoot = new StackPane();
            Scene targetScene = new Scene(targetRoot, 300, 200);
            FluentThemeController.propagateTheme(lightOwner, targetScene);
            assertAll(
                    () -> assertTrue(targetRoot.getStyleClass().contains("theme-light")),
                    () -> assertFalse(targetRoot.getStyleClass().contains("theme-dark")),
                    () -> assertEquals(1, targetScene.getStylesheets().size()),
                    () -> assertEquals(overridesCss, targetScene.getStylesheets().getFirst()),
                    () -> assertEquals(ColorScheme.LIGHT, targetScene.getPreferences().getColorScheme()));

            // 2. Dark owner replaces theme-light cleanly with theme-dark without duplicating stylesheet
            StackPane darkOwnerRoot = new StackPane();
            darkOwnerRoot.getStyleClass().add("theme-dark");
            Stage darkOwner = FxToolkitExtension.trackStage(new Stage());
            Scene darkOwnerScene = new Scene(darkOwnerRoot, 400, 300);
            darkOwnerScene.getStylesheets().add(overridesCss);
            darkOwnerScene.getPreferences().setColorScheme(ColorScheme.DARK);
            darkOwner.setScene(darkOwnerScene);

            FluentThemeController.propagateTheme(darkOwner, targetScene);
            assertAll(
                    () -> assertTrue(targetRoot.getStyleClass().contains("theme-dark")),
                    () -> assertFalse(targetRoot.getStyleClass().contains("theme-light")),
                    () -> assertEquals(1, targetScene.getStylesheets().size()),
                    () -> assertEquals(ColorScheme.DARK, targetScene.getPreferences().getColorScheme()));

            // 3. Unowned scene receives default fluent-overrides.css
            Scene unownedScene = new Scene(new StackPane(), 300, 200);
            FluentThemeController.propagateTheme(null, unownedScene);
            assertTrue(unownedScene.getStylesheets().contains(overridesCss));
        });
    }

    @Test
    void switchesThemeModeAndSyncsSceneColorSchemeRootClassAndLinuxDecoration() {
        FakePlatformPreferences prefs = new FakePlatformPreferences(ColorScheme.LIGHT, Color.web("#8E44AD"), false);
        FxToolkitExtension.fxRunAndWait(() -> {
            StackPane root = new StackPane();
            Scene scene = FxTestNodes.mountInScene(root, 960, 600);
            FluentThemeController controller = new FluentThemeController(scene, ThemeMode.SYSTEM, true, prefs);
            try {
                assertAll(
                        () -> assertEquals(ThemeMode.SYSTEM, controller.themeMode()),
                        () -> assertEquals(Platform.getPreferences().getColorScheme(), scene.getPreferences().getColorScheme()),
                        () -> assertFalse(controller.isEffectiveDark()),
                        () -> assertTrue(root.getStyleClass().contains("theme-light")),
                        () -> assertFalse(root.getStyleClass().contains("theme-dark")),
                        () -> assertTrue(scene.getStylesheets().stream().anyMatch(s -> s.contains("fluent-overrides.css"))),
                        () -> assertTrue(scene.getStylesheets().contains(Decoration.FLUENT_LIGHT.getStylesheet())));

                // Live OS switch to DARK updates SYSTEM mode automatically
                prefs.colorScheme.set(ColorScheme.DARK);
                assertAll(
                        () -> assertEquals(Platform.getPreferences().getColorScheme(), scene.getPreferences().getColorScheme()),
                        () -> assertTrue(controller.isEffectiveDark()),
                        () -> assertTrue(root.getStyleClass().contains("theme-dark")),
                        () -> assertTrue(scene.getStylesheets().contains(Decoration.FLUENT_DARK.getStylesheet())),
                        () -> assertFalse(scene.getStylesheets().contains(Decoration.FLUENT_LIGHT.getStylesheet())));

                // Explicit LIGHT overrides dark OS preference
                controller.setThemeMode(ThemeMode.LIGHT);
                assertAll(
                        () -> assertEquals(ColorScheme.LIGHT, scene.getPreferences().getColorScheme()),
                        () -> assertFalse(controller.isEffectiveDark()),
                        () -> assertTrue(root.getStyleClass().contains("theme-light")),
                        () -> assertTrue(scene.getStylesheets().contains(Decoration.FLUENT_LIGHT.getStylesheet())));

                // Explicit DARK locks dark scheme
                controller.setThemeMode(ThemeMode.DARK);
                assertAll(
                        () -> assertEquals(ColorScheme.DARK, scene.getPreferences().getColorScheme()),
                        () -> assertTrue(controller.isEffectiveDark()),
                        () -> assertTrue(root.getStyleClass().contains("theme-dark")),
                        () -> assertTrue(scene.getStylesheets().contains(Decoration.FLUENT_DARK.getStylesheet())));

                // Returning to SYSTEM clears the scene override back to platform scheme
                controller.setThemeMode(ThemeMode.SYSTEM);
                assertEquals(Platform.getPreferences().getColorScheme(), scene.getPreferences().getColorScheme());
            } finally {
                controller.dispose();
            }
        });
    }

    @Test
    void tracksLiveOsAccentWithContrastGuardFluentBlueFallbackAndDarkAccentText() {
        // Pure white on light surface fails contrast guard -> must fall back to Fluent Blue #0067C0
        FakePlatformPreferences prefs = new FakePlatformPreferences(ColorScheme.LIGHT, Color.WHITE, true);
        FxToolkitExtension.fxRunAndWait(() -> {
            Scene scene = FxTestNodes.mountInScene(new StackPane(), 960, 600);
            FluentThemeController controller = new FluentThemeController(scene, ThemeMode.LIGHT, false, prefs);
            try {
                assertTrue(controller.isReducedMotion());
                String lightFallbackCss = decodeDynamicAccentCss(scene.getStylesheets());
                assertTrue(lightFallbackCss.contains("-aso-accent: #0067C0;"),
                        "Low-contrast light accent should fall back to Fluent Blue: " + lightFallbackCss);
                assertFalse(scene.getStylesheets().contains(Decoration.FLUENT_LIGHT.getStylesheet()),
                        "Non-Linux mode must not attach Linux CSD decoration stylesheet");

                // Accessible vivid accent is adopted live
                prefs.accentColor.set(Color.web("#7A3E9D"));
                String vividLightCss = decodeDynamicAccentCss(scene.getStylesheets());
                assertTrue(vividLightCss.contains("-aso-accent: #7A3E9D;"),
                        "Accessible OS accent must be applied live: " + vividLightCss);

                // Null OS accent in dark mode falls back to Dark Fluent Blue #60CDFF with dark foreground text
                prefs.accentColor.set(null);
                controller.setThemeMode(ThemeMode.DARK);
                String darkFallbackCss = decodeDynamicAccentCss(scene.getStylesheets());
                assertAll(
                        () -> assertTrue(darkFallbackCss.contains("-aso-accent: #60CDFF;"),
                                "Missing dark OS accent must fall back to #60CDFF: " + darkFallbackCss),
                        () -> assertTrue(darkFallbackCss.contains("-aso-accent-on: #111111;"),
                                "Bright pastel #60CDFF accent must pair with dark foreground text: " + darkFallbackCss),
                        () -> assertTrue(darkFallbackCss.contains("-aso-accent-text:"),
                                "Dark accent stylesheet must define -aso-accent-text: " + darkFallbackCss));

                // Saturated medium blue (#157EFB) achieves >= 3.5:1 against white and uses crisp #FFFFFF foreground
                prefs.accentColor.set(Color.web("#157EFB"));
                controller.setThemeMode(ThemeMode.LIGHT);
                String saturatedBlueCss = decodeDynamicAccentCss(scene.getStylesheets());
                assertTrue(saturatedBlueCss.contains("-aso-accent-on: #FFFFFF;"),
                        "Saturated blue accent buttons must use crisp white foreground text: " + saturatedBlueCss);
            } finally {
                controller.dispose();
            }
        });
    }

    @Test
    void disposeDetachesPlatformListenersAndRemovesDynamicStylesheetsIdempotently() {
        FakePlatformPreferences prefs = new FakePlatformPreferences(ColorScheme.LIGHT, Color.web("#0078D4"), false);
        FxToolkitExtension.fxRunAndWait(() -> {
            StackPane root = new StackPane();
            Scene scene = FxTestNodes.mountInScene(root, 960, 600);
            FluentThemeController controller = new FluentThemeController(scene, ThemeMode.SYSTEM, true, prefs);

            controller.dispose();
            controller.dispose();

            assertAll(
                    () -> assertFalse(scene.getStylesheets().contains(Decoration.FLUENT_LIGHT.getStylesheet())),
                    () -> assertFalse(scene.getStylesheets().contains(Decoration.FLUENT_DARK.getStylesheet())),
                    () -> assertTrue(scene.getStylesheets().stream().noneMatch(s -> s.startsWith("data:text/css"))));

            // Platform preference changes after dispose must NOT re-attach stylesheets or mutate root
            prefs.colorScheme.set(ColorScheme.DARK);
            prefs.accentColor.set(Color.web("#C42B1C"));
            assertAll(
                    () -> assertFalse(root.getStyleClass().contains("theme-dark"),
                            "Disposed controller must not react to Platform colorScheme updates"),
                    () -> assertTrue(scene.getStylesheets().stream().noneMatch(s -> s.startsWith("data:text/css")),
                            "Disposed controller must not re-add accent stylesheet"));
        });
    }

    private static String decodeDynamicAccentCss(List<String> stylesheets) {
        String encoded = stylesheets.stream()
                .filter(s -> s.startsWith("data:text/css"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing encoded dynamic accent stylesheet in " + stylesheets));
        int comma = encoded.indexOf(',');
        assertTrue(comma > 0, "Invalid data URI: " + encoded);
        String header = encoded.substring(0, comma);
        String payload = encoded.substring(comma + 1);
        if (header.contains(";base64")) {
            return new String(Base64.getDecoder().decode(payload), StandardCharsets.UTF_8);
        }
        return URLDecoder.decode(payload, StandardCharsets.UTF_8);
    }

    private static final class FakePlatformPreferences implements FluentThemeController.PlatformPreferences {
        private final ObjectProperty<ColorScheme> colorScheme;
        private final ObjectProperty<Color> accentColor;
        private final boolean reducedMotion;

        private FakePlatformPreferences(ColorScheme initialScheme, Color initialAccent, boolean reducedMotion) {
            this.colorScheme = new SimpleObjectProperty<>(initialScheme);
            this.accentColor = new SimpleObjectProperty<>(initialAccent);
            this.reducedMotion = reducedMotion;
        }

        @Override
        public ObjectProperty<ColorScheme> colorSchemeProperty() {
            return colorScheme;
        }

        @Override
        public ObjectProperty<Color> accentColorProperty() {
            return accentColor;
        }

        @Override
        public boolean isReducedMotion() {
            return reducedMotion;
        }
    }
}
