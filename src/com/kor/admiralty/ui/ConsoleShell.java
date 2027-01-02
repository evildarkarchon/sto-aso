/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.base.controls.Sidebar;
import atlantafx.base.controls.SidebarItem;
import atlantafx.base.controls.SidebarNav;
import atlantafx.base.controls.SidebarSection;
import atlantafx.decorations.HeaderButtonGroup;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.UiImages;
import com.kor.admiralty.ui.workspace.AdmiralWorkspace;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;

/**
 * Variant A ({@code Fluent Sidebar NavigationView}) primary shell directly
 * constructible on the JavaFX Application Thread for multi-instance Headless
 * Glass tests. Hosts the JavaFX 27 {@link HeaderBar}, collapsible AtlantaFX
 * 3.0.0 {@link Sidebar}, {@link AdmiralWorkspaceHost}, lazy-retained
 * {@link GameDataStarshipTraitsView} and {@link ShipUsageView}, centered
 * zero-Admiral empty state, global keyboard shortcuts, and optional Linux CSD
 * {@link HeaderButtonGroup} (ADR-0004, ADR-0009, #117, #127).
 */
final class ConsoleShell {

    private static final double SIDEBAR_EXPANDED_WIDTH = 242.0;
    private static final double STAY_ON_TOP_BUTTON_WIDTH = 34.0;
    private static final double THEME_BUTTON_MIN_WIDTH = 92.0;
    private static final String DESC_THEME_CYCLE = "Theme Mode (click to cycle: System \u2192 Light \u2192 Dark)";

    private final Path dataDirectory;
    private final GameData gameData;
    private final Admirals admirals;
    private final ShipArtwork shipArtwork;
    private final Consumer<Path> openDataFolder;
    private final ShipUsageView.ClearUsageConfirmation clearUsageConfirmation;
    private final Runnable onAboutRequested;

    private final BorderPane root = new BorderPane();
    private final HeaderBar headerBar = new HeaderBar();
    private final Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar = new Sidebar<>();
    private final StackPane contentHost = new StackPane();
    private final ToggleButton stayOnTopToggle = new ToggleButton();
    private final Tooltip stayOnTopTooltip = new Tooltip(DescStayOnTop);
    private final Button themeModeButton = new Button();
    private final VBox emptyAdmiralsState;
    private final AdmiralWorkspaceHost workspaceHost;

    private volatile ThemeMode currentThemeMode;
    private volatile boolean currentStayOnTop;
    private Stage attachedStage;
    private FluentThemeController themeController;
    private HeaderButtonGroup headerButtonGroup;
    private GameDataStarshipTraitsView starshipTraitsView;
    private ShipUsageView shipUsageView;
    private boolean syncingSidebar;
    private boolean disposed;

    /**
     * Constructs a standalone shell with default preferences and production
     * dialog handlers.
     *
     * @param session opened application session owning GameData, Admirals, and Ship Artwork
     */
    ConsoleShell(AppSession session) {
        this(session, ThemeMode.SYSTEM, false, path -> {});
    }

    /**
     * Constructs the production shell initialized with restored preferences and
     * a {@code HostServices}-backed {@code Open Data Folder} callback.
     */
    ConsoleShell(
            AppSession session,
            ThemeMode initialThemeMode,
            boolean initialStayOnTop,
            Consumer<Path> openDataFolder) {
        this(session, initialThemeMode, initialStayOnTop, openDataFolder, null, null, null);
    }

