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
import com.kor.admiralty.beans.ShipImpl;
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

import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.Style;
import javax.swing.text.html.StyleSheet;
import java.awt.Color;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies Starship Trait Markdown-to-HTML rendering, empty-state clearing,
 * styled fallback headings, and per-trait HTML caching in
 * {@link StarshipTraitCellRenderer}.
 */
class StarshipTraitCellRendererTest {

    @TempDir
    Path tempDir;

    /**
     * Creates a canonical test Ship carrying the given Starship Trait.
     *
     * @param name  canonical Ship name
     * @param trait canonical Starship Trait value
     * @return deterministic test Ship
     */
    private static Ship ship(String name, StarshipTrait trait) {
        return new ShipImpl(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                name,
                10,
                20,
                30,
                SpecialAbility.none(),
                trait);
    }

    /**
     * Reads trimmed plain text from a rendered HTML {@link JTextPane}.
     *
     * @param pane Starship Trait HTML pane
     * @return trimmed visible document text
     */
    private static String plainText(JTextPane pane) {
        try {
            return pane.getDocument().getText(0, pane.getDocument().getLength()).trim();
        } catch (BadLocationException e) {
            throw new AssertionError("Failed to read rendered Starship Trait document text", e);
        }
    }

    /**
     * Normalizes Swing HTMLWriter line breaks and indentation for stable assertions.
     *
     * @param pane Starship Trait HTML pane
     * @return single-space-normalized serialized HTML
     */
    private static String normalizedHtml(JTextPane pane) {
        return pane.getText().replaceAll("\\s+", " ").trim();
    }

