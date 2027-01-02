/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.resources;

import javafx.application.Platform;

import java.util.Objects;

/**
 * Shared JavaFX Application Thread confinement checks for UI components.
 */
public final class FxThread {

    private FxThread() {
    }

    /**
     * Rejects UI lifecycle, interaction, or projection work outside the JavaFX
     * Application Thread.
     *
     * @param operation human-readable operation description for diagnostics
     * @throws NullPointerException  if {@code operation} is null
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public static void requireApplicationThread(String operation) {
        Objects.requireNonNull(operation, "operation");
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Must " + operation + " on the JavaFX Application Thread");
        }
    }
}
