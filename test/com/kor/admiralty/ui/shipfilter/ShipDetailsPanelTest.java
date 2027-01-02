/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.resources.Images;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static com.kor.admiralty.ui.resources.Strings.ShipDetailsPanel.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies ShipDetailsPanel event-thread confinement, clean empty initial state,
 * canonical Ship rendering with offline generic Ship Artwork, and clearing.
 */
class ShipDetailsPanelTest {

    @TempDir
    Path directory;

    /**
     * Construction and updates reject off-EDT calls and null ShipArtwork, and a
     * newly constructed panel starts cleanly empty without design-time placeholders.
     *
     * @throws Exception if Swing event dispatch fails
     */
    @Test
    void constructionEnforcesGuardsAndStartsInCleanEmptyState() throws Exception {
        Ship sample = new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng,
                "U.S.S. Enterprise-F", 40, 35, 30, SpecialAbility.none(), StarshipTrait.none());
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, List.of(sample))) {
            assertThrows(IllegalStateException.class, () -> new ShipDetailsPanel(artwork));

            AtomicReference<ShipDetailsPanel> panelRef = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                assertThrows(NullPointerException.class, () -> new ShipDetailsPanel(null));

                ShipDetailsPanel panel = new ShipDetailsPanel(artwork);
                panelRef.set(panel);

                List<String> labelTexts = labels(panel)
                        .map(JLabel::getText)
                        .filter(Objects::nonNull)
                        .toList();
                assertFalse(labelTexts.contains("Cruiser"), "Must not retain Cruiser placeholder");
                assertFalse(labelTexts.contains("Ability"), "Must not retain Ability placeholder");
                assertFalse(labelTexts.contains(Tier.Tier1.toString()), "Must not retain Tier 1 placeholder");
                assertFalse(labelTexts.contains(Rarity.Common.toString()), "Must not retain Common placeholder");
                assertFalse(labelTexts.contains(Tier.Tier1.getMaintenanceTime()),
                        "Must not retain Tier 1 maintenance placeholder");

                assertTrue(labelTexts.contains(LabelTier));
                assertTrue(labelTexts.contains(LabelRarity));
                assertTrue(labelTexts.contains(LabelShipStats));
                assertTrue(labelTexts.contains(LabelSpecialAbility));
                assertTrue(labelTexts.contains(LabelMaintenance));

                assertSame(Images.ICON_BLANK, artworkLabel(panel).getIcon());
                assertEquals("0", statLabel(panel, Images.ICON_ENG).getText());
                assertEquals("0", statLabel(panel, Images.ICON_TAC).getText());
                assertEquals("0", statLabel(panel, Images.ICON_SCI).getText());
                assertEquals(
                        Stream.of(LabelMaintenance, LabelTier, LabelRarity, LabelShipStats,
                                LabelSpecialAbility, "0", "0", "0").sorted().toList(),
                        nonEmptyLabelTexts(panel).stream().sorted().toList());
            });

            assertThrows(IllegalStateException.class, () -> panelRef.get().setShip(sample));
            assertThrows(IllegalStateException.class, () -> panelRef.get().setShip(null));
        }
    }

    /**
     * Setting a canonical Ship populates every fact with offline generic Ship
     * Artwork without issuing acquisition requests, and clearing restores the
     * clean empty presentation.
     *
     * @throws Exception if Swing event dispatch fails
     */
    @Test
    void setShipDisplaysCanonicalFactsWithOfflineGenericArtworkAndClearsOnNull() throws Exception {
        Ship warbird = new Ship(
                ShipFaction.Romulan,
                Tier.Tier6,
                Rarity.UltraRare,
                Role.Tac,
                "Dhelan Warbird",
                42,
                67,
                19,
                SpecialAbility.parse("+10 ENG per EngShip"),
                StarshipTrait.none());
        AtomicInteger acquisitionRequests = new AtomicInteger();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(warbird),
                (name, completed) -> {
                    acquisitionRequests.incrementAndGet();
                    completed.accept(null);
                })) {
            SwingUtilities.invokeAndWait(() -> {
                ShipDetailsPanel panel = new ShipDetailsPanel(artwork);

                panel.setShip(warbird);

                List<String> populatedTexts = nonEmptyLabelTexts(panel);
                assertTrue(populatedTexts.contains("Dhelan Warbird"));
                assertTrue(populatedTexts.contains("Tier 6"));
                assertTrue(populatedTexts.contains("Ultra Rare"));
                assertTrue(populatedTexts.contains("+10 ENG per EngShip"));
                assertTrue(populatedTexts.contains("18h"));
                assertEquals("42", statLabel(panel, Images.ICON_ENG).getText());
                assertEquals("67", statLabel(panel, Images.ICON_TAC).getText());
                assertEquals("19", statLabel(panel, Images.ICON_SCI).getText());
                assertSame(artwork.forShip(warbird, ShipArtwork.Presentation.GENERIC),
                        artworkLabel(panel).getIcon());
                assertEquals(0, acquisitionRequests.get(), "ShipDetailsPanel must stay offline");

                panel.setShip(null);

                List<String> clearedTexts = nonEmptyLabelTexts(panel);
                assertFalse(clearedTexts.contains("Dhelan Warbird"));
                assertFalse(clearedTexts.contains("Tier 6"));
                assertFalse(clearedTexts.contains("Ultra Rare"));
                assertFalse(clearedTexts.contains("+10 ENG per EngShip"));
                assertFalse(clearedTexts.contains("18h"));
                assertEquals(
                        Stream.of(LabelMaintenance, LabelTier, LabelRarity, LabelShipStats,
                                LabelSpecialAbility, "0", "0", "0").sorted().toList(),
                        clearedTexts.stream().sorted().toList());
                assertSame(Images.ICON_BLANK, artworkLabel(panel).getIcon());
                assertEquals("0", statLabel(panel, Images.ICON_ENG).getText());
                assertEquals("0", statLabel(panel, Images.ICON_TAC).getText());
                assertEquals("0", statLabel(panel, Images.ICON_SCI).getText());
                assertEquals(0, acquisitionRequests.get(), "Clearing must not trigger artwork requests");
            });
        }
    }

    /** Returns non-empty observable label texts in Swing tree order. */
    private static List<String> nonEmptyLabelTexts(Container panel) {
        return labels(panel)
                .map(JLabel::getText)
                .filter(Objects::nonNull)
                .filter(text -> !text.isEmpty())
                .toList();
    }

    /** Traverses observable JLabels inside the panel's public Swing hierarchy. */
    private static Stream<JLabel> labels(Component root) {
        return components(root)
                .filter(JLabel.class::isInstance)
                .map(JLabel.class::cast);
    }

    /** Recursively streams all components beneath one Swing subtree. */
    private static Stream<Component> components(Component root) {
        return Stream.concat(
                Stream.of(root),
                root instanceof Container container
                        ? Stream.of(container.getComponents()).flatMap(ShipDetailsPanelTest::components)
                        : Stream.empty());
    }

    /** Locates the 64x64 Ship Artwork label through the public component hierarchy. */
    private static JLabel artworkLabel(Container panel) {
        return labels(panel)
                .filter(label -> label.getIcon() != null
                        && label.getIcon().getIconWidth() == 64
                        && label.getIcon().getIconHeight() == 64)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing 64x64 Ship Artwork label"));
    }

    /** Locates one stat label by its established Eng/Tac/Sci icon. */
    private static JLabel statLabel(Container panel, Icon statIcon) {
        return labels(panel)
                .filter(label -> label.getIcon() == statIcon)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing stat label for icon"));
    }
}
