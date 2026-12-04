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
import com.kor.admiralty.AppSession;
import com.kor.admiralty.ui.panels.AdmiralPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Specifies {@link AdmiraltyConsole}'s AppSession constructor boundaries,
 * removed legacy static surface, workspace host factory, lazy Ship Usage child
 * lifecycle, and mutating DesktopLaunch wiring without requiring App bootstrap.
 */
class AdmiraltyConsoleTest {

    private static final List<String> GAME_DATA_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");

    @TempDir
    Path tempDir;

    /**
     * Verifies loading AdmiraltyConsole does not construct frames or touch
     * unbootstrapped App state.
     */
    @Test
    void classInitializationDoesNotRequireApplicationBootstrap() {
        assertDoesNotThrow(() -> Class.forName(
                "com.kor.admiralty.ui.AdmiraltyConsole",
                true,
                AdmiraltyConsoleTest.class.getClassLoader()));
    }

    /**
     * Verifies AdmiraltyConsole exposes only its AppSession constructor, keeps
     * createWorkspaceHost package-private, overrides dispose(), and removes all
     * retired static fields, bootstrap helpers, getters, and interfaces.
     *
     * @throws Exception if reflection lookup unexpectedly fails
     */
    @Test
    void exposesAppSessionConstructorAndDropsRetiredSurface() throws Exception {
        Constructor<?>[] constructors = AdmiraltyConsole.class.getDeclaredConstructors();
        Method createWorkspaceHost = AdmiraltyConsole.class.getDeclaredMethod(
                "createWorkspaceHost", JTabbedPane.class, AppSession.class);
        Method dispose = AdmiraltyConsole.class.getDeclaredMethod("dispose");
        Set<String> declaredFieldNames = Arrays.stream(AdmiraltyConsole.class.getDeclaredFields())
                .map(Field::getName)
                .collect(Collectors.toSet());
        Set<String> declaredMethodNames = Arrays.stream(AdmiraltyConsole.class.getDeclaredMethods())
                .map(Method::getName)
                .collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(1, constructors.length,
                        "AdmiraltyConsole must declare only its AppSession constructor"),
                () -> assertArrayEquals(
                        new Class<?>[]{AppSession.class},
                        constructors[0].getParameterTypes()),
                () -> assertTrue(Modifier.isPublic(constructors[0].getModifiers()),
                        "AdmiraltyConsole(AppSession) must be public"),
                () -> assertFalse(Runnable.class.isAssignableFrom(AdmiraltyConsole.class),
                        "AdmiraltyConsole must not implement Runnable"),
                () -> assertFalse(Thread.UncaughtExceptionHandler.class.isAssignableFrom(AdmiraltyConsole.class),
                        "AdmiraltyConsole must not implement UncaughtExceptionHandler"),
                () -> assertFalse(declaredFieldNames.contains("CONSOLE"),
                        "AdmiraltyConsole must not declare CONSOLE"),
                () -> assertFalse(declaredFieldNames.contains("STATS_FRAME"),
                        "AdmiraltyConsole must not declare STATS_FRAME"),
                () -> assertFalse(declaredMethodNames.contains("bootstrapApplication"),
                        "AdmiraltyConsole must not declare bootstrapApplication"),
                () -> assertFalse(declaredMethodNames.contains("candidateExecutableDirectory"),
                        "AdmiraltyConsole must not declare candidateExecutableDirectory"),
                () -> assertFalse(declaredMethodNames.contains("getShipDatabase"),
                        "AdmiraltyConsole must not declare getShipDatabase"),
                () -> assertFalse(declaredMethodNames.contains("getAdmirals"),
                        "AdmiraltyConsole must not declare getAdmirals"),
                () -> assertFalse(declaredMethodNames.contains("run"),
                        "AdmiraltyConsole must not declare run"),
                () -> assertFalse(declaredMethodNames.contains("uncaughtException"),
                        "AdmiraltyConsole must not declare uncaughtException"),
                () -> assertTrue(Modifier.isStatic(createWorkspaceHost.getModifiers()),
                        "createWorkspaceHost must remain static"),
                () -> assertFalse(Modifier.isPublic(createWorkspaceHost.getModifiers()),
                        "createWorkspaceHost must remain package-private"),
                () -> assertFalse(Modifier.isProtected(createWorkspaceHost.getModifiers()),
                        "createWorkspaceHost must remain package-private"),
                () -> assertFalse(Modifier.isPrivate(createWorkspaceHost.getModifiers()),
                        "createWorkspaceHost must remain package-private"),
                () -> assertEquals(AdmiralWorkspaceHost.class, createWorkspaceHost.getReturnType()),
                () -> assertTrue(Modifier.isPublic(dispose.getModifiers()),
                        "AdmiraltyConsole must override public dispose() to dispose its stats child"));
    }

    /**
     * Verifies AdmiraltyConsole enforces EDT confinement, rejects a null
     * AppSession, and rejects a closed AppSession before native JFrame setup.
     *
     * @throws Exception if fixture setup or EDT dispatch fails
     */
    @Test
    void constructorRequiresEventDispatchThreadAndOpenAppSession() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("console-ctor-guards");
        try (AppSession openSession = openTestSession(dataDirectory)) {
            assertThrows(IllegalStateException.class, () -> new AdmiraltyConsole(openSession));

            AppSession closedSession = openTestSession(dataDirectory);
            closedSession.close();

            AtomicReference<Throwable> nullFailure = new AtomicReference<>();
            AtomicReference<Throwable> closedFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                nullFailure.set(assertThrows(NullPointerException.class, () -> new AdmiraltyConsole(null)));
                closedFailure.set(assertThrows(IllegalStateException.class, () -> new AdmiraltyConsole(closedSession)));
            });

            assertAll(
                    () -> assertTrue(nullFailure.get().getMessage().contains("session")),
                    () -> assertTrue(closedFailure.get().getMessage().contains("closed")));
        }
    }

    /**
     * Verifies createWorkspaceHost unpacks AppSession into AdmiralWorkspaceHost
     * on the EDT and enforces EDT, non-null, and open-session boundaries.
     *
     * @throws Exception if fixture setup or EDT dispatch fails
     */
    @Test
    void createWorkspaceHostUnpacksOpenSessionAndEnforcesBoundaries() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("console-workspace-host");
        try (AppSession session = openTestSession(dataDirectory)) {
            JTabbedPane tabs = new JTabbedPane(JTabbedPane.LEFT);
            assertThrows(IllegalStateException.class,
                    () -> AdmiraltyConsole.createWorkspaceHost(tabs, session));

            AppSession closedSession = openTestSession(dataDirectory);
            closedSession.close();

            AtomicReference<AdmiralWorkspaceHost> hostRef = new AtomicReference<>();
            AtomicReference<Throwable> nullTabsFailure = new AtomicReference<>();
            AtomicReference<Throwable> nullSessionFailure = new AtomicReference<>();
            AtomicReference<Throwable> closedSessionFailure = new AtomicReference<>();

            SwingUtilities.invokeAndWait(() -> {
                hostRef.set(AdmiraltyConsole.createWorkspaceHost(tabs, session));
                nullTabsFailure.set(assertThrows(NullPointerException.class,
                        () -> AdmiraltyConsole.createWorkspaceHost(null, session)));
                nullSessionFailure.set(assertThrows(NullPointerException.class,
                        () -> AdmiraltyConsole.createWorkspaceHost(tabs, null)));
                closedSessionFailure.set(assertThrows(IllegalStateException.class,
                        () -> AdmiraltyConsole.createWorkspaceHost(new JTabbedPane(), closedSession)));
            });

            assertAll(
                    () -> assertInstanceOf(AdmiralWorkspaceHost.class, hostRef.get()),
                    () -> assertEquals(1, tabs.getTabCount()),
                    () -> assertInstanceOf(AdmiralPanel.class, tabs.getComponentAt(0)),
                    () -> assertTrue(nullTabsFailure.get().getMessage().contains("tabs")),
                    () -> assertTrue(nullSessionFailure.get().getMessage().contains("session")),
                    () -> assertTrue(closedSessionFailure.get().getMessage().contains("closed")));
        }
    }

    /**
     * Verifies the lazy child Ship Usage controller creates at most one child
     * on first EDT click, reuses it across toggles, does not create a child on
     * close when never opened, and disposes the child once across close and dispose.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void statsWindowControllerLazilyCreatesTogglesAndDisposesOnce() throws Exception {
        AtomicInteger factoryCalls = new AtomicInteger();
        AtomicInteger toggleCalls = new AtomicInteger();
        AtomicInteger disposeCalls = new AtomicInteger();
        AtomicInteger edtToggleChecks = new AtomicInteger();

        AdmiraltyConsole.StatsWindowController unusedController =
                new AdmiraltyConsole.StatsWindowController(() -> {
                    factoryCalls.incrementAndGet();
                    return new AdmiraltyConsole.StatsWindow() {
                        @Override
                        public void toggleVisibility() {
                        }

                        @Override
                        public void dispose() {
                            disposeCalls.incrementAndGet();
                        }
                    };
                });
        unusedController.dispose();
        assertEquals(0, factoryCalls.get(), "Disposing an unopened child must not construct ShipUsageFrame");
        assertEquals(0, disposeCalls.get());

        AdmiraltyConsole.StatsWindowController controller =
                new AdmiraltyConsole.StatsWindowController(() -> {
                    factoryCalls.incrementAndGet();
                    return new AdmiraltyConsole.StatsWindow() {
                        @Override
                        public void toggleVisibility() {
                            if (SwingUtilities.isEventDispatchThread()) {
                                edtToggleChecks.incrementAndGet();
                            }
                            toggleCalls.incrementAndGet();
                        }

                        @Override
                        public void dispose() {
                            disposeCalls.incrementAndGet();
                        }
                    };
                });

        assertThrows(IllegalStateException.class, controller::toggle,
                "Toggling Ship Stats off the EDT must be rejected");
        assertEquals(0, factoryCalls.get(), "Off-EDT toggle rejection must not construct the child");

        SwingUtilities.invokeAndWait(() -> {
            assertEquals(0, factoryCalls.get(), "Child Ship Usage frame must not be created eagerly");
            controller.toggle();
            controller.toggle();
            controller.toggle();
            // Simulate windowClosing followed by programmatic/DISPOSE_ON_CLOSE dispose().
            controller.dispose();
            controller.dispose();
        });

        assertAll(
                () -> assertEquals(1, factoryCalls.get(), "Child Ship Usage frame must be created exactly once"),
                () -> assertEquals(3, toggleCalls.get(), "Each click must toggle the same child window"),
                () -> assertEquals(3, edtToggleChecks.get(), "Each toggle must execute directly on the EDT"),
                () -> assertEquals(1, disposeCalls.get(),
                        "Child Ship Usage frame must be disposed once across close and dispose"));
    }

    /**
     * Verifies toggling a disposed Ship Usage controller is a no-op and never
     * constructs or toggles an unowned child frame.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void statsWindowControllerIgnoresToggleAfterDispose() throws Exception {
        AtomicInteger unopenedFactoryCalls = new AtomicInteger();
        AdmiraltyConsole.StatsWindowController unopened =
                new AdmiraltyConsole.StatsWindowController(() -> {
                    unopenedFactoryCalls.incrementAndGet();
                    throw new AssertionError("Disposed controller must not construct a child");
                });

        AtomicInteger openedFactoryCalls = new AtomicInteger();
        AtomicInteger openedToggleCalls = new AtomicInteger();
        AtomicInteger openedDisposeCalls = new AtomicInteger();
        AdmiraltyConsole.StatsWindowController opened =
                new AdmiraltyConsole.StatsWindowController(() -> {
                    openedFactoryCalls.incrementAndGet();
                    return new AdmiraltyConsole.StatsWindow() {
                        @Override
                        public void toggleVisibility() {
                            openedToggleCalls.incrementAndGet();
                        }

                        @Override
                        public void dispose() {
                            openedDisposeCalls.incrementAndGet();
                        }
                    };
                });

        SwingUtilities.invokeAndWait(() -> {
            unopened.dispose();
            unopened.toggle();

            opened.toggle();
            opened.dispose();
            opened.toggle();
        });

        assertAll(
                () -> assertEquals(0, unopenedFactoryCalls.get(),
                        "Toggle after dispose on an unopened controller must not construct a child"),
                () -> assertEquals(1, openedFactoryCalls.get(),
                        "Toggle after dispose must not recreate a disposed child"),
                () -> assertEquals(1, openedToggleCalls.get(),
                        "Toggle after dispose must not toggle a disposed child"),
                () -> assertEquals(1, openedDisposeCalls.get(),
                        "Disposed child must still be disposed exactly once"));
    }

    /**
     * Verifies AdmiraltyConsole launches via mutating DesktopLaunch, defaults
     * to DISPOSE_ON_CLOSE, wires Ship Stats directly via toggleVisibility(),
     * replaces CONSOLE references with this, and removes legacy App/design-time code.
     *
     * @throws Exception if the production source cannot be read
     */
    @Test
    void consoleSourceMatchesDesktopLaunchAndChildLifecycleContract() throws Exception {
        String source = Files.readString(Path.of("src", "com", "kor", "admiralty", "ui", "AdmiraltyConsole.java"));

        assertAll(
                () -> assertTrue(source.contains("DesktopLaunch.launchMutating(AdmiraltyConsole::new)"),
                        "AdmiraltyConsole.main must launch through mutating DesktopLaunch"),
                () -> assertTrue(source.contains("setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE)"),
                        "AdmiraltyConsole must default to DISPOSE_ON_CLOSE"),
                () -> assertTrue(source.contains("new ShipUsageFrame("),
                        "AdmiraltyConsole must lazily construct ShipUsageFrame with Admirals and ShipArtwork"),
                () -> assertTrue(source.contains(".toggleVisibility()"),
                        "AdmiraltyConsole must toggle ShipUsageFrame via toggleVisibility()"),
                () -> assertTrue(source.contains("AdmiraltyConsole.this"),
                        "AdmiraltyConsole dialogs must parent to AdmiraltyConsole.this"),
                () -> assertFalse(source.contains("CONSOLE"),
                        "AdmiraltyConsole must not reference CONSOLE"),
                () -> assertFalse(source.contains("STATS_FRAME"),
                        "AdmiraltyConsole must not reference STATS_FRAME"),
                () -> assertFalse(source.contains("Beans.isDesignTime"),
                        "AdmiraltyConsole must not branch on Beans.isDesignTime()"),
                () -> assertFalse(source.contains("com.kor.admiralty.App;"),
                        "AdmiraltyConsole must not import App"),
                () -> assertFalse(source.contains("SwingWorkerExecutor"),
                        "AdmiraltyConsole must not reference SwingWorkerExecutor"),
                () -> assertFalse(source.contains("setLookAndFeel"),
                        "AdmiraltyConsole must delegate Look-and-Feel setup to DesktopLaunch"),
                () -> assertFalse(source.contains("EventQueue.invokeLater"),
                        "AdmiraltyConsole must invoke Ship Stats directly on the EDT and delegate startup to DesktopLaunch"));
    }

    /**
     * Opens an isolated AppSession without background refresh.
     */
    private AppSession openTestSession(Path dataDirectory) throws Exception {
        return new AppBootstrap(tempDir.resolve("executable"), dataDirectory).openSessionWithoutRefresh();
    }

    /**
     * Copies the small GameData fixture into an isolated directory under {@link #tempDir}.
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
}
