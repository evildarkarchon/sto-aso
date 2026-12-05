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

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Images;
import com.kor.admiralty.ui.resources.Swing;

import javax.swing.*;
import java.awt.*;
import java.io.Serial;
import java.util.Objects;

public abstract class BasicShipCellRenderer extends JPanel implements ListCellRenderer<Ship> {

    @Serial
    private static final long serialVersionUID = 3185543403004009734L;

    private static final Color COLOR_COMMON = new Color(255, 255, 255);
    private static final Color COLOR_UNCOMMON = new Color(0, 204, 0);
    private static final Color COLOR_RARE = new Color(0, 153, 255);
    private static final Color COLOR_VERY_RARE = new Color(162, 69, 185);
    private static final Color COLOR_ULTRA_RARE = new Color(109, 101, 188);
    private static final Color COLOR_EPIC = new Color(255, 165, 0);

    private final JLabel lblIcon;
    private final JLabel lblName;
    private final ShipArtwork artwork;

    /**
     * Creates a Ship renderer with the application-owned artwork lifetime.
     *
     * @param artwork source of stable canonical Ship artwork handles
     * @throws NullPointerException if {@code artwork} is {@code null}
     */
    protected BasicShipCellRenderer(ShipArtwork artwork) {
        this.artwork = Objects.requireNonNull(artwork, "artwork");
        setBorder(Swing.BorderDefault);
        setBackground(Swing.ColorBackground);
        GridBagLayout gridBagLayout = new GridBagLayout();
        gridBagLayout.columnWidths = new int[]{0, 0};
        gridBagLayout.rowHeights = new int[]{0, 0, 0, 0};
        gridBagLayout.columnWeights = new double[]{0.0, 0.0};
        gridBagLayout.rowWeights = new double[]{0.0, 0.0, 0.0, Double.MIN_VALUE};
        setLayout(gridBagLayout);

        Dimension dim64 = new Dimension(64, 64);

        lblIcon = new JLabel();
        lblIcon.setPreferredSize(dim64);
        GridBagConstraints gbc_lblIcon = new GridBagConstraints();
        gbc_lblIcon.anchor = GridBagConstraints.NORTHWEST;
        gbc_lblIcon.gridheight = 3;
        gbc_lblIcon.insets = new Insets(5, 5, 0, 5);
        gbc_lblIcon.gridx = 0;
        gbc_lblIcon.gridy = 0;
        add(lblIcon, gbc_lblIcon);

        lblName = new JLabel("Ship Name");
        lblName.setFont(new Font("Tahoma", Font.BOLD, 12));
        GridBagConstraints gbc_lblName = new GridBagConstraints();
        gbc_lblName.fill = GridBagConstraints.HORIZONTAL;
        gbc_lblName.weightx = 10.0;
        gbc_lblName.insets = new Insets(5, 0, 5, 5);
        gbc_lblName.gridx = 1;
        gbc_lblName.gridy = 0;
        add(lblName, gbc_lblName);
    }

    public void setShip(Ship ship) {
        getListCellRendererComponent(null, ship, 0, true, false);
    }

    /**
     * Renders a generic canonical Ship without inferring per-Admiral state from
     * shared reference data.
     *
     * @param list         owning Swing list
     * @param ship         canonical Ship facts, or null for an empty cell
     * @param index        visible list index
     * @param isSelected   whether Swing selected the cell
     * @param cellHasFocus whether the cell owns focus
     * @return configured renderer component
     */
    @Override
    public Component getListCellRendererComponent(JList<? extends Ship> list, Ship ship, int index, boolean isSelected,
                                                  boolean cellHasFocus) {
        return renderShip(ship, ShipArtwork.Presentation.GENERIC, isSelected);
    }

    /**
     * Renders canonical Ship facts with an explicit artwork presentation.
     * Ship Statistics supplies projected membership so presentation never reads
     * shared Ship state.
     *
     * @param ship         canonical Ship facts, or null for the empty cell
     * @param presentation named generic or specific artwork choice
     * @param isSelected   whether Swing selected this cell
     * @return this configured renderer component
     */
    protected Component renderShip(Ship ship, ShipArtwork.Presentation presentation, boolean isSelected) {
        return renderShip(
                ship,
                ship == null ? null : ship.getName(),
                presentation,
                isSelected);
    }

    /**
     * Renders canonical Ship facts with explicit display text and artwork choice.
     * Roster cards use this overload so One-Time presentation does not require a
     * Ship-shaped adapter.
     *
     * @param ship         canonical Ship facts, or null for the empty cell
     * @param displayName  presentation name supplied by the owning immutable view
     * @param presentation named generic or specific artwork choice
     * @param isSelected   whether Swing selected this cell
     * @return this configured renderer component
     */
    protected Component renderShip(
            Ship ship,
            String displayName,
            ShipArtwork.Presentation presentation,
            boolean isSelected) {
        if (ship == null) {
            lblIcon.setIcon(Images.ICON_BLANK);
            lblName.setText("No Ship");
            lblName.setForeground(rarityColor(Rarity.Common));
        } else {
            lblIcon.setIcon(artwork.forShip(ship, presentation));
            lblName.setText(displayName);
            lblName.setForeground(rarityColor(ship.getRarity()));
        }
        if (isSelected) {
            setBorder(Swing.BorderHighlighted);
            setBackground(Swing.ColorBackgroundHighlighted);
        } else {
            setBorder(Swing.BorderDefault);
            setBackground(Swing.ColorBackground);
        }
        return this;
    }

    /**
     * Maps a Ship rarity to its Swing foreground color.
     *
     * @param rarity Ship rarity, or {@code null} for the default Common color
     * @return foreground color for the Ship name label
     */
    private static Color rarityColor(Rarity rarity) {
        if (rarity == null) {
            return COLOR_COMMON;
        }
        return switch (rarity) {
            case Uncommon -> COLOR_UNCOMMON;
            case Rare -> COLOR_RARE;
            case VeryRare -> COLOR_VERY_RARE;
            case UltraRare -> COLOR_ULTRA_RARE;
            case Epic -> COLOR_EPIC;
            case None, Common -> COLOR_COMMON;
        };
    }

}
