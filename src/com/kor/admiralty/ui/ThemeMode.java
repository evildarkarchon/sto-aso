/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

/**
 * User-selectable Fluent theme mode persisted in {@code preferences.properties} (#115).
 * JavaFX-free so preference serialization stays headless-testable.
 */
enum ThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    /**
     * Advances the theme mode along the single-click header cycle:
     * {@code SYSTEM -> LIGHT -> DARK -> SYSTEM}.
     *
     * @return next theme mode in canonical cycle order
     */
    ThemeMode next() {
        return switch (this) {
            case SYSTEM -> LIGHT;
            case LIGHT -> DARK;
            case DARK -> SYSTEM;
        };
    }
}
