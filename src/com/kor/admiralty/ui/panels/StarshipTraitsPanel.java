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
package com.kor.admiralty.ui.panels;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Swing;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;

import javax.swing.*;
import java.awt.*;
import java.io.Serial;
import java.util.List;
import java.util.Objects;

final class StarshipTraitsPanel extends JPanel {

    @Serial
    private static final long serialVersionUID = -8042884852436619063L;
    private final ShipFilterView<RosterCard, ShipSortOrder> traitsView;
    RosterView rosterView;

    /**
     * Builds Starship Trait controls that render only root-supplied Roster
     * projections.
     *
     * @param shipArtwork shared artwork used by trait-bearing Roster cards
     * @throws NullPointerException if {@code shipArtwork} is {@code null}
     */
    StarshipTraitsPanel(ShipArtwork shipArtwork) {
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        GridBagLayout gbl_panel = new GridBagLayout();
        gbl_panel.columnWidths = new int[]{0};
        gbl_panel.rowHeights = new int[]{0, 0, 0};
        gbl_panel.columnWeights = new double[]{0.0};
        gbl_panel.rowWeights = new double[]{0.0, 0.0, Double.MIN_VALUE};
        setLayout(gbl_panel);

        JLabel label = new JLabel("Unlockable Starship Traits:");
        label.setForeground(Color.BLACK);
        GridBagConstraints gbc_label = new GridBagConstraints();
        gbc_label.weightx = 1.0;
        gbc_label.fill = GridBagConstraints.BOTH;
        gbc_label.insets = new Insets(5, 5, 5, 5);
        gbc_label.gridx = 0;
        gbc_label.gridy = 0;
        add(label, gbc_label);

        traitsView = new ShipFilterViews(shipArtwork).rosterStarshipTraits(List.of());
        GridBagConstraints gbc_scrollPane = new GridBagConstraints();
        gbc_scrollPane.weighty = 1.0;
        gbc_scrollPane.weightx = 1.0;
        gbc_scrollPane.fill = GridBagConstraints.BOTH;
        gbc_scrollPane.insets = new Insets(0, 5, 5, 5);
        gbc_scrollPane.gridx = 0;
        gbc_scrollPane.gridy = 1;
        add(traitsView, gbc_scrollPane);
    }

    /**
     * Projects trait-bearing reusable cards from one coherent immutable Roster
     * revision supplied by the workspace root, skipping re-projection when the
     * Roster revision or reusable card list is unchanged.
     *
     * @param view complete immutable workspace projection
     * @throws NullPointerException  if {@code view} is {@code null}
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void render(AdmiralWorkspaceView view) {
        Swing.requireEventDispatchThread("project Starship Trait state");
        Objects.requireNonNull(view, "view");
        RosterView previousRoster = rosterView;
        RosterView nextRoster = view.roster();
        if (nextRoster == previousRoster) {
            return;
        }
        rosterView = nextRoster;
        // RosterCard uses identity equality so List.equals detects additions, removals,
        // and Active/Maintenance state moves while skipping One-Time-only mutations;
        // ShipFilterView retains sole ownership of Starship Trait filtering.
        List<RosterCard> reusableCards = nextRoster.getReusableCards();
        if (previousRoster == null || !reusableCards.equals(previousRoster.getReusableCards())) {
            traitsView.present(reusableCards);
        }
    }

}
