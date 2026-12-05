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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.ui.renderers;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Verifies Ship name rarity foreground coloring in {@link BasicShipCellRenderer}.
 */
class BasicShipCellRendererTest {

    @TempDir
    Path tempDir;

    /**
     * Minimal concrete renderer subclass used to exercise
     * {@link BasicShipCellRenderer} directly.
     */
    private static final class TestShipCellRenderer extends BasicShipCellRenderer {

        private static final long serialVersionUID = 1L;

        private TestShipCellRenderer(ShipArtwork artwork) {
            super(artwork);
        }
    }

    /**
     * Creates a deterministic canonical Ship with the requested rarity.
     *
     * @param rarity rarity to assign to the test Ship
     * @return canonical test Ship
     */
    private static Ship shipWithRarity(Rarity rarity) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                rarity,
                Role.Tac,
                "Ship " + rarity.name(),
                40,
                50,
                30,
                SpecialAbility.none(),
                StarshipTrait.none());
    }

    /**
     * Locates the name {@link JLabel} rendered with the expected text.
     *
     * @param renderer     rendered cell component
     * @param expectedText expected label text
     * @return matching {@link JLabel}
     */
    private static JLabel findLabelWithText(BasicShipCellRenderer renderer, String expectedText) {
        for (Component child : renderer.getComponents()) {
            if (child instanceof JLabel label && expectedText.equals(label.getText())) {
                return label;
            }
        }
        return null;
    }

    /**
     * Verifies all seven Rarity values and the null-ship empty cell set the
     * exact expected RGB foreground color on the Ship name label.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void setsExpectedRarityForegroundColorsForAllRaritiesAndNullShip() throws Exception {
        Map<Rarity, Color> expectedColors = new EnumMap<>(Rarity.class);
        expectedColors.put(Rarity.None, new Color(255, 255, 255));
        expectedColors.put(Rarity.Common, new Color(255, 255, 255));
        expectedColors.put(Rarity.Uncommon, new Color(0, 204, 0));
        expectedColors.put(Rarity.Rare, new Color(0, 153, 255));
        expectedColors.put(Rarity.VeryRare, new Color(162, 69, 185));
        expectedColors.put(Rarity.UltraRare, new Color(109, 101, 188));
        expectedColors.put(Rarity.Epic, new Color(255, 165, 0));

        assertEquals(Rarity.values().length, expectedColors.size());

        List<Ship> ships = new ArrayList<>();
        for (Rarity rarity : Rarity.values()) {
            ships.add(shipWithRarity(rarity));
        }

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("rarity-colors"), ships)) {
            SwingUtilities.invokeAndWait(() -> {
                BasicShipCellRenderer renderer = new TestShipCellRenderer(artwork);
                JList<Ship> list = new JList<>();

                for (Ship ship : ships) {
                    Component rendered = renderer.getListCellRendererComponent(list, ship, 0, false, false);
                    assertSame(renderer, rendered);
                    JLabel nameLabel = findLabelWithText(renderer, ship.getName());
                    assertNotNull(nameLabel, () -> "Expected name label for " + ship.getName());
                    assertEquals(expectedColors.get(ship.getRarity()), nameLabel.getForeground(),
                            () -> "Unexpected foreground color for rarity " + ship.getRarity());
                }

                Component emptyRendered = renderer.getListCellRendererComponent(list, null, 0, false, false);
                assertSame(renderer, emptyRendered);
                JLabel emptyLabel = findLabelWithText(renderer, "No Ship");
                assertNotNull(emptyLabel, "Expected empty cell label 'No Ship'");
                assertEquals(new Color(255, 255, 255), emptyLabel.getForeground(),
                        "Null ship fallback must use white Common foreground color");
            });
        }
    }
}
