/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppBootstrapException;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Coordinates JavaFX stage mounting, {@link UserPreferencesStore} loading and
 * conditional saving, theme application before {@code Stage.show()}, clamped
 * window-bounds restoration, coalesced {@code lastNormalBounds} tracking,
 * FX-safe uncaught exception marshalling, and once-only teardown across
 * {@code WINDOW_CLOSE_REQUEST}, {@code WINDOW_HIDDEN}, and
 * {@code Application.stop()} backstop (ADR-0009, #115, #127).
 */
final class DesktopLaunch {

    private static final System.Logger LOGGER = System.getLogger(DesktopLaunch.class.getName());

    private DesktopLaunch() {
    }

    /**
     * Production entry point mounting {@link ConsoleShell} onto {@code stage}
     * with live JavaFX {@link Screen} visual bounds and platform-appropriate CSD chrome.
     */
    static Runnable mount(
            Stage stage,
            SessionHandle sessionHandle,
            UserPreferencesStore preferencesStore,
            Consumer<Path> openDataFolder,
            ErrorReporter errorReporter) {
        return mount(
                stage,
                sessionHandle,
                preferencesStore,
                ScreenGeometryProvider.javafxScreens(),
                DesktopLaunch::createDefaultShell,
                openDataFolder,
                errorReporter,
                ConsoleShell.isLinuxOs());
    }

    /**
     * Testable mounting seam accepting injectable preferences store, display
     * geometry, shell factory, data-folder callback, error reporter, and Linux CSD flag.
     */
    static Runnable mount(
            Stage stage,
            SessionHandle sessionHandle,
            UserPreferencesStore preferencesStore,
            ScreenGeometryProvider screenGeometry,
            ShellFactory shellFactory,
            Consumer<Path> openDataFolder,
            ErrorReporter errorReporter,
            boolean linuxCsdActive) {
        FxThread.requireApplicationThread("mount AdmiraltyConsole");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(sessionHandle, "sessionHandle");
        Objects.requireNonNull(preferencesStore, "preferencesStore");
        Objects.requireNonNull(screenGeometry, "screenGeometry");
        Objects.requireNonNull(shellFactory, "shellFactory");
        Objects.requireNonNull(openDataFolder, "openDataFolder");
        Objects.requireNonNull(errorReporter, "errorReporter");

        Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        boolean handlerInstalled = false;
        ConsoleShell shell = null;
        try {
            AppSession session = Objects.requireNonNull(sessionHandle.session(), "session");
            Path dataDirectory = session.dataDirectory();
            UserPreferencesStore.LoadResult loadResult = preferencesStore.load(dataDirectory);
            UserPreferences loadedPreferences = loadResult.preferences();

            List<WindowBounds> allScreens = screenGeometry.allVisualBounds();
            WindowBounds primaryScreen = screenGeometry.primaryVisualBounds();
            WindowPlacement placement = WindowPlacement.resolve(
                    loadedPreferences.windowBounds(),
                    loadedPreferences.maximized(),
                    allScreens,
                    primaryScreen);
            WindowBounds targetScreen = WindowPlacement.targetScreenFor(
                    loadedPreferences.windowBounds(),
                    allScreens,
                    primaryScreen);
            double effectiveMinWidth = WindowPlacement.effectiveMinWidth(targetScreen);
            double effectiveMinHeight = WindowPlacement.effectiveMinHeight(targetScreen);

            boolean extendedStyleActive = ConsoleShell.configureStageStyle(stage);
            stage.setTitle(Strings.AdmiraltyConsole.Title);
            stage.getIcons().setAll(UiImages.appImage());

            shell = Objects.requireNonNull(
                    shellFactory.create(
                            session,
                            loadedPreferences.themeMode(),
                            loadedPreferences.stayOnTop(),
                            openDataFolder),
                    "shell");

            WindowBounds normalBounds = placement.normalBounds();
            Scene scene = new Scene(shell.root(), normalBounds.width(), normalBounds.height());
            // Apply themeMode & Stay on Top BEFORE Stage.show() to avoid Light->Dark flash (#115).
            shell.attachToStage(stage, scene, extendedStyleActive, linuxCsdActive);

            stage.setScene(scene);
            stage.setMinWidth(effectiveMinWidth);
            stage.setMinHeight(effectiveMinHeight);
            stage.setX(normalBounds.x());
            stage.setY(normalBounds.y());
            stage.setWidth(normalBounds.width());
            stage.setHeight(normalBounds.height());

            BoundsTracker boundsTracker = new BoundsTracker(stage, normalBounds, placement.maximized());
            if (placement.maximized()) {
                stage.setMaximized(true);
            }

            ConsoleShell mountedShell = shell;
            Runnable teardownOnce = createOnceOnlyTeardown(
                    stage,
                    mountedShell,
                    sessionHandle,
                    dataDirectory,
                    preferencesStore,
                    loadResult,
                    boundsTracker);

            stage.addEventHandler(WindowEvent.WINDOW_CLOSE_REQUEST, event -> teardownOnce.run());
            stage.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> teardownOnce.run());

            Thread.setDefaultUncaughtExceptionHandler(createUncaughtExceptionHandler(stage, errorReporter));
            handlerInstalled = true;
            stage.show();
            return teardownOnce;
        } catch (RuntimeException failure) {
            if (handlerInstalled) {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler);
            }
            disposeQuietly(shell);
            closeSessionSuppressingFailure(sessionHandle, failure);
            errorReporter.report(null, failure);
            return () -> {
                // Startup aborted before mounting; nothing remains to tear down.
            };
        } catch (Error failure) {
            if (handlerInstalled) {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler);
            }
            disposeQuietly(shell);
            closeSessionSuppressingFailure(sessionHandle, failure);
            throw failure;
        }
    }

    /** Creates the production {@link ConsoleShell} with restored theme, pin, and folder callback. */
    static ConsoleShell createDefaultShell(
            AppSession session,
            ThemeMode initialThemeMode,
            boolean initialStayOnTop,
            Consumer<Path> openDataFolder) {
        return new ConsoleShell(session, initialThemeMode, initialStayOnTop, openDataFolder);
    }

    /**
     * Reports a startup failure captured off-FX on the JavaFX Application Thread
     * without mounting a shell or persisting user state.
     *
     * @param cause         startup failure
     * @param errorReporter callback presenting the failure on the FX thread
     */
    static void reportStartupFailure(Throwable cause, ErrorReporter errorReporter) {
        FxThread.requireApplicationThread("report startup failure");
        Objects.requireNonNull(cause, "cause");
        Objects.requireNonNull(errorReporter, "errorReporter");
        errorReporter.report(null, cause);
    }

    /**
     * Creates an FX-safe uncaught exception handler that marshals background
     * failures onto the JavaFX Application Thread.
     *
     * @param owner         owning stage, or {@code null}
     * @param errorReporter callback presenting the failure on the FX thread
     * @return uncaught exception handler
     */
    static Thread.UncaughtExceptionHandler createUncaughtExceptionHandler(
            Stage owner,
            ErrorReporter errorReporter) {
        Objects.requireNonNull(errorReporter, "errorReporter");
        return (thread, cause) -> {
            if (Platform.isFxApplicationThread()) {
                errorReporter.report(owner, cause);
            } else {
                try {
                    Platform.runLater(() -> errorReporter.report(owner, cause));
                } catch (IllegalStateException toolkitExited) {
                    LOGGER.log(System.Logger.Level.ERROR, Strings.AdmiraltyConsole.TitleError, cause);
                }
            }
        };
    }

    /**
     * Production error reporter logging via {@link System.Logger} and presenting
     * modal {@link ErrorDialog}.
     *
     * @param owner owning stage, or {@code null}
     * @param cause failure to report
     */
    static void logAndReportError(Stage owner, Throwable cause) {
        LOGGER.log(System.Logger.Level.ERROR, Strings.AdmiraltyConsole.TitleError, cause);
        ErrorDialog.show(owner, cause);
    }

    private static Runnable createOnceOnlyTeardown(
            Stage stage,
            ConsoleShell shell,
            SessionHandle sessionHandle,
            Path dataDirectory,
            UserPreferencesStore preferencesStore,
            UserPreferencesStore.LoadResult loadResult,
            BoundsTracker boundsTracker) {
        AtomicBoolean tornDown = new AtomicBoolean();
        return () -> {
            if (!tornDown.compareAndSet(false, true)) {
                return;
            }
            // Capture final UserPreferences before hide/disposal mutates stage state.
            UserPreferences snapshot = boundsTracker.captureFinalPreferences(stage, shell);
            boundsTracker.detach(stage);

            disposeQuietly(shell);

            try {
                sessionHandle.saveAndClose();
            } catch (AdmiralsStoreException cause) {
                LOGGER.log(
                        System.Logger.Level.WARNING,
                        String.format(Strings.ErrorDialog.ErrorWriting, dataDirectory),
                        cause);
            } catch (RuntimeException cause) {
                LOGGER.log(
                        System.Logger.Level.WARNING,
                        "Unable to save and close application session for " + dataDirectory,
                        cause);
            }

            // Persist preferences independently so neither save can block the other or exit.
            if (!loadResult.clean() || !snapshot.equals(loadResult.preferences())) {
                try {
                    preferencesStore.save(dataDirectory, snapshot);
                } catch (IOException | RuntimeException cause) {
                    LOGGER.log(
                            System.Logger.Level.WARNING,
                            "Unable to save user preferences to " + dataDirectory,
                            cause);
                }
            }
        };
    }

    private static void disposeQuietly(ConsoleShell shell) {
        if (shell == null) {
            return;
        }
        try {
            shell.dispose();
        } catch (RuntimeException cause) {
            LOGGER.log(System.Logger.Level.WARNING, "Unable to dispose ConsoleShell cleanly.", cause);
        }
    }

    private static void closeSessionSuppressingFailure(SessionHandle sessionHandle, Throwable primaryFailure) {
        try {
            sessionHandle.close();
        } catch (RuntimeException | Error closeFailure) {
            primaryFailure.addSuppressed(closeFailure);
        }
    }

    /**
     * Tracks {@code lastNormalBounds} via coalesced {@link Platform#runLater}
     * sampling so maximize/iconify/fullscreen transitions preserve valid
     * pre-maximized bounds (#115).
     */
    private static final class BoundsTracker {

        private final AtomicBoolean captureScheduled = new AtomicBoolean();
        private final ChangeListener<Number> geometryListener;
        private final ChangeListener<Boolean> maximizedListener;

        private volatile WindowBounds lastNormalBounds;
        private volatile boolean lastMaximized;
        private volatile boolean detached;

        private BoundsTracker(Stage stage, WindowBounds initialNormalBounds, boolean initialMaximized) {
            this.lastNormalBounds = initialNormalBounds;
            this.lastMaximized = initialMaximized;
            this.geometryListener = (obs, oldVal, newVal) -> scheduleCapture(stage);
            this.maximizedListener = (obs, oldVal, newVal) -> {
                if (!detached && stage.isShowing() && newVal != null) {
                    lastMaximized = newVal;
                }
            };
            stage.xProperty().addListener(geometryListener);
            stage.yProperty().addListener(geometryListener);
            stage.widthProperty().addListener(geometryListener);
            stage.heightProperty().addListener(geometryListener);
            stage.maximizedProperty().addListener(maximizedListener);
        }

        private void scheduleCapture(Stage stage) {
            if (detached) {
                return;
            }
            if (captureScheduled.compareAndSet(false, true)) {
                try {
                    Platform.runLater(() -> {
                        captureScheduled.set(false);
                        captureNormalBoundsIfEligible(stage);
                    });
                } catch (IllegalStateException toolkitExited) {
                    captureScheduled.set(false);
                }
            }
        }

        private void captureNormalBoundsIfEligible(Stage stage) {
            if (detached
                    || !stage.isShowing()
                    || stage.isMaximized()
                    || stage.isIconified()
                    || stage.isFullScreen()) {
                return;
            }
            double x = stage.getX();
            double y = stage.getY();
            double width = stage.getWidth();
            double height = stage.getHeight();
            if (Double.isFinite(x) && Double.isFinite(y)
                    && Double.isFinite(width) && Double.isFinite(height)
                    && width > 0.0 && height > 0.0) {
                lastNormalBounds = new WindowBounds(x, y, width, height);
            }
        }

        private UserPreferences captureFinalPreferences(Stage stage, ConsoleShell shell) {
            if (Platform.isFxApplicationThread()) {
                captureNormalBoundsIfEligible(stage);
                if (stage.isShowing()) {
                    lastMaximized = stage.isMaximized();
                }
            }
            return new UserPreferences(
                    shell.themeMode(),
                    shell.isStayOnTop(),
                    Optional.ofNullable(lastNormalBounds),
                    lastMaximized);
        }

        private void detach(Stage stage) {
            detached = true;
            if (Platform.isFxApplicationThread()) {
                stage.xProperty().removeListener(geometryListener);
                stage.yProperty().removeListener(geometryListener);
                stage.widthProperty().removeListener(geometryListener);
                stage.heightProperty().removeListener(geometryListener);
                stage.maximizedProperty().removeListener(maximizedListener);
            }
        }
    }

    /** Session lifecycle boundary delegating to one opened {@link AppSession}. */
    interface SessionHandle {
        AppSession session();

        void saveAndClose() throws AdmiralsStoreException;

        void close();

        static SessionHandle of(AppSession session) {
            Objects.requireNonNull(session, "session");
            return new SessionHandle() {
                @Override
                public AppSession session() {
                    return session;
                }

                @Override
                public void saveAndClose() throws AdmiralsStoreException {
                    session.saveAndClose();
                }

                @Override
                public void close() {
                    session.close();
                }
            };
        }
    }

    /** Opens one {@link AppSession} off the JavaFX Application Thread. */
    @FunctionalInterface
    interface SessionOpener {
        SessionHandle open() throws AppBootstrapException;
    }

    /** Constructs the {@link ConsoleShell} with restored theme, pin, and folder callback. */
    @FunctionalInterface
    interface ShellFactory {
        ConsoleShell create(
                AppSession session,
                ThemeMode initialThemeMode,
                boolean initialStayOnTop,
                Consumer<Path> openDataFolder);
    }

    /** Supplies attached display visual bounds decoupled from {@link Screen} for tests. */
    interface ScreenGeometryProvider {
        List<WindowBounds> allVisualBounds();

        WindowBounds primaryVisualBounds();

        static ScreenGeometryProvider javafxScreens() {
            return new ScreenGeometryProvider() {
                @Override
                public List<WindowBounds> allVisualBounds() {
                    List<Screen> screens = Screen.getScreens();
                    List<WindowBounds> bounds = new ArrayList<>(screens.size());
                    for (Screen screen : screens) {
                        toWindowBounds(screen.getVisualBounds()).ifPresent(bounds::add);
                    }
                    return List.copyOf(bounds);
                }

                @Override
                public WindowBounds primaryVisualBounds() {
                    Screen primary = Screen.getPrimary();
                    if (primary == null) {
                        return null;
                    }
                    return toWindowBounds(primary.getVisualBounds()).orElse(null);
                }
            };
        }

        private static Optional<WindowBounds> toWindowBounds(Rectangle2D rect) {
            if (rect == null) {
                return Optional.empty();
            }
            double x = rect.getMinX();
            double y = rect.getMinY();
            double w = rect.getWidth();
            double h = rect.getHeight();
            if (!Double.isFinite(x) || !Double.isFinite(y)
                    || !Double.isFinite(w) || !Double.isFinite(h)
                    || w <= 0.0 || h <= 0.0) {
                return Optional.empty();
            }
            return Optional.of(new WindowBounds(x, y, w, h));
        }
    }

    /** Presents startup, construction, and uncaught failures on the FX Application Thread. */
    @FunctionalInterface
    interface ErrorReporter {
        void report(Stage owner, Throwable cause);
    }
}
