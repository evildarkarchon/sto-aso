/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.base.controls.Sidebar;
import atlantafx.base.controls.SidebarItem;
import atlantafx.decorations.Decoration;
import atlantafx.decorations.HeaderButtonGroup;
import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.ui.workspace.AdmiralWorkspace;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;
import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.LabelDelete;
import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.TabPrimary;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for Variant A {@link ConsoleShell}: HeaderBar controls
 * (fixed-width icon-only Stay on Top without width shift, cycling Theme button,
 * brand DRAGGABLE_SUBTREE, Sidebar toggle, About button), collapsible Sidebar,
 * lazy-retained reference views, zero-Admiral empty state with Create Admiral
 * CTA, global shortcuts ({@code Shortcut+N}, {@code Shortcut+\},
 * {@code Shortcut+Shift+T}, {@code F1}), Linux {@link HeaderButtonGroup}
 * install/uninstall, and FX-thread confinement (#117, #127, ADR-0004, ADR-0009).
 */
@FxTest
class ConsoleShellTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

    @TempDir
    Path tempDir;

    private final List<AppSession> openedSessions = new ArrayList<>();

    @AfterEach
    void closeSessions() {
        for (AppSession session : openedSessions) {
            session.close();
        }
        openedSessions.clear();
    }

    @Test
    void constructionAndDisposeRequireFxApplicationThread() throws Exception {
        AppSession session = openTestSession("fx-thread");
        assertThrows(IllegalStateException.class, () -> new ConsoleShell(session));

        Stage stage = FxToolkitExtension.fxCall(() -> FxToolkitExtension.trackStage(new Stage()));
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ConsoleShell.configureStageStyle(stage)),
                () -> assertThrows(IllegalStateException.class,
                        () -> ConsoleShell.configureStageStyle(stage, () -> true)));

        ConsoleShell shell = FxToolkitExtension.fxCall(() -> new ConsoleShell(session));
        try {
            assertThrows(IllegalStateException.class, shell::dispose);
        } finally {
            FxToolkitExtension.fxRunAndWait(shell::dispose);
        }
    }

    @Test
    void configureStageStyleFallsBackToDecoratedAndSkipsLinuxCsdWhenExtendedWindowUnsupported() throws Exception {
        AppSession session = openTestSession("extended-fallback");

        FxToolkitExtension.fxRunAndWait(() -> {
            // 1. Unsupported compositor -> StageStyle.DECORATED, returns false, skips CSD buttons & decoration CSS
            ConsoleShell unsupportedShell = new ConsoleShell(session, ThemeMode.DARK, false, path -> {});
            Stage unsupportedStage = FxToolkitExtension.trackStage(new Stage());
            boolean unsupportedExtended = ConsoleShell.configureStageStyle(unsupportedStage, () -> false);
            Scene unsupportedScene = new Scene(unsupportedShell.root(), 1000, 680);
            unsupportedStage.setScene(unsupportedScene);
            unsupportedShell.attachToStage(unsupportedStage, unsupportedScene, unsupportedExtended, true);
            unsupportedStage.show();
            try {
                assertAll(
                        () -> assertFalse(unsupportedExtended,
                                "Unsupported extended windows must return false"),
                        () -> assertEquals(StageStyle.DECORATED, unsupportedStage.getStyle(),
                                "Unsupported extended windows must fall back to StageStyle.DECORATED"),
                        () -> assertTrue(FxTestNodes.descendants(
                                        unsupportedShell.headerBar(), HeaderButtonGroup.class).isEmpty(),
                                "DECORATED fallback must not install duplicate Linux CSD HeaderButtonGroup"),
                        () -> assertFalse(unsupportedScene.getStylesheets().contains(Decoration.FLUENT_DARK.getStylesheet()),
                                "DECORATED fallback must not attach FLUENT_DARK decoration stylesheet"),
                        () -> assertFalse(unsupportedScene.getStylesheets().contains(Decoration.FLUENT_LIGHT.getStylesheet()),
                                "DECORATED fallback must not attach FLUENT_LIGHT decoration stylesheet"));
            } finally {
                unsupportedShell.dispose();
            }

            // 2. Supported compositor -> StageStyle.EXTENDED, returns true, installs Linux CSD when active
            ConsoleShell supportedShell = new ConsoleShell(session, ThemeMode.LIGHT, false, path -> {});
            Stage supportedStage = FxToolkitExtension.trackStage(new Stage());
            boolean supportedExtended = ConsoleShell.configureStageStyle(supportedStage, () -> true);
            Scene supportedScene = new Scene(supportedShell.root(), 1000, 680);
            supportedStage.setScene(supportedScene);
            supportedShell.attachToStage(supportedStage, supportedScene, supportedExtended, true);
            supportedStage.show();
            try {
                assertAll(
                        () -> assertTrue(supportedExtended,
                                "Supported extended windows must return true"),
                        () -> assertEquals(StageStyle.EXTENDED, supportedStage.getStyle(),
                                "Supported extended windows must configure StageStyle.EXTENDED"),
                        () -> assertFalse(FxTestNodes.descendants(
                                        supportedShell.headerBar(), HeaderButtonGroup.class).isEmpty(),
                                "Supported extended Linux stage must install HeaderButtonGroup"),
                        () -> assertTrue(supportedScene.getStylesheets().contains(Decoration.FLUENT_LIGHT.getStylesheet()),
                                "Supported extended Linux stage must attach FLUENT_LIGHT decoration stylesheet"));

                // 3. RuntimeException guard remains intact if initStyle(EXTENDED) fails on an already-shown stage
                assertFalse(ConsoleShell.configureStageStyle(supportedStage, () -> true),
                        "Already-shown stage rejecting initStyle(EXTENDED) must fall back cleanly and return false");
            } finally {
                supportedShell.dispose();
            }
        });
    }

    @Test
    void headerBarControlsKeepFixedWidthIconOnlyStayOnTopCycleThemeAndInstallUninstallLinuxCsd() throws Exception {
        AppSession session = openTestSession("header-chrome");
        AtomicInteger aboutClicks = new AtomicInteger();

        FxToolkitExtension.fxRunAndWait(() -> {
            ConsoleShell shell = new ConsoleShell(
                    session,
                    ThemeMode.SYSTEM,
                    false,
                    path -> {},
                    admiral -> true,
                    scope -> false,
                    aboutClicks::incrementAndGet);
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            Scene scene = new Scene(shell.root(), 1280, 800);
            stage.setScene(scene);
            shell.attachToStage(stage, scene, true, true);
            stage.show();
            shell.root().applyCss();
            shell.root().layout();

            try {
                HeaderBar headerBar = shell.headerBar();
                assertNotNull(headerBar);

                // Linux CSD installs HeaderButtonGroup onto HeaderBar
                assertFalse(FxTestNodes.descendants(headerBar, HeaderButtonGroup.class).isEmpty(),
                        "Linux CSD mode must install HeaderButtonGroup onto HeaderBar");

                // Brand node marked DRAGGABLE_SUBTREE
                boolean hasDraggableBrand = FxTestNodes.descendants(headerBar, Node.class).stream()
                        .anyMatch(n -> HeaderBar.getDragType(n) == HeaderDragType.DRAGGABLE_SUBTREE);
                assertTrue(hasDraggableBrand, "Brand header must carry DRAGGABLE_SUBTREE");

                // Stay on Top toggle is fixed-width icon-only (empty text before & after toggle)
                ToggleButton pinToggle = FxTestNodes.descendants(headerBar, ToggleButton.class).getFirst();
                double unpinnedWidth = pinToggle.getPrefWidth();
                assertAll(
                        () -> assertFalse(pinToggle.isSelected()),
                        () -> assertTrue(pinToggle.getText() == null || pinToggle.getText().isEmpty(),
                                "Stay on Top toggle must be icon-only without shifting text"),
                        () -> assertEquals(DescStayOnTop, pinToggle.getTooltip().getText()));

                pinToggle.fire();
                assertAll(
                        () -> assertTrue(pinToggle.isSelected()),
                        () -> assertTrue(shell.isStayOnTop()),
                        () -> assertTrue(pinToggle.getText() == null || pinToggle.getText().isEmpty(),
                                "Stay on Top toggle must remain icon-only when pinned"),
                        () -> assertEquals(unpinnedWidth, pinToggle.getPrefWidth(),
                                "Stay on Top toggle width must never shift"),
                        () -> assertEquals(DescStayOnTopActive, pinToggle.getTooltip().getText()));

                // Theme Mode button cycles System -> Light -> Dark -> System with fixed min-width
                Button themeButton = FxTestNodes.descendants(headerBar, Button.class).stream()
                        .filter(b -> LabelThemeSystem.equals(b.getText()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing Theme button"));
                double themeMinWidth = themeButton.getMinWidth();
                assertTrue(themeMinWidth > 0);

                themeButton.fire();
                assertAll(
                        () -> assertEquals(ThemeMode.LIGHT, shell.themeMode()),
                        () -> assertEquals(LabelThemeLight, themeButton.getText()),
                        () -> assertEquals(themeMinWidth, themeButton.getMinWidth()));

                themeButton.fire();
                assertAll(
                        () -> assertEquals(ThemeMode.DARK, shell.themeMode()),
                        () -> assertEquals(LabelThemeDark, themeButton.getText()));

                themeButton.fire();
                assertAll(
                        () -> assertEquals(ThemeMode.SYSTEM, shell.themeMode()),
                        () -> assertEquals(LabelThemeSystem, themeButton.getText()));

                // About button opens About dialog handler
                Button aboutBtn = FxTestNodes.descendants(headerBar, Button.class).stream()
                        .filter(b -> b.getTooltip() != null && DescInfo.equals(b.getTooltip().getText()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing About button"));
                aboutBtn.fire();
                assertEquals(1, aboutClicks.get());
            } finally {
                shell.dispose();
                shell.dispose();
            }

            // Linux CSD HeaderButtonGroup must be cleanly uninstalled on dispose
            assertTrue(FxTestNodes.descendants(shell.headerBar(), HeaderButtonGroup.class).isEmpty(),
                    "HeaderButtonGroup must be uninstalled from HeaderBar on dispose");
        });
    }

    @Test
    void sidebarLazyRetainsReferenceViewsSupportsZeroAdmiralEmptyStateAndGlobalShortcuts() throws Exception {
        AppSession session = openTestSession("sidebar-shortcuts");
        AtomicInteger aboutClicks = new AtomicInteger();

        FxToolkitExtension.fxRunAndWait(() -> {
            ConsoleShell shell = new ConsoleShell(
                    session,
                    ThemeMode.LIGHT,
                    false,
                    path -> {},
                    admiral -> true,
                    scope -> false,
                    aboutClicks::incrementAndGet);
            try {
                FxTestNodes.mountInStage(shell.root(), 1280, 800);

                Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar = shell.sidebar();
                assertFalse(sidebar.isCollapsed(), "Sidebar must start expanded on each launch");

                // Initial view is the initial Admiral's workspace
                AdmiralWorkspace initialWorkspace = FxTestNodes.descendants(shell.root(), AdmiralWorkspace.class)
                        .stream().findFirst().orElseThrow();

                // Switch to Starship Traits (lazily created & retained)
                SidebarItem<AdmiralWorkspaceHost.NavTarget> traitsItem = findSidebarItem(sidebar, LabelStarshipTraits);
                sidebar.getSelectionModel().select(traitsItem);
                GameDataStarshipTraitsView traitsView1 = FxTestNodes.descendants(
                        shell.root(), GameDataStarshipTraitsView.class).stream().findFirst().orElseThrow();

                // Switch to Ship Usage (lazily created & retained)
                SidebarItem<AdmiralWorkspaceHost.NavTarget> usageItem = findSidebarItem(sidebar, LabelShipUsage);
                sidebar.getSelectionModel().select(usageItem);
                ShipUsageView usageView1 = FxTestNodes.descendants(
                        shell.root(), ShipUsageView.class).stream().findFirst().orElseThrow();

                // Switch back to Starship Traits & Ship Usage -> exact same instances retained!
                sidebar.getSelectionModel().select(traitsItem);
                assertSame(traitsView1, FxTestNodes.descendants(
                        shell.root(), GameDataStarshipTraitsView.class).stream().findFirst().orElseThrow());
                sidebar.getSelectionModel().select(usageItem);
                assertSame(usageView1, FxTestNodes.descendants(
                        shell.root(), ShipUsageView.class).stream().findFirst().orElseThrow());

                // Switch back to initial Admiral -> exact same workspace retained!
                SidebarItem<AdmiralWorkspaceHost.NavTarget> firstAdmiralItem = sidebar.getItems().stream()
                        .filter(item -> item.getValue() instanceof AdmiralWorkspaceHost.AdmiralTarget)
                        .findFirst()
                        .orElseThrow();
                sidebar.getSelectionModel().select(firstAdmiralItem);
                assertSame(initialWorkspace, FxTestNodes.descendants(
                        shell.root(), AdmiralWorkspace.class).stream().findFirst().orElseThrow());

                // Delete the sole Admiral -> centered zero-Admiral empty state with Create Admiral CTA
                Button deleteBtn = FxTestNodes.descendants(initialWorkspace, Button.class).stream()
                        .filter(b -> LabelDelete.equals(b.getText()))
                        .findFirst()
                        .orElseThrow();
                deleteBtn.fire();

                assertTrue(session.admirals().getAdmirals().isEmpty());
                boolean hasEmptyHeading = FxTestNodes.descendants(shell.root(), Label.class).stream()
                        .anyMatch(l -> TitleEmptyAdmirals.equals(l.getText()));
                Button createCta = FxTestNodes.descendants(shell.root(), Button.class).stream()
                        .filter(b -> LabelCreateFirstAdmiral.equals(b.getText()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing Create Admiral CTA in zero-Admiral state"));
                assertTrue(hasEmptyHeading);

                // Reference views stay usable even with 0 Admirals!
                sidebar.getSelectionModel().select(traitsItem);
                assertSame(traitsView1, FxTestNodes.descendants(
                        shell.root(), GameDataStarshipTraitsView.class).stream().findFirst().orElseThrow());

                // Global shortcuts:
                // Shortcut+\ toggles Sidebar collapse
                FxTestNodes.fireKeyPressed(shell.root(), KeyCode.BACK_SLASH, true, false);
                assertTrue(shell.isSidebarCollapsed());
                FxTestNodes.fireKeyPressed(shell.root(), KeyCode.BACK_SLASH, true, false);
                assertFalse(shell.isSidebarCollapsed());

                // Shortcut+Shift+T toggles Stay on Top
                FxTestNodes.fireKeyPressed(shell.root(), KeyCode.T, true, true);
                assertTrue(shell.isStayOnTop());
                FxTestNodes.fireKeyPressed(shell.root(), KeyCode.T, true, true);
                assertFalse(shell.isStayOnTop());

                // F1 opens About dialog
                FxTestNodes.fireKeyPressed(shell.root(), KeyCode.F1, false, false);
                assertEquals(1, aboutClicks.get());

                // Shortcut+N creates New Admiral, selects it on Primary Ships, and focuses Name field
                FxTestNodes.fireKeyPressed(shell.root(), KeyCode.N, true, false);
                assertEquals(1, session.admirals().getAdmirals().size());
                AdmiralWorkspace createdWorkspace = FxTestNodes.descendants(shell.root(), AdmiralWorkspace.class)
                        .stream().findFirst().orElseThrow();
                ToggleButton primaryTab = FxTestNodes.descendants(createdWorkspace, ToggleButton.class).stream()
                        .filter(t -> TabPrimary.equals(t.getText()))
                        .findFirst()
                        .orElseThrow();
                TextField nameField = FxTestNodes.descendants(createdWorkspace, TextField.class).getFirst();
                assertAll(
                        () -> assertTrue(primaryTab.isSelected(), "New Admiral must open on Primary Ships"),
                        () -> assertTrue(nameField.isFocused(), "New Admiral Name field must receive focus"));

                // Also verify Create Admiral CTA creates an Admiral when clicked from empty state
                FxTestNodes.descendants(createdWorkspace, Button.class).stream()
                        .filter(b -> LabelDelete.equals(b.getText()))
                        .findFirst()
                        .orElseThrow()
                        .fire();
                assertTrue(session.admirals().getAdmirals().isEmpty());
                FxTestNodes.descendants(shell.root(), Button.class).stream()
                        .filter(b -> LabelCreateFirstAdmiral.equals(b.getText()))
                        .findFirst()
                        .orElseThrow()
                        .fire();
                assertEquals(1, session.admirals().getAdmirals().size());
                // Also verify clicking "New Admiral" directly in the Sidebar works repeatedly
                SidebarItem<AdmiralWorkspaceHost.NavTarget> addAdmiralItem = sidebar.getItems().stream()
                        .filter(item -> item.getValue() instanceof AdmiralWorkspaceHost.AddAdmiralTarget)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing AddAdmiralTarget item"));
                sidebar.getSelectionModel().select(addAdmiralItem);
                assertAll(
                        () -> assertEquals(2, session.admirals().getAdmirals().size()),
                        () -> assertInstanceOf(AdmiralWorkspaceHost.AdmiralTarget.class,
                                sidebar.getSelectionModel().getSelectedItem().getValue(),
                                "Selecting New Admiral must immediately select the created Admiral"));
                sidebar.getSelectionModel().select(addAdmiralItem);
                assertAll(
                        () -> assertEquals(3, session.admirals().getAdmirals().size()),
                        () -> assertInstanceOf(AdmiralWorkspaceHost.AdmiralTarget.class,
                                sidebar.getSelectionModel().getSelectedItem().getValue()));
            } finally {
                shell.dispose();
            }
        });
    }

    private static SidebarItem<AdmiralWorkspaceHost.NavTarget> findSidebarItem(
            Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar,
            String text) {
        return sidebar.getItems().stream()
                .filter(item -> text.equals(item.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing sidebar item: " + text));
    }

    private AppSession openTestSession(String name) throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve(name));
        for (String filename : GAME_DATA_FILES) {
            try (InputStream fixture = getClass().getResourceAsStream("/gamedata/" + filename)) {
                if (fixture == null) {
                    throw new IOException("Missing fixture: " + filename);
                }
                Files.copy(fixture, dir.resolve(filename));
            }
        }
        AppSession session = new AppBootstrap(dir, dir).openSessionWithoutRefresh();
        openedSessions.add(session);
        return session;
    }
}
