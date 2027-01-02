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
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxToolkitExtension;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises asynchronous JavaFX ShipArtwork delivery, pixel parity, thread confinement, close semantics, and GC non-retention. */
@FxTest
class ShipArtworkLiveTest {
    @TempDir
    Path directory;

    /** Bound ImageViews must update live without artwork retaining unreachable ImageViews. */
    @Test
    void boundImageViewsUpdateLiveAndAbandonedViewsAreCollectible() {
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        Ship ship = new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                "renderer-live", 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(ship),
                (name, done) -> completion.set(done))) {
            ReadOnlyObjectProperty<Image> property = FxToolkitExtension.fxCall(
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            ImageView activeView = FxToolkitExtension.fxCall(() -> {
                ImageView view = new ImageView();
                view.imageProperty().bind(property);
                return view;
            });
            WeakReference<ImageView> abandoned = FxToolkitExtension.fxCall(() -> bindAbandonedView(property));
            WeakReference<ImageView> collectionProbe = new WeakReference<>(new ImageView());

            for (int attempt = 0; attempt < 30 && (!abandoned.refersTo(null) || !collectionProbe.refersTo(null)); attempt++) {
                System.gc();
            }

            completion.get().accept(source(Color.CYAN));
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                assertNotNull(activeView.getImage());
                assertEquals(Color.CYAN.getRGB(), centerPixel(activeView.getImage()));
            });

            assumeTrue(collectionProbe.refersTo(null), "VM did not collect the unrelated control ImageView");
            assertTrue(abandoned.refersTo(null), "ShipArtwork retained an unreachable bound ImageView");
        }
    }

    /** Queued FX updates must preserve the last visible image once close() has begun. */
    @Test
    void closingBeforeFxDispatchRejectsCompletion() {
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        Ship ship = new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                "closed-live", 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(ship),
                (name, done) -> completion.set(done))) {
            ReadOnlyObjectProperty<Image> property = FxToolkitExtension.fxCall(
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            int fallback = FxToolkitExtension.fxCall(() -> centerPixel(property.get()));

            FxToolkitExtension.fxRunAndWait(() -> {
                completion.get().accept(source(Color.MAGENTA));
                artwork.close();
            });
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> assertEquals(fallback, centerPixel(property.get())));
        }
    }

    /** Identical refreshed pixels skip Platform.runLater and never fire spurious property invalidations. */
    @Test
    void unchangedRefreshSkipsPropertyChangeAndPreservesImageInstance() {
        Ship ship = new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                "unchanged-live", 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        List<Consumer<BufferedImage>> requests = new ArrayList<>();
        ShipArtworkCore core = new ShipArtworkCore(directory, GameData.builder().ships(List.of(ship)).build(),
                List.of(), name -> ShipArtworkLiveTest.class.getResourceAsStream(
                        "/com/kor/admiralty/ui/resources/" + name),
                (name, done) -> requests.add(done), now::get);
        try (ShipArtwork artwork = new ShipArtwork(core)) {
            ReadOnlyObjectProperty<Image> property = FxToolkitExtension.fxCall(
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            requests.getFirst().accept(source(Color.MAGENTA));
            FxToolkitExtension.drainFxQueue();

            Image initialAcquired = FxToolkitExtension.fxCall(property::get);
            AtomicInteger changes = new AtomicInteger();
            FxToolkitExtension.fxRunAndWait(() -> property.addListener((obs, oldImg, newImg) -> changes.incrementAndGet()));

            now.updateAndGet(time -> time.plus(Duration.ofDays(7)));
            FxToolkitExtension.fxRunAndWait(() -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            assertEquals(2, requests.size());
            requests.getLast().accept(source(Color.MAGENTA));
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                assertSame(initialAcquired, property.get());
                assertEquals(Color.MAGENTA.getRGB(), centerPixel(property.get()));
                assertEquals(0, changes.get(), "Identical pixels must not fire a redundant property change");
            });
        }
    }

    /** First remote acquisition producing identical pixels to initial artwork deduplicates in FxArtworkHandle. */
    @Test
    void firstAcquisitionMatchingInitialPixelsDeduplicatesBeforeFxDispatch() throws Exception {
        Ship ship = new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                "same-as-generic", 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
        BufferedImage fedBackground = javax.imageio.ImageIO.read(
                ShipArtworkLiveTest.class.getResource("/com/kor/admiralty/ui/resources/fed_bkg.png"));
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(ship),
                (name, done) -> completion.set(done))) {
            ReadOnlyObjectProperty<Image> property = FxToolkitExtension.fxCall(
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            Image initial = FxToolkitExtension.fxCall(property::get);
            AtomicInteger changes = new AtomicInteger();
            FxToolkitExtension.fxRunAndWait(() -> property.addListener((obs, oldImg, newImg) -> changes.incrementAndGet()));

            completion.get().accept(fedBackground);
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                assertSame(initial, property.get(),
                        "Identical composed pixels must deduplicate before Platform.runLater");
                assertEquals(0, changes.get());
            });
        }
    }

    /** Completion must wait for the FX Application Thread, preserve property identity, and notify listeners on FX thread. */
    @Test
    void completionReplacesImageOnFxApplicationThreadPreservingPropertyIdentity() {
        Ship ship = new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                "missing-live", 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(ship),
                (name, done) -> completion.set(done))) {
            ReadOnlyObjectProperty<Image> specific = FxToolkitExtension.fxCall(
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
            ReadOnlyObjectProperty<Image> generic = FxToolkitExtension.fxCall(
                    () -> artwork.forShip(ship, ShipArtwork.Presentation.GENERIC));
            int fallback = FxToolkitExtension.fxCall(() -> centerPixel(specific.get()));

            AtomicInteger changeCount = new AtomicInteger();
            AtomicBoolean notifiedOnFxThread = new AtomicBoolean(false);
            FxToolkitExtension.fxRunAndWait(() -> {
                specific.addListener((obs, oldImg, newImg) -> {
                    changeCount.incrementAndGet();
                    notifiedOnFxThread.set(Platform.isFxApplicationThread());
                });
                // Completing on a worker while the FX thread is occupied exposes premature off-FX mutation.
                Thread worker = new Thread(() -> completion.get().accept(source(Color.MAGENTA)));
                worker.start();
                try {
                    worker.join();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
                assertEquals(fallback, centerPixel(specific.get()),
                        "Off-FX completion must not mutate property before FX thread dispatch");
                assertEquals(0, changeCount.get());
            });

            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                assertEquals(Color.MAGENTA.getRGB(), centerPixel(specific.get()));
                assertEquals(fallback, centerPixel(generic.get()));
                assertSame(specific, artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
                assertEquals(1, changeCount.get());
                assertTrue(notifiedOnFxThread.get(), "Property listeners must run on the FX Application Thread");
                WritableImage writable = assertInstanceOf(WritableImage.class, specific.get());
                assertThrows(UnsupportedOperationException.class, writable::getPixelWriter);
            });
        }
    }

    /** Verifies BufferedImage -> INT_ARGB_PRE PixelBuffer conversion preserves opaque and translucent pixels exactly. */
    @Test
    void bufferedImageToPixelBufferRoundTripPreservesOpaqueAndTranslucentPixels() {
        BufferedImage synthetic = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        int[] expectedStraight = new int[64 * 64];
        int[] expectedPremul = new int[64 * 64];
        int[] alphas = {0x00, 0x40, 0x80, 0xC0, 0xFF};
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int a = alphas[(x + y) % alphas.length];
                int r = (x * 4) & 0xFF;
                int g = (y * 4) & 0xFF;
                int b = ((x + y) * 2) & 0xFF;
                int argb = (a << 24) | (r << 16) | (g << 8) | b;
                synthetic.setRGB(x, y, argb);
                int idx = y * 64 + x;
                expectedStraight[idx] = argb;
                if (a == 0xFF) {
                    expectedPremul[idx] = argb;
                } else if (a == 0) {
                    expectedPremul[idx] = 0;
                } else {
                    int pr = (r * a + 127) / 255;
                    int pg = (g * a + 127) / 255;
                    int pb = (b * a + 127) / 255;
                    expectedPremul[idx] = (a << 24) | (pr << 16) | (pg << 8) | pb;
                }
            }
        }

        int[] extracted = FxArtworkHandle.extractArgb(synthetic);
        assertArrayEquals(expectedStraight, extracted);
        int[] premultiplied = FxArtworkHandle.premultiplyArgb(extracted);
        assertArrayEquals(expectedPremul, premultiplied);

        FxToolkitExtension.fxRunAndWait(() -> {
            Image fxImage = FxArtworkHandle.toReadOnlyImage(64, 64, premultiplied);
            WritableImage writable = assertInstanceOf(WritableImage.class, fxImage);
            assertThrows(UnsupportedOperationException.class, writable::getPixelWriter);

            int[] readBackPremul = new int[64 * 64];
            fxImage.getPixelReader().getPixels(
                    0, 0, 64, 64,
                    PixelFormat.getIntArgbPreInstance(),
                    readBackPremul, 0, 64);
            assertArrayEquals(expectedPremul, readBackPremul,
                    "PixelBuffer-backed WritableImage must round-trip INT_ARGB_PRE bit-for-bit");

            // Every opaque pixel must also round-trip bit-for-bit as straight INT_ARGB.
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    int idx = y * 64 + x;
                    if (((expectedStraight[idx] >>> 24) & 0xFF) == 0xFF) {
                        assertEquals(expectedStraight[idx], fxImage.getPixelReader().getArgb(x, y));
                    }
                }
            }
        });
    }

    private static WeakReference<ImageView> bindAbandonedView(ReadOnlyObjectProperty<Image> property) {
        ImageView view = new ImageView();
        view.imageProperty().bind(property);
        return new WeakReference<>(view);
    }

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

    private static int centerPixel(Image image) {
        return image.getPixelReader().getArgb(32, 32);
    }
}