    /**
     * Verifies rendering a null cell or a traitless Ship clears previously
     * rendered Starship Trait HTML content.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void emptyAndTraitlessShipsClearStarshipTraitHtml() throws Exception {
        Ship withTrait = ship(
                "Arbiter Battlecruiser",
                new StarshipTrait("Emergency Weapon Cycle", "", "Reduces weapon power cost."));
        Ship withoutTrait = ship("Fleet Arbiter Battlecruiser", StarshipTrait.none());

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("empty-and-traitless"), List.of(withTrait, withoutTrait))) {
            SwingUtilities.invokeAndWait(() -> {
                StarshipTraitCellRenderer renderer = new StarshipTraitCellRenderer(artwork);

                renderer.getListCellRendererComponent(null, withTrait, 0, false, false);
                assertFalse(plainText(renderer.lblStarshipTrait).isEmpty());

                renderer.getListCellRendererComponent(null, null, 0, false, false);
                assertAll(
                        () -> assertEquals("", renderer.renderTraitHtml(null)),
                        () -> assertEquals("", plainText(renderer.lblStarshipTrait)));

                renderer.getListCellRendererComponent(null, withTrait, 0, false, false);
                assertFalse(plainText(renderer.lblStarshipTrait).isEmpty());

                renderer.getListCellRendererComponent(null, withoutTrait, 1, false, false);
                assertAll(
                        () -> assertEquals("", renderer.renderTraitHtml(StarshipTrait.none())),
                        () -> assertEquals("", plainText(renderer.lblStarshipTrait)));
            });
        }
    }

    /**
     * Verifies a resolved Starship Trait without attributes renders its title
     * as an {@code <h1>} heading without empty parentheses followed by its
     * description.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void resolvedTraitWithoutAttributesRendersHeadingAndDescription() throws Exception {
        StarshipTrait trait = new StarshipTrait(
                "Emergency Weapon Cycle",
                "",
                "On Emergency Power to Weapons: -Weapon Power Cost.");
        Ship ship = ship("Arbiter Battlecruiser", trait);

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("resolved-no-attributes"), List.of(ship))) {
            SwingUtilities.invokeAndWait(() -> {
                StarshipTraitCellRenderer renderer = new StarshipTraitCellRenderer(artwork);
                renderer.getListCellRendererComponent(null, ship, 0, false, false);

                String compiled = renderer.renderTraitHtml(trait);
                String renderedHtml = normalizedHtml(renderer.lblStarshipTrait);
                String text = plainText(renderer.lblStarshipTrait);

                assertAll(
                        () -> assertTrue(compiled.startsWith("<html>") && compiled.endsWith("</html>")),
                        () -> assertTrue(compiled.contains("<h1>Emergency Weapon Cycle</h1>")),
                        () -> assertFalse(compiled.contains("()")),
                        () -> assertTrue(compiled.contains("<p>On Emergency Power to Weapons: -Weapon Power Cost.</p>")),
                        () -> assertTrue(renderedHtml.contains("<h1>")),
                        () -> assertTrue(text.contains("Emergency Weapon Cycle")),
                        () -> assertTrue(text.contains("On Emergency Power to Weapons: -Weapon Power Cost.")));
            });
        }
    }

    /**
     * Verifies a resolved Starship Trait with attributes appends the attributes
     * in parentheses to the {@code <h1>} heading.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void resolvedTraitWithAttributesAppendsAttributesToHeading() throws Exception {
        StarshipTrait trait = new StarshipTrait(
                "Emergency Response",
                "Passive",
                "Reduces hull and shield heal recharge time at low health.");
        Ship ship = ship("Guardian Cruiser", trait);

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("resolved-with-attributes"), List.of(ship))) {
            SwingUtilities.invokeAndWait(() -> {
                StarshipTraitCellRenderer renderer = new StarshipTraitCellRenderer(artwork);
                renderer.getListCellRendererComponent(null, ship, 0, true, false);

                String compiled = renderer.renderTraitHtml(trait);
                String renderedHtml = normalizedHtml(renderer.lblStarshipTrait);
                String text = plainText(renderer.lblStarshipTrait);

                assertAll(
                        () -> assertTrue(compiled.startsWith("<html>") && compiled.endsWith("</html>")),
                        () -> assertTrue(compiled.contains("<h1>Emergency Response (Passive)</h1>")),
                        () -> assertTrue(compiled.contains("<p>Reduces hull and shield heal recharge time at low health.</p>")),
                        () -> assertTrue(renderedHtml.contains("<h1>")),
                        () -> assertTrue(text.contains("Emergency Response (Passive)")),
                        () -> assertTrue(text.contains("Reduces hull and shield heal recharge time at low health.")));
            });
        }
    }

    /**
     * Verifies Markdown subheadings, bullet lists, bold/italic emphasis, and
     * multiline paragraphs compile into structured Swing HTML.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void markdownFeaturesCompileIntoStructuredHtml() throws Exception {
        String description = "First paragraph with **bold** and *italic* emphasis.\n\n"
                + "Second paragraph describing trigger cadence.\n\n"
                + "##Applies Enhanced Power Condensers:\n"
                + " * +5 Max All Power Subsystems for 15 sec\n"
                + " * +10% Maximum Shield Capacity for 15 sec";
        StarshipTrait trait = new StarshipTrait("Enhanced Power Condensers", "", description);
        Ship ship = ship("Sutherland Research Science Vessel", trait);

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("markdown-features"), List.of(ship))) {
            SwingUtilities.invokeAndWait(() -> {
                StarshipTraitCellRenderer renderer = new StarshipTraitCellRenderer(artwork);
                renderer.getListCellRendererComponent(null, ship, 0, false, false);

                String compiled = renderer.renderTraitHtml(trait);
                String renderedHtml = normalizedHtml(renderer.lblStarshipTrait);
                String text = plainText(renderer.lblStarshipTrait);

                assertAll(
                        () -> assertTrue(compiled.startsWith("<html>") && compiled.endsWith("</html>")),
                        () -> assertTrue(compiled.contains("<h1>Enhanced Power Condensers</h1>")),
                        () -> assertTrue(compiled.contains(
                                "<p>First paragraph with <strong>bold</strong> and <em>italic</em> emphasis.</p>")),
                        () -> assertTrue(compiled.contains("<p>Second paragraph describing trigger cadence.</p>")),
                        () -> assertTrue(compiled.contains("<h2>Applies Enhanced Power Condensers:</h2>")),
                        () -> assertTrue(compiled.contains("<ul>")),
                        () -> assertTrue(compiled.contains("<li>+5 Max All Power Subsystems for 15 sec</li>")),
                        () -> assertTrue(compiled.contains("<li>+10% Maximum Shield Capacity for 15 sec</li>")),
                        () -> assertTrue(renderedHtml.contains("<h1>")),
                        () -> assertTrue(renderedHtml.contains("<h2>")),
                        () -> assertTrue(renderedHtml.contains("<ul>")),
                        () -> assertTrue(renderedHtml.contains("<li>")),
                        () -> assertTrue(text.contains("Enhanced Power Condensers")),
                        () -> assertTrue(text.contains("First paragraph with bold and italic emphasis.")),
                        () -> assertTrue(text.contains("Second paragraph describing trigger cadence.")),
                        () -> assertTrue(text.contains("Applies Enhanced Power Condensers:")),
                        () -> assertTrue(text.contains("+5 Max All Power Subsystems for 15 sec")),
                        () -> assertTrue(text.contains("+10% Maximum Shield Capacity for 15 sec")));
            });
        }
    }

    /**
     * Verifies description-less and unresolved Starship Traits render cleanly as
     * styled {@code <html><h1>...</h1></html>} headings without body paragraphs.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void descriptionlessAndUnresolvedTraitRendersAsStyledHeading() throws Exception {
        StarshipTrait unresolved = StarshipTrait.named("Majority – Minority");
        StarshipTrait attributedWithoutDescription = new StarshipTrait("Silent Sentinel", "Passive", "");
        Ship unresolvedShip = ship("Vanguard Cruiser", unresolved);
        Ship attributedShip = ship("Sentinel Escort", attributedWithoutDescription);

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("descriptionless-trait"), List.of(unresolvedShip, attributedShip))) {
            SwingUtilities.invokeAndWait(() -> {
                StarshipTraitCellRenderer renderer = new StarshipTraitCellRenderer(artwork);

                CustomHTMLEditorKit kit = assertInstanceOf(
                        CustomHTMLEditorKit.class,
                        renderer.lblStarshipTrait.getEditorKit());
                StyleSheet sheet = kit.getStyleSheet();
                Style h1Rule = sheet.getRule("h1");

                renderer.setShip(unresolvedShip);
                String unresolvedCompiled = renderer.renderTraitHtml(unresolved);
                String unresolvedRenderedHtml = normalizedHtml(renderer.lblStarshipTrait);
                String unresolvedText = plainText(renderer.lblStarshipTrait);

                renderer.setShip(attributedShip);
                String attributedCompiled = renderer.renderTraitHtml(attributedWithoutDescription);
                String attributedText = plainText(renderer.lblStarshipTrait);

                assertAll(
                        () -> assertNotNull(h1Rule),
                        () -> assertEquals(Color.WHITE, sheet.getForeground(h1Rule)),
                        () -> assertTrue(unresolvedCompiled.startsWith("<html>") && unresolvedCompiled.endsWith("</html>")),
                        () -> assertTrue(unresolvedCompiled.contains("<h1>Majority – Minority</h1>")),
                        () -> assertFalse(unresolvedCompiled.contains("<p>")),
                        () -> assertTrue(unresolvedRenderedHtml.contains("<h1>")),
                        () -> assertEquals("Majority – Minority", unresolvedText),
                        () -> assertTrue(attributedCompiled.startsWith("<html>") && attributedCompiled.endsWith("</html>")),
                        () -> assertTrue(attributedCompiled.contains("<h1>Silent Sentinel (Passive)</h1>")),
                        () -> assertFalse(attributedCompiled.contains("<p>")),
                        () -> assertEquals("Silent Sentinel (Passive)", attributedText));
            });
        }
    }

    /**
     * Verifies repeated cell renders reuse cached compiled HTML per immutable
     * {@link StarshipTrait} value across distinct equal instances.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void repeatedRendersReuseCachedHtmlForEqualStarshipTraits() throws Exception {
        StarshipTrait first = new StarshipTrait(
                "Calm Before the Storm",
                "Passive",
                "Builds **Calm** stacks during combat.");
        StarshipTrait equalCopy = new StarshipTrait(
                "Calm Before the Storm",
                "Passive",
                "Builds **Calm** stacks during combat.");
        StarshipTrait different = new StarshipTrait(
                "Checkmate",
                "",
                "Control abilities boost exotic and projectile damage.");
        Ship firstShip = ship("Cardassian Ghemor Intel Flight Deck Carrier", first);
        Ship secondShip = ship("Fleet Ghemor Carrier", equalCopy);
        Ship thirdShip = ship("Yorktown Science Star Cruiser", different);

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("cached-rendering"), List.of(firstShip, secondShip, thirdShip))) {
            SwingUtilities.invokeAndWait(() -> {
                StarshipTraitCellRenderer renderer = new StarshipTraitCellRenderer(artwork);

                renderer.getListCellRendererComponent(null, firstShip, 0, false, false);
                String firstCompiled = renderer.renderTraitHtml(first);
                String firstText = plainText(renderer.lblStarshipTrait);

                renderer.getListCellRendererComponent(null, thirdShip, 1, false, false);
                String differentCompiled = renderer.renderTraitHtml(different);

                renderer.getListCellRendererComponent(null, secondShip, 2, true, false);
                String secondCompiled = renderer.renderTraitHtml(equalCopy);
                String secondText = plainText(renderer.lblStarshipTrait);

                assertAll(
                        () -> assertNotSame(first, equalCopy),
                        () -> assertSame(firstCompiled, secondCompiled,
                                "Equal StarshipTrait instances must reuse the cached compiled HTML String"),
                        () -> assertNotEquals(firstCompiled, differentCompiled),
                        () -> assertEquals(firstText, secondText));
            });
        }
    }
}
