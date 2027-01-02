/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises freshness and recovery through headless ShipArtworkCore lookup, requests, and pixel updates. */
class ShipArtworkFreshnessTest {
    @TempDir Path directory;
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final List<Request> requests = new ArrayList<>();

    /** Cancellation and interruption leave the image due, and obsolete callbacks cannot make it fresh. */
    @Test
    void cancellationAndInterruptionRemainRetryable() {
        Ship ship = ship("cancelled-refresh");
        try (ShipArtworkCore core = new ShipArtworkCore(directory,
                GameData.builder().ships(List.of(ship)).build(), List.of(),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> {
                    requests.add(new Request(name, done));
                    if (requests.size() == 1) {
                        throw new CancellationException("Scripted cancellation");
                    }
                }, now::get)) {
            int fallback = pixel(core.specificArtwork(ship));
            advance(Duration.ofMinutes(1));
            core.specificArtwork(ship);
            assertEquals(2, requests.size());
            requests.getFirst().done.accept(source(Color.GREEN));
            Thread.currentThread().interrupt();
            try {
                requests.getLast().done.accept(null);
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                // Clear only the interrupt deliberately introduced by this test.
                Thread.interrupted();
            }
            assertEquals(fallback, pixel(core.currentSpecificPixels(ship)));
            advance(Duration.ofMinutes(5).minusSeconds(1));
            core.specificArtwork(ship);
            assertEquals(2, requests.size());
            advance(Duration.ofSeconds(1));
            core.specificArtwork(ship);
            assertEquals(3, requests.size());
            requests.getLast().done.accept(source(Color.MAGENTA));
            assertEquals(Color.MAGENTA.getRGB(), pixel(core.currentSpecificPixels(ship)));
        }
    }

    /** Previously requested and newly requested presentations share retained and refreshed source pixels. */
    @Test
    void sharedSourceKeepsAllShipsCurrentAndLateRequestsImmediatelyShowStalePixels() {
        Ship first = ship("shared-freshness");
        Ship second = ship("shared freshness");
        Ship late = ship("shared_freshness");
        Map<Ship, BufferedImage> delivered = new IdentityHashMap<>();
        try (ShipArtworkCore core = open(first, second, late)) {
            core.setPixelUpdateListener(delivered::put);
            core.specificArtwork(first);
            core.specificArtwork(second);
            requests.getFirst().done.accept(source(Color.MAGENTA));
            advance(Duration.ofDays(7));
            BufferedImage later = core.specificArtwork(late);
            assertEquals(Color.MAGENTA.getRGB(), pixel(later));
            assertEquals(2, requests.size());
            requests.getLast().done.accept(null);
            advance(Duration.ofMinutes(1));
            core.specificArtwork(first);
            requests.getLast().done.accept(source(Color.GREEN));
            assertEquals(Color.GREEN.getRGB(), pixel(delivered.get(first)));
            assertEquals(Color.GREEN.getRGB(), pixel(delivered.get(second)));
            assertEquals(Color.GREEN.getRGB(), pixel(delivered.get(late)));
            assertEquals(Color.GREEN.getRGB(), pixel(core.currentSpecificPixels(first)));
            assertEquals(Color.GREEN.getRGB(), pixel(core.currentSpecificPixels(second)));
            assertEquals(Color.GREEN.getRGB(), pixel(core.currentSpecificPixels(late)));
        }
    }

    /** Explicit operator requests bypass backoff and freshness while retaining active coalescing. */
    @Test
    void explicitRefreshBypassesBackoffAndFreshnessAndNewLifetimeRetries() {
        Ship ship = ship("forced-refresh");
        try (ShipArtworkCore core = open(ship)) {
            core.specificArtwork(ship);
            requests.getFirst().done.accept(null);
            core.refreshOnline(List.of(ship));
            assertEquals(2, requests.size());
            core.refreshOnline(List.of(ship, ship));
            assertEquals(2, requests.size(), "Explicit refresh still joins active work");
            requests.getLast().done.accept(source(Color.MAGENTA));
            core.refreshOnline(List.of(ship));
            assertEquals(3, requests.size(), "Explicit refresh also replaces fresh sources");
            requests.getLast().done.accept(null);
            assertEquals(Color.MAGENTA.getRGB(), pixel(core.currentSpecificPixels(ship)));
            advance(Duration.ofMinutes(1));
            core.specificArtwork(ship);
            assertEquals(4, requests.size(), "Failed explicit refresh retries even if earlier pixels were fresh");
            requests.getLast().done.accept(null);
        }
        try (ShipArtworkCore restarted = open(ship)) {
            restarted.specificArtwork(ship);
            assertEquals(5, requests.size(), "Backoff must not survive the artwork lifetime");
        }
    }

