/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-JVM tests for {@link WindowBounds} validation and {@link WindowPlacement}
 * first-launch, multi-monitor largest-overlap clamping, disconnected-monitor
 * centering, and small-screen minimum capping rules (#115).
 */
class WindowPlacementTest {

    private static final WindowBounds HD_PRIMARY = new WindowBounds(0, 0, 1920, 1040);
    private static final WindowBounds SCALED_150_PRIMARY = new WindowBounds(0, 0, 1280, 672);

    @Test
    void windowBoundsRejectsNonFiniteCoordinatesAndNonPositiveDimensions() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(Double.NaN, 0, 1000, 700)),
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(0, Double.POSITIVE_INFINITY, 1000, 700)),
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(0, 0, Double.NEGATIVE_INFINITY, 700)),
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(0, 0, 1000, Double.NaN)),
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(0, 0, 0, 700)),
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(0, 0, -100, 700)),
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(0, 0, 1000, 0)),
                () -> assertThrows(IllegalArgumentException.class, () -> new WindowBounds(0, 0, 1000, -1)));
    }

    @Test
    void firstLaunchCenters80PercentCappedTo1440x900OnLargePrimaryScreen() {
        // 1920 * 0.8 = 1536 -> capped to 1440; 1040 * 0.8 = 832 -> within [600..900]
        WindowPlacement placement = WindowPlacement.resolve(
                Optional.empty(),
                false,
                List.of(HD_PRIMARY),
                HD_PRIMARY);

        assertAll(
                () -> assertFalse(placement.maximized()),
                () -> assertEquals(new WindowBounds(240, 104, 1440, 832), placement.normalBounds()));
    }

    @Test
    void firstLaunchOn150PercentScaled1080pDisplayRespectsEffectiveMin600Height() {
        // 1280 * 0.8 = 1024; 672 * 0.8 = 537.6 -> raised to effMinH = 600
        WindowPlacement placement = WindowPlacement.resolve(
                Optional.empty(),
                false,
                List.of(SCALED_150_PRIMARY),
                SCALED_150_PRIMARY);

        assertEquals(new WindowBounds(128, 36, 1024, 600), placement.normalBounds());
    }

    @Test
    void firstLaunchCapsEffectiveMinimumToTinyScreenVisualBounds() {
        WindowBounds tinyScreen = new WindowBounds(10, 20, 800, 500);
        WindowPlacement placement = WindowPlacement.resolve(
                Optional.empty(),
                false,
                List.of(tinyScreen),
                tinyScreen);

        assertAll(
                () -> assertEquals(new WindowBounds(10, 20, 800, 500), placement.normalBounds()),
                () -> assertEquals(800.0, WindowPlacement.effectiveMinWidth(tinyScreen)),
                () -> assertEquals(500.0, WindowPlacement.effectiveMinHeight(tinyScreen)));
    }

    @Test
    void firstLaunchFallsBackTo1280x800WhenNoScreensAreAvailable() {
        WindowPlacement placement = WindowPlacement.resolve(
                Optional.empty(),
                false,
                List.of(),
                null);

        assertAll(
                () -> assertFalse(placement.maximized()),
                () -> assertEquals(new WindowBounds(0, 0, 1280, 800), placement.normalBounds()));
    }

    @Test
    void savedBoundsOverlappingMultipleMonitorsClampsToLargestOverlapMonitorIncludingNegativeCoords() {
        WindowBounds leftMonitor = new WindowBounds(-1920, 0, 1920, 1040);
        WindowBounds saved = new WindowBounds(-1100, -40, 1200, 750);
        // Overlap on leftMonitor: x in [-1100..0] -> 1100px wide; y in [0..710] -> 710px high (area 781,000)
        // Overlap on HD_PRIMARY: x in [0..100] -> 100px wide; y in [0..710] -> 710px high (area 71,000)
        // Clamped fully inside leftMonitor: x=-1200 (fits [-1920..0] with width 1200), y=0
        WindowPlacement placement = WindowPlacement.resolve(
                Optional.of(saved),
                false,
                List.of(leftMonitor, HD_PRIMARY),
                HD_PRIMARY);

        assertEquals(new WindowBounds(-1200, 0, 1200, 750), placement.normalBounds());
    }

    @Test
    void equalOverlapTieBreakerPrefersPrimaryScreenThenFirstScreen() {
        WindowBounds leftMonitor = new WindowBounds(-1920, 0, 1920, 1040);
        WindowBounds rightMonitor = new WindowBounds(1920, 0, 1920, 1040);
        // Centered directly across leftMonitor / HD_PRIMARY seam: 500px on each
        WindowBounds acrossPrimarySeam = new WindowBounds(-500, 100, 1000, 700);
        WindowPlacement primaryTie = WindowPlacement.resolve(
                Optional.of(acrossPrimarySeam),
                false,
                List.of(leftMonitor, HD_PRIMARY),
                HD_PRIMARY);
        assertEquals(new WindowBounds(0, 100, 1000, 700), primaryTie.normalBounds());

        // Centered across two non-primary monitors -> prefers first in screen list
        WindowBounds midMonitor = new WindowBounds(0, 0, 1920, 1040);
        WindowBounds acrossNonPrimarySeam = new WindowBounds(1420, 100, 1000, 700);
        WindowPlacement firstTie = WindowPlacement.resolve(
                Optional.of(acrossNonPrimarySeam),
                false,
                List.of(midMonitor, rightMonitor),
                leftMonitor);
        assertEquals(new WindowBounds(920, 100, 1000, 700), firstTie.normalBounds());
    }

    @Test
    void disconnectedMonitorPreservesClampedSizeAndCentersOnPrimaryScreen() {
        WindowBounds offscreenSaved = new WindowBounds(3000, 200, 1100, 700);
        WindowPlacement placement = WindowPlacement.resolve(
                Optional.of(offscreenSaved),
                true,
                List.of(HD_PRIMARY),
                HD_PRIMARY);

        // Size 1100x700 preserved, centered on 1920x1040 -> (410, 170), maximized flag preserved
        assertAll(
                () -> assertTrue(placement.maximized()),
                () -> assertEquals(new WindowBounds(410, 170, 1100, 700), placement.normalBounds()));
    }

    @Test
    void oversizedAndUndersizedSavedBoundsClampToTargetScreenBoundsAndMinSize() {
        WindowBounds tooSmall = new WindowBounds(100, 100, 500, 300);
        WindowPlacement smallResolved = WindowPlacement.resolve(
                Optional.of(tooSmall),
                false,
                List.of(SCALED_150_PRIMARY),
                SCALED_150_PRIMARY);
        assertEquals(new WindowBounds(100, 72, 960, 600), smallResolved.normalBounds());

        WindowBounds tooBig = new WindowBounds(200, 100, 2400, 1400);
        WindowPlacement bigResolved = WindowPlacement.resolve(
                Optional.of(tooBig),
                false,
                List.of(SCALED_150_PRIMARY),
                SCALED_150_PRIMARY);
        assertEquals(new WindowBounds(0, 0, 1280, 672), bigResolved.normalBounds());
    }
}
