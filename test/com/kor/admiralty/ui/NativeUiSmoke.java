/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.decorations.HeaderButtonGroup;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import com.kor.admiralty.ui.workspace.AdmiralWorkspace;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;
import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;
import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;

/**
 * Opt-in non-headless native OS Glass verification harness invoked by Gradle's
 * {@code nativeUiSmoke} task (#113, #128):
 * <ul>
 *   <li>{@code --smoke}: programmatic verification of real {@code StageStyle.EXTENDED}/{@code HeaderBar}
 *       show/resize/theme/pin/close, Linux CSD {@code HeaderButtonGroup} and {@code DECORATED} fallback,
 *       real modal {@code showAndWait()} accept/cancel/close on selection &amp; confirmation dialogs,
 *       and {@code AboutDialog} {@code "Open Data Folder"} callback wiring.</li>
 *   <li>{@code --interactive}: launches a live native window populated with the deterministic fixture
 *       for manual OS walkthrough (Windows 11 Snap Layouts, macOS traffic lights, Linux CSD, live
 *       OS Light/Dark/accent transitions, HiDPI scaling, keyboard shortcuts, and native {@code FileChooser}).</li>
 * </ul>
 */
public final class NativeUiSmoke {

    private static final long MODAL_TIMEOUT_MS = 8_000L;

    enum Mode {
        SMOKE,
        INTERACTIVE
    }

    private NativeUiSmoke() {
    }

    /**
     * Parses the single required mode flag ({@code --smoke} or {@code --interactive}).
     *
     * @param args CLI arguments
     * @return parsed execution mode
     * @throws IllegalArgumentException if arguments are missing, duplicated, or unrecognized
     */
    static Mode parseMode(String[] args) {
        Objects.requireNonNull(args, "args");
        if (args.length != 1 || args[0] == null) {
            throw new IllegalArgumentException(
                    "Expected exactly one mode flag: --smoke or --interactive");
        }
        return switch (args[0]) {
            case "--smoke" -> Mode.SMOKE;
            case "--interactive" -> Mode.INTERACTIVE;
            default -> throw new IllegalArgumentException(
                    "Unsupported nativeUiSmoke option '" + args[0] + "'. Use --smoke or --interactive.");
        };
    }

