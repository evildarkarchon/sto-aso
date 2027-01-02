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

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Tests acquisition coordination through headless ShipArtworkCore opening, lookup, and listener updates. */
class ShipArtworkAcquisitionTest {
    @TempDir Path directory;

    /** Racing lookups must join startup work, and later aliases reuse the completed source. */
    @Test
    void concurrentLookupsAndLateAliasReuseStartupSource() throws Exception {
        Ship startup = ship("racing-image");
        Ship concurrent = ship("racing image");
        Ship late = ship("racing_image");
        List<Consumer<BufferedImage>> requests = new ArrayList<>();
        Map<Ship, BufferedImage> delivered = new IdentityHashMap<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory,
                GameData.builder().ships(List.of(startup, concurrent, late)).build(), List.of(startup),
                ShipArtworkAcquisitionTest::resource, (name, done) -> requests.add(done))) {
            core.setPixelUpdateListener(delivered::put);
            var barrier = new CyclicBarrier(3);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var first = workers.submit(() -> {
                    barrier.await();
                    return core.specificArtwork(startup);
                });
                var second = workers.submit(() -> {
                    barrier.await();
                    return core.specificArtwork(concurrent);
                });
                barrier.await();
                assertNotNull(first.get());
                assertNotNull(second.get());
                assertEquals(1, requests.size());
                requests.getFirst().accept(source());
                BufferedImage later = core.specificArtwork(late);
                assertEquals(0xFFFF00FF, pixel(delivered.get(startup)));
                assertEquals(0xFFFF00FF, pixel(delivered.get(concurrent)));
                assertEquals(0xFFFF00FF, pixel(later));
                assertEquals(0xFFFF00FF, pixel(core.currentSpecificPixels(startup)));
                assertEquals(0xFFFF00FF, pixel(core.currentSpecificPixels(concurrent)));
                assertEquals(1, requests.size());
            }
        }
    }

    /** Shutdown must abandon queued requests even when active work calls back afterward. */
    @Test
    void closePreventsQueuedStarts() {
        List<Ship> ships = IntStream.range(0, 5)
                .mapToObj(i -> ship("closing-" + i)).toList();
        List<Consumer<BufferedImage>> requests = new ArrayList<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(),
                ships, ShipArtworkAcquisitionTest::resource, (name, done) -> requests.add(done))) {
            core.close();
            requests.getFirst().accept(source());
            requests.get(1).accept(null);
            requests.get(2).accept(null);
            assertEquals(3, requests.size());
        }
    }

    /** A cancelled adapter start must not escape lookup or strand already queued work. */
    @Test
    void cancelledStartDrainsQueueAndInterruptedCompletionPreservesInterrupt() {
        List<Ship> ships = IntStream.range(0, 6)
                .mapToObj(i -> ship("terminal-" + i)).toList();
        List<Consumer<BufferedImage>> requests = new ArrayList<>();
        Map<Ship, BufferedImage> delivered = new IdentityHashMap<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(),
                ships, ShipArtworkAcquisitionTest::resource, (name, done) -> {
                    requests.add(done);
                    if (name.equals("terminal_3.png")) {
                        throw new CancellationException();
                    }
                    if (name.equals("terminal_4.png")) {
                        throw new IllegalStateException("Scripted start failure");
                    }
                })) {
            core.setPixelUpdateListener(delivered::put);
            Ship last = ships.get(5);
            core.specificArtwork(last);
            Thread.currentThread().interrupt();
            try {
                assertDoesNotThrow(() -> requests.getFirst().accept(null));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                // Clear only this test's deliberately introduced interrupt.
                Thread.interrupted();
            }
            assertEquals(6, requests.size());
            requests.getLast().accept(source());
            assertEquals(0xFFFF00FF, pixel(delivered.get(last)));
            assertEquals(0xFFFF00FF, pixel(core.currentSpecificPixels(last)));
        }
    }

    /** Held responses expose the limit and out-of-order completion must release exactly one slot. */
    @Test
    void boundsRequestsAndDrainsAfterSuccessAndFailure() {
        List<Ship> ships = IntStream.range(0, 7)
                .mapToObj(i -> ship("bounded-" + i)).toList();
        List<Consumer<BufferedImage>> requests = new ArrayList<>();
        Map<Ship, BufferedImage> delivered = new IdentityHashMap<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(ships).build(),
                ships.subList(0, 5), ShipArtworkAcquisitionTest::resource,
                (name, done) -> requests.add(done))) {
            core.setPixelUpdateListener(delivered::put);
            core.genericArtwork(ships.get(5));
            assertEquals(3, requests.size());
            Ship last = ships.get(6);
            core.specificArtwork(last);
            requests.get(1).accept(source());
            assertEquals(4, requests.size());
            requests.getFirst().accept(null);
            assertEquals(5, requests.size());
            requests.getFirst().accept(source());
            assertEquals(5, requests.size(), "Duplicate completion must not free another slot");
            requests.get(2).accept(null);
            assertEquals(6, requests.size());
            requests.get(5).accept(source());
            requests.get(3).accept(null);
            requests.get(4).accept(null);
            assertEquals(0xFFFF00FF, pixel(delivered.get(last)));
            assertEquals(0xFFFF00FF, pixel(core.currentSpecificPixels(last)));
            assertEquals(6, requests.size(), "Generic-only demand must not enter the queue");
        }
    }

    /** Distinct canonical Ships sharing a remote name must receive one acquisition's pixels. */
    @Test
    void startupAndOnDemandShareRemoteIdentity() {
        Ship first = ship("shared-image");
        Ship second = ship("shared image");
        List<Consumer<BufferedImage>> requests = new ArrayList<>();
        Map<Ship, BufferedImage> delivered = new IdentityHashMap<>();
        try (ShipArtworkCore core = new ShipArtworkCore(directory,
                GameData.builder().ships(List.of(first, second)).build(), List.of(first),
                ShipArtworkAcquisitionTest::resource, (name, done) -> requests.add(done))) {
            core.setPixelUpdateListener(delivered::put);
            core.specificArtwork(first);
            core.specificArtwork(second);
            int fallback = pixel(core.genericArtwork(second));
            assertEquals(1, requests.size());
            requests.getFirst().accept(source());
            assertEquals(0xFFFF00FF, pixel(delivered.get(first)));
            assertEquals(0xFFFF00FF, pixel(delivered.get(second)));
            assertEquals(0xFFFF00FF, pixel(core.currentSpecificPixels(first)));
            assertEquals(0xFFFF00FF, pixel(core.currentSpecificPixels(second)));
            assertEquals(fallback, pixel(core.genericArtwork(second)));
        }
    }

    /** Constructs canonical fixture facts with no bundled specific source. */
    private static Ship ship(String name) {
        return new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                name, 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
    }

    private static InputStream resource(String name) {
        return ShipArtworkAcquisitionTest.class.getResourceAsStream(
                "/com/kor/admiralty/ui/resources/" + name);
    }

    /** Supplies recognizable decoded remote pixels without network access. */
    private static BufferedImage source() {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                image.setRGB(x, y, 0xFFFF00FF);
            }
        }
        return image;
    }

    private static int pixel(BufferedImage image) {
        assertNotNull(image);
        return image.getRGB(32, 32);
    }
}
