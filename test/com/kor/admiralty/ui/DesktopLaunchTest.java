/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.AppBootstrapException;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.Globals;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Strings;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Phase 2A JavaFX {@link DesktopLaunch} and {@link ConsoleShell}
 * lifecycle, FX-thread confinement, once-only teardown, and uncaught exception
 * marshalling on OpenJFX 27 Headless Glass.
 */
@FxTest
class DesktopLaunchTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

    @TempDir
    Path tempDir;

    private final List<AppSession> openedSessions = new ArrayList<>();
    private Thread.UncaughtExceptionHandler previousUncaughtHandler;

    @BeforeEach
    void captureUncaughtHandler() {
        previousUncaughtHandler = Thread.getDefaultUncaughtExceptionHandler();
    }

    @AfterEach
    void restoreProcessState() {
        Thread.setDefaultUncaughtExceptionHandler(previousUncaughtHandler);
        for (AppSession session : openedSessions) {
            try {
                session.close();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup for opened test sessions.
            }
        }
        openedSessions.clear();
    }

    @Test
    void consoleShellRequiresFxApplicationThreadAndDisposesIdempotently() throws Exception {
        Path dataDir = prepareGameDataDirectory("shell-fx-thread");
        AppSession session = openTestSession(dataDir);

        assertThrows(IllegalStateException.class, () -> new ConsoleShell(session));

        FxToolkitExtension.fxRunAndWait(() -> {
            ConsoleShell shell = new ConsoleShell(session);
            assertNotNull(shell.root());
            assertTrue(shell.root().getStyleClass().contains("aso-shell-root"));
            assertDoesNotThrow(shell::dispose);
            assertDoesNotThrow(shell::dispose);
        });
    }

    @Test
    void startupFailureReportsOnFxThreadWithNullOwner() {
        AppBootstrapException failure = new AppBootstrapException("Missing ships.csv", new IOException("not found"));
        AtomicBoolean reportedOnFx = new AtomicBoolean();
        AtomicReference<Stage> reportedOwner = new AtomicReference<>();
        AtomicReference<Throwable> reportedCause = new AtomicReference<>();

        FxToolkitExtension.fxRunAndWait(() ->
                DesktopLaunch.reportStartupFailure(failure, (owner, cause) -> {
                    reportedOnFx.set(Platform.isFxApplicationThread());
                    reportedOwner.set(owner);
                    reportedCause.set(cause);
                }));

        assertAll(
                () -> assertTrue(reportedOnFx.get()),
                () -> assertNull(reportedOwner.get()),
                () -> assertSame(failure, reportedCause.get()));
    }

    @Test
    void mountShowsStageAndTearsDownOnceAcrossCloseAndStopBackstop() throws Exception {
        Path dataDir = prepareGameDataDirectory("mount-teardown");
        AppSession session = openTestSession(dataDir);
        Path admiralsFile = dataDir.resolve(Globals.FILENAME_ADMIRALS);
        Files.deleteIfExists(admiralsFile);
        Admiral admiral = session.admirals().addAdmiral();
        admiral.setName("JavaFX Admiral");
        admiral.setFaction(PlayerFaction.Federation);
        Ship sampleShip = session.gameData().ships().iterator().next();
        ShipArtwork artwork = session.shipArtwork();

        AtomicInteger saveAndCloseCalls = new AtomicInteger();
        DesktopLaunch.SessionHandle countingHandle = new DesktopLaunch.SessionHandle() {
            @Override
            public AppSession session() {
                return session;
            }

            @Override
            public void saveAndClose() throws AdmiralsStoreException {
                saveAndCloseCalls.incrementAndGet();
                session.saveAndClose();
            }

            @Override
            public void close() {
                session.close();
            }
        };

        AtomicReference<Runnable> stopBackstop = new AtomicReference<>();
        AtomicReference<Stage> stageRef = new AtomicReference<>();
        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            stageRef.set(stage);
            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    countingHandle,
                    ConsoleShell::new,
                    (owner, cause) -> fail("Unexpected error reported: " + cause));
            stopBackstop.set(teardown);

            assertEquals(Strings.AdmiraltyConsole.Title, stage.getTitle());
            assertTrue(stage.isShowing());

            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            stage.close();
            teardown.run();
            teardown.run();
        });

        assertAll(
                () -> assertEquals(1, saveAndCloseCalls.get(), "Teardown must invoke saveAndClose() exactly once"),
                () -> assertTrue(Files.isRegularFile(admiralsFile), "saveAndClose() must write admirals.xml"),
                () -> assertThrows(IllegalStateException.class, session::admirals),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    @Test
    void uncaughtBackgroundExceptionMarshalsToErrorReporterOnFxThread() throws Exception {
        Stage stage = FxToolkitExtension.fxCall(() -> FxToolkitExtension.trackStage(new Stage()));
        CountDownLatch reported = new CountDownLatch(1);
        AtomicBoolean reportedOnFx = new AtomicBoolean();
        AtomicReference<Stage> reportedOwner = new AtomicReference<>();
        AtomicReference<Throwable> reportedCause = new AtomicReference<>();

        Thread.UncaughtExceptionHandler handler = DesktopLaunch.createUncaughtExceptionHandler(
                stage,
                (owner, cause) -> {
                    reportedOnFx.set(Platform.isFxApplicationThread());
                    reportedOwner.set(owner);
                    reportedCause.set(cause);
                    reported.countDown();
                });

        RuntimeException boom = new RuntimeException("background boom");
        Thread background = new Thread(() -> handler.uncaughtException(Thread.currentThread(), boom));
        background.start();
        background.join(5_000);

        assertTrue(reported.await(5, TimeUnit.SECONDS), "Uncaught background failure must be marshalled to FX thread");
        assertAll(
                () -> assertTrue(reportedOnFx.get()),
                () -> assertSame(stage, reportedOwner.get()),
                () -> assertSame(boom, reportedCause.get()));
    }

    @Test
    void saveFailureDuringTeardownLogsWarningWithoutPropagating() throws Exception {
        Path dataDir = prepareGameDataDirectory("save-failure");
        AppSession session = openTestSession(dataDir);
        AtomicInteger saveAttempts = new AtomicInteger();
        DesktopLaunch.SessionHandle failingSaveHandle = new DesktopLaunch.SessionHandle() {
            @Override
            public AppSession session() {
                return session;
            }

            @Override
            public void saveAndClose() throws AdmiralsStoreException {
                saveAttempts.incrementAndGet();
                session.close();
                throw new AdmiralsStoreException("Simulated disk failure", new IOException("read-only"));
            }

            @Override
            public void close() {
                session.close();
            }
        };

        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    failingSaveHandle,
                    ConsoleShell::new,
                    (owner, cause) -> fail("Unexpected error dialog during close: " + cause));
            assertDoesNotThrow(teardown::run);
            assertDoesNotThrow(teardown::run);
        });

        assertEquals(1, saveAttempts.get());
    }

    private Path prepareGameDataDirectory(String name) throws IOException {
        Path dir = Files.createDirectories(tempDir.resolve(name));
        for (String filename : GAME_DATA_FILES) {
            try (InputStream fixture = getClass().getResourceAsStream("/gamedata/" + filename)) {
                if (fixture == null) {
                    throw new IOException("Missing test fixture: " + filename);
                }
                Files.copy(fixture, dir.resolve(filename));
            }
        }
        return dir;
    }

    private AppSession openTestSession(Path dataDir) throws Exception {
        AppSession session = new AppBootstrap(dataDir, dataDir).openSessionWithoutRefresh();
        openedSessions.add(session);
        return session;
    }
}
