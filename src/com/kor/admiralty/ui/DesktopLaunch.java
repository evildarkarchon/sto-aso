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
import com.kor.admiralty.io.AdmiralsStoreException;
import com.kor.admiralty.ui.components.ExceptionDialog;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.Swing;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.EventQueue;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Coordinates desktop window startup, Swing event-thread initialization,
 * uncaught exception reporting, and once-only {@link AppSession} teardown.
 */
final class DesktopLaunch {

    private static final Logger LOGGER = Logger.getLogger(DesktopLaunch.class.getName());

    private DesktopLaunch() {
    }

    /**
     * Launches a mutating desktop root window whose close persists Admirals and
     * releases all {@link AppSession} resources via {@link AppSession#saveAndClose()}.
     *
     * @param frameFactory constructs the root {@link JFrame} on the EDT from the opened session
     * @throws NullPointerException if {@code frameFactory} is null
     */
    static void launchMutating(Function<AppSession, ? extends JFrame> frameFactory) {
        Objects.requireNonNull(frameFactory, "frameFactory");
        launch(
                CloseMode.MUTATING,
                () -> SessionHandle.of(AppBootstrap.forRuntime().openSession()),
                session -> new JFrameRootWindow(Objects.requireNonNull(frameFactory.apply(session), "frame")),
                EventQueue::invokeLater,
                DesktopLaunch::showErrorDialog);
    }

    /**
     * Launches a read-only desktop root window whose close releases all
     * {@link AppSession} resources via {@link AppSession#close()} without
     * writing {@code admirals.xml}.
     *
     * @param frameFactory constructs the root {@link JFrame} on the EDT from the opened session
     * @throws NullPointerException if {@code frameFactory} is null
     */
    static void launchReadOnly(Function<AppSession, ? extends JFrame> frameFactory) {
        Objects.requireNonNull(frameFactory, "frameFactory");
        launch(
                CloseMode.READ_ONLY,
                () -> SessionHandle.of(AppBootstrap.forRuntime().openSession()),
                session -> new JFrameRootWindow(Objects.requireNonNull(frameFactory.apply(session), "frame")),
                EventQueue::invokeLater,
                DesktopLaunch::showErrorDialog);
    }

    /**
     * Executes desktop launch orchestration across off-EDT session opening and
     * EDT window setup using explicit boundaries so headless tests can verify
     * the entire lifecycle without native frames.
     *
     * @param closeMode     whether window close persists Admirals before closing
     * @param sessionOpener opens the launch's {@link AppSession} off the EDT
     * @param windowFactory constructs the root window on the EDT from {@link AppSession}
     * @param edtExecutor   dispatches Swing event-thread work
     * @param errorReporter displays startup, construction, and uncaught failures on the EDT
     */
    static void launch(
            CloseMode closeMode,
            SessionOpener sessionOpener,
            Function<AppSession, RootWindow> windowFactory,
            Executor edtExecutor,
            ErrorReporter errorReporter) {
        Objects.requireNonNull(closeMode, "closeMode");
        Objects.requireNonNull(sessionOpener, "sessionOpener");
        Objects.requireNonNull(windowFactory, "windowFactory");
        Objects.requireNonNull(edtExecutor, "edtExecutor");
        Objects.requireNonNull(errorReporter, "errorReporter");

        SessionHandle sessionHandle;
        try {
            sessionHandle = Objects.requireNonNull(sessionOpener.open(), "sessionHandle");
        } catch (AppBootstrapException cause) {
            edtExecutor.execute(() -> errorReporter.report(null, cause));
            return;
        }

        AtomicBoolean edtStarted = new AtomicBoolean();
        try {
            edtExecutor.execute(() -> {
                edtStarted.set(true);
                launchOnEdt(sessionHandle, closeMode, windowFactory, edtExecutor, errorReporter);
            });
        } catch (RuntimeException | Error failure) {
            if (!edtStarted.get()) {
                closeSessionSuppressingFailure(sessionHandle, failure);
            }
            throw failure;
        }
    }

