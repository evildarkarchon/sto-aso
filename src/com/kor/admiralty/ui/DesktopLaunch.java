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
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.net.URL;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Coordinates JavaFX stage mounting, uncaught exception marshalling onto the FX
 * Application Thread, and once-only {@link AppSession} teardown across window
 * close and {@code Application.stop()} backstop (ADR-0009).
 */
final class DesktopLaunch {

    private static final System.Logger LOGGER = System.getLogger(DesktopLaunch.class.getName());
    private static final double DEFAULT_WIDTH = 1280.0;
    private static final double DEFAULT_HEIGHT = 800.0;

    private DesktopLaunch() {
    }

    /**
     * Mounts a {@link ConsoleShell} onto {@code stage} on the JavaFX Application
     * Thread, wires once-only teardown on {@code WINDOW_CLOSE_REQUEST} and
     * {@code WINDOW_HIDDEN}, installs an FX-safe uncaught exception handler, and
     * shows the stage.
     *
     * @param stage         primary JavaFX stage
     * @param sessionHandle opened application session handle
     * @param shellFactory  factory creating the {@link ConsoleShell}
     * @param errorReporter callback reporting fatal construction or uncaught failures on the FX thread
     * @return idempotent teardown runnable suitable for {@code Application.stop()}
     */
    static Runnable mount(
            Stage stage,
            SessionHandle sessionHandle,
            Function<AppSession, ConsoleShell> shellFactory,
            ErrorReporter errorReporter) {
        FxThread.requireApplicationThread("mount AdmiraltyConsole");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(sessionHandle, "sessionHandle");
        Objects.requireNonNull(shellFactory, "shellFactory");
        Objects.requireNonNull(errorReporter, "errorReporter");

        Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        boolean handlerInstalled = false;
        ConsoleShell shell = null;
        try {
            AppSession session = Objects.requireNonNull(sessionHandle.session(), "session");
            Path dataDirectory = session.dataDirectory();
            shell = Objects.requireNonNull(shellFactory.apply(session), "shell");
            ConsoleShell mountedShell = shell;
            Runnable teardownOnce = createOnceOnlyTeardown(mountedShell, sessionHandle, dataDirectory);

            Scene scene = new Scene(mountedShell.root(), DEFAULT_WIDTH, DEFAULT_HEIGHT);
            URL overridesCss = Strings.class.getResource("fluent-overrides.css");
            if (overridesCss != null) {
                scene.getStylesheets().add(overridesCss.toExternalForm());
            }
            stage.setTitle(Strings.AdmiraltyConsole.Title);
            stage.setScene(scene);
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
     * Default Phase 2A error reporter logging via {@link System.Logger} and
     * presenting a modal JavaFX error alert (replaced by {@code ErrorDialog} in Phase 2E).
     *
     * @param owner owning stage, or {@code null}
     * @param cause failure to report
     */
    static void logAndReportError(Stage owner, Throwable cause) {
        LOGGER.log(System.Logger.Level.ERROR, Strings.AdmiraltyConsole.TitleError, cause);
        Alert alert = new Alert(Alert.AlertType.ERROR);
        if (owner != null && owner.isShowing()) {
            alert.initOwner(owner);
        }
        alert.setTitle(Strings.ErrorDialog.TitleError);
        alert.setHeaderText(Strings.AdmiraltyConsole.TitleError);
        alert.setContentText(cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
        alert.showAndWait();
    }

    private static Runnable createOnceOnlyTeardown(
            ConsoleShell shell,
            SessionHandle sessionHandle,
            Path dataDirectory) {
        AtomicBoolean tornDown = new AtomicBoolean();
        return () -> {
            if (!tornDown.compareAndSet(false, true)) {
                return;
            }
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

    /** Presents startup, construction, and uncaught failures on the FX Application Thread. */
    @FunctionalInterface
    interface ErrorReporter {
        void report(Stage owner, Throwable cause);
    }
}