    /** Entry point invoked by Gradle's {@code nativeUiSmoke} task. */
    public static void main(String[] args) throws Exception {
        Mode mode = parseMode(args);
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalStateException(
                    "nativeUiSmoke requires non-headless execution (-Djava.awt.headless=false)");
        }
        if ("headless".equalsIgnoreCase(System.getProperty("glass.platform", ""))) {
            throw new IllegalStateException(
                    "nativeUiSmoke must run on the real OS Glass toolkit, not glass.platform=headless");
        }
        switch (mode) {
            case SMOKE -> runSmoke();
            case INTERACTIVE -> Application.launch(InteractiveApp.class);
        }
    }

    private static void runSmoke() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            started.countDown();
        });
        if (!started.await(15, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for native JavaFX Glass startup");
        }

        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch completed = new CountDownLatch(1);
        try (UiVerificationFixture fixture = UiVerificationFixture.openPopulated()) {
            Platform.runLater(() -> {
                try {
                    executeNativeSmokeChecks(fixture);
                } catch (Throwable thrown) {
                    failure.set(thrown);
                } finally {
                    completed.countDown();
                }
            });
            if (!completed.await(45, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for nativeUiSmoke --smoke verification");
            }
            Throwable thrown = failure.get();
            if (thrown != null) {
                if (thrown instanceof Exception exception) {
                    throw exception;
                }
                if (thrown instanceof Error error) {
                    throw error;
                }
                throw new IllegalStateException(thrown);
            }
        } finally {
            Platform.exit();
        }
    }

    private static void executeNativeSmokeChecks(UiVerificationFixture fixture) {
        AppSession session = fixture.session();
        AtomicReference<Path> openedFolder = new AtomicReference<>();
        ConsoleShell shell = new ConsoleShell(
                session,
                ThemeMode.LIGHT,
                false,
                openedFolder::set);

        Stage primaryStage = new Stage();
        boolean extendedActive = ConsoleShell.configureStageStyle(primaryStage);
        Scene scene = new Scene(shell.root(), 1280, 800);
        shell.attachToStage(primaryStage, scene, extendedActive, ConsoleShell.isLinuxOs());
        primaryStage.setTitle(Title + " [Native Smoke]");
        primaryStage.setScene(scene);
        primaryStage.setWidth(1280);
        primaryStage.setHeight(800);
        primaryStage.show();
        shell.root().applyCss();
        shell.root().layout();

        try {
            require(primaryStage.isShowing(), "Primary native Stage must be showing");
            require(shell.headerBar().getWidth() > 0 && shell.headerBar().getHeight() > 0,
                    "HeaderBar must have positive layout bounds on live OS Stage");
            System.out.println("[PASS] Primary Stage mounted: style=" + primaryStage.getStyle()
                    + " (extendedActive=" + extendedActive + "), headerBar="
                    + Math.round(shell.headerBar().getWidth()) + "x" + Math.round(shell.headerBar().getHeight()));

            // Resize live window and cycle theme & Stay on Top
            primaryStage.setWidth(1120);
            primaryStage.setHeight(720);
            shell.root().applyCss();
            shell.root().layout();
            require(primaryStage.getWidth() >= 1100 && primaryStage.getHeight() >= 700,
                    "Primary native Stage resize failed: "
                            + primaryStage.getWidth() + "x" + primaryStage.getHeight());

            ToggleButton pinToggle = FxTestNodes.descendants(shell.headerBar(), ToggleButton.class).getFirst();
            pinToggle.fire();
            require(primaryStage.isAlwaysOnTop() && shell.isStayOnTop(),
                    "Stay on Top toggle must pin the live native Stage");
            pinToggle.fire();
            require(!primaryStage.isAlwaysOnTop() && !shell.isStayOnTop(),
                    "Stay on Top toggle must unpin the live native Stage");

            Button themeButton = FxTestNodes.descendants(shell.headerBar(), Button.class).stream()
                    .filter(b -> LabelThemeLight.equals(b.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing Light theme button"));
            themeButton.fire(); // LIGHT -> DARK
            require(shell.themeMode() == ThemeMode.DARK
                    && shell.root().getStyleClass().contains("theme-dark"),
                    "Live theme switch to DARK failed");
            themeButton.fire(); // DARK -> SYSTEM
            themeButton.fire(); // SYSTEM -> LIGHT
            require(shell.themeMode() == ThemeMode.LIGHT
                    && shell.root().getStyleClass().contains("theme-light"),
                    "Live theme cycle back to LIGHT failed");
            System.out.println("[PASS] Live Stage resize (1120x720), Stay on Top toggle, and Theme cycle verified");

            // Linux CSD install/uninstall & StageStyle.DECORATED fallback verification
            verifyLinuxCsdAndDecoratedFallback(session);
            System.out.println("[PASS] Linux CSD HeaderButtonGroup install/uninstall and DECORATED fallback verified");

            // Real StageStyle.DECORATED modal showAndWait() accept / cancel / close on ShipFilterViews
            ShipFilterViews filterViews = new ShipFilterViews(session.shipArtwork());
            Admiral picard = session.admirals().getAdmirals().getFirst();

            // 1. Accept reusable Ship selection
            AtomicReference<StageStyle> acceptStyle = new AtomicReference<>();
            scheduleModalAction(primaryStage, modal -> {
                acceptStyle.set(modal.getStyle());
                require(modal.getModality() == Modality.WINDOW_MODAL, "Selection modal must be WINDOW_MODAL");
                ListView<?> list = FxTestNodes.descendants(modal.getScene().getRoot(), ListView.class).getFirst();
                list.getSelectionModel().select(0);
                modal.getScene().getRoot().applyCss();
                modal.getScene().getRoot().layout();
                Button addButton = FxTestNodes.descendants(modal.getScene().getRoot(), Button.class).stream()
                        .filter(b -> b.getText() != null && b.getText().startsWith("Add (1)"))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing active 'Add (1)' button"));
                require(!addButton.isDisabled() && addButton.isDefaultButton(),
                        "'Add (1)' button must be enabled defaultButton");
                addButton.fire();
            });
            List<Ship> acceptedShips = filterViews.chooseReusableShips(
                    primaryStage, PlayerFaction.Federation, session.gameData().ships(), TitleAddActiveShips);
            require(acceptStyle.get() == StageStyle.DECORATED, "Modal selection stage must be StageStyle.DECORATED");
            require(acceptedShips.size() == 1,
                    "Expected 1 accepted Ship from modal showAndWait(), got " + acceptedShips.size());

            // 2. Cancel One-Time Ship selection
            scheduleModalAction(primaryStage, modal -> {
                require(modal.getStyle() == StageStyle.DECORATED, "One-Time modal must be DECORATED");
                Button cancelButton = findButton(modal, LabelCancel);
                require(cancelButton.isCancelButton(), "Cancel button must be cancelButton");
                cancelButton.fire();
            });
            List<Ship> cancelledShips = filterViews.chooseOneTimeShips(
                    primaryStage, PlayerFaction.Federation, session.gameData().ships(), TitleAddOneTimeShips);
            require(cancelledShips.isEmpty(), "Cancelled modal must return empty Ship list");

            // 3. Close Roster Card selection via OS window close
            scheduleModalAction(primaryStage, modal -> {
                require(modal.getStyle() == StageStyle.DECORATED, "Remove modal must be DECORATED");
                modal.close();
            });
            List<RosterCard> closedCards = filterViews.chooseRosterCards(
                    primaryStage, picard.getRoster().getReusableCards(), TitleRemoveShips);
            require(closedCards.isEmpty(), "Closed modal must return empty RosterCard list");
            System.out.println("[PASS] Real modal showAndWait() accept/cancel/close on ShipFilterViews verified");

            // 4. Cancel-default destructive confirmation modal (Delete Admiral)
            int initialAdmiralCount = session.admirals().getAdmirals().size();
            AdmiralWorkspace workspace = FxTestNodes.descendants(shell.root(), AdmiralWorkspace.class).getFirst();
            Button deleteButton = FxTestNodes.descendants(workspace, Button.class).stream()
                    .filter(b -> LabelDelete.equals(b.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing Delete button on AdmiralWorkspace"));

            scheduleModalAction(primaryStage, modal -> {
                require(modal.getStyle() == StageStyle.DECORATED, "Delete confirmation must be DECORATED");
                Button cancelBtn = findButton(modal, LabelCancel);
                Button deleteConfirmBtn = findButton(modal, "Delete Admiral");
                require(cancelBtn.isDefaultButton() && cancelBtn.isCancelButton(),
                        "Delete confirmation Cancel must be both defaultButton and cancelButton");
                require(!deleteConfirmBtn.isDefaultButton(),
                        "Destructive Delete Admiral button must NOT be defaultButton");
                cancelBtn.fire();
            });
            deleteButton.fire();
            require(session.admirals().getAdmirals().size() == initialAdmiralCount,
                    "Cancelling Delete Admiral confirmation must preserve Admiral");
            System.out.println("[PASS] Cancel-default Delete Admiral confirmation modal showAndWait() verified");

            // 5. AboutDialog modal showAndWait() + "Open Data Folder" callback wiring
            AtomicBoolean stayedOpenAfterFolderClick = new AtomicBoolean(false);
            scheduleModalAction(primaryStage, modal -> {
                require(modal.getStyle() == StageStyle.DECORATED, "AboutDialog must be DECORATED");
                String resolvedVersion = Strings.Version();
                require(resolvedVersion != null && !resolvedVersion.isBlank() && !"unknown".equals(resolvedVersion),
                        "Strings.Version() must resolve to non-null version: " + resolvedVersion);
                boolean hasVersionLabel = FxTestNodes.descendants(modal.getScene().getRoot(), Label.class).stream()
                        .anyMatch(l -> l.getText() != null && l.getText().contains(resolvedVersion));
                require(hasVersionLabel, "AboutDialog must display resolved version " + resolvedVersion);

                Button openFolderBtn = findButton(modal, LabelOpenDataFolder);
                openFolderBtn.fire();
                stayedOpenAfterFolderClick.set(modal.isShowing());

                Button closeBtn = findButton(modal, LabelClose);
                require(closeBtn.isDefaultButton() && closeBtn.isCancelButton(),
                        "AboutDialog Close button must be defaultButton and cancelButton");
                closeBtn.fire();
            });
            AboutDialog.show(primaryStage, fixture.dataDirectory(), openedFolder::set);
            require(fixture.dataDirectory().equals(openedFolder.get()),
                    "AboutDialog 'Open Data Folder' callback did not receive session dataDirectory");
            require(stayedOpenAfterFolderClick.get(),
                    "AboutDialog must stay open after invoking 'Open Data Folder'");
            System.out.println("[PASS] AboutDialog showAndWait(), Strings.Version()=" + Strings.Version()
                    + ", and 'Open Data Folder' wiring verified");
        } finally {
            primaryStage.close();
            shell.dispose();
        }
    }

    private static void verifyLinuxCsdAndDecoratedFallback(AppSession session) {
        // Verify Linux CSD path installs and cleanly uninstalls HeaderButtonGroup on a real Stage
        ConsoleShell csdShell = new ConsoleShell(session, ThemeMode.DARK, false, path -> {});
        Stage csdStage = new Stage();
        boolean csdExtended = ConsoleShell.configureStageStyle(csdStage);
        Scene csdScene = new Scene(csdShell.root(), 960, 600);
        csdShell.attachToStage(csdStage, csdScene, csdExtended, true);
        csdStage.setScene(csdScene);
        csdStage.show();
        try {
            if (csdExtended) {
                require(!FxTestNodes.descendants(csdShell.headerBar(), HeaderButtonGroup.class).isEmpty(),
                        "Linux CSD mode on extended Stage must install HeaderButtonGroup");
            }
        } finally {
            csdStage.close();
            csdShell.dispose();
        }
        require(FxTestNodes.descendants(csdShell.headerBar(), HeaderButtonGroup.class).isEmpty(),
                "Linux CSD HeaderButtonGroup must uninstall on dispose()");

        // Verify DECORATED fallback path when extended windows are unsupported
        ConsoleShell decoratedShell = new ConsoleShell(session, ThemeMode.LIGHT, false, path -> {});
        Stage decoratedStage = new Stage();
        boolean fallbackExtended = ConsoleShell.configureStageStyle(decoratedStage, () -> false);
        require(!fallbackExtended && decoratedStage.getStyle() == StageStyle.DECORATED,
                "Unsupported extended windows must configure StageStyle.DECORATED and return false");
        Scene decoratedScene = new Scene(decoratedShell.root(), 960, 600);
        decoratedShell.attachToStage(decoratedStage, decoratedScene, fallbackExtended, true);
        decoratedStage.setScene(decoratedScene);
        decoratedStage.show();
        try {
            require(decoratedStage.isShowing() && decoratedStage.getStyle() == StageStyle.DECORATED,
                    "DECORATED fallback Stage must show cleanly");
            require(FxTestNodes.descendants(decoratedShell.headerBar(), HeaderButtonGroup.class).isEmpty(),
                    "DECORATED fallback must not install Linux CSD HeaderButtonGroup");
        } finally {
            decoratedStage.close();
            decoratedShell.dispose();
        }
    }

    private static void scheduleModalAction(Stage owner, Consumer<Stage> action) {
        long deadline = System.currentTimeMillis() + MODAL_TIMEOUT_MS;
        Timeline poller = new Timeline();
        poller.setCycleCount(Timeline.INDEFINITE);
        poller.getKeyFrames().add(new KeyFrame(Duration.millis(40), event -> {
            Stage modal = findOwnedShowingModal(owner);
            if (modal != null) {
                poller.stop();
                Platform.runLater(() -> action.accept(modal));
            } else if (System.currentTimeMillis() > deadline) {
                poller.stop();
                for (Window window : List.copyOf(Window.getWindows())) {
                    if (window instanceof Stage stage && stage != owner) {
                        stage.close();
                    }
                }
                throw new AssertionError("Timed out waiting for modal Stage owned by primary Stage");
            }
        }));
        poller.play();
    }

    private static Stage findOwnedShowingModal(Stage owner) {
        for (Window window : Window.getWindows()) {
            if (window instanceof Stage stage
                    && stage != owner
                    && stage.isShowing()
                    && stage.getOwner() == owner
                    && stage.getScene() != null
                    && stage.getScene().getRoot() != null) {
                return stage;
            }
        }
        return null;
    }

    private static Button findButton(Stage stage, String label) {
        return FxTestNodes.descendants(stage.getScene().getRoot(), Button.class).stream()
                .filter(b -> label.equals(b.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button '" + label + "' on modal " + stage.getTitle()));
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * Interactive JavaFX {@link Application} launched by {@code nativeUiSmoke --args="--interactive"}
     * for human OS walkthrough without touching real user data.
     */
    public static final class InteractiveApp extends Application {

        private volatile UiVerificationFixture fixture;
        private volatile Runnable stopBackstop = () -> {};

        public InteractiveApp() {
        }

        @Override
        public void init() throws Exception {
            fixture = UiVerificationFixture.openPopulated();
        }

        @Override
        public void start(Stage primaryStage) {
            UiVerificationFixture activeFixture = Objects.requireNonNull(fixture, "fixture");
            printWalkthroughChecklist(activeFixture.dataDirectory());
            Consumer<Path> openDataFolder = path -> getHostServices().showDocument(path.toUri().toString());
            stopBackstop = DesktopLaunch.mount(
                    primaryStage,
                    DesktopLaunch.SessionHandle.of(activeFixture.session()),
                    new UserPreferencesStore(),
                    openDataFolder,
                    DesktopLaunch::logAndReportError);
        }

        @Override
        public void stop() {
            try {
                stopBackstop.run();
            } finally {
                UiVerificationFixture activeFixture = fixture;
                if (activeFixture != null) {
                    activeFixture.close();
                }
            }
        }

        private static void printWalkthroughChecklist(Path tempDataDir) {
            System.out.println("""
                    ====================================================================
                    STO-ASO Native UI Interactive Walkthrough (--interactive)
                    Isolated temp data dir: %s
                    ====================================================================
                    Manual checklist:
                      1. OS window captions & Windows 11 Snap Layouts (hover maximize) / macOS traffic lights / Linux CSD
                      2. Light / Dark / System theme cycling + live OS Dark/Light & accent color transitions
                      3. HiDPI display scaling (125%% / 150%% / 200%%) crispness on SVG icons & 64x64 Ship Artwork
                      4. Multi-monitor window move/maximize/restore and Stay on Top pin toggle
                      5. Keyboard traversal & shortcuts (Shortcut+N, Shortcut+\\, Shortcut+Shift+T, F1, Ctrl+Tab,
                         Shortcut+1/2/3, Shortcut+P/D, Enter in Primary Ships, ComboBox prefix autocompletion)
                      6. Native FileChooser Export/Import round-trip & About -> Open Data Folder
                    Close the window when finished to clean up the temporary fixture.
                    ====================================================================
                    """.formatted(tempDataDir));
        }
    }
}
