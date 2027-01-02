/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.resources;

import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the JavaFX {@code com.kor.admiralty.ui.resources} public seams:
 * {@link FxThread}, {@link FluentIcon}, lazy {@link UiImages}, cleaned
 * {@link Strings}, and {@code fluent-overrides.css}.
 */
class UiResourcesTest {

    @Test
    void stringsVersionNeverReturnsNullAndMatchesGradlePropertiesVersion() throws IOException {
        Properties gradleProperties = new Properties();
        try (Reader reader = Files.newBufferedReader(Path.of("gradle.properties"), StandardCharsets.UTF_8)) {
            gradleProperties.load(reader);
        }
        String expectedVersion = gradleProperties.getProperty("version");

        assertAll(
                () -> assertNotNull(expectedVersion, "gradle.properties must declare the unified version"),
                () -> assertFalse(expectedVersion.isBlank(), "gradle.properties version must not be blank"),
                () -> assertNotNull(Strings.class.getResource("version.properties"),
                        "Generated version.properties fallback resource must exist on the classpath"),
                () -> assertNotNull(Strings.Version(), "Strings.Version() must never return null"),
                () -> assertEquals(expectedVersion.trim(), Strings.Version()));
    }

    @Test
    void stringsResolveVersionPrefersImplementationVersionAndFallsBackToProperties() {
        byte[] propertiesBytes = "version=2.0.0-SNAPSHOT\n".getBytes(StandardCharsets.UTF_8);
        byte[] blankPropertiesBytes = "version=   \n".getBytes(StandardCharsets.UTF_8);

        assertAll(
                () -> assertEquals("2.1.0",
                        Strings.resolveVersion("2.1.0", new ByteArrayInputStream(propertiesBytes))),
                () -> assertEquals("2.0.0-SNAPSHOT",
                        Strings.resolveVersion(null, new ByteArrayInputStream(propertiesBytes))),
                () -> assertEquals("2.0.0-SNAPSHOT",
                        Strings.resolveVersion("   ", new ByteArrayInputStream(propertiesBytes))),
                () -> assertEquals("unknown",
                        Strings.resolveVersion(null, new ByteArrayInputStream(blankPropertiesBytes))),
                () -> assertEquals("unknown",
                        Strings.resolveVersion(null, null)));
    }

    @Test
    void stringsFixesTyposAndRetiresLegacySwingHtmlConstants() {
        assertAll(
                () -> assertEquals("Remove One-Time Ships", Strings.AdmiralWorkspace.TitleRemoveOneTimeShips),
                () -> assertEquals("Remove Ships", Strings.AdmiralWorkspace.TitleRemoveShips),
                () -> assertEquals("CRIT", Strings.AssignmentEditor.LabelCRIT),
                () -> assertEquals("Ship Usage", Strings.ShipUsage.Title),
                () -> assertEquals("Scope", Strings.ShipUsage.LabelScope),
                () -> assertEquals("Filter Ships", Strings.ShipFilter.TitleFilter),
                () -> assertFalse(Strings.AdmiralWorkspace.MsgUnableToFindSolution.contains("<html")),
                () -> assertFalse(Strings.AdmiraltyConsole.AboutSummary.contains("<html")));
    }

