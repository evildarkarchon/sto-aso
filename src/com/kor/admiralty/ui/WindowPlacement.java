/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * JavaFX-free window-placement calculation resolving first-launch sizing,
 * multi-monitor largest-overlap clamping, disconnected-monitor centering,
 * and screen-capped minimum bounds (#115).
 *
 * @param normalBounds resolved on-screen normal window bounds applied prior to maximizing
 * @param maximized    whether the stage should be maximized after applying {@code normalBounds}
 */
record WindowPlacement(WindowBounds normalBounds, boolean maximized) {

    static final double MIN_WIDTH = 960.0;
    static final double MIN_HEIGHT = 600.0;
    static final double FIRST_LAUNCH_RATIO = 0.80;
    static final double FIRST_LAUNCH_MAX_WIDTH = 1440.0;
    static final double FIRST_LAUNCH_MAX_HEIGHT = 900.0;
    static final double FALLBACK_WIDTH = 1280.0;
    static final double FALLBACK_HEIGHT = 800.0;

    WindowPlacement {
        Objects.requireNonNull(normalBounds, "normalBounds");
    }

    /**
     * Resolves safe on-screen normal bounds and maximized state against the
     * currently attached display visual bounds.
     *
     * @param savedBounds         persisted normal bounds, or empty on first launch / invalid load
     * @param maximized           persisted maximized flag
     * @param screenVisualBounds  visual bounds of all attached screens (may be empty)
     * @param primaryVisualBounds visual bounds of the primary screen (may be {@code null} when unavailable)
     * @return resolved placement with normal bounds guaranteed valid for the target screen
     */
    static WindowPlacement resolve(
            Optional<WindowBounds> savedBounds,
            boolean maximized,
            List<WindowBounds> screenVisualBounds,
            WindowBounds primaryVisualBounds) {
        Objects.requireNonNull(savedBounds, "savedBounds");
        Objects.requireNonNull(screenVisualBounds, "screenVisualBounds");

        List<WindowBounds> validScreens = screenVisualBounds.stream()
                .filter(Objects::nonNull)
                .toList();
        WindowBounds primary = primaryVisualBounds != null
                ? primaryVisualBounds
                : (validScreens.isEmpty() ? null : validScreens.getFirst());

        if (primary == null) {
            return new WindowPlacement(
                    new WindowBounds(0.0, 0.0, FALLBACK_WIDTH, FALLBACK_HEIGHT),
                    maximized);
        }

        if (savedBounds.isEmpty()) {
            double effMinW = effectiveMinWidth(primary);
            double effMinH = effectiveMinHeight(primary);
            double maxW = Math.min(FIRST_LAUNCH_MAX_WIDTH, primary.width());
            double maxH = Math.min(FIRST_LAUNCH_MAX_HEIGHT, primary.height());
            double width = clamp(primary.width() * FIRST_LAUNCH_RATIO, effMinW, maxW);
            double height = clamp(primary.height() * FIRST_LAUNCH_RATIO, effMinH, maxH);
            double x = primary.x() + (primary.width() - width) / 2.0;
            double y = primary.y() + (primary.height() - height) / 2.0;
            return new WindowPlacement(new WindowBounds(x, y, width, height), maximized);
        }

        WindowBounds saved = savedBounds.get();
        List<WindowBounds> candidates = validScreens.isEmpty() ? List.of(primary) : validScreens;
        WindowBounds target = findLargestOverlapScreen(saved, candidates, primary);

        if (target != null) {
            double effMinW = effectiveMinWidth(target);
            double effMinH = effectiveMinHeight(target);
            double width = clamp(saved.width(), effMinW, target.width());
            double height = clamp(saved.height(), effMinH, target.height());
            double x = clamp(saved.x(), target.x(), target.x() + target.width() - width);
            double y = clamp(saved.y(), target.y(), target.y() + target.height() - height);
            return new WindowPlacement(new WindowBounds(x, y, width, height), maximized);
        }

        // Disconnected monitor: keep saved size clamped to primary and center on primary.
        double effMinW = effectiveMinWidth(primary);
        double effMinH = effectiveMinHeight(primary);
        double width = clamp(saved.width(), effMinW, primary.width());
        double height = clamp(saved.height(), effMinH, primary.height());
        double x = primary.x() + (primary.width() - width) / 2.0;
        double y = primary.y() + (primary.height() - height) / 2.0;
        return new WindowPlacement(new WindowBounds(x, y, width, height), maximized);
    }

    /**
     * Resolves the screen governing capped minimum dimensions for {@code bounds},
     * falling back to {@code primaryVisualBounds} when no overlap exists.
     */
    static WindowBounds targetScreenFor(
            Optional<WindowBounds> savedBounds,
            List<WindowBounds> screenVisualBounds,
            WindowBounds primaryVisualBounds) {
        Objects.requireNonNull(savedBounds, "savedBounds");
        Objects.requireNonNull(screenVisualBounds, "screenVisualBounds");
        List<WindowBounds> validScreens = screenVisualBounds.stream()
                .filter(Objects::nonNull)
                .toList();
        WindowBounds primary = primaryVisualBounds != null
                ? primaryVisualBounds
                : (validScreens.isEmpty() ? null : validScreens.getFirst());
        if (primary == null) {
            return null;
        }
        if (savedBounds.isEmpty()) {
            return primary;
        }
        List<WindowBounds> candidates = validScreens.isEmpty() ? List.of(primary) : validScreens;
        WindowBounds overlap = findLargestOverlapScreen(savedBounds.get(), candidates, primary);
        return overlap != null ? overlap : primary;
    }

    /** Returns {@code min(960, screen.width)} or {@code 960} when {@code screen} is {@code null}. */
    static double effectiveMinWidth(WindowBounds screen) {
        return screen == null ? MIN_WIDTH : Math.min(MIN_WIDTH, screen.width());
    }

    /** Returns {@code min(600, screen.height)} or {@code 600} when {@code screen} is {@code null}. */
    static double effectiveMinHeight(WindowBounds screen) {
        return screen == null ? MIN_HEIGHT : Math.min(MIN_HEIGHT, screen.height());
    }

    private static WindowBounds findLargestOverlapScreen(
            WindowBounds saved,
            List<WindowBounds> screens,
            WindowBounds primary) {
        WindowBounds bestScreen = null;
        double bestArea = 0.0;
        for (WindowBounds screen : screens) {
            double area = intersectionArea(saved, screen);
            if (area <= 0.0) {
                continue;
            }
            if (area > bestArea) {
                bestArea = area;
                bestScreen = screen;
            } else if (area == bestArea && screen.equals(primary) && !Objects.equals(bestScreen, primary)) {
                bestScreen = screen;
            }
        }
        return bestScreen;
    }

    private static double intersectionArea(WindowBounds a, WindowBounds b) {
        double overlapWidth = Math.min(a.x() + a.width(), b.x() + b.width()) - Math.max(a.x(), b.x());
        if (overlapWidth <= 0.0) {
            return 0.0;
        }
        double overlapHeight = Math.min(a.y() + a.height(), b.y() + b.height()) - Math.max(a.y(), b.y());
        if (overlapHeight <= 0.0) {
            return 0.0;
        }
        return overlapWidth * overlapHeight;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
