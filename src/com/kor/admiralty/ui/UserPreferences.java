/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import java.util.Objects;
import java.util.Optional;

/**
 * Minimal persisted UI preferences stored in {@code preferences.properties}
 * inside {@code AppSession.dataDirectory()} (#115).
 *
 * @param themeMode    selected Fluent theme mode
 * @param stayOnTop    whether the main window floats above other windows
 * @param windowBounds persisted normal window bounds, or empty when unavailable
 * @param maximized    whether the main window was maximized
 */
record UserPreferences(
        ThemeMode themeMode,
        boolean stayOnTop,
        Optional<WindowBounds> windowBounds,
        boolean maximized) {

    UserPreferences {
        Objects.requireNonNull(themeMode, "themeMode");
        Objects.requireNonNull(windowBounds, "windowBounds");
    }

    /** Returns default first-launch preferences ({@code SYSTEM}, unpinned, no bounds, unmaximized). */
    static UserPreferences defaults() {
        return new UserPreferences(ThemeMode.SYSTEM, false, Optional.empty(), false);
    }
}
