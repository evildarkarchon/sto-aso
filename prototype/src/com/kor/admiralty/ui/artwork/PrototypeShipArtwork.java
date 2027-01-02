/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Exercises ADR-0008's 64x64 BufferedImage -> INT_ARGB_PRE read-only PixelBuffer
 * WritableImage conversion offline against real bundled Ship Artwork assets.
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.resources.Images;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.image.Image;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Offline, zero-disk-write prototype Ship Artwork provider mirroring ADR-0008's
 * read-only {@code PixelBuffer}-backed {@link WritableImage} conversion over
 * canonical {@code 64x64} {@link ArtworkComposition}.
 */
public final class PrototypeShipArtwork {

    private static final int SPAN = 64;
    private final ArtworkComposition composition;
    private final Map<Key, ReadOnlyObjectProperty<Image>> cache = new HashMap<>();
    private final Image blankImage;

    private record Key(String shipName, ShipArtwork.Presentation presentation) {
    }

    public PrototypeShipArtwork() {
        this.composition = new ArtworkComposition(PrototypeShipArtwork::openResource);
        BufferedImage blank = new BufferedImage(SPAN, SPAN, BufferedImage.TYPE_INT_ARGB);
        this.blankImage = toReadOnlyFxImage(blank);
    }

    public boolean hasBundledSpecificImage(Ship ship) {
        if (ship == null) {
            return false;
        }
        return Images.class.getResource(ship.getIconName()) != null;
    }

    public ReadOnlyObjectProperty<Image> forShip(Ship ship, ShipArtwork.Presentation presentation) {
        Objects.requireNonNull(ship, "ship");
        Objects.requireNonNull(presentation, "presentation");
        Key key = new Key(ship.getName(), presentation);
        return cache.computeIfAbsent(key, _ -> {
            BufferedImage composed = compose(ship, presentation);
            ReadOnlyObjectWrapper<Image> wrapper = new ReadOnlyObjectWrapper<>(toReadOnlyFxImage(composed));
            return wrapper.getReadOnlyProperty();
        });
    }

    public Image blankImage() {
        return blankImage;
    }

    private BufferedImage compose(Ship ship, ShipArtwork.Presentation presentation) {
        if (presentation == ShipArtwork.Presentation.SPECIFIC) {
            try (InputStream stream = openResource(ship.getIconName())) {
                if (stream != null) {
                    BufferedImage raw = ImageIO.read(stream);
                    if (raw != null) {
                        return composition.specific(ship, raw);
                    }
                }
            } catch (IOException ignored) {
                // Prototype falls back to canonical GENERIC artwork offline.
            }
        }
        return composition.generic(ship);
    }

    private static InputStream openResource(String filename) {
        return Images.class.getResourceAsStream(filename);
    }

    /**
     * ADR-0008 conversion: premultiply ARGB into {@code INT_ARGB_PRE} and wrap in
     * a {@link WritableImage} whose private {@link PixelBuffer} reference is
     * discarded so {@code getPixelWriter()} throws {@link UnsupportedOperationException}.
     */
    private static WritableImage toReadOnlyFxImage(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] argb = source.getRGB(0, 0, width, height, null, 0, width);
        for (int i = 0; i < argb.length; i++) {
            int pixel = argb[i];
            int a = (pixel >>> 24) & 0xFF;
            if (a == 0xFF) {
                continue;
            }
            if (a == 0) {
                argb[i] = 0;
                continue;
            }
            int r = (((pixel >>> 16) & 0xFF) * a + 127) / 255;
            int g = (((pixel >>> 8) & 0xFF) * a + 127) / 255;
            int b = ((pixel & 0xFF) * a + 127) / 255;
            argb[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        PixelBuffer<IntBuffer> buffer = new PixelBuffer<>(
                width,
                height,
                IntBuffer.wrap(argb),
                PixelFormat.getIntArgbPreInstance());
        return new WritableImage(buffer);
    }
}