    @Test
    void fluentIconRejectsInvalidSizes() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> FluentIcon.ADD.node(0)),
                () -> assertThrows(IllegalArgumentException.class, () -> FluentIcon.ADD.node(-4)),
                () -> assertThrows(IllegalArgumentException.class, () -> FluentIcon.ADD.node(Double.NaN)),
                () -> assertThrows(IllegalArgumentException.class, () -> FluentIcon.ADD.node(Double.POSITIVE_INFINITY)));
    }

    @FxTest
    @Test
    void fxThreadEnforcesJavaFxApplicationThreadAndRejectsOffThreadCalls() {
        assertThrows(NullPointerException.class, () -> FxThread.requireApplicationThread(null));
        IllegalStateException offThread = assertThrows(
                IllegalStateException.class,
                () -> FxThread.requireApplicationThread("mutate view"));
        assertTrue(offThread.getMessage().contains("mutate view"));

        FxToolkitExtension.fxRunAndWait(() ->
                assertDoesNotThrow(() -> FxThread.requireApplicationThread("mutate view")));
    }

    @FxTest
    @Test
    void fluentIconBuildsScaledVectorNodesForEveryCuratedGlyph() {
        FxToolkitExtension.fxRunAndWait(() -> {
            assertTrue(FluentIcon.values().length >= 22, "Expected curated Fluent icon set");
            for (FluentIcon icon : FluentIcon.values()) {
                assertFalse(icon.svgPath().isBlank(), () -> "Blank SVG path for " + icon);
                Node node = icon.node(20);
                assertTrue(node.getStyleClass().contains("fluent-icon"));
                SVGPath path = FxTestNodes.descendants(node, SVGPath.class).getFirst();
                assertEquals(icon.svgPath(), path.getContent());
                assertEquals(1.0, path.getScaleX(), 1e-6);
                assertEquals(1.0, path.getScaleY(), 1e-6);
                assertTrue(path.getStyleClass().contains("fluent-icon-path"));
            }

            Node defaultNode = FluentIcon.PIN.node();
            SVGPath defaultPath = FxTestNodes.descendants(defaultNode, SVGPath.class).getFirst();
            assertEquals(0.8, defaultPath.getScaleX(), 1e-6);
            assertEquals(0.8, defaultPath.getScaleY(), 1e-6);
        });
    }

    @FxTest
    @Test
    void uiImagesLazilyLoadsAndCachesRetainedDomainBitmaps() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Image app = UiImages.appImage();
            Image eng = UiImages.engImage();
            Image tac = UiImages.tacImage();
            Image sci = UiImages.sciImage();

            assertAll(
                    () -> assertNotNull(app),
                    () -> assertFalse(app.isError()),
                    () -> assertTrue(app.getWidth() > 0 && app.getHeight() > 0),
                    () -> assertSame(app, UiImages.appImage()),
                    () -> assertSame(eng, UiImages.statImage("eng")),
                    () -> assertSame(eng, UiImages.statImage("ENG")),
                    () -> assertSame(tac, UiImages.statImage("tac")),
                    () -> assertSame(sci, UiImages.statImage("sci")),
                    () -> assertThrows(NullPointerException.class, () -> UiImages.statImage(null)),
                    () -> assertThrows(IllegalArgumentException.class, () -> UiImages.statImage("unknown")),
                    () -> assertThrows(IllegalArgumentException.class, () -> UiImages.statIcon("eng", 0)),
                    () -> assertThrows(IllegalArgumentException.class, () -> UiImages.appIcon(-1)));

            ImageView statView = UiImages.statIcon("tac", 14);
            assertSame(tac, statView.getImage());
            assertEquals(14.0, statView.getFitWidth());
            assertEquals(14.0, statView.getFitHeight());
            assertTrue(statView.isPreserveRatio());
            assertTrue(statView.isSmooth());

            ImageView appView = UiImages.appIcon(20);
            assertSame(app, appView.getImage());
            assertEquals(20.0, appView.getFitWidth());
            assertEquals(20.0, appView.getFitHeight());
        });
    }

    @FxTest
    @Test
    void fluentOverridesStylesheetLoadsCleanlyIntoHeadlessGlassScene() {
        URL cssUrl = Strings.class.getResource("fluent-overrides.css");
        assertNotNull(cssUrl, "fluent-overrides.css must be packaged under com/kor/admiralty/ui/resources/");

        FxToolkitExtension.fxRunAndWait(() -> {
            StackPane root = new StackPane();
            root.getStyleClass().add("aso-shell-root");
            Scene scene = FxTestNodes.mountInScene(root, 640, 480);
            scene.getStylesheets().add(cssUrl.toExternalForm());
            root.applyCss();
            root.layout();
            assertEquals(1, scene.getStylesheets().size());
        });
    }
}
