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
import com.kor.admiralty.io.AtomicFileReplacement;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies scheduled durability and bounded close through headless ShipArtworkCore lookup and reopening. */
class ShipArtworkTimingTest {
    @TempDir Path directory;
    private final ManualTiming timing = new ManualTiming();
    private final List<Consumer<BufferedImage>> requests = new ArrayList<>();
    private final List<Ship> ships = IntStream.range(0, 40)
            .mapToObj(i -> new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common,
                    Role.None, "Timing Ship " + i, 0, 0, 0, SpecialAbility.none(), StarshipTrait.none())).toList();

    /** Each success resets the quiet period; reopening before close observes the completed save. */
    @Test
    void onDemandPersistsTwoSecondsAfterLatestSuccess() {
        try (ShipArtworkCore core = open(List.of())) {
            succeed(core, 0);
            timing.advance(1);
            succeed(core, 1);
            timing.advance(1);
            assertFalse(Files.exists(directory.resolve("ship-artwork-v2.zip")));
            timing.advance(1);
            assertFresh(0);
            assertFresh(1);
        }
    }

    /** Continuous successes must not keep the archive dirty beyond thirty seconds. */
    @Test
    void continuousSuccessesPersistAtThirtySeconds() {
        try (ShipArtworkCore core = open(List.of())) {
            succeed(core, 0);
            for (int i = 1; i < 30; i++) {
                timing.advance(1);
                succeed(core, i);
            }
            assertFalse(Files.exists(directory.resolve("ship-artwork-v2.zip")));
            timing.advance(1);
            assertFresh(29);
        }
    }

    /** Startup results are retained together when the batch settles, even after a slow member. */
    @Test
    void startupPersistsOnceWhenBatchCompletes() {
        try (ShipArtworkCore core = open(ships.subList(0, 3))) {
            requests.getFirst().accept(source());
            timing.advance(35);
            assertFalse(Files.exists(directory.resolve("ship-artwork-v2.zip")));
            requests.get(1).accept(source());
            requests.get(2).accept(null);
            timing.advance(0);
            assertFresh(0);
            assertFresh(1);
        }
    }

    /** Close retains grace-period successes but neither starts queued work nor accepts new demand. */
    @Test
    void closeRetainsGracePeriodSuccessAndBoundsUnresponsiveWork() {
        ShipArtworkCore core = open(ships.subList(0, 5));
        timing.duringWait = () -> {
            assertThrows(IllegalStateException.class, () -> core.specificArtwork(ships.get(5)));
            requests.getFirst().accept(source());
        };
        core.close();
        assertEquals(3, requests.size(), "Queued work must not start during grace");
        assertEquals(2_000_000_000L, timing.nanos, "Unresponsive work gets one bounded grace");
        assertFresh(0);
        requests.get(1).accept(source());
        core.close();
        assertEquals(2_000_000_000L, timing.nanos, "Repeated close must not wait again");
    }

    /** Cancelling a refresh of recent artwork must preserve pixels but make it due next launch. */
    @Test
    void interruptedCloseFlushesSuccessAndMakesUnfinishedRefreshDueAgain() {
        ShipArtworkCore core = open(List.of());
        succeed(core, 0);
        core.refreshOnline(List.of(ships.getFirst()));
        Thread.currentThread().interrupt();
        try {
            core.close();
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, timing.nanos, "Interrupted close skips grace");
        } finally {
            // Clear only the interrupt deliberately introduced by this test.
            Thread.interrupted();
        }
        requests.getLast().accept(source());
        List<String> restarted = new ArrayList<>();
        try (ShipArtworkCore reopened = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), List.of(),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> { restarted.add(name); done.accept(null); },
                () -> Instant.parse("2026-01-01T00:00:00Z"))) {
            BufferedImage image = reopened.specificArtwork(ships.getFirst());
            assertEquals(0xFFFF00FF, image.getRGB(32, 32));
            assertEquals(List.of(ships.getFirst().getIconName()), restarted);
        }
    }

    /** Pixels delivered by an interrupted attempt cannot become successful freshness. */
    @Test
    void interruptedCompletionRemainsDueAfterRestart() {
        try (ShipArtworkCore core = open(List.of())) {
            core.specificArtwork(ships.getFirst());
            Thread.currentThread().interrupt();
            try {
                requests.getFirst().accept(source());
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                // Clear only this test's interrupt before reopening.
                Thread.interrupted();
            }
        }
        int before = requests.size();
        try (ShipArtworkCore core = open(List.of())) {
            core.specificArtwork(ships.getFirst());
            assertEquals(before + 1, requests.size());
        }
    }

    /** A callback during installation must stay dirty, and disk I/O must not hold the lookup lock. */
    @Test
    void finalFlushIncludesSuccessArrivingDuringEarlierInstallation() {
        var current = new AtomicReference<ShipArtworkCore>();
        var installs = new AtomicInteger();
        AtomicFileReplacement.FileMover mover = (source, target, options) -> {
            if (installs.incrementAndGet() == 1) {
                try {
                    CompletableFuture.runAsync(() -> succeed(current.get(), 1))
                            .get(5, TimeUnit.SECONDS);
                } catch (Exception failure) {
                    throw new AssertionError("Acquisition must progress during archive installation", failure);
                }
            }
            Files.move(source, target, options);
        };
        try (ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), List.of(),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> requests.add(done), () -> Instant.parse("2026-01-01T00:00:00Z"), mover, timing)) {
            current.set(core);
            succeed(core, 0);
            timing.advance(2);
            assertFresh(0);
        }
        assertFresh(1);
        assertEquals(2, installs.get());
        timing.advance(40);
        assertEquals(2, installs.get(), "Closed timers must not write again");
    }

    /** Inline startup completions cannot expose a partially collected batch to persistence. */
    @Test
    void synchronousStartupInstallsOneCompletedBatch() {
        var installs = new AtomicInteger();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), ships,
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> done.accept(source()), () -> Instant.parse("2026-01-01T00:00:00Z"),
                (source, target, options) -> {
                    installs.incrementAndGet();
                    Files.move(source, target, options);
                }, timing)) {
            timing.advance(0);
            assertFresh(0);
            assertFresh(39);
            timing.advance(40);
        }
        assertEquals(1, installs.get());
    }

    /** On-demand durability must not publish partial startup results while a startup source is held. */
    @Test
    void onDemandSaveLeavesStartupResultsUntilBatchCompletes() {
        try (ShipArtworkCore core = open(ships.subList(0, 2))) {
            requests.getFirst().accept(source());
            succeed(core, 2);
            timing.advance(2);
            assertFresh(2);
            List<String> restarted = new ArrayList<>();
            try (ShipArtworkCore reopened = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), List.of(),
                    name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                    (name, done) -> { restarted.add(name); done.accept(null); })) {
                BufferedImage image = reopened.specificArtwork(ships.getFirst());
                assertNotEquals(0xFFFF00FF, image.getRGB(32, 32));
                assertEquals(List.of(ships.getFirst().getIconName()), restarted);
            }
            requests.get(1).accept(source());
            timing.advance(0);
            assertFresh(0);
            assertFresh(1);
        }
    }

    /** A mixed save must retain old pixels with old freshness until refreshed startup artwork commits. */
    @Test
    void incompleteStartupRefreshRetainsPriorDurablePixelsAndFreshness() {
        try (ShipArtworkCore seed = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), List.of(),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> done.accept(source()), () -> Instant.parse("2025-12-20T00:00:00Z"))) {
            seed.specificArtwork(ships.getFirst());
        }
        try (ShipArtworkCore core = open(ships.subList(0, 2))) {
            BufferedImage refreshed = source();
            refreshed.setRGB(32, 32, 0xFF00FFFF);
            requests.getFirst().accept(refreshed);
            succeed(core, 2);
            timing.advance(2);
            List<String> restarted = new ArrayList<>();
            try (ShipArtworkCore reopened = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), List.of(),
                    name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                    (name, done) -> { restarted.add(name); done.accept(null); },
                    () -> Instant.parse("2026-01-01T00:00:00Z"))) {
                BufferedImage image = reopened.specificArtwork(ships.getFirst());
                assertEquals(0xFFFF00FF, image.getRGB(32, 32));
                assertEquals(List.of(ships.getFirst().getIconName()), restarted, "Old artwork remains stale");
            }
            requests.get(1).accept(null);
            timing.advance(0);
        }
    }

    /** Closing during a mixed installation must still flush the startup pixels omitted by that snapshot. */
    @Test
    void closeDuringMixedInstallationRetainsCompletedStartupArtwork() throws Exception {
        var installing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var grace = new CountDownLatch(1);
        timing.duringWait = grace::countDown;
        ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), ships.subList(0, 2),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> requests.add(done), () -> Instant.parse("2026-01-01T00:00:00Z"),
                (source, target, options) -> {
                    installing.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) {
                            throw new AssertionError("Installation was not released");
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    Files.move(source, target, options);
                }, timing);
        try {
            requests.getFirst().accept(source());
            succeed(core, 2);
            var saving = CompletableFuture.runAsync(() -> timing.advance(2));
            assertTrue(installing.await(5, TimeUnit.SECONDS));
            var closing = CompletableFuture.runAsync(core::close);
            assertTrue(grace.await(5, TimeUnit.SECONDS));
            synchronized (core) {
                // The scripted wait retains this monitor, so acquiring it observes the completed freeze.
            }
            release.countDown();
            saving.get(5, TimeUnit.SECONDS);
            closing.get(5, TimeUnit.SECONDS);
            assertFresh(0);
            assertFresh(2);
        } finally {
            release.countDown();
            core.close();
        }
    }

    /** Opens the real core with only acquisition and passage of time controlled. */
    private ShipArtworkCore open(List<Ship> startup) {
        return new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), startup,
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> requests.add(done), () -> Instant.parse("2026-01-01T00:00:00Z"),
                Files::move, timing);
    }

    /** Delivers unmistakable source pixels through the acquisition boundary. */
    private void succeed(ShipArtworkCore core, int index) {
        core.specificArtwork(ships.get(index));
        requests.getLast().accept(source());
    }

    /** Reopens independently and checks both retained pixels and successful freshness. */
    private void assertFresh(int index) {
        List<String> restarted = new ArrayList<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(), List.of(),
                name -> getClass().getResourceAsStream("/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> { restarted.add(name); done.accept(null); },
                () -> Instant.parse("2026-01-01T00:00:00Z"))) {
            BufferedImage image = core.specificArtwork(ships.get(index));
            assertEquals(0xFFFF00FF, image.getRGB(32, 32));
            assertTrue(restarted.isEmpty(), "Saved successes must remain fresh after restart");
        }
    }

    /** Supplies solid pixels independent of the production composition recipe. */
    private static BufferedImage source() {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) image.setRGB(x, y, 0xFFFF00FF);
        return image;
    }

    /** Runs due timer callbacks and monitor waits with no elapsed wall-clock time. */
    private static final class ManualTiming extends ArtworkTiming {
        private long nanos;
        private final List<Task> tasks = new ArrayList<>();
        private Runnable duringWait = () -> { /* No completion is scripted by default. */ };

        @Override long nanoTime() { return nanos; }

        /** Retains a cancellable deadline, mirroring a scheduled executor. */
        @Override Runnable schedule(Runnable action, long delayNanos) {
            Task task = new Task(nanos + delayNanos, action);
            tasks.add(task);
            return () -> tasks.remove(task);
        }

        /** Advances a bounded wait and permits a scripted completion during the grace period. */
        @Override void await(Object monitor, long remainingNanos) throws InterruptedException {
            if (Thread.interrupted()) throw new InterruptedException();
            duringWait.run();
            nanos += remainingNanos;
        }

        /** Drains due callbacks in deadline order, including newly scheduled callbacks. */
        void advance(long seconds) {
            long target = nanos + seconds * 1_000_000_000L;
            while (true) {
                Task next = tasks.stream().filter(task -> task.at <= target)
                        .min(Comparator.comparingLong(Task::at)).orElse(null);
                if (next == null) break;
                tasks.remove(next);
                nanos = next.at;
                next.action.run();
            }
            nanos = target;
        }

        private record Task(long at, Runnable action) { }
    }
}
