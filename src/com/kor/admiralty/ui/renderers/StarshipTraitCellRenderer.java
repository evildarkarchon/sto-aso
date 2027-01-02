/*******************************************************************************
 * Copyright (C) 2015, 2019 Dave Kor
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *******************************************************************************/
package com.kor.admiralty.ui.renderers;

import com.github.rjeschke.txtmark.Processor;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.ui.artwork.ShipArtwork;

import javax.swing.*;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.*;
import java.io.Serial;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public final class StarshipTraitCellRenderer extends BasicShipCellRenderer {

    @Serial
    private static final long serialVersionUID = -8211496775487348321L;
    private static final StyleSheet STYLESHEET_GLOBAL = new HTMLEditorKit().getStyleSheet();
    private static final String STARSHIP_TRAIT_CSS = "h1{color:white;font-size:110%;font-weight:bold;font-style:italic;line-height:1.0;margin-bottom:0em}"
            +
            "h2{color:white;font-size:100%;font-weight:bold;line-height:1.0;margin-bottom:0em}" +
            "p{color:white}" +
            "ul{color:white}";
    private static final HTMLEditorKit HTML_KIT = new IsolatedStyleHTMLEditorKit(customStyleSheet(STARSHIP_TRAIT_CSS));

    private final JTextPane lblStarshipTrait;
    private final Map<StarshipTrait, String> htmlCache = new HashMap<>();

    /**
     * Creates a Starship Trait renderer with canonical Ship Artwork presentation.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @throws NullPointerException if {@code artwork} is {@code null}
     */
    public StarshipTraitCellRenderer(ShipArtwork artwork) {
        super(artwork);

        lblStarshipTrait = new JTextPane();
        lblStarshipTrait.setContentType("text/html");
        lblStarshipTrait.setEditorKit(HTML_KIT);
        lblStarshipTrait.setEditable(false);
        lblStarshipTrait.setOpaque(false);
        lblStarshipTrait.setBackground(new Color(0, 0, 0, 0));
        lblStarshipTrait.setDocument(HTML_KIT.createDefaultDocument());
        GridBagConstraints gbc_lblStarshipTrait = new GridBagConstraints();
        gbc_lblStarshipTrait.fill = GridBagConstraints.BOTH;
        gbc_lblStarshipTrait.anchor = GridBagConstraints.WEST;
        gbc_lblStarshipTrait.weightx = 10.0;
        gbc_lblStarshipTrait.gridheight = 2;
        gbc_lblStarshipTrait.insets = new Insets(0, 0, 0, 5);
        gbc_lblStarshipTrait.gridx = 1;
        gbc_lblStarshipTrait.gridy = 1;
        add(lblStarshipTrait, gbc_lblStarshipTrait);

        renderShip(null, ShipArtwork.Presentation.GENERIC, true);
    }

    /**
     * Extends Swing's default HTML rules with the Starship Trait presentation used
     * by this renderer.
     *
     * @param css renderer-owned CSS rules
     * @return a stylesheet retaining Swing defaults plus the supplied rules
     */
    private static StyleSheet customStyleSheet(String css) {
        StyleSheet stylesheet = new StyleSheet();
        stylesheet.addStyleSheet(STYLESHEET_GLOBAL);
        stylesheet.addRule(css);
        return stylesheet;
    }

    /**
     * Renders canonical Ship facts and the resolved Starship Trait description.
     *
     * @param ship         canonical Ship facts, or null for an empty cell
     * @param displayName  text selected by the owning projection
     * @param presentation named generic or specific artwork choice
     * @param isSelected   whether Swing selected the cell
     * @return this configured renderer component
     */
    @Override
    Component renderShip(
            Ship ship,
            String displayName,
            ShipArtwork.Presentation presentation,
            boolean isSelected) {
        super.renderShip(ship, displayName, presentation, isSelected);
        StarshipTrait trait = ship == null ? null : ship.getTrait();
        lblStarshipTrait.setText(renderTraitHtml(trait));
        return this;
    }

    /**
     * Returns the compiled HTML presentation for a Starship Trait, caching the
     * compiled result per immutable {@link StarshipTrait} value so repeated
     * Swing list repaints do not re-run Markdown compilation.
     *
     * @param trait canonical Starship Trait value, or {@code null}
     * @return compiled HTML markup, or an empty string when no trait is present
     */
    String renderTraitHtml(StarshipTrait trait) {
        if (trait == null || !trait.isPresent()) {
            return "";
        }
        return htmlCache.computeIfAbsent(trait, StarshipTraitCellRenderer::compileTraitHtml);
    }

    /**
     * Synthesizes Starship Trait Markdown and compiles it into Swing HTML.
     *
     * @param trait present canonical Starship Trait
     * @return HTML string wrapped in {@code <html>...</html>}
     */
    private static String compileTraitHtml(StarshipTrait trait) {
        String title = trait.hasAttributes()
                ? trait.name() + " (" + trait.attributes() + ")"
                : trait.name();
        String markdown = trait.hasDescription()
                ? "#" + title + "\n" + trait.description()
                : "#" + title;
        return "<html>" + Processor.process(markdown) + "</html>";
    }

    /**
     * Isolates this renderer's immutable HTML stylesheet from Swing's shared
     * {@code AppContext} default stylesheet.
     */
    private static final class IsolatedStyleHTMLEditorKit extends HTMLEditorKit {

        @Serial
        private static final long serialVersionUID = 1L;

        private final StyleSheet styleSheet;

        private IsolatedStyleHTMLEditorKit(StyleSheet styleSheet) {
            this.styleSheet = Objects.requireNonNull(styleSheet, "styleSheet");
        }

        @Override
        public StyleSheet getStyleSheet() {
            return styleSheet;
        }

        @Override
        public void setStyleSheet(StyleSheet s) {
            // Keep the renderer stylesheet immutable and avoid mutating Swing's shared AppContext stylesheet.
        }
    }

}
