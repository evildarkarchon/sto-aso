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

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.resources.Images;
import com.kor.admiralty.ui.resources.Swing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies Ship rarity foreground coloring, stat and Special Ability rendering,
 * and empty/cleared card state through {@link ShipCellRenderer}.
 */
class BasicShipCellRendererTest {

    @TempDir
    Path tempDir;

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
     * Recursively collects all {@link JLabel} descendants through the public
     * Swing component hierarchy.
     *
     * @param root container to inspect
     * @return discovered labels in traversal order
     */
    private static List<JLabel> findLabels(Container root) {
        List<JLabel> found = new ArrayList<>();
        collectLabels(root, found);
        return found;
    }

    /**
     * Walks {@code container.getComponents()} recursively to gather
     * {@link JLabel} descendants.
     *
     * @param container container to inspect
     * @param found     accumulator for discovered labels
     */
    private static void collectLabels(Container container, List<JLabel> found) {
        for (Component child : container.getComponents()) {
            if (child instanceof JLabel label) {
                found.add(label);
            }
            if (child instanceof Container nested) {
                collectLabels(nested, found);
            }
        }
    }

    /**
     * Locates a {@link JLabel} rendered with the expected text anywhere in the
     * renderer's Swing component hierarchy.
     *
     * @param renderer     rendered cell component
     * @param expectedText expected label text
     * @return matching {@link JLabel}, or {@code null} if absent
     */
    private static JLabel findLabelWithText(Container renderer, String expectedText) {
        for (JLabel label : findLabels(renderer)) {
            if (expectedText.equals(label.getText())) {
                return label;
            }
        }
        return null;
    }

    /**
     * Locates a {@link JLabel} displaying the given {@link Icon} anywhere in
     * the renderer's Swing component hierarchy.
     *
     * @param renderer     rendered cell component
     * @param expectedIcon expected icon instance
     * @return matching {@link JLabel}, or {@code null} if absent
     */
    private static JLabel findLabelWithIcon(Container renderer, Icon expectedIcon) {
        for (JLabel label : findLabels(renderer)) {
            if (label.getIcon() == expectedIcon) {
                return label;
            }
        }
        return null;
    }

