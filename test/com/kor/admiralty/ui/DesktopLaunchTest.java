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
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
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
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.LabelThemeDark;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for {@link DesktopLaunch}: preferences loading, theme
 * application before {@code Stage.show()}, clamped window placement and
 * maximized/normal-bounds restoration, coalesced {@code lastNormalBounds}
 * tracking, once-only teardown across {@code WINDOW_CLOSE_REQUEST},
 * {@code WINDOW_HIDDEN}, and {@code stop()} backstop, independent conditional
 * {@code preferences.properties} saving, aborted-startup cleanup, uncaught
 * exception marshalling, and FX-thread confinement (#115, #127, ADR-0009).
 */
@FxTest
class DesktopLaunchTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");
    private static final WindowBounds PRIMARY_SCREEN = new WindowBounds(0, 0, 1920, 1040);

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
    void mountAndReportStartupFailureRequireFxApplicationThread() throws Exception {
        Path dataDir = prepareGameDataDirectory("fx-thread");
        AppSession session = openTestSession(dataDir);
        Stage stage = FxToolkitExtension.fxCall(() -> FxToolkitExtension.trackStage(new Stage()));
        AppBootstrapException failure = new AppBootstrapException("Missing ships.csv", new IOException("missing"));

        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> DesktopLaunch.mount(
                        stage,
                        DesktopLaunch.SessionHandle.of(session),
                        new UserPreferencesStore(),
                        path -> {},
                        (owner, cause) -> {})),
                () -> assertThrows(IllegalStateException.class,
                        () -> DesktopLaunch.reportStartupFailure(failure, (owner, cause) -> {})));
    }

    @Test
    void startupFailureReportsOnFxThreadWithNullOwnerWithoutPersistingPreferences() {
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
    void firstLaunchRestoresDefaultsWritesPreferencesOnCloseAndTearsDownOnce() throws Exception {
        Path dataDir = prepareGameDataDirectory("first-launch");
        AppSession session = openTestSession(dataDir);
        Path admiralsFile = dataDir.resolve(Globals.FILENAME_ADMIRALS);
        Path prefsFile = dataDir.resolve(UserPreferencesStore.FILENAME);
        Files.deleteIfExists(admiralsFile);
        Files.deleteIfExists(prefsFile);

        Admiral admiral = session.admirals().addAdmiral();
        admiral.setName("JavaFX Admiral");
        admiral.setFaction(PlayerFaction.Federation);
        Ship sampleShip = session.gameData().ships().iterator().next();
        ShipArtwork artwork = session.shipArtwork();

        AtomicInteger saveAndCloseCalls = new AtomicInteger();
        DesktopLaunch.SessionHandle countingHandle = countingHandle(session, saveAndCloseCalls);

        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    countingHandle,
                    new UserPreferencesStore(),
                    fixedScreen(PRIMARY_SCREEN),
                    DesktopLaunch::createDefaultShell,
                    path -> {},
                    (owner, cause) -> fail("Unexpected error reported: " + cause),
                    false);

            assertAll(
                    () -> assertEquals(Strings.AdmiraltyConsole.Title, stage.getTitle()),
                    () -> assertTrue(stage.isShowing()),
                    () -> assertEquals(WindowPlacement.MIN_WIDTH, stage.getMinWidth()),
                    () -> assertEquals(WindowPlacement.MIN_HEIGHT, stage.getMinHeight()),
                    () -> assertFalse(stage.isAlwaysOnTop()));

            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            stage.close();
            teardown.run();
            teardown.run();
        });

        UserPreferencesStore.LoadResult reloaded = new UserPreferencesStore().load(dataDir);
        assertAll(
                () -> assertEquals(1, saveAndCloseCalls.get(), "Teardown must invoke saveAndClose() exactly once"),
                () -> assertTrue(Files.isRegularFile(admiralsFile), "saveAndClose() must write admirals.xml"),
                () -> assertTrue(Files.isRegularFile(prefsFile), "First close must create preferences.properties"),
                () -> assertTrue(reloaded.clean()),
                () -> assertEquals(ThemeMode.SYSTEM, reloaded.preferences().themeMode()),
                () -> assertFalse(reloaded.preferences().stayOnTop()),
                () -> assertTrue(reloaded.preferences().windowBounds().isPresent()),
                () -> assertThrows(IllegalStateException.class, session::admirals),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    @Test
    void restoresThemeBeforeShowAppliesBoundsAndSkipsRewriteWhenCleanAndUnchanged() throws Exception {
        Path dataDir = prepareGameDataDirectory("clean-restore");
        WindowBounds savedBounds = new WindowBounds(120, 80, 1200, 760);
        UserPreferences saved = new UserPreferences(ThemeMode.DARK, true, Optional.of(savedBounds), false);
        new UserPreferencesStore().save(dataDir, saved);

        AtomicInteger prefMoveCalls = new AtomicInteger();
        UserPreferencesStore trackingStore = new UserPreferencesStore((source, target, options) -> {
            prefMoveCalls.incrementAndGet();
            Files.move(source, target, options);
        });

        AppSession session = openTestSession(dataDir);
        AtomicBoolean darkAppliedBeforeShow = new AtomicBoolean();

        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            stage.setOnShowing(event -> {
                if (stage.getScene() != null && stage.getScene().getRoot() != null) {
                    darkAppliedBeforeShow.set(
                            stage.getScene().getRoot().getStyleClass().contains("theme-dark"));
                }
            });

            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    DesktopLaunch.SessionHandle.of(session),
                    trackingStore,
                    fixedScreen(PRIMARY_SCREEN),
                    DesktopLaunch::createDefaultShell,
                    path -> {},
                    (owner, cause) -> fail("Unexpected error: " + cause),
                    false);

            assertAll(
                    () -> assertTrue(darkAppliedBeforeShow.get(), "Theme must be applied BEFORE Stage.show()"),
                    () -> assertTrue(stage.isAlwaysOnTop()),
                    () -> assertEquals(120.0, stage.getX()),
                    () -> assertEquals(80.0, stage.getY()),
                    () -> assertEquals(1200.0, stage.getWidth()),
                    () -> assertEquals(760.0, stage.getHeight()));

            // Verify clean unchanged close does NOT rewrite preferences.properties
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            stage.close();
            teardown.run();
        });

        assertEquals(0, prefMoveCalls.get(),
                "Clean unchanged preferences must not rewrite preferences.properties on close");
    }

    @Test
    void tracksNormalBoundsChangesViaCoalescedListenerAndSavesUpdatedBoundsOnClose() throws Exception {
        Path dataDir = prepareGameDataDirectory("track-normal-bounds");
        WindowBounds initialBounds = new WindowBounds(100, 80, 1100, 700);
        new UserPreferencesStore().save(
                dataDir,
                new UserPreferences(ThemeMode.LIGHT, false, Optional.of(initialBounds), false));
        AppSession session = openTestSession(dataDir);

        AtomicReference<Stage> stageRef = new AtomicReference<>();
        AtomicReference<Runnable> teardownRef = new AtomicReference<>();
        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            stageRef.set(stage);
            teardownRef.set(DesktopLaunch.mount(
                    stage,
                    DesktopLaunch.SessionHandle.of(session),
                    new UserPreferencesStore(),
                    fixedScreen(PRIMARY_SCREEN),
                    DesktopLaunch::createDefaultShell,
                    path -> {},
                    (owner, cause) -> fail("Unexpected error: " + cause),
                    false));
            stage.setX(210);
            stage.setY(130);
            stage.setWidth(1240);
            stage.setHeight(780);
        });
        // Flush coalesced Platform.runLater normal-bounds capture
        FxToolkitExtension.drainFxQueue();
        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = stageRef.get();
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            stage.close();
            teardownRef.get().run();
        });

        UserPreferencesStore.LoadResult reloaded = new UserPreferencesStore().load(dataDir);
        assertAll(
                () -> assertTrue(reloaded.clean()),
                () -> assertEquals(Optional.of(new WindowBounds(210, 130, 1240, 780)),
                        reloaded.preferences().windowBounds()));
    }

    @Test
    void persistsThemeStayOnTopChangesAndPreservesPreMaximizedNormalBounds() throws Exception {
        Path dataDir = prepareGameDataDirectory("mutate-and-maximize");
        WindowBounds normalBounds = new WindowBounds(150, 90, 1180, 740);
        new UserPreferencesStore().save(
                dataDir,
                new UserPreferences(ThemeMode.DARK, false, Optional.of(normalBounds), true));
        AppSession session = openTestSession(dataDir);

        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    DesktopLaunch.SessionHandle.of(session),
                    new UserPreferencesStore(),
                    fixedScreen(PRIMARY_SCREEN),
                    DesktopLaunch::createDefaultShell,
                    path -> {},
                    (owner, cause) -> fail("Unexpected error: " + cause),
                    false);

            assertTrue(stage.isMaximized(), "Persized maximized state must be applied after normal bounds");

            // Simulate user cycling theme (DARK -> SYSTEM) and toggling Stay on Top while maximized
            Button themeBtn = FxTestNodes.descendants(stage.getScene().getRoot(), Button.class).stream()
                    .filter(b -> LabelThemeDark.equals(b.getText()))
                    .findFirst()
                    .orElseThrow();
            themeBtn.fire();
            FxTestNodes.fireKeyPressed(stage.getScene().getRoot(), KeyCode.T, true, true);

            // Simulate maximize/iconify coordinate noise that must NOT overwrite lastNormalBounds
            stage.setIconified(true);
            stage.setX(-32000);
            stage.setY(-32000);
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            stage.close();
            teardown.run();
        });

        UserPreferencesStore.LoadResult after = new UserPreferencesStore().load(dataDir);
        assertAll(
                () -> assertTrue(after.clean()),
                () -> assertEquals(ThemeMode.SYSTEM, after.preferences().themeMode()),
                () -> assertTrue(after.preferences().stayOnTop()),
                () -> assertEquals(Optional.of(normalBounds), after.preferences().windowBounds(),
                        "Pre-maximized normal bounds must survive maximize and iconified -32000 sentinel coords"));
    }

    @Test
    void admiralsSaveFailureDoesNotBlockPreferencesSaveAndPreferencesFailureDoesNotBlockAdmiralsSave()
            throws Exception {
        // Case 1: Admirals save fails -> preferences.properties still saves!
        Path dir1 = prepareGameDataDirectory("admirals-fail");
        AppSession session1 = openTestSession(dir1);
        DesktopLaunch.SessionHandle failingAdmirals = new DesktopLaunch.SessionHandle() {
            @Override
            public AppSession session() {
                return session1;
            }

            @Override
            public void saveAndClose() throws AdmiralsStoreException {
                session1.close();
                throw new AdmiralsStoreException("Simulated XML failure", new IOException("read-only"));
            }

            @Override
            public void close() {
                session1.close();
            }
        };

        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    failingAdmirals,
                    new UserPreferencesStore(),
                    fixedScreen(PRIMARY_SCREEN),
                    DesktopLaunch::createDefaultShell,
                    path -> {},
                    (owner, cause) -> fail("Unexpected error during close: " + cause),
                    false);
            assertDoesNotThrow(teardown::run);
            assertDoesNotThrow(teardown::run);
        });
        assertTrue(Files.isRegularFile(dir1.resolve(UserPreferencesStore.FILENAME)),
                "Failed admirals.xml save must not block preferences.properties save");

        // Case 2: preferences.properties save fails -> admirals.xml still saved & no exception propagates!
        Path dir2 = prepareGameDataDirectory("prefs-fail");
        AppSession session2 = openTestSession(dir2);
        Files.deleteIfExists(dir2.resolve(Globals.FILENAME_ADMIRALS));
        UserPreferencesStore failingPrefsStore = new UserPreferencesStore((src, dst, opts) -> {
            throw new IOException("Simulated preferences disk full");
        });

        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    DesktopLaunch.SessionHandle.of(session2),
                    failingPrefsStore,
                    fixedScreen(PRIMARY_SCREEN),
                    DesktopLaunch::createDefaultShell,
                    path -> {},
                    (owner, cause) -> fail("Unexpected error during close: " + cause),
                    false);
            assertDoesNotThrow(teardown::run);
        });
        assertTrue(Files.isRegularFile(dir2.resolve(Globals.FILENAME_ADMIRALS)),
                "Failed preferences.properties save must not block admirals.xml save");
    }

    @Test
    void shellConstructionFailureClosesSessionWithoutSavingPreferencesOrAdmirals() throws Exception {
        Path dataDir = prepareGameDataDirectory("abort-startup");
        AppSession session = openTestSession(dataDir);
        Files.deleteIfExists(dataDir.resolve(Globals.FILENAME_ADMIRALS));
        Files.deleteIfExists(dataDir.resolve(UserPreferencesStore.FILENAME));
        AtomicInteger saveAndCloseCalls = new AtomicInteger();
        AtomicInteger closeCalls = new AtomicInteger();
        AtomicReference<Throwable> reported = new AtomicReference<>();

        DesktopLaunch.SessionHandle handle = new DesktopLaunch.SessionHandle() {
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
                closeCalls.incrementAndGet();
                session.close();
            }
        };

        FxToolkitExtension.fxRunAndWait(() -> {
            Stage stage = FxToolkitExtension.trackStage(new Stage());
            Runnable teardown = DesktopLaunch.mount(
                    stage,
                    handle,
                    new UserPreferencesStore(),
                    fixedScreen(PRIMARY_SCREEN),
                    (s, theme, pin, openDir) -> {
                        throw new IllegalStateException("Simulated shell failure");
                    },
                    path -> {},
                    (owner, cause) -> reported.set(cause),
                    false);
            teardown.run();
        });

        assertAll(
                () -> assertNotNull(reported.get()),
                () -> assertEquals(0, saveAndCloseCalls.get()),
                () -> assertEquals(1, closeCalls.get()),
                () -> assertFalse(Files.exists(dataDir.resolve(Globals.FILENAME_ADMIRALS))),
                () -> assertFalse(Files.exists(dataDir.resolve(UserPreferencesStore.FILENAME))));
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

    private static DesktopLaunch.ScreenGeometryProvider fixedScreen(WindowBounds screen) {
        return new DesktopLaunch.ScreenGeometryProvider() {
            @Override
            public List<WindowBounds> allVisualBounds() {
                return List.of(screen);
            }

            @Override
            public WindowBounds primaryVisualBounds() {
                return screen;
            }
        };
    }

    private static DesktopLaunch.SessionHandle countingHandle(AppSession session, AtomicInteger saveAndCloseCalls) {
        return new DesktopLaunch.SessionHandle() {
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
