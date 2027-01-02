/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Characterizes real surface artwork selection without platform-dependent text pixel comparisons. */
class ShipArtworkViewsTest {

    @TempDir
    Path scratch;

    /**
     * Capture output archives cannot feed or be changed by the offline artwork lifetime.
     *
     * @throws Exception if fixture or capture I/O fails
     */
    @Test
    void captureDestinationDoesNotBecomeArtworkState() throws Exception {
        byte[] existing = {1, 2, 3, 4};
        Path legacy = Files.write(scratch.resolve("icons.zip"), existing);
        Path versioned = Files.write(scratch.resolve("ship-artwork-v2.zip"), existing);

        ShipArtworkVisualBaseline.main(new String[]{scratch.toString()});

        assertArrayEquals(existing, Files.readAllBytes(legacy));
        assertArrayEquals(existing, Files.readAllBytes(versioned));
        assertTrue(Files.isRegularFile(scratch.resolve("ship-usage.png")));
    }

    /**
     * Verifies all checked-in surface captures exist and actual renderers retain specific versus generic artwork.
     *
     * @throws Exception if Swing dispatch or baseline image decoding fails
     */
    @Test
    void surfacesRetainTheirCurrentArtworkPolicies() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (ShipArtworkVisualBaseline.SurfaceSet baseline = ShipArtworkVisualBaseline.surfaces(scratch)) {
                Ship cruiser = baseline.gameData().ship("Cruiser");
                Ship warbird = baseline.gameData().ship("Dhelan Warbird");
                ShipArtwork artwork = baseline.artwork();
                Icon cruiserSpecific = artwork.forShip(cruiser, ShipArtwork.Presentation.SPECIFIC);
                Icon cruiserGeneric = artwork.forShip(cruiser, ShipArtwork.Presentation.GENERIC);
                Icon warbirdSpecific = artwork.forShip(warbird, ShipArtwork.Presentation.SPECIFIC);
                Icon warbirdGeneric = artwork.forShip(warbird, ShipArtwork.Presentation.GENERIC);
                assertFalse(java.util.Arrays.equals(pixels(cruiserSpecific), pixels(cruiserGeneric)),
                        "Fixture must distinguish specific artwork from generic artwork");
                Map<String, List<Icon>> policies = Map.of(
                        "reusable-roster", List.of(cruiserSpecific, warbirdSpecific),
                        "one-time-ships", List.of(cruiserGeneric),
                        "roster-starship-traits", List.of(cruiserSpecific),
                        "gamedata-starship-traits", List.of(cruiserGeneric),
                        "reusable-selection", List.of(cruiserGeneric, warbirdGeneric),
                        "one-time-selection", List.of(cruiserGeneric, warbirdGeneric),
                        "roster-card-selection", List.of(cruiserSpecific, warbirdSpecific),
                        "ship-usage", List.of(cruiserSpecific, warbirdGeneric),
                        "solution-cards", List.of(cruiserSpecific, warbirdSpecific, cruiserGeneric));
                Map<String, JComponent> surfaces = baseline.surfaces();
                assertEquals(policies.keySet(), surfaces.keySet());
                Set<String> checkedSelectionDetails = new HashSet<>();
                for (Map.Entry<String, JComponent> surface : surfaces.entrySet()) {
                    List<Icon> actual = ShipArtworkVisualBaseline.cardArtwork(surface.getValue());
                    List<Icon> wanted = policies.get(surface.getKey());
                    assertEquals(wanted.size(), actual.size(), surface.getKey());
                    // Slot/canonical order can differ; the artwork multiset is the presentation contract here.
                    List<String> actualPixels = actual.stream().map(ShipArtworkViewsTest::pixelKey).sorted().toList();
                    List<String> wantedPixels = wanted.stream().map(ShipArtworkViewsTest::pixelKey).sorted().toList();
                    assertEquals(wantedPixels, actualPixels, surface.getKey());
                    for (ShipFilterView<?, ?> view : ShipArtworkVisualBaseline.children(surface.getValue(), ShipFilterView.class)) {
                        if (view.getLayout() instanceof GridBagLayout) {
                            assertEquals(2, view.getComponentCount(), surface.getKey());
                            assertArrayEquals(pixels(warbirdGeneric), pixels(detailsArtwork(view.getComponent(1))),
                                    "Selection details retain generic artwork: " + surface.getKey());
                            checkedSelectionDetails.add(surface.getKey());
                        }
                    }
                    assertNotNull(ShipArtworkVisualBaseline.paint(surface.getValue()));
                }
                assertEquals(Set.of("reusable-selection", "one-time-selection"), checkedSelectionDetails,
                        "Expected both Ship selection surfaces to verify details artwork");
            }
        });
        for (String name : List.of("reusable-roster", "one-time-ships", "roster-starship-traits",
                "gamedata-starship-traits", "reusable-selection", "one-time-selection",
                "roster-card-selection", "ship-usage", "solution-cards")) {
            try (var input = getClass().getResourceAsStream("/ship-artwork/views/" + name + ".png")) {
                assertNotNull(input, name);
                BufferedImage baseline = ImageIO.read(input);
                assertNotNull(baseline, name);
                assertEquals(1000, baseline.getWidth(), name);
                assertEquals(name.equals("solution-cards") ? 620 : 400, baseline.getHeight(), name);
            }
        }
    }

    /** Locates the 64x64 Ship Artwork icon inside a selection view's details panel. */
    private static Icon detailsArtwork(Component details) {
        return ShipArtworkVisualBaseline.children(details, JLabel.class).stream()
                .map(JLabel::getIcon)
                .filter(icon -> icon != null && icon.getIconWidth() == 64 && icon.getIconHeight() == 64)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing 64 x 64 details artwork"));
    }

    /** Produces an exact sortable pixel representation rather than a potentially colliding checksum. */
    private static String pixelKey(Icon icon) {
        return java.util.Arrays.toString(pixels(icon));
    }

    /** Paints only artwork, keeping font rendering and look-and-feel variation out of assertions. */
    private static int[] pixels(Icon icon) {
        assertEquals(64, icon.getIconWidth());
        assertEquals(64, icon.getIconHeight());
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            icon.paintIcon(null, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        return image.getRGB(0, 0, 64, 64, null, 0, 64);
    }
}
