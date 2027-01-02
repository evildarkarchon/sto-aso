/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

/**
 * JavaFX-free logical-pixel window rectangle validated for finite coordinates
 * and positive dimensions (#115).
 *
 * @param x      left coordinate in logical pixels (may be negative on multi-monitor setups)
 * @param y      top coordinate in logical pixels (may be negative on multi-monitor setups)
 * @param width  positive finite width in logical pixels
 * @param height positive finite height in logical pixels
 */
record WindowBounds(double x, double y, double width, double height) {

    WindowBounds {
        if (!Double.isFinite(x) || !Double.isFinite(y)
                || !Double.isFinite(width) || !Double.isFinite(height)) {
            throw new IllegalArgumentException(
                    "Window bounds must be finite: (" + x + ", " + y + ", " + width + ", " + height + ")");
        }
        if (width <= 0.0 || height <= 0.0) {
            throw new IllegalArgumentException(
                    "Window dimensions must be positive: " + width + "x" + height);
        }
    }
}