    /** A failed forced retry is a failure even when this lifetime acquired the source earlier. */
    @Test
    void operatorOutcomeDoesNotCountPriorSuccessForFailedRefresh() throws Exception {
        Ship ship = ship("operator-outcome");
        AtomicInteger attempts = new AtomicInteger();
        try (ShipArtworkCore core = new ShipArtworkCore(directory,
                GameData.builder().ships(List.of(ship)).build(), List.of(),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> done.accept(attempts.getAndIncrement() == 0
                        ? source(Color.MAGENTA) : null), now::get)) {
            ShipArtworkCore.RefreshOutcome first = core.refreshOnlineAndAwait(List.of(ship));
            ShipArtworkCore.RefreshOutcome failed = core.refreshOnlineAndAwait(List.of(ship));

            assertEquals(1, first.succeeded());
            assertEquals(0, failed.succeeded());
            assertEquals(1, failed.failed());
            assertEquals(2, attempts.get());
            assertEquals(Color.MAGENTA.getRGB(), pixel(core.specificArtwork(ship)));
        }
    }

    /** One shared failed attempt emits one non-modal diagnostic even after duplicate callbacks. */
    @Test
    void coalescedFailureLogsOnce() {
        Ship first = ship("diagnostic-image");
        Ship second = ship("diagnostic image");
        List<LogRecord> diagnostics = new ArrayList<>();
        var logger = Logger.getLogger(ShipArtworkCore.class.getName());
        var handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                diagnostics.add(record);
            }

            @Override
            public void flush() {
                // The in-memory diagnostic recorder has nothing to flush.
            }