    /**
     * Runs Swing Look-and-Feel setup, combobox mouse-wheel registration, root
     * window construction, close-listener wiring, uncaught exception handler
     * installation, and display on the event-dispatch thread.
     */
    private static void launchOnEdt(
            SessionHandle sessionHandle,
            CloseMode closeMode,
            Function<AppSession, RootWindow> windowFactory,
            Executor edtExecutor,
            ErrorReporter errorReporter) {
        Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        boolean handlerInstalled = false;
        try {
            Swing.setLookAndFeel();
            Swing.overrideComboBoxMouseWheel();
            AppSession session = Objects.requireNonNull(sessionHandle.session(), "session");
            Path dataDirectory = session.dataDirectory();
            RootWindow window = Objects.requireNonNull(windowFactory.apply(session), "window");
            window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            window.addWindowListener(createCloseListener(sessionHandle, closeMode, dataDirectory));
            Thread.setDefaultUncaughtExceptionHandler(
                    createUncaughtExceptionHandler(window, edtExecutor, errorReporter));
            handlerInstalled = true;
            window.showWindow();
        } catch (RuntimeException failure) {
            if (handlerInstalled) {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler);
            }
            closeSessionSuppressingFailure(sessionHandle, failure);
            errorReporter.report(null, failure);
        } catch (Error failure) {
            if (handlerInstalled) {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler);
            }
            closeSessionSuppressingFailure(sessionHandle, failure);
            throw failure;
        }
    }

    /**
     * Creates a single window listener handling both {@code windowClosing} and
     * {@code windowClosed} once-only without blocking window exit on failure.
     */
    private static WindowListener createCloseListener(
            SessionHandle sessionHandle,
            CloseMode closeMode,
            Path dataDirectory) {
        AtomicBoolean tornDown = new AtomicBoolean();
        return new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                teardownOnce();
            }

            @Override
            public void windowClosed(WindowEvent event) {
                teardownOnce();
            }

            private void teardownOnce() {
                if (!tornDown.compareAndSet(false, true)) {
                    return;
                }
                if (closeMode == CloseMode.MUTATING) {
                    try {
                        sessionHandle.saveAndClose();
                    } catch (AdmiralsStoreException cause) {
                        LOGGER.log(
                                Level.WARNING,
                                String.format(Strings.ExceptionDialog.ErrorWriting, dataDirectory),
                                cause);
                    } catch (RuntimeException cause) {
                        LOGGER.log(
                                Level.WARNING,
                                "Unable to save and close application session for " + dataDirectory,
                                cause);
                    }
                } else {
                    try {
                        sessionHandle.close();
                    } catch (RuntimeException cause) {
                        LOGGER.log(
                                Level.WARNING,
                                "Unable to close application session for " + dataDirectory,
                                cause);
                    }
                }
            }
        };
    }

    /**
     * Creates an EDT-safe uncaught exception handler that marshals background
     * failures onto the Swing event-dispatch thread parented to the launched window.
     */
    private static Thread.UncaughtExceptionHandler createUncaughtExceptionHandler(
            RootWindow parentWindow,
            Executor edtExecutor,
            ErrorReporter errorReporter) {
        return (thread, cause) -> {
            if (SwingUtilities.isEventDispatchThread()) {
                errorReporter.report(parentWindow, cause);
            } else {
                edtExecutor.execute(() -> errorReporter.report(parentWindow, cause));
            }
        };
    }

    /**
     * Closes the session without saving and attaches any close failure as
     * suppressed on the primary launch failure.
     */
    private static void closeSessionSuppressingFailure(SessionHandle sessionHandle, Throwable primaryFailure) {
        try {
            sessionHandle.close();
        } catch (RuntimeException | Error closeFailure) {
            primaryFailure.addSuppressed(closeFailure);
        }
    }

    /**
     * Displays {@link ExceptionDialog} on the Swing event-dispatch thread.
     */
    private static void showErrorDialog(RootWindow parent, Throwable cause) {
        LOGGER.log(Level.SEVERE, Strings.AdmiraltyConsole.TitleError, cause);
        Window owner = parent == null ? null : parent.asWindow();
        ExceptionDialog dialog = new ExceptionDialog(
                owner,
                Strings.AdmiraltyConsole.TitleError,
                cause.getMessage(),
                cause);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    /** Teardown policy applied when the launched root window closes. */
    enum CloseMode {
        MUTATING,
        READ_ONLY
    }

    /** Session lifecycle boundary delegating to one opened {@link AppSession}. */
    interface SessionHandle {

        /**
         * Returns the underlying opened {@link AppSession}.
         *
         * @return opened application session
         */
        AppSession session();

        /**
         * Persists Admirals and closes session-owned resources.
         *
         * @throws AdmiralsStoreException if Admirals persistence fails
         */
        void saveAndClose() throws AdmiralsStoreException;

        /**
         * Closes session-owned resources without writing {@code admirals.xml}.
         */
        void close();

        /**
         * Wraps a production {@link AppSession} without altering its lifecycle.
         *
         * @param session opened application session
         * @return handle delegating directly to {@code session}
         */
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

    /** Opens one {@link AppSession} off the Swing event-dispatch thread. */
    @FunctionalInterface
    interface SessionOpener {

        /**
         * Opens the launch session.
         *
         * @return opened session handle
         * @throws AppBootstrapException if startup data cannot be loaded
         */
        SessionHandle open() throws AppBootstrapException;
    }

    /** Minimal root-window operations needed by desktop launch orchestration. */
    interface RootWindow {

        /**
         * Sets the frame close operation (expected to be {@link JFrame#EXIT_ON_CLOSE}).
         *
         * @param operation Swing close operation constant
         */
        void setDefaultCloseOperation(int operation);

        /**
         * Registers the single window close listener for session teardown.
         *
         * @param listener window listener handling closing and closed events
         */
        void addWindowListener(WindowListener listener);

        /**
         * Shows and raises the launched root window on the EDT.
         */
        void showWindow();

        /**
         * Returns the backing AWT {@link Window} for parenting dialogs, or {@code null} in headless fakes.
         *
         * @return backing AWT window, or {@code null}
         */
        Window asWindow();
    }

    /** Presents fatal launch and uncaught background failures on the EDT. */
    @FunctionalInterface
    interface ErrorReporter {

        /**
         * Reports a failure on the Swing event-dispatch thread.
         *
         * @param parent owning root window, or {@code null} when no window exists
         * @param cause  failure to display
         */
        void report(RootWindow parent, Throwable cause);
    }

    /** Adapts a production Swing {@link JFrame} to {@link RootWindow}. */
    private static final class JFrameRootWindow implements RootWindow {

        private final JFrame frame;

        private JFrameRootWindow(JFrame frame) {
            this.frame = Objects.requireNonNull(frame, "frame");
        }

        @Override
        public void setDefaultCloseOperation(int operation) {
            frame.setDefaultCloseOperation(operation);
        }

        @Override
        public void addWindowListener(WindowListener listener) {
            frame.addWindowListener(listener);
        }

        @Override
        public void showWindow() {
            frame.setVisible(true);
            frame.toFront();
            frame.repaint();
        }

        @Override
        public Window asWindow() {
            return frame;
        }
    }
}
