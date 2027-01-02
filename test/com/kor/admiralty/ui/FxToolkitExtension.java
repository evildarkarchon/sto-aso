/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * JUnit 5 extension lazily starting OpenJFX 27 Headless Glass once per Gradle
 * test worker JVM, providing bounded-timeout FX Application Thread dispatch
 * helpers, closing all opened {@link Stage}s, and resetting the user-agent
 * stylesheet after each test.
 */
public final class FxToolkitExtension implements BeforeAllCallback, BeforeEachCallback, AfterEachCallback {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(15);

    private static final AtomicBoolean STARTED = new AtomicBoolean();
    private static final CountDownLatch READY = new CountDownLatch(1);
    private static volatile Throwable startupFailure;
    private static final Set<Stage> TRACKED_STAGES = ConcurrentHashMap.newKeySet();

    /** Action executed on the JavaFX Application Thread that may throw checked exceptions. */
    @FunctionalInterface
    public interface ThrowingRunnable {
        void run() throws Exception;
    }

    /** Ensures OpenJFX Headless Glass is initialized once for the worker JVM. */
    public static void ensureStarted() {
        if (STARTED.compareAndSet(false, true)) {
            try {
                Platform.startup(() -> {
                    Platform.setImplicitExit(false);
                    READY.countDown();
                });
            } catch (IllegalStateException alreadyStarted) {
                // Another harness or test started the toolkit first; ensure implicit exit stays disabled.
                try {
                    Platform.runLater(() -> {
                        Platform.setImplicitExit(false);
                        READY.countDown();
                    });
                } catch (Throwable failure) {
                    startupFailure = failure;
                    READY.countDown();
                }
            } catch (Throwable failure) {
                startupFailure = failure;
                READY.countDown();
            }
        }
        try {
            if (!READY.await(STARTUP_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new AssertionError("Timed out waiting for OpenJFX Headless Glass startup after "
                        + STARTUP_TIMEOUT.toSeconds() + "s");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted waiting for OpenJFX Headless Glass startup", interrupted);
        }
        if (startupFailure != null) {
            throw new AssertionError("OpenJFX Headless Glass failed to start", startupFailure);
        }
    }

    /**
     * Tracks a {@link Stage} so {@link #afterEach(ExtensionContext)} closes it
     * deterministically on the JavaFX Application Thread.
     *
     * @param stage stage created during a test
     * @return the supplied stage
     */
    public static Stage trackStage(Stage stage) {
        Objects.requireNonNull(stage, "stage");
        TRACKED_STAGES.add(stage);
        return stage;
    }

    /**
     * Runs an action on the JavaFX Application Thread and waits with a bounded
     * timeout, rethrowing {@link AssertionError}, {@link Error}, and
     * {@link RuntimeException} directly to JUnit.
     *
     * @param action runnable executed on the FX Application Thread
     */
    public static void fxRunAndWait(ThrowingRunnable action) {
        fxRunAndWait(action, DEFAULT_TIMEOUT);
    }

    /**
     * Runs an action on the JavaFX Application Thread and waits up to {@code timeout}.
     *
     * @param action  runnable executed on the FX Application Thread
     * @param timeout maximum time to wait for completion
     */
    public static void fxRunAndWait(ThrowingRunnable action, Duration timeout) {
        Objects.requireNonNull(action, "action");
        fxCall(() -> {
            action.run();
            return null;
        }, timeout);
    }

    /**
     * Evaluates a callable on the JavaFX Application Thread and returns its result
     * within the default bounded timeout.
     *
     * @param action callable executed on the FX Application Thread
     * @param <T>    result type
     * @return value returned by {@code action}
     */
    public static <T> T fxCall(Callable<T> action) {
        return fxCall(action, DEFAULT_TIMEOUT);
    }

    /**
     * Evaluates a callable on the JavaFX Application Thread and returns its result
     * within {@code timeout}, propagating failures directly to the caller.
     *
     * @param action  callable executed on the FX Application Thread
     * @param timeout maximum time to wait for completion
     * @param <T>     result type
     * @return value returned by {@code action}
     */
    public static <T> T fxCall(Callable<T> action, Duration timeout) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(timeout, "timeout");
        ensureStarted();

        if (Platform.isFxApplicationThread()) {
            try {
                return action.call();
            } catch (Throwable failure) {
                throw rethrow(failure);
            }
        }

        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                result.set(action.call());
            } catch (Throwable failure) {
                thrown.set(failure);
            } finally {
                completed.countDown();
            }
        });

        try {
            if (!completed.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new AssertionError("Timed out waiting for FX Application Thread task after "
                        + timeout.toMillis() + "ms");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while awaiting FX Application Thread task", interrupted);
        }

        Throwable failure = thrown.get();
        if (failure != null) {
            throw rethrow(failure);
        }
        return result.get();
    }

    /**
     * Flushes all tasks already submitted to the JavaFX Application Thread queue
     * prior to this call.
     */
    public static void drainFxQueue() {
        fxRunAndWait(() -> {
            // FIFO barrier on the FX Application Thread queue.
        });
    }

    @Override
    public void beforeAll(ExtensionContext context) {
        ensureStarted();
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        ensureStarted();
    }

    @Override
    public void afterEach(ExtensionContext context) {
        ensureStarted();
        fxRunAndWait(() -> {
            for (Stage stage : List.copyOf(TRACKED_STAGES)) {
                stage.close();
            }
            TRACKED_STAGES.clear();
            for (Window window : List.copyOf(Window.getWindows())) {
                if (window instanceof Stage stage) {
                    stage.close();
                } else {
                    window.hide();
                }
            }
            Application.setUserAgentStylesheet(null);
        });
    }

    private static RuntimeException rethrow(Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        throw new AssertionError("Checked exception thrown on FX Application Thread", failure);
    }
}