    /**
     * Verifies all seven Rarity values and the null-ship empty cell set the
     * exact expected RGB foreground color on the Ship name label through
     * {@link ShipCellRenderer}.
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
                ShipCellRenderer renderer = new ShipCellRenderer(artwork);
                JList<Ship> list = new JList<>();

                for (Ship ship : ships) {
                    Component rendered = renderer.getListCellRendererComponent(list, ship, 0, false, false);
                    assertSame(renderer, rendered);
                    JLabel nameLabel = findLabelWithText(renderer, ship.getName());
                    assertNotNull(nameLabel, () -> "Expected name label for " + ship.getName());
                    assertEquals(expectedColors.get(ship.getRarity()), nameLabel.getForeground(),
                            () -> "Unexpected foreground color for rarity " + ship.getRarity());
                    assertEquals("40", findLabelWithIcon(renderer, Images.ICON_ENG).getText());
                    assertEquals("50", findLabelWithIcon(renderer, Images.ICON_TAC).getText());
                    assertEquals("30", findLabelWithIcon(renderer, Images.ICON_SCI).getText());
                }

                Component emptyRendered = renderer.getListCellRendererComponent(list, null, 0, false, false);
                assertSame(renderer, emptyRendered);
                JLabel emptyLabel = findLabelWithText(renderer, "No Ship");
                assertNotNull(emptyLabel, "Expected empty cell label 'No Ship'");
                assertAll(
                        () -> assertEquals(new Color(255, 255, 255), emptyLabel.getForeground(),
                                "Null ship fallback must use white Common foreground color"),
                        () -> assertNotNull(findLabelWithIcon(renderer, Images.ICON_BLANK),
                                "Null ship fallback must display blank artwork icon"),
                        () -> assertEquals("0", findLabelWithIcon(renderer, Images.ICON_ENG).getText()),
                        () -> assertEquals("0", findLabelWithIcon(renderer, Images.ICON_TAC).getText()),
                        () -> assertEquals("0", findLabelWithIcon(renderer, Images.ICON_SCI).getText()));
            });
        }
    }

    /**
     * Verifies {@link ShipCellRenderer} starts in an empty state, renders
     * stats and Special Ability for a Roster card, and clears back to the empty
     * slot state when {@code setRosterCard(null)} is called.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void setRosterCardDisplaysStatsAndSpecialAbilityAndClearsOnNull() throws Exception {
        String abilityText = "+5 ENG per Any Ship";
        Ship ship = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "U.S.S. Enterprise-F",
                41,
                52,
                63,
                SpecialAbility.parseStrict(abilityText),
                StarshipTrait.none());
        GameData gameData = GameData.builder().ships(List.of(ship)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(ship), RosterState.ACTIVE);
        RosterCard reusableCard = admiral.getRoster().getReusableCards().getFirst();

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("roster-card-clearing"), List.of(ship))) {
            SwingUtilities.invokeAndWait(() -> {
                ShipCellRenderer renderer = new ShipCellRenderer(artwork);

                assertEmptyEmbeddedSlot(renderer, abilityText);

                renderer.setRosterCard(reusableCard);
                JLabel populatedName = findLabelWithText(renderer, ship.getName());
                JLabel populatedAbility = findLabelWithText(renderer, abilityText);
                assertAll(
                        () -> assertNotNull(populatedName, "Expected rendered Ship name"),
                        () -> assertEquals(new Color(255, 165, 0), populatedName.getForeground()),
                        () -> assertEquals("41", findLabelWithIcon(renderer, Images.ICON_ENG).getText()),
                        () -> assertEquals("52", findLabelWithIcon(renderer, Images.ICON_TAC).getText()),
                        () -> assertEquals("63", findLabelWithIcon(renderer, Images.ICON_SCI).getText()),
                        () -> assertNotNull(populatedAbility, "Expected rendered Special Ability text"),
                        () -> assertNotNull(
                                findLabelWithIcon(renderer, artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC)),
                                "Expected specific Ship Artwork for reusable Roster card"),
                        () -> assertSame(Swing.BorderHighlighted, renderer.getBorder()),
                        () -> assertEquals(Swing.ColorBackgroundHighlighted, renderer.getBackground()));

                renderer.setRosterCard(null);
                assertEmptyEmbeddedSlot(renderer, abilityText);
            });
        }
    }

    /**
     * Asserts that an embedded {@link ShipCellRenderer} slot shows the clean
     * empty presentation without stale Ship text or placeholder defaults.
     *
     * @param renderer    embedded renderer to inspect
     * @param staleText   previous Ship Special Ability text that must be absent
     */
    private static void assertEmptyEmbeddedSlot(ShipCellRenderer renderer, String staleText) {
        JLabel emptyName = findLabelWithText(renderer, "No Ship");
        List<String> labelTexts = findLabels(renderer).stream()
                .map(JLabel::getText)
                .toList();
        assertAll(
                () -> assertNotNull(emptyName, "Expected empty slot label 'No Ship'"),
                () -> assertEquals(new Color(255, 255, 255), emptyName.getForeground()),
                () -> assertNotNull(findLabelWithIcon(renderer, Images.ICON_BLANK)),
                () -> assertEquals("0", findLabelWithIcon(renderer, Images.ICON_ENG).getText()),
                () -> assertEquals("0", findLabelWithIcon(renderer, Images.ICON_TAC).getText()),
                () -> assertEquals("0", findLabelWithIcon(renderer, Images.ICON_SCI).getText()),
                () -> assertFalse(labelTexts.contains(staleText),
                        "Cleared slot must not retain previous Special Ability text"),
                () -> assertFalse(labelTexts.contains("Special Ability"),
                        "Empty slot must not display design-time placeholder ability text"),
                () -> assertTrue(labelTexts.contains(""),
                        "Empty slot must clear Special Ability label to empty text"),
                () -> assertSame(Swing.BorderHighlighted, renderer.getBorder()),
                () -> assertEquals(Swing.ColorBackgroundHighlighted, renderer.getBackground()));
    }
}
