/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.AppBootstrapException;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Sole public JavaFX GUI entry point for STO Admiralty System Optimizer (ADR-0009).
 * Opens {@link com.kor.admiralty.AppSession} off the FX Application Thread in
 * {@link #init()}, mounts {@link ConsoleShell} via {@link DesktopLaunch} in
 * {@link #start(Stage)}, and retains {@link #stop()} as an idempotent teardown backstop.
 */
public final class AdmiraltyConsole extends Application {

    private volatile DesktopLaunch.SessionHandle openedSession;
    private volatile Throwable startupFailure;
    private volatile Runnable stopBackstop = () -> {
        // No session mounted yet.
    };

    /** Constructs the JavaFX Application instance. */
    public AdmiraltyConsole() {
    }

    /**
     * Launches the JavaFX desktop application.
     *
     * @param args command-line arguments passed through to JavaFX
     */
    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void init() {
        try {
            openedSession = DesktopLaunch.SessionHandle.of(AppBootstrap.forRuntime().openSession());
        } catch (AppBootstrapException | RuntimeException cause) {
            startupFailure = cause;
        }
    }

    @Override
    public void start(Stage primaryStage) {
        Throwable failure = startupFailure;
        if (failure != null) {
            DesktopLaunch.reportStartupFailure(failure, DesktopLaunch::logAndReportError);
            Platform.exit();
            return;
        }
        Consumer<Path> openDataFolder = path -> getHostServices().showDocument(path.toUri().toString());
        stopBackstop = DesktopLaunch.mount(
                primaryStage,
                openedSession,
                new UserPreferencesStore(),
                openDataFolder,
                DesktopLaunch::logAndReportError);
    }

    @Override
    public void stop() {
        stopBackstop.run();
    }
}
