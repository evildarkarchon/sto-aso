/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.AppBootstrapException;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.Globals;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.io.AdmiralsStore;
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Swing;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JFrame;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.AWTEvent;
import java.awt.EventQueue;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.AWTEventListenerProxy;
import java.awt.event.WindowListener;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Headlessly specifies {@link DesktopLaunch} orchestration and idempotent
 * combobox mouse-wheel listener registration in {@link Swing}.
 */
class DesktopLaunchTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

    private static final Executor SYNCHRONOUS_EDT = runnable -> {
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run();
            return;
        }
        try {
            SwingUtilities.invokeAndWait(runnable);
        } catch (InvocationTargetException wrapped) {
            Throwable cause = wrapped.getCause();
            if (cause instanceof Error error) {
                throw error;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError("Unexpected checked exception from EDT", cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while awaiting EDT task", interrupted);
        }
    };

    @TempDir
    Path tempDir;

    private final List<AppSession> openedSessions = new ArrayList<>();
    private Thread.UncaughtExceptionHandler previousUncaughtHandler;
    private LookAndFeel previousLookAndFeel;
    private Set<AWTEventListener> initialMouseWheelListeners;

    /**
     * Captures process-global AWT, Swing, and thread exception handler state so
     * headless tests never pollute unrelated suites.
     */
    @BeforeEach
    void captureProcessState() {
        previousUncaughtHandler = Thread.getDefaultUncaughtExceptionHandler();
        previousLookAndFeel = UIManager.getLookAndFeel();
        initialMouseWheelListeners = currentMouseWheelListeners();
    }

    /**
     * Restores process-global AWT, Swing, and thread exception handler state
     * and closes any still-open test sessions after every test.
     *
     * @throws Exception if Swing Look-and-Feel restoration fails
     */
    @AfterEach
    void restoreProcessState() throws Exception {
        for (AppSession session : openedSessions) {
            try {
                session.close();
            } catch (RuntimeException ignored) {
                // Ensure test teardown closes every opened session best-effort.
            }
        }
        openedSessions.clear();

        Thread.setDefaultUncaughtExceptionHandler(previousUncaughtHandler);

        Toolkit toolkit = Toolkit.getDefaultToolkit();
        for (AWTEventListener listener : currentMouseWheelListeners()) {
            if (!initialMouseWheelListeners.contains(listener)) {
                toolkit.removeAWTEventListener(listener);
            }
        }

        if (previousLookAndFeel != null) {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    UIManager.setLookAndFeel(previousLookAndFeel);
                } catch (Exception ignored) {
                    // Best-effort Look-and-Feel restoration in headless tests.
                }
            });
        }
    }

    /**
     * Verifies repeated calls to {@link Swing#overrideComboBoxMouseWheel()}
     * register its combobox mouse-wheel listener at most once on the toolkit.
     */
    @Test
    void overrideComboBoxMouseWheelRegistersListenerAtMostOnce() {
        int before = currentMouseWheelListeners().size();

        Swing.overrideComboBoxMouseWheel();
        int afterFirst = currentMouseWheelListeners().size();

        Swing.overrideComboBoxMouseWheel();
        Swing.overrideComboBoxMouseWheel();
        int afterRepeated = currentMouseWheelListeners().size();

        assertEquals(before + 1, afterFirst,
                "First call must register the combobox mouse-wheel listener");
        assertEquals(afterFirst, afterRepeated,
                "Repeated calls must not register duplicate combobox mouse-wheel listeners");
    }

    /**
     * Verifies a startup {@link AppBootstrapException} opened off the EDT is
     * reported on the EDT with no parent window and without invoking the frame
     * factory.
     */
    @Test
    void startupBootstrapFailureReportsOnEdtWithoutInvokingFrameFactory() {
        AppBootstrapException bootstrapFailure =
                new AppBootstrapException("Unable to load GameData", new IllegalStateException("missing ships.csv"));
        AtomicBoolean openedOnEdt = new AtomicBoolean(true);
        AtomicBoolean factoryInvoked = new AtomicBoolean();
        AtomicBoolean reportedOnEdt = new AtomicBoolean();
        AtomicReference<DesktopLaunch.RootWindow> reportedParent = new AtomicReference<>();
        AtomicReference<Throwable> reportedCause = new AtomicReference<>();

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.READ_ONLY,
                () -> {
                    openedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    throw bootstrapFailure;
                },
                session -> {
                    factoryInvoked.set(true);
                    throw new AssertionError("Frame factory must not run after startup failure");
                },
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    reportedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    reportedParent.set(parent);
                    reportedCause.set(cause);
                });

        assertAll(
                () -> assertFalse(openedOnEdt.get(), "AppSession must open off the EDT"),
                () -> assertFalse(factoryInvoked.get(), "Frame factory must not be invoked on startup failure"),
                () -> assertTrue(reportedOnEdt.get(), "Startup failure must be reported on the EDT"),
                () -> assertNull(reportedParent.get(), "Startup failure dialog must have no parent frame"),
                () -> assertSame(bootstrapFailure, reportedCause.get()));
    }

    /**
     * Verifies a mutating launch configures Look-and-Feel and combobox mouse-wheel
     * scrolling on the EDT before constructing the root window, sets EXIT_ON_CLOSE,
     * shows the window, and runs saveAndClose() exactly once across windowClosing
     * and windowClosed, writing admirals.xml and closing Ship Artwork.
     *
     * @throws Exception if fixture setup or reload unexpectedly fails
     */
    @Test
    void mutatingLaunchConfiguresEdtAndSavesAndClosesOnceAcrossClosingAndClosed() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("mutating-launch");
        AppSession session = openTestSession(dataDirectory);
        Path admiralsFile = dataDirectory.resolve(Globals.FILENAME_ADMIRALS);
        Files.deleteIfExists(admiralsFile);
        Admiral admiral = session.admirals().addAdmiral();
        admiral.setName("Mutating Admiral");
        admiral.setFaction(PlayerFaction.Federation);
        ShipArtwork artwork = session.shipArtwork();
        Ship sampleShip = session.gameData().ships().iterator().next();

        AtomicInteger saveAndCloseCalls = new AtomicInteger();
        AtomicInteger closeCalls = new AtomicInteger();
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
                closeCalls.incrementAndGet();
                session.close();
            }
        };

        int listenersBefore = currentMouseWheelListeners().size();
        AtomicBoolean openedOnEdt = new AtomicBoolean(true);
        AtomicBoolean constructedOnEdt = new AtomicBoolean();
        AtomicReference<String> lookAndFeelDuringConstruction = new AtomicReference<>();
        AtomicInteger listenersDuringConstruction = new AtomicInteger();
        FakeRootWindow window = new FakeRootWindow();

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.MUTATING,
                () -> {
                    openedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    return countingHandle;
                },
                openedSession -> {
                    constructedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    lookAndFeelDuringConstruction.set(UIManager.getLookAndFeel().getName());
                    listenersDuringConstruction.set(currentMouseWheelListeners().size());
                    assertSame(session, openedSession);
                    return window;
                },
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Unexpected error dialog during happy-path launch", cause);
                });

        assertAll(
                () -> assertFalse(openedOnEdt.get(), "AppSession must open off the EDT"),
                () -> assertTrue(constructedOnEdt.get(), "Root window must be constructed on the EDT"),
                () -> assertEquals("Nimbus", lookAndFeelDuringConstruction.get(),
                        "Swing.setLookAndFeel() must run before root window construction"),
                () -> assertEquals(listenersBefore + 1, listenersDuringConstruction.get(),
                        "Swing.overrideComboBoxMouseWheel() must run before root window construction"),
                () -> assertEquals(JFrame.EXIT_ON_CLOSE, window.defaultCloseOperation,
                        "Launched root window must use JFrame.EXIT_ON_CLOSE"),
                () -> assertEquals(1, window.windowListeners.size(),
                        "Exactly one WindowListener must be attached"),
                () -> assertTrue(window.shown, "Launched root window must be shown"),
                () -> assertEquals(List.of("setDefaultCloseOperation", "addWindowListener", "showWindow"),
                        window.lifecycleEvents));

        WindowListener closeListener = window.windowListeners.getFirst();
        closeListener.windowClosing(null);
        assertTrue(Files.isRegularFile(admiralsFile),
                "Mutating close must persist admirals.xml on windowClosing");
        GameData reloadedGameData = GameData.load(dataDirectory);
        var reloadedAdmirals = new AdmiralsStore().loadOrCreate(dataDirectory, reloadedGameData);
        Files.delete(admiralsFile);

        closeListener.windowClosed(null);
        closeListener.windowClosing(null);

        assertAll(
                () -> assertEquals(1, saveAndCloseCalls.get(),
                        "Mutating close listener must call saveAndClose() exactly once across closing and closed"),
                () -> assertEquals(0, closeCalls.get(),
                        "Mutating close listener must call saveAndClose(), not close()"),
                () -> assertFalse(Files.exists(admiralsFile),
                        "Trailing windowClosed/windowClosing must not re-save admirals.xml"),
                () -> assertTrue(reloadedAdmirals.getAdmirals().stream()
                        .anyMatch(candidate -> "Mutating Admiral".equals(candidate.getName()))),
                () -> assertThrows(IllegalStateException.class, session::admirals,
                        "Session must be closed after windowClosing"),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC),
                        "Owned Ship Artwork must be closed after windowClosing"));
    }

    /**
     * Verifies a read-only launch calls close() exactly once across windowClosed
     * and windowClosing without creating or modifying admirals.xml.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void readOnlyLaunchClosesOnceWithoutWritingAdmiralsXml() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("readonly-launch");
        AppSession session = openTestSession(dataDirectory);
        Path admiralsFile = dataDirectory.resolve(Globals.FILENAME_ADMIRALS);
        Files.deleteIfExists(admiralsFile);
        Admiral unsaved = session.admirals().addAdmiral();
        unsaved.setName("Unsaved ReadOnly Admiral");
        unsaved.setFaction(PlayerFaction.Klingon);
        ShipArtwork artwork = session.shipArtwork();
        Ship sampleShip = session.gameData().ships().iterator().next();

        AtomicInteger saveAndCloseCalls = new AtomicInteger();
        AtomicInteger closeCalls = new AtomicInteger();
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
                closeCalls.incrementAndGet();
                session.close();
            }
        };

        FakeRootWindow window = new FakeRootWindow();

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.READ_ONLY,
                () -> countingHandle,
                openedSession -> window,
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Unexpected error dialog during read-only launch", cause);
                });

        assertEquals(1, window.windowListeners.size());
        WindowListener closeListener = window.windowListeners.getFirst();
        // Exercise disposal-only path (windowClosed first) followed by windowClosing.
        closeListener.windowClosed(null);
        closeListener.windowClosing(null);

        assertAll(
                () -> assertEquals(0, saveAndCloseCalls.get(),
                        "Read-only launch must never call saveAndClose()"),
                () -> assertEquals(1, closeCalls.get(),
                        "Read-only launch must call close() exactly once across windowClosed and windowClosing"),
                () -> assertFalse(Files.exists(dataDirectory.resolve(Globals.FILENAME_ADMIRALS)),
                        "Read-only close must not create admirals.xml"),
                () -> assertThrows(IllegalStateException.class, session::gameData),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    /**
     * Verifies repeated launches through DesktopLaunch register the combobox
     * mouse-wheel listener at most once across launches.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void repeatedLaunchesRegisterMouseWheelListenerAtMostOnce() throws Exception {
        int before = currentMouseWheelListeners().size();
        AppSession first = openTestSession(prepareGameDataDirectory("repeat-1"));
        AppSession second = openTestSession(prepareGameDataDirectory("repeat-2"));

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.READ_ONLY,
                () -> DesktopLaunch.SessionHandle.of(first),
                session -> new FakeRootWindow(),
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Unexpected error", cause);
                });
        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.READ_ONLY,
                () -> DesktopLaunch.SessionHandle.of(second),
                session -> new FakeRootWindow(),
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Unexpected error", cause);
                });

        assertEquals(before + 1, currentMouseWheelListeners().size(),
                "Repeated DesktopLaunch launches must register combobox mouse-wheel listener at most once");
    }

    /**
     * Verifies AdmiralsStoreException during mutating window close logs one
     * WARNING without blocking window exit, while still closing session resources.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void mutatingCloseLogsWarningOnAdmiralsStoreExceptionWithoutBlockingExit() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("save-failure-store");
        AppSession session = openTestSession(dataDirectory);
        ShipArtwork artwork = session.shipArtwork();
        Ship sampleShip = session.gameData().ships().iterator().next();
        Path admiralsPath = dataDirectory.resolve(Globals.FILENAME_ADMIRALS);
        Files.deleteIfExists(admiralsPath);
        // Replacing admirals.xml with a directory forces a real AdmiralsStoreException on save.
        Files.createDirectory(admiralsPath);

        FakeRootWindow window = new FakeRootWindow();
        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.MUTATING,
                () -> DesktopLaunch.SessionHandle.of(session),
                openedSession -> window,
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Close save failure must log WARNING, not show dialog", cause);
                });

        List<LogRecord> warnings = captureWarnings(() -> {
            WindowListener listener = window.windowListeners.getFirst();
            assertDoesNotThrow(() -> listener.windowClosing(null));
            assertDoesNotThrow(() -> listener.windowClosed(null));
        });

        assertAll(
                () -> assertEquals(1, warnings.size(),
                        "Save failure must log exactly one WARNING across windowClosing and windowClosed"),
                () -> assertEquals(Level.WARNING, warnings.getFirst().getLevel()),
                () -> assertInstanceOf(AdmiralsStoreException.class, warnings.getFirst().getThrown()),
                () -> assertThrows(IllegalStateException.class, session::admirals),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    /**
     * Verifies RuntimeException during mutating or read-only window close logs
     * WARNING without blocking window exit.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void closeLogsWarningOnRuntimeExceptionWithoutBlockingExit() throws Exception {
        AppSession mutatingSession = openTestSession(prepareGameDataDirectory("close-runtime-mutating"));
        RuntimeException mutatingFailure = new IllegalStateException("simulated save runtime failure");
        FakeRootWindow mutatingWindow = new FakeRootWindow();
        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.MUTATING,
                () -> new DesktopLaunch.SessionHandle() {
                    @Override
                    public AppSession session() {
                        return mutatingSession;
                    }

                    @Override
                    public void saveAndClose() {
                        mutatingSession.close();
                        throw mutatingFailure;
                    }

                    @Override
                    public void close() {
                        mutatingSession.close();
                    }
                },
                openedSession -> mutatingWindow,
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Close runtime failure must log WARNING, not show dialog", cause);
                });

        AppSession readOnlySession = openTestSession(prepareGameDataDirectory("close-runtime-readonly"));
        RuntimeException readOnlyFailure = new IllegalStateException("simulated close runtime failure");
        FakeRootWindow readOnlyWindow = new FakeRootWindow();
        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.READ_ONLY,
                () -> new DesktopLaunch.SessionHandle() {
                    @Override
                    public AppSession session() {
                        return readOnlySession;
                    }

                    @Override
                    public void saveAndClose() throws AdmiralsStoreException {
                        readOnlySession.saveAndClose();
                    }

                    @Override
                    public void close() {
                        readOnlySession.close();
                        throw readOnlyFailure;
                    }
                },
                openedSession -> readOnlyWindow,
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Close runtime failure must log WARNING, not show dialog", cause);
                });

        List<LogRecord> warnings = captureWarnings(() -> {
            assertDoesNotThrow(() -> mutatingWindow.windowListeners.getFirst().windowClosing(null));
            assertDoesNotThrow(() -> mutatingWindow.windowListeners.getFirst().windowClosed(null));
            assertDoesNotThrow(() -> readOnlyWindow.windowListeners.getFirst().windowClosed(null));
            assertDoesNotThrow(() -> readOnlyWindow.windowListeners.getFirst().windowClosing(null));
        });

        assertAll(
                () -> assertEquals(2, warnings.size(),
                        "Each failing window teardown must log one WARNING"),
                () -> assertEquals(Level.WARNING, warnings.getFirst().getLevel()),
                () -> assertSame(mutatingFailure, warnings.getFirst().getThrown()),
                () -> assertEquals(Level.WARNING, warnings.get(1).getLevel()),
                () -> assertSame(readOnlyFailure, warnings.get(1).getThrown()));
    }

    /**
     * Verifies a RuntimeException during frame construction immediately closes
     * the session without writing admirals.xml (even for a mutating root),
     * attaches any close failure as suppressed, and reports the failure on the
     * EDT via the error reporter.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void edtRuntimeExceptionClosesSessionWithoutSavingAttachesSuppressedAndReports() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("edt-runtime-failure");
        AppSession session = openTestSession(dataDirectory);
        Path admiralsFile = dataDirectory.resolve(Globals.FILENAME_ADMIRALS);
        Files.deleteIfExists(admiralsFile);
        ShipArtwork artwork = session.shipArtwork();
        Ship sampleShip = session.gameData().ships().iterator().next();

        RuntimeException constructionFailure = new IllegalStateException("frame construction failed");
        RuntimeException closeFailure = new IllegalStateException("simulated close failure");
        AtomicInteger saveAndCloseCalls = new AtomicInteger();
        AtomicInteger closeCalls = new AtomicInteger();
        AtomicBoolean reportedOnEdt = new AtomicBoolean();
        AtomicReference<DesktopLaunch.RootWindow> reportedParent = new AtomicReference<>();
        AtomicReference<Throwable> reportedCause = new AtomicReference<>();

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.MUTATING,
                () -> new DesktopLaunch.SessionHandle() {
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
                        throw closeFailure;
                    }
                },
                openedSession -> {
                    throw constructionFailure;
                },
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    reportedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    reportedParent.set(parent);
                    reportedCause.set(cause);
                });

        assertAll(
                () -> assertEquals(0, saveAndCloseCalls.get(),
                        "Failed construction must call close(), never saveAndClose()"),
                () -> assertEquals(1, closeCalls.get(),
                        "Failed construction must close session immediately"),
                () -> assertFalse(Files.exists(admiralsFile),
                        "Failed construction must not write admirals.xml"),
                () -> assertTrue(reportedOnEdt.get(), "Construction failure must be reported on the EDT"),
                () -> assertNull(reportedParent.get(), "Construction failure dialog must have no parent frame"),
                () -> assertSame(constructionFailure, reportedCause.get()),
                () -> assertArrayEquals(new Throwable[]{closeFailure}, constructionFailure.getSuppressed(),
                        "Close failure must be attached as suppressed on the primary RuntimeException"),
                () -> assertSame(previousUncaughtHandler, Thread.getDefaultUncaughtExceptionHandler(),
                        "Default uncaught exception handler must remain unchanged on failed construction"),
                () -> assertThrows(IllegalStateException.class, session::gameData),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    /**
     * Verifies a RuntimeException during EDT window display closes the session
     * without saving, restores the prior uncaught exception handler, and reports
     * the failure via the error reporter.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void edtWindowShowRuntimeExceptionClosesSessionRestoresHandlerAndReports() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("edt-show-failure");
        AppSession session = openTestSession(dataDirectory);
        Path admiralsFile = dataDirectory.resolve(Globals.FILENAME_ADMIRALS);
        Files.deleteIfExists(admiralsFile);
        RuntimeException showFailure = new IllegalStateException("window show failed");
        AtomicReference<Throwable> reportedCause = new AtomicReference<>();

        FakeRootWindow failingShowWindow = new FakeRootWindow() {
            @Override
            public void showWindow() {
                throw showFailure;
            }
        };

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.MUTATING,
                () -> DesktopLaunch.SessionHandle.of(session),
                openedSession -> failingShowWindow,
                SYNCHRONOUS_EDT,
                (parent, cause) -> reportedCause.set(cause));

        assertAll(
                () -> assertSame(showFailure, reportedCause.get()),
                () -> assertFalse(Files.exists(admiralsFile),
                        "Failed EDT show must not write admirals.xml"),
                () -> assertSame(previousUncaughtHandler, Thread.getDefaultUncaughtExceptionHandler(),
                        "Prior uncaught exception handler must be restored when EDT show fails"),
                () -> assertThrows(IllegalStateException.class, session::admirals));
    }

    /**
     * Verifies an Error during EDT frame construction immediately closes the
     * session without writing admirals.xml, attaches any close failure as
     * suppressed, and rethrows the Error without invoking the error reporter.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void edtErrorClosesSessionAttachesSuppressedAndRethrowsWithoutReporting() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("edt-error-failure");
        AppSession session = openTestSession(dataDirectory);
        Path admiralsFile = dataDirectory.resolve(Globals.FILENAME_ADMIRALS);
        Files.deleteIfExists(admiralsFile);
        ShipArtwork artwork = session.shipArtwork();
        Ship sampleShip = session.gameData().ships().iterator().next();

        Error fatalError = new AssertionError("fatal EDT error");
        RuntimeException closeFailure = new IllegalStateException("simulated close failure during error");
        AtomicInteger saveAndCloseCalls = new AtomicInteger();
        AtomicInteger closeCalls = new AtomicInteger();
        AtomicBoolean reported = new AtomicBoolean();

        Error thrown = assertThrows(Error.class, () -> DesktopLaunch.launch(
                DesktopLaunch.CloseMode.MUTATING,
                () -> new DesktopLaunch.SessionHandle() {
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
                        throw closeFailure;
                    }
                },
                openedSession -> {
                    throw fatalError;
                },
                SYNCHRONOUS_EDT,
                (parent, cause) -> reported.set(true)));

        assertAll(
                () -> assertSame(fatalError, thrown),
                () -> assertEquals(0, saveAndCloseCalls.get(),
                        "Error during EDT launch must call close(), never saveAndClose()"),
                () -> assertEquals(1, closeCalls.get(),
                        "Error during EDT launch must close session once"),
                () -> assertFalse(Files.exists(admiralsFile),
                        "Error during EDT launch must not write admirals.xml"),
                () -> assertFalse(reported.get(),
                        "Error during EDT launch must be rethrown rather than shown in ExceptionDialog"),
                () -> assertArrayEquals(new Throwable[]{closeFailure}, thrown.getSuppressed(),
                        "Close failure must be attached as suppressed on the rethrown Error"),
                () -> assertThrows(IllegalStateException.class, session::gameData),
                () -> assertThrows(IllegalStateException.class,
                        () -> artwork.forShip(sampleShip, ShipArtwork.Presentation.GENERIC)));
    }

    /**
     * Verifies DesktopLaunch installs an EDT-safe default UncaughtExceptionHandler
     * that marshals background-thread exceptions onto the Swing EDT parented to
     * the launched root window, and reports EDT exceptions directly on the EDT.
     *
     * @throws Exception if fixture setup or thread synchronization unexpectedly fails
     */
    @Test
    void defaultUncaughtExceptionHandlerMarshalsBackgroundAndEdtExceptionsOntoEdtParentedToFrame()
            throws Exception {
        AppSession session = openTestSession(prepareGameDataDirectory("uncaught-handler"));

        CountDownLatch launched = new CountDownLatch(1);
        CountDownLatch backgroundReported = new CountDownLatch(1);
        AtomicBoolean backgroundOnEdt = new AtomicBoolean();
        AtomicReference<DesktopLaunch.RootWindow> backgroundParent = new AtomicReference<>();
        AtomicReference<Throwable> backgroundCause = new AtomicReference<>();
        AtomicReference<Thread> backgroundReportingThread = new AtomicReference<>();

        AtomicBoolean edtOnEdt = new AtomicBoolean();
        AtomicReference<DesktopLaunch.RootWindow> edtParent = new AtomicReference<>();
        AtomicReference<Throwable> edtCause = new AtomicReference<>();

        RuntimeException bgBoom = new IllegalStateException("background worker failure");
        RuntimeException edtBoom = new IllegalArgumentException("edt failure");

        FakeRootWindow notifyingWindow = new FakeRootWindow() {
            @Override
            public void showWindow() {
                super.showWindow();
                launched.countDown();
            }
        };

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.READ_ONLY,
                () -> DesktopLaunch.SessionHandle.of(session),
                openedSession -> notifyingWindow,
                EventQueue::invokeLater,
                (parent, cause) -> {
                    if (cause == bgBoom) {
                        backgroundOnEdt.set(SwingUtilities.isEventDispatchThread());
                        backgroundParent.set(parent);
                        backgroundCause.set(cause);
                        backgroundReportingThread.set(Thread.currentThread());
                        backgroundReported.countDown();
                    } else if (cause == edtBoom) {
                        edtOnEdt.set(SwingUtilities.isEventDispatchThread());
                        edtParent.set(parent);
                        edtCause.set(cause);
                    }
                });

        assertTrue(launched.await(5, TimeUnit.SECONDS), "Async EDT launch must complete promptly");
        Thread.UncaughtExceptionHandler installedHandler = Thread.getDefaultUncaughtExceptionHandler();
        assertNotNull(installedHandler, "Default UncaughtExceptionHandler must be installed");

        Thread backgroundWorker = new Thread(() -> {
            throw bgBoom;
        }, "desktop-launch-test-worker");
        backgroundWorker.start();
        backgroundWorker.join(5_000);
        assertFalse(backgroundWorker.isAlive(), "Background worker thread must terminate");
        assertTrue(backgroundReported.await(5, TimeUnit.SECONDS),
                "Background uncaught exception must be marshaled onto the EDT");

        SwingUtilities.invokeAndWait(() -> installedHandler.uncaughtException(Thread.currentThread(), edtBoom));

        assertAll(
                () -> assertTrue(backgroundOnEdt.get(),
                        "Background uncaught exception must be reported on the Swing EDT"),
                () -> assertSame(notifyingWindow, backgroundParent.get(),
                        "Background exception dialog must be parented to the launched root window"),
                () -> assertSame(bgBoom, backgroundCause.get()),
                () -> assertFalse(backgroundReportingThread.get() == backgroundWorker,
                        "Reporting must marshal off the failing background thread onto the EDT"),
                () -> assertTrue(edtOnEdt.get(),
                        "EDT uncaught exception must be reported on the Swing EDT"),
                () -> assertSame(notifyingWindow, edtParent.get(),
                        "EDT exception dialog must be parented to the launched root window"),
                () -> assertSame(edtBoom, edtCause.get()));
    }

    /**
     * Verifies both production entry points reject a null frame factory
     * immediately before opening a session.
     */
    @Test
    void productionLaunchEntryPointsRejectNullFrameFactory() {
        assertAll(
                () -> assertThrows(NullPointerException.class, () -> DesktopLaunch.launchMutating(null)),
                () -> assertThrows(NullPointerException.class, () -> DesktopLaunch.launchReadOnly(null)));
    }

    /**
     * Captures WARNING-or-higher records published to DesktopLaunch's logger
     * while executing {@code action}.
     *
     * @param action code expected to emit warnings
     * @return captured warning log records
     */
    private static List<LogRecord> captureWarnings(Runnable action) {
        Logger logger = Logger.getLogger(DesktopLaunch.class.getName());
        List<LogRecord> warnings = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(capture);
        try {
            action.run();
        } finally {
            logger.removeHandler(capture);
        }
        return warnings;
    }

    /**
     * Opens an isolated AppSession without background refresh and registers it
     * for automatic teardown after the test.
     *
     * @param dataDirectory temporary GameData fixture directory
     * @return opened AppSession
     * @throws AppBootstrapException if bootstrap unexpectedly fails
     */
    private AppSession openTestSession(Path dataDirectory) throws AppBootstrapException {
        AppSession session = new AppBootstrap(tempDir.resolve("executable"), dataDirectory)
                .openSessionWithoutRefresh();
        openedSessions.add(session);
        return session;
    }

    /**
     * Copies the small GameData test fixture into an isolated directory beneath
     * {@link #tempDir}.
     *
     * @param name directory name under {@link #tempDir}
     * @return populated data directory
     * @throws IOException if a fixture file cannot be copied
     */
    private Path prepareGameDataDirectory(String name) throws IOException {
        Path directory = Files.createDirectory(tempDir.resolve(name));
        for (String filename : GAME_DATA_FILES) {
            try (InputStream fixture = getClass().getResourceAsStream("/gamedata/" + filename)) {
                if (fixture == null) {
                    throw new IOException("Missing test fixture: " + filename);
                }
                Files.copy(fixture, directory.resolve(filename));
            }
        }
        return directory;
    }

    /**
     * Headless RootWindow recording close operation, listeners, and display
     * ordering without instantiating a native AWT frame.
     */
    private static class FakeRootWindow implements DesktopLaunch.RootWindow {

        private final List<WindowListener> windowListeners = new ArrayList<>();
        private final List<String> lifecycleEvents = new ArrayList<>();
        private int defaultCloseOperation = -1;
        private boolean shown;

        @Override
        public void setDefaultCloseOperation(int operation) {
            lifecycleEvents.add("setDefaultCloseOperation");
            defaultCloseOperation = operation;
        }

        @Override
        public void addWindowListener(WindowListener listener) {
            lifecycleEvents.add("addWindowListener");
            windowListeners.add(listener);
        }

        @Override
        public void showWindow() {
            lifecycleEvents.add("showWindow");
            shown = true;
        }

        @Override
        public Window asWindow() {
            return null;
        }
    }

    /**
     * Returns the identity set of unwrapped mouse-wheel AWTEventListeners
     * currently installed on the default toolkit.
     *
     * @return identity set of installed mouse-wheel listeners
     */
    private static Set<AWTEventListener> currentMouseWheelListeners() {
        Set<AWTEventListener> listeners = Collections.newSetFromMap(new IdentityHashMap<>());
        for (AWTEventListener listener : Toolkit.getDefaultToolkit()
                .getAWTEventListeners(AWTEvent.MOUSE_WHEEL_EVENT_MASK)) {
            listeners.add(unwrap(listener));
        }
        return listeners;
    }

    /**
     * Unwraps any JDK {@link AWTEventListenerProxy} wrapper around a registered
     * toolkit listener.
     *
     * @param listener listener returned by {@link Toolkit#getAWTEventListeners(long)}
     * @return underlying listener instance
     */
    private static AWTEventListener unwrap(AWTEventListener listener) {
        AWTEventListener current = listener;
        while (current instanceof AWTEventListenerProxy proxy) {
            current = proxy.getListener();
        }
        return current;
    }
}