    /**
     * Package-private constructor injecting deterministic confirmation and About
     * handlers for Headless Glass shell tests.
     */
    ConsoleShell(
            AppSession session,
            ThemeMode initialThemeMode,
            boolean initialStayOnTop,
            Consumer<Path> openDataFolder,
            AdmiralWorkspaceHost.DeletionConfirmation deletionConfirmation,
            ShipUsageView.ClearUsageConfirmation clearUsageConfirmation,
            Runnable onAboutRequested) {
        FxThread.requireApplicationThread("construct ConsoleShell");
        Objects.requireNonNull(session, "session");
        this.currentThemeMode = Objects.requireNonNull(initialThemeMode, "initialThemeMode");
        this.currentStayOnTop = initialStayOnTop;
        this.openDataFolder = Objects.requireNonNull(openDataFolder, "openDataFolder");

        // Fail fast if the session is already closed before building scene nodes.
        this.dataDirectory = session.dataDirectory();
        this.gameData = session.gameData();
        this.admirals = session.admirals();
        this.shipArtwork = session.shipArtwork();
        this.clearUsageConfirmation = clearUsageConfirmation;
        this.onAboutRequested = onAboutRequested != null
                ? onAboutRequested
                : () -> AboutDialog.show(ownerWindow(), this.dataDirectory, this.openDataFolder);

        this.root.getStyleClass().add("aso-shell-root");
        this.contentHost.getStyleClass().add("aso-content-surface");
        this.emptyAdmiralsState = buildEmptyAdmiralsState();

        buildHeaderBar();

        SidebarNav<AdmiralWorkspaceHost.NavTarget> addAdmiralNav = new SidebarNav<>(
                LabelNewAdmiral,
                FluentIcon.PERSON_ADD.node(16));
        addAdmiralNav.setValue(new AdmiralWorkspaceHost.AddAdmiralTarget());

        SidebarNav<AdmiralWorkspaceHost.NavTarget> traitsNav = new SidebarNav<>(
                LabelStarshipTraits,
                FluentIcon.BOOK_STAR.node(16));
        traitsNav.setValue(new AdmiralWorkspaceHost.StarshipTraitsTarget());

        SidebarNav<AdmiralWorkspaceHost.NavTarget> usageNav = new SidebarNav<>(
                LabelShipUsage,
                FluentIcon.CHART.node(16));
        usageNav.setValue(new AdmiralWorkspaceHost.ShipUsageTarget());

        sidebar.getStyleClass().add("aso-sidebar");
        sidebar.setPrefWidth(SIDEBAR_EXPANDED_WIDTH);
        sidebar.setCollapsed(false);
        if (Platform.getPreferences().isReducedMotion()) {
            sidebar.setAnimationDuration(Duration.ZERO);
        }
        sidebar.getItems().setAll(List.of(
                new SidebarSection<>(LabelAdmirals),
                addAdmiralNav,
                new SidebarSection<>(LabelReferenceAndAnalytics),
                traitsNav,
                usageNav));

        this.workspaceHost = deletionConfirmation != null
                ? new AdmiralWorkspaceHost(
                        sidebar,
                        addAdmiralNav,
                        admirals,
                        gameData,
                        dataDirectory,
                        shipArtwork,
                        this::selectAdmiral,
                        this::showEmptyAdmiralsState,
                        deletionConfirmation)
                : new AdmiralWorkspaceHost(
                        sidebar,
                        addAdmiralNav,
                        admirals,
                        gameData,
                        dataDirectory,
                        shipArtwork,
                        this::selectAdmiral,
                        this::showEmptyAdmiralsState);

        sidebar.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
            if (disposed || syncingSidebar || newItem == null || newItem.getValue() == null) {
                return;
            }
            handleSidebarTarget(newItem.getValue());
        });

        root.setTop(headerBar);
        root.setLeft(sidebar);
        root.setCenter(contentHost);
        root.addEventFilter(KeyEvent.KEY_PRESSED, this::handleGlobalShortcut);

        List<Admiral> initialAdmirals = admirals.getAdmirals();
        if (initialAdmirals.isEmpty()) {
            showEmptyAdmiralsState();
        } else {
            selectAdmiral(initialAdmirals.getFirst());
        }
    }

    /**
     * Attaches {@link FluentThemeController}, Stay on Top window binding, and
     * optional Linux {@link HeaderButtonGroup} CSD chrome to a mounted {@link Stage}.
     *
     * @param stage               primary stage hosting this shell
     * @param scene               scene containing {@link #root()}
     * @param extendedStageActive whether {@code StageStyle.EXTENDED} was accepted
     * @param linuxCsdActive      whether Linux CSD caption buttons should be installed
     */
    void attachToStage(Stage stage, Scene scene, boolean extendedStageActive, boolean linuxCsdActive) {
        FxThread.requireApplicationThread("attach ConsoleShell to stage");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(scene, "scene");
        if (disposed) {
            return;
        }
        this.attachedStage = stage;
        boolean useLinuxCsd = extendedStageActive && linuxCsdActive;
        this.themeController = new FluentThemeController(scene, currentThemeMode, useLinuxCsd);
        if (themeController.isReducedMotion()) {
            sidebar.setAnimationDuration(Duration.ZERO);
        }
        stage.setAlwaysOnTop(currentStayOnTop);
        if (useLinuxCsd) {
            this.headerButtonGroup = HeaderButtonGroup.standardGroup();
            this.headerButtonGroup.install(headerBar, stage);
        }
    }

    /**
     * Attempts finalized JavaFX 27 {@link StageStyle#EXTENDED} when supported by
     * the active platform compositor, falling back gracefully to
     * {@link StageStyle#DECORATED} otherwise.
     *
     * @param stage unshown primary stage
     * @return {@code true} if {@code StageStyle.EXTENDED} is supported and configured
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    static boolean configureStageStyle(Stage stage) {
        return configureStageStyle(stage, () -> Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW));
    }

    /**
     * Package-private seam injecting extended-window capability detection for
     * deterministic Headless Glass fallback tests.
     *
     * @param stage                   unshown primary stage
     * @param extendedWindowSupported capability probe reporting extended-window support
     * @return {@code true} if {@code StageStyle.EXTENDED} is supported and configured
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    static boolean configureStageStyle(Stage stage, BooleanSupplier extendedWindowSupported) {
        FxThread.requireApplicationThread("configure stage style");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(extendedWindowSupported, "extendedWindowSupported");
        if (!extendedWindowSupported.getAsBoolean()) {
            initDecoratedFallback(stage);
            return false;
        }
        try {
            stage.initStyle(StageStyle.EXTENDED);
            return true;
        } catch (RuntimeException fallback) {
            initDecoratedFallback(stage);
            return false;
        }
    }

    private static void initDecoratedFallback(Stage stage) {
        try {
            stage.initStyle(StageStyle.DECORATED);
        } catch (RuntimeException ignored) {
            // Stage already initialized with a style (e.g. reused test stage).
        }
    }

    /** Reports whether the host OS is Linux (where AtlantaFX CSD buttons are installed). */
    static boolean isLinuxOs() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    /** Returns the root scene-graph node for mounting inside a {@link Scene}. */
    Parent root() {
        return root;
    }

    /** Returns the JavaFX 27 {@link HeaderBar} owned by this shell. */
    HeaderBar headerBar() {
        return headerBar;
    }

    /** Returns the collapsible AtlantaFX 3.0.0 {@link Sidebar}. */
    Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar() {
        return sidebar;
    }

    /** Returns the currently selected {@link ThemeMode} (thread-safe read for teardown). */
    ThemeMode themeMode() {
        return currentThemeMode;
    }

    /** Reports whether Stay on Top is currently enabled (thread-safe read for teardown). */
    boolean isStayOnTop() {
        return currentStayOnTop;
    }

    /** Reports whether the navigation Sidebar is currently collapsed. */
    boolean isSidebarCollapsed() {
        return sidebar.isCollapsed();
    }

    /**
     * Idempotently releases Linux CSD chrome, {@link FluentThemeController}
     * platform listeners, {@link AdmiralWorkspaceHost} and all retained
     * workspaces, and retained top-level reference views.
     */
    void dispose() {
        FxThread.requireApplicationThread("dispose ConsoleShell");
        if (disposed) {
            return;
        }
        disposed = true;
        if (headerButtonGroup != null && attachedStage != null) {
            headerButtonGroup.uninstall(headerBar, attachedStage);
            headerButtonGroup = null;
        }
        if (themeController != null) {
            themeController.dispose();
            themeController = null;
        }
        workspaceHost.dispose();
        if (shipUsageView != null) {
            shipUsageView.dispose();
            shipUsageView = null;
        }
        if (starshipTraitsView != null) {
            starshipTraitsView.dispose();
            starshipTraitsView = null;
        }
        attachedStage = null;
    }

    private void buildHeaderBar() {
        headerBar.getStyleClass().add("aso-header-bar");

        Button sidebarToggle = new Button("", FluentIcon.NAVIGATION.node(16));
        sidebarToggle.getStyleClass().add("aso-header-chip");
        sidebarToggle.setTooltip(new Tooltip(DescToggleSidebar));
        sidebarToggle.setOnAction(event -> toggleSidebar());

        HBox brand = new HBox(8, UiImages.appIcon(20), buildTitleLabel());
        brand.setAlignment(Pos.CENTER_LEFT);
        HeaderBar.setDragType(brand, HeaderDragType.DRAGGABLE_SUBTREE);

        Region dragSpacer = new Region();
        HBox.setHgrow(dragSpacer, Priority.ALWAYS);
        HeaderBar.setDragType(dragSpacer, HeaderDragType.DRAGGABLE);

        // Fixed-width icon-only Stay on Top toggle (no shifting "Pinned" text; #117).
        stayOnTopToggle.setText("");
        stayOnTopToggle.getStyleClass().add("aso-header-chip");
        stayOnTopToggle.setMinWidth(STAY_ON_TOP_BUTTON_WIDTH);
        stayOnTopToggle.setPrefWidth(STAY_ON_TOP_BUTTON_WIDTH);
        stayOnTopToggle.setMaxWidth(STAY_ON_TOP_BUTTON_WIDTH);
        stayOnTopToggle.setTooltip(stayOnTopTooltip);
        stayOnTopToggle.setSelected(currentStayOnTop);
        stayOnTopToggle.setOnAction(event -> setStayOnTop(stayOnTopToggle.isSelected()));
        refreshStayOnTopVisual();

        // Fixed min-width cycling Theme button (System -> Light -> Dark -> System).
        themeModeButton.getStyleClass().add("aso-header-chip");
        themeModeButton.setMinWidth(THEME_BUTTON_MIN_WIDTH);
        themeModeButton.setPrefWidth(THEME_BUTTON_MIN_WIDTH);
        themeModeButton.setTooltip(new Tooltip(DESC_THEME_CYCLE));
        themeModeButton.setOnAction(event -> cycleThemeMode());
        refreshThemeVisual();

        Button aboutButton = new Button("", FluentIcon.INFO.node(15));
        aboutButton.getStyleClass().add("aso-header-chip");
        aboutButton.setTooltip(new Tooltip(DescInfo));
        aboutButton.setOnAction(event -> openAbout());

        HBox centerRow = new HBox(
                6,
                sidebarToggle,
                brand,
                dragSpacer,
                stayOnTopToggle,
                themeModeButton,
                aboutButton);
        centerRow.setAlignment(Pos.CENTER_LEFT);
        centerRow.setPadding(new Insets(0, 6, 0, 2));
        headerBar.setCenter(centerRow);
    }

    private static Label buildTitleLabel() {
        Label title = new Label(Title);
        title.getStyleClass().add("aso-app-title");
        return title;
    }

    private VBox buildEmptyAdmiralsState() {
        Label heading = new Label(TitleEmptyAdmirals);
        heading.getStyleClass().add("aso-section-title");

        Label hint = new Label("Create an Admiral to manage your Ship Roster and plan Admiralty Assignments.");
        hint.getStyleClass().add("aso-muted-label");
        hint.setWrapText(true);

        Button createCta = new Button(LabelCreateFirstAdmiral, FluentIcon.PERSON_ADD.node(16));
        createCta.getStyleClass().add("aso-accent-button");
        createCta.setMinWidth(Region.USE_PREF_SIZE);
        createCta.setOnAction(event -> createNewAdmiral());

        VBox box = new VBox(12, FluentIcon.PEOPLE.node(36), heading, hint, createCta);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(32));
        return box;
    }

    private void handleSidebarTarget(AdmiralWorkspaceHost.NavTarget target) {
        switch (target) {
            case AdmiralWorkspaceHost.AdmiralTarget admiralTarget -> selectAdmiral(admiralTarget.admiral());
            case AdmiralWorkspaceHost.AddAdmiralTarget ignored -> createNewAdmiral();
            case AdmiralWorkspaceHost.StarshipTraitsTarget ignored -> showStarshipTraitsView();
            case AdmiralWorkspaceHost.ShipUsageTarget ignored -> showShipUsageView();
        }
    }

    private void selectAdmiral(Admiral admiral) {
        if (disposed || admiral == null) {
            return;
        }
        SidebarNav<AdmiralWorkspaceHost.NavTarget> nav = workspaceHost.navItemFor(admiral);
        syncingSidebar = true;
        try {
            if (nav != null && sidebar.getSelectionModel().getSelectedItem() != nav) {
                sidebar.getSelectionModel().select(nav);
            }
        } finally {
            syncingSidebar = false;
        }
        AdmiralWorkspace workspace = workspaceHost.workspaceFor(admiral);
        contentHost.getChildren().setAll(workspace);
    }

    private void createNewAdmiral() {
        if (disposed) {
            return;
        }
        Admiral created = workspaceHost.createNewAdmiral();
        AdmiralWorkspace workspace = workspaceHost.workspaceFor(created);
        workspace.focusNameField();
    }

    private void showEmptyAdmiralsState() {
        if (disposed) {
            return;
        }
        syncingSidebar = true;
        try {
            SidebarItem<AdmiralWorkspaceHost.NavTarget> selected = sidebar.getSelectionModel().getSelectedItem();
            if (selected != null && selected.getValue() instanceof AdmiralWorkspaceHost.AdmiralTarget) {
                sidebar.getSelectionModel().clearSelection();
            }
        } finally {
            syncingSidebar = false;
        }
        contentHost.getChildren().setAll(emptyAdmiralsState);
    }

    private void showStarshipTraitsView() {
        if (disposed) {
            return;
        }
        if (starshipTraitsView == null) {
            starshipTraitsView = new GameDataStarshipTraitsView(gameData, shipArtwork);
        }
        contentHost.getChildren().setAll(starshipTraitsView);
    }

    private void showShipUsageView() {
        if (disposed) {
            return;
        }
        if (shipUsageView == null) {
            shipUsageView = clearUsageConfirmation != null
                    ? new ShipUsageView(admirals, shipArtwork, clearUsageConfirmation)
                    : new ShipUsageView(admirals, shipArtwork);
        }
        contentHost.getChildren().setAll(shipUsageView);
    }

    private void toggleSidebar() {
        if (disposed) {
            return;
        }
        sidebar.setCollapsed(!sidebar.isCollapsed());
    }

    private void toggleStayOnTop() {
        if (disposed) {
            return;
        }
        setStayOnTop(!currentStayOnTop);
    }

    private void setStayOnTop(boolean pinned) {
        currentStayOnTop = pinned;
        if (stayOnTopToggle.isSelected() != pinned) {
            stayOnTopToggle.setSelected(pinned);
        }
        refreshStayOnTopVisual();
        if (attachedStage != null) {
            attachedStage.setAlwaysOnTop(pinned);
        }
    }

    private void refreshStayOnTopVisual() {
        stayOnTopToggle.setGraphic(currentStayOnTop
                ? FluentIcon.PIN_FILLED.node(15)
                : FluentIcon.PIN.node(15));
        stayOnTopTooltip.setText(currentStayOnTop ? DescStayOnTopActive : DescStayOnTop);
    }

    private void cycleThemeMode() {
        if (disposed) {
            return;
        }
        currentThemeMode = currentThemeMode.next();
        refreshThemeVisual();
        if (themeController != null) {
            themeController.setThemeMode(currentThemeMode);
        }
    }

    private void refreshThemeVisual() {
        switch (currentThemeMode) {
            case SYSTEM -> {
                themeModeButton.setGraphic(FluentIcon.THEME_SYSTEM.node(15));
                themeModeButton.setText(LabelThemeSystem);
            }
            case LIGHT -> {
                themeModeButton.setGraphic(FluentIcon.THEME_LIGHT.node(15));
                themeModeButton.setText(LabelThemeLight);
            }
            case DARK -> {
                themeModeButton.setGraphic(FluentIcon.THEME_DARK.node(15));
                themeModeButton.setText(LabelThemeDark);
            }
        }
    }

    private void openAbout() {
        if (disposed) {
            return;
        }
        onAboutRequested.run();
    }

    private void handleGlobalShortcut(KeyEvent event) {
        if (disposed || event.isConsumed()) {
            return;
        }
        KeyCode code = event.getCode();
        if (code == KeyCode.F1
                && !event.isShortcutDown()
                && !event.isShiftDown()
                && !event.isAltDown()
                && !event.isControlDown()
                && !event.isMetaDown()) {
            openAbout();
            event.consume();
            return;
        }
        if (event.isShortcutDown() && !event.isShiftDown() && !event.isAltDown()) {
            if (code == KeyCode.N) {
                createNewAdmiral();
                event.consume();
            } else if (code == KeyCode.BACK_SLASH) {
                toggleSidebar();
                event.consume();
            }
            return;
        }
        if (event.isShortcutDown() && event.isShiftDown() && !event.isAltDown() && code == KeyCode.T) {
            toggleStayOnTop();
            event.consume();
        }
    }

    private Window ownerWindow() {
        if (attachedStage != null) {
            return attachedStage;
        }
        return root.getScene() != null ? root.getScene().getWindow() : null;
    }
}
