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
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.io.AdmiralsStore;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.AWTEventListenerProxy;
import java.awt.event.ComponentListener;
import java.awt.event.WindowListener;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Specifies constructor boundaries, visibility toggle contract, and mutating
 * standalone launch wiring for {@link ShipUsageFrame} without requiring
 * {@code App} bootstrap.
 */
class ShipUsageFrameTest {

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
     * Captures process-global AWT, Swing, and uncaught exception handler state
     * so standalone launch tests never pollute unrelated suites.
     */
    @BeforeEach
    void captureProcessState() {
        previousUncaughtHandler = Thread.getDefaultUncaughtExceptionHandler();
        previousLookAndFeel = UIManager.getLookAndFeel();
        initialMouseWheelListeners = currentMouseWheelListeners();
    }

    /**
     * Restores process-global AWT, Swing, and uncaught exception handler state
     * and closes any still-open test sessions after each test.
     *
     * @throws Exception if Swing Look-and-Feel restoration fails
     */
    @AfterEach
    void restoreProcessState() throws Exception {
        for (AppSession session : openedSessions) {
            try {
                session.close();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup of any session left open by a failed test.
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
     * Verifies loading ShipUsageFrame does not construct a frame or touch
     * unbootstrapped App state.
     */
    @Test
    void classInitializationDoesNotRequireApplicationBootstrap() {
        assertDoesNotThrow(() -> Class.forName(
                "com.kor.admiralty.ui.ShipUsageFrame",
                true,
                ShipUsageFrameTest.class.getClassLoader()));
    }

    /**
     * Verifies ShipUsageFrame removes its no-arg App constructor, drops
     * Runnable, retains its package-private domain constructor, and exposes
     * toggleVisibility().
     */
    @Test
    void dropsRunnableAndNoArgConstructorWhileRetainingPackagePrivateDomainConstructor() throws Exception {
        Constructor<?>[] constructors = ShipUsageFrame.class.getDeclaredConstructors();
        Method toggleVisibility = ShipUsageFrame.class.getDeclaredMethod("toggleVisibility");

        assertAll(
                () -> assertFalse(Runnable.class.isAssignableFrom(ShipUsageFrame.class),
                        "ShipUsageFrame must not implement Runnable"),
                () -> assertThrows(NoSuchMethodException.class,
                        () -> ShipUsageFrame.class.getDeclaredMethod("run"),
                        "ShipUsageFrame must not declare Runnable.run()"),
                () -> assertEquals(1, constructors.length,
                        "ShipUsageFrame must declare only its package-private domain constructor"),
                () -> assertArrayEquals(
                        new Class<?>[]{Admirals.class, ShipArtwork.class},
                        constructors[0].getParameterTypes()),
                () -> assertFalse(Modifier.isPublic(constructors[0].getModifiers()),
                        "ShipUsageFrame(Admirals, ShipArtwork) must remain package-private"),
                () -> assertFalse(Modifier.isProtected(constructors[0].getModifiers()),
                        "ShipUsageFrame(Admirals, ShipArtwork) must remain package-private"),
                () -> assertFalse(Modifier.isPrivate(constructors[0].getModifiers()),
                        "ShipUsageFrame(Admirals, ShipArtwork) must remain package-private"),
                () -> assertTrue(Modifier.isPublic(toggleVisibility.getModifiers()),
                        "ShipUsageFrame.toggleVisibility() must be public"),
                () -> assertEquals(void.class, toggleVisibility.getReturnType()),
                () -> assertEquals(0, toggleVisibility.getParameterCount()));
    }

    /**
     * Verifies ShipUsageFrame enforces EDT confinement and rejects null domain
     * dependencies before native JFrame initialization.
     *
     * @throws Exception if test fixture setup or EDT dispatch fails
     */
    @Test
    void constructorRequiresEventDispatchThreadAndNonNullDependencies() throws Exception {
        GameData gameData = GameData.load(Path.of("test", "resources", "gamedata"));
        Admirals admirals = Admirals.restore(gameData, List.of());
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("usage-frame-guards"), gameData)) {
            assertThrows(IllegalStateException.class, () -> new ShipUsageFrame(admirals, artwork));

            AtomicReference<Throwable> nullAdmiralsFailure = new AtomicReference<>();
            AtomicReference<Throwable> nullArtworkFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                nullAdmiralsFailure.set(assertThrows(
                        NullPointerException.class, () -> new ShipUsageFrame(null, artwork)));
                nullArtworkFailure.set(assertThrows(
                        NullPointerException.class, () -> new ShipUsageFrame(admirals, null)));
            });

            assertAll(
                    () -> assertTrue(nullAdmiralsFailure.get().getMessage().contains("admirals")),
                    () -> assertTrue(nullArtworkFailure.get().getMessage().contains("artwork")));
        }
    }

    /**
     * Verifies ShipUsageFrame launches standalone through mutating DesktopLaunch,
     * retains HIDE_ON_CLOSE for child-window construction, and removes legacy
     * App, AdmiraltyConsole, design-time, and StandaloneArtworkCloseListener references.
     *
     * @throws Exception if the production source cannot be read
     */
    @Test
    void standaloneLaunchUsesMutatingDesktopLaunchAndRetainsHideOnClose() throws Exception {
        String source = Files.readString(Path.of("src", "com", "kor", "admiralty", "ui", "ShipUsageFrame.java"));

        assertAll(
                () -> assertTrue(source.contains("DesktopLaunch.launchMutating("),
                        "ShipUsageFrame must launch standalone through DesktopLaunch.launchMutating"),
                () -> assertTrue(source.contains("setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE)"),
                        "ShipUsageFrame constructor must retain HIDE_ON_CLOSE for child-window use"),
                () -> assertFalse(source.contains("Beans.isDesignTime"),
                        "ShipUsageFrame must not branch on Beans.isDesignTime()"),
                () -> assertFalse(source.contains("com.kor.admiralty.App;"),
                        "ShipUsageFrame must not import App"),
                () -> assertFalse(source.contains("AdmiraltyConsole"),
                        "ShipUsageFrame must not reference AdmiraltyConsole"),
                () -> assertFalse(source.contains("StandaloneArtworkCloseListener"),
                        "ShipUsageFrame must not attach StandaloneArtworkCloseListener"),
                () -> assertFalse(source.contains("EventQueue.invokeLater"),
                        "ShipUsageFrame must delegate EDT startup to DesktopLaunch"));
    }

    /**
     * Verifies ShipUsageFrame attaches no ComponentListener or ComponentAdapter
     * refresh workaround via inheritance, nested or anonymous classes, fields,
     * constructors, or methods.
     *
     * @throws Exception if compiled nested classes cannot be inspected
     */
    @Test
    void declaresNoComponentListenerRefreshWorkaround() throws Exception {
        Class<?> frameType = ShipUsageFrame.class;
        List<String> componentListenerNestedTypes = compiledNestedAndAnonymousClasses(frameType).stream()
                .filter(ComponentListener.class::isAssignableFrom)
                .map(Class::getName)
                .sorted()
                .toList();
        List<String> componentListenerFields = Arrays.stream(frameType.getDeclaredFields())
                .filter(field -> referencesComponentListener(field.getType()))
                .map(Field::getName)
                .sorted()
                .toList();
        List<String> componentListenerConstructors = Arrays.stream(frameType.getDeclaredConstructors())
                .filter(constructor -> Arrays.stream(constructor.getParameterTypes())
                        .anyMatch(ShipUsageFrameTest::referencesComponentListener))
                .map(Constructor::toGenericString)
                .sorted()
                .toList();
        List<String> componentListenerMethods = Arrays.stream(frameType.getDeclaredMethods())
                .filter(method -> "componentShown".equals(method.getName())
                        || referencesComponentListener(method.getReturnType())
                        || Arrays.stream(method.getParameterTypes())
                                .anyMatch(ShipUsageFrameTest::referencesComponentListener))
                .map(Method::getName)
                .sorted()
                .toList();

        assertAll(
                () -> assertFalse(ComponentListener.class.isAssignableFrom(frameType),
                        "ShipUsageFrame must not implement ComponentListener"),
                () -> assertEquals(List.of(), componentListenerNestedTypes,
                        "ShipUsageFrame must not declare nested or anonymous ComponentListener/ComponentAdapter classes"),
                () -> assertEquals(List.of(), componentListenerFields,
                        "ShipUsageFrame must not hold a ComponentListener/ComponentAdapter field"),
                () -> assertEquals(List.of(), componentListenerConstructors,
                        "ShipUsageFrame constructors must not accept ComponentListener/ComponentAdapter"),
                () -> assertEquals(List.of(), componentListenerMethods,
                        "ShipUsageFrame must not declare componentShown or ComponentListener/ComponentAdapter methods"));
    }

    /**
     * Verifies ShipUsageFrame overrides dispose() to dispose its ShipUsagePanel
     * content before delegating to super.dispose().
     *
     * @throws Exception if reflection or source inspection fails
     */
    @Test
    void disposeReleasesUsagePanelContentBeforeSuperDispose() throws Exception {
        Method dispose = ShipUsageFrame.class.getDeclaredMethod("dispose");
        String source = Files.readString(Path.of("src", "com", "kor", "admiralty", "ui", "ShipUsageFrame.java"));

        assertAll(
                () -> assertTrue(Modifier.isPublic(dispose.getModifiers()),
                        "ShipUsageFrame.dispose() must remain public"),
                () -> assertEquals(void.class, dispose.getReturnType()),
                () -> assertEquals(0, dispose.getParameterCount()),
                () -> assertTrue(source.contains("content.dispose();"),
                        "ShipUsageFrame.dispose() must dispose its ShipUsagePanel content"),
                () -> assertTrue(source.contains("super.dispose();"),
                        "ShipUsageFrame.dispose() must still call super.dispose()"));
    }

    /**
     * Verifies standalone mutating launch persists cleared Ship usage edits to
     * admirals.xml and closes session-owned Ship Artwork when the window closes.
     *
     * @throws Exception if fixture setup, launch, or persistence reload fails
     */
    @Test
    void mutatingStandaloneLaunchPersistsClearedUsageOnWindowClose() throws Exception {
        Path dataDirectory = prepareGameDataDirectory("standalone-usage");
        GameData fixtureGameData = GameData.load(dataDirectory);
        Ship enterprise = fixtureGameData.ship("U.S.S. Enterprise");
        Admiral initialAdmiral = Admiral.restore(
                fixtureGameData,
                "Stats Admiral",
                PlayerFaction.Federation,
                List.of(enterprise),
                List.of(),
                List.of(),
                Map.of(enterprise, 7),
                true);
        AdmiralsStore store = new AdmiralsStore();
        store.save(dataDirectory, Admirals.restore(fixtureGameData, List.of(initialAdmiral)));

        AtomicReference<ShipUsagePanel> panelRef = new AtomicReference<>();
        AtomicReference<FakeRootWindow> windowRef = new AtomicReference<>();
        AtomicReference<ShipArtwork> artworkRef = new AtomicReference<>();
        AtomicReference<Admirals> admiralsRef = new AtomicReference<>();
        AtomicReference<Ship> sessionEnterpriseRef = new AtomicReference<>();

        DesktopLaunch.launch(
                DesktopLaunch.CloseMode.MUTATING,
                () -> {
                    AppSession session = new AppBootstrap(tempDir.resolve("executable"), dataDirectory)
                            .openSessionWithoutRefresh();
                    openedSessions.add(session);
                    return DesktopLaunch.SessionHandle.of(session);
                },
                session -> {
                    admiralsRef.set(session.admirals());
                    artworkRef.set(session.shipArtwork());
                    sessionEnterpriseRef.set(session.gameData().ship("U.S.S. Enterprise"));
                    panelRef.set(new ShipUsagePanel(session.admirals(), session.shipArtwork()));
                    FakeRootWindow window = new FakeRootWindow();
                    windowRef.set(window);
                    return window;
                },
                SYNCHRONOUS_EDT,
                (parent, cause) -> {
                    throw new AssertionError("Unexpected launch error", cause);
                });

        SwingUtilities.invokeAndWait(() -> {
            ShipUsagePanel panel = panelRef.get();
            JList<?> list = requireChild(panel, JList.class);
            assertEquals(7, ((ShipUsageRow) list.getModel().getElementAt(0)).deploymentCount());

            admiralsRef.get().getAdmirals().getFirst().clearUsage();
            assertEquals(0, ((ShipUsageRow) list.getModel().getElementAt(0)).deploymentCount());

            for (WindowListener listener : windowRef.get().windowListeners) {
                listener.windowClosing(null);
            }
        });

        Admirals reloaded = store.loadOrCreate(dataDirectory, fixtureGameData);
        assertAll(
                () -> assertEquals(JFrame.EXIT_ON_CLOSE, windowRef.get().defaultCloseOperation),
                () -> assertTrue(reloaded.getAdmirals().getFirst().getUsageCounts().isEmpty(),
                        "Cleared Ship usage must persist on standalone window close"),
                () -> assertThrows(IllegalStateException.class,
                        () -> artworkRef.get().forShip(
                                sessionEnterpriseRef.get(), ShipArtwork.Presentation.GENERIC),
                        "Session Ship Artwork must be closed on standalone window close"));
    }

    /**
     * Reports whether {@code type} (or its array element type) is assignable to
     * {@link ComponentListener}, covering both {@code ComponentListener} and
     * {@code ComponentAdapter}.
     *
     * @param type reflected field, parameter, or return type
     * @return {@code true} when {@code type} references a component listener
     */
    private static boolean referencesComponentListener(Class<?> type) {
        Class<?> current = type;
        while (current.isArray()) {
            current = current.getComponentType();
        }
        return ComponentListener.class.isAssignableFrom(current);
    }

    /**
     * Discovers declared member classes and compiled local or anonymous classes
     * ({@code Enclosing$*.class}) belonging to {@code enclosing} without running
     * their static initializers.
     *
     * @param enclosing top-level class to inspect
     * @return discovered nested and anonymous classes
     * @throws Exception if the enclosing code source cannot be inspected
     */
    private static List<Class<?>> compiledNestedAndAnonymousClasses(Class<?> enclosing) throws Exception {
        Set<Class<?>> discovered = new LinkedHashSet<>();
        Collections.addAll(discovered, enclosing.getDeclaredClasses());

        CodeSource codeSource = enclosing.getProtectionDomain().getCodeSource();
        assertNotNull(codeSource, "Expected code source for " + enclosing.getName());
        Path location = Path.of(codeSource.getLocation().toURI());
        String packagePath = enclosing.getPackageName().replace('.', '/');
        String nestedPrefix = enclosing.getSimpleName() + "$";
        ClassLoader loader = enclosing.getClassLoader();

        if (Files.isDirectory(location)) {
            Path packageDirectory = location.resolve(packagePath);
            assertTrue(Files.isDirectory(packageDirectory),
                    "Expected compiled package directory for " + enclosing.getName());
            try (Stream<Path> files = Files.list(packageDirectory)) {
                for (Path file : files.toList()) {
                    String fileName = file.getFileName().toString();
                    if (fileName.startsWith(nestedPrefix) && fileName.endsWith(".class")) {
                        String simpleBinaryName = fileName.substring(0, fileName.length() - ".class".length());
                        discovered.add(Class.forName(
                                enclosing.getPackageName() + "." + simpleBinaryName,
                                false,
                                loader));
                    }
                }
            }
        } else if (Files.isRegularFile(location)) {
            String entryPrefix = packagePath + "/" + nestedPrefix;
            try (JarFile jar = new JarFile(location.toFile())) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    String entryName = entries.nextElement().getName();
                    if (entryName.startsWith(entryPrefix) && entryName.endsWith(".class")) {
                        String binaryName = entryName.substring(0, entryName.length() - ".class".length())
                                .replace('/', '.');
                        discovered.add(Class.forName(binaryName, false, loader));
                    }
                }
            }
        } else {
            fail("Unexpected code source location for " + enclosing.getName() + ": " + location);
        }

        return List.copyOf(discovered);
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

    /**
     * Requires the first matching Swing component in a container subtree.
     */
    private static <T extends Component> T requireChild(Container root, Class<T> type) {
        T found = findChild(root, type);
        if (found != null) {
            return found;
        }
        throw new AssertionError("Missing child component: " + type.getSimpleName());
    }

    /**
     * Searches a container subtree without failing on sibling misses.
     */
    private static <T extends Component> T findChild(Container root, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                T found = findChild(container, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Returns the identity set of unwrapped mouse-wheel AWTEventListeners
     * currently installed on the default toolkit.
     */
    private static Set<AWTEventListener> currentMouseWheelListeners() {
        Set<AWTEventListener> listeners = Collections.newSetFromMap(new IdentityHashMap<>());
        for (AWTEventListener listener : Toolkit.getDefaultToolkit()
                .getAWTEventListeners(AWTEvent.MOUSE_WHEEL_EVENT_MASK)) {
            AWTEventListener current = listener;
            while (current instanceof AWTEventListenerProxy proxy) {
                current = proxy.getListener();
            }
            listeners.add(current);
        }
        return listeners;
    }

    /**
     * Minimal headless root window capturing close configuration and listeners.
     */
    private static final class FakeRootWindow implements DesktopLaunch.RootWindow {

        private final List<WindowListener> windowListeners = new ArrayList<>();
        private int defaultCloseOperation = -1;

        @Override
        public void setDefaultCloseOperation(int operation) {
            defaultCloseOperation = operation;
        }

        @Override
        public void addWindowListener(WindowListener listener) {
            windowListeners.add(listener);
        }

        @Override
        public void showWindow() {
        }

        @Override
        public Window asWindow() {
            return null;
        }
    }
}