            @Override
            public void close() {
                // The in-memory diagnostic recorder owns no resources.
            }
        };
        logger.addHandler(handler);
        try (ShipArtworkCore core = open(first, second)) {
            core.specificArtwork(first);
            core.specificArtwork(second);
            assertEquals(1, requests.size());
            requests.getFirst().done.accept(null);
            requests.getFirst().done.accept(null);
            core.specificArtwork(first);
            assertEquals(1, diagnostics.size());
            assertTrue(diagnostics.getFirst().getMessage().contains(first.getIconName()));
        } finally {
            logger.removeHandler(handler);
        }
    }

    /** Identical refreshed pixels extend freshness without firing a spurious pixel-update notification. */
    @Test
    void unchangedRefreshAdvancesFreshnessWithoutNotifyingPixelUpdate() {
        Ship ship = ship("unchanged-refresh");
        AtomicInteger notifications = new AtomicInteger();
        try (ShipArtworkCore core = open(ship)) {
            core.setPixelUpdateListener((updated, pixels) -> notifications.incrementAndGet());
            core.specificArtwork(ship);
            requests.getFirst().done.accept(source(Color.MAGENTA));
            assertEquals(1, notifications.get());
            notifications.set(0);

            advance(Duration.ofDays(7));
            core.specificArtwork(ship);
            assertEquals(2, requests.size());
            requests.getLast().done.accept(source(Color.MAGENTA));
            assertEquals(Color.MAGENTA.getRGB(), pixel(core.currentSpecificPixels(ship)));
            assertEquals(0, notifications.get(), "Unchanged pixels must not notify presentation updates");

            advance(Duration.ofDays(7).minusSeconds(1));
            core.specificArtwork(ship);
            assertEquals(2, requests.size());
            advance(Duration.ofSeconds(1));
            core.specificArtwork(ship);
            assertEquals(3, requests.size());
        }
    }

    /** Failures retain visible pixels and throttle only their image; success restarts the sequence. */
    @Test
    void failuresBackOffIndependentlyAndSuccessResetsTheSequence() {
        Ship first = ship("retry-first");
        Ship second = ship("retry-second");
        try (ShipArtworkCore core = open(first, second)) {
            int fallback = pixel(core.specificArtwork(first));
            requests.getFirst().done.accept(null);
            core.specificArtwork(first);
            assertEquals(1, requests.size());
            assertEquals(fallback, pixel(core.currentSpecificPixels(first)));
            core.specificArtwork(second);
            assertEquals(2, requests.size(), "One failure must not block another source");
            requests.getLast().done.accept(source(Color.CYAN));

            for (int minutes : new int[]{1, 5, 30, 30}) {
                int count = requests.size();
                advance(Duration.ofMinutes(minutes).minusSeconds(1));
                core.specificArtwork(first);
                assertEquals(count, requests.size());
                advance(Duration.ofSeconds(1));
                core.specificArtwork(first);
                assertEquals(count + 1, requests.size());
                if (count < 5) {
                    requests.getLast().done.accept(null);
                }
            }
            requests.getLast().done.accept(source(Color.MAGENTA));
            assertEquals(Color.MAGENTA.getRGB(), pixel(core.currentSpecificPixels(first)));
            advance(Duration.ofDays(7));
            core.specificArtwork(first);
            requests.getLast().done.accept(null);
            assertEquals(Color.MAGENTA.getRGB(), pixel(core.currentSpecificPixels(first)));
            int count = requests.size();
            advance(Duration.ofSeconds(59));
            core.specificArtwork(first);
            assertEquals(count, requests.size());
            advance(Duration.ofSeconds(1));
            core.specificArtwork(first);
            assertEquals(count + 1, requests.size(), "Success resets retry to one minute");
            requests.getLast().done.accept(source(Color.GREEN));
            assertEquals(Color.GREEN.getRGB(), pixel(core.currentSpecificPixels(first)));
        }
    }

    /** Seven days starts at each successful completion, never at scheduling or another image's success. */
    @Test
    void freshnessBelongsToEachSuccessfulImage() {
        Ship first = ship("fresh-first");
        Ship second = ship("fresh-second");
        try (ShipArtworkCore core = open(first, second)) {
            core.specificArtwork(first);
            core.specificArtwork(second);
            advance(Duration.ofDays(2));
            requests.getFirst().done.accept(source(Color.MAGENTA));
            advance(Duration.ofDays(1));
            requests.get(1).done.accept(source(Color.CYAN));
            advance(Duration.ofDays(6).minusSeconds(1));
            core.specificArtwork(first);
            core.specificArtwork(second);
            assertEquals(2, requests.size());
            advance(Duration.ofSeconds(1));
            core.specificArtwork(first);
            core.specificArtwork(second);
            assertEquals(3, requests.size());
            assertEquals(first.getIconName(), requests.getLast().name);
            requests.getLast().done.accept(source(Color.GREEN));
            assertEquals(Color.GREEN.getRGB(), pixel(core.currentSpecificPixels(first)));
            advance(Duration.ofDays(1));
            core.specificArtwork(first);
            core.specificArtwork(second);
            assertEquals(4, requests.size());
            assertEquals(second.getIconName(), requests.getLast().name);
        }
    }

    /** Opens the headless core with scripted external acquisition and time. */
    private ShipArtworkCore open(Ship... ships) {
        return new ShipArtworkCore(directory, GameData.builder().ships(List.of(ships)).build(), List.of(),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> requests.add(new Request(name, done)), now::get);
    }

    private void advance(Duration duration) {
        now.updateAndGet(time -> time.plus(duration));
    }

    /** Supplies canonical fixture facts without packaged specific artwork. */
    private static Ship ship(String name) {
        return new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                name, 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
    }

    /** Supplies recognizable decoded pixels independently of composition. */
    private static BufferedImage source(Color color) {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, 64, 64);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int pixel(BufferedImage image) {
        assertNotNull(image);
        return image.getRGB(32, 32);
    }

    private record Request(String name, Consumer<BufferedImage> done) { }
}
