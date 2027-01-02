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
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Images;
import com.kor.admiralty.ui.resources.Swing;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.Serial;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.kor.admiralty.ui.resources.Strings.AdmiralPanel.*;
import static com.kor.admiralty.ui.resources.Strings.Empty;

final class OneTimeShipPanel extends JPanel {

    @Serial
    private static final long serialVersionUID = -8838468996200841140L;
    private final Action actionAddOneTimeShip = new AddOneTimeShipAction();
    private final Action actionRemoveOneTimeShip = new RemoveOneTimeShipAction();
    private final GameData gameData;
    private final AdmiralWorkspaceDialogs dialogs;
    private final AdmiralWorkspaceActions actions;
    private final ShipFilterView<RosterCard, ShipSortOrder> oneTimeView;
    private PlayerFaction faction;
    RosterView rosterView;
    private JLabel lblOnetimeShips;

    /**
     * Creates One-Time Ship presentation with explicit lookup, artwork, dialog,
     * and intent dependencies.
     *
     * @param gameData    reference data used by One-Time Ship selection
     * @param shipArtwork shared artwork used by the One-Time Ship list
     * @param dialogs     consolidated modal Ship-selection seam
     * @param actions     root-owned mutation boundary for reported user intent
     * @throws NullPointerException if a dependency is {@code null}
     */
    OneTimeShipPanel(
            GameData gameData,
            ShipArtwork shipArtwork,
            AdmiralWorkspaceDialogs dialogs,
            AdmiralWorkspaceActions actions) {
        this.gameData = Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.dialogs = Objects.requireNonNull(dialogs, "dialogs");
        this.actions = Objects.requireNonNull(actions, "actions");
        GridBagLayout gbl_panel = new GridBagLayout();
        gbl_panel.columnWidths = new int[]{0, 0, 0};
        gbl_panel.rowHeights = new int[]{0, 0, 0, 0, 0};
        gbl_panel.columnWeights = new double[]{1.0, 1.0, Double.MIN_VALUE};
        gbl_panel.rowWeights = new double[]{0.0, 1.0, 0.0, 1.0, Double.MIN_VALUE};
        setLayout(gbl_panel);

        lblOnetimeShips = new JLabel(LabelOneTimeShips);
        GridBagConstraints gbc_lblOnetimeShips = new GridBagConstraints();
        gbc_lblOnetimeShips.fill = GridBagConstraints.HORIZONTAL;
        gbc_lblOnetimeShips.gridwidth = 2;
        gbc_lblOnetimeShips.insets = new Insets(5, 5, 0, 0);
        gbc_lblOnetimeShips.gridx = 0;
        gbc_lblOnetimeShips.gridy = 0;
        add(lblOnetimeShips, gbc_lblOnetimeShips);

        oneTimeView = new ShipFilterViews(shipArtwork).oneTimeRoster(List.of());
        GridBagConstraints gbc_sclOneTimeShips = new GridBagConstraints();
        gbc_sclOneTimeShips.weighty = 10.0;
        gbc_sclOneTimeShips.weightx = 5.0;
        gbc_sclOneTimeShips.fill = GridBagConstraints.BOTH;
        gbc_sclOneTimeShips.gridheight = 3;
        gbc_sclOneTimeShips.insets = new Insets(5, 5, 5, 5);
        gbc_sclOneTimeShips.gridx = 0;
        gbc_sclOneTimeShips.gridy = 1;
        add(oneTimeView, gbc_sclOneTimeShips);

        JButton btnAddOneTime = new JButton(actionAddOneTimeShip);
        GridBagConstraints gbc_btnAddOneTime = new GridBagConstraints();
        gbc_btnAddOneTime.weighty = 1.0;
        gbc_btnAddOneTime.weightx = 1.0;
        gbc_btnAddOneTime.fill = GridBagConstraints.HORIZONTAL;
        gbc_btnAddOneTime.insets = new Insets(5, 0, 5, 5);
        gbc_btnAddOneTime.gridx = 1;
        gbc_btnAddOneTime.gridy = 1;
        add(btnAddOneTime, gbc_btnAddOneTime);

        JButton btnRemoveOneTime = new JButton(actionRemoveOneTimeShip);
        GridBagConstraints gbc_btnRemoveOneTime = new GridBagConstraints();
        gbc_btnRemoveOneTime.weighty = 1.0;
        gbc_btnRemoveOneTime.weightx = 1.0;
        gbc_btnRemoveOneTime.fill = GridBagConstraints.HORIZONTAL;
        gbc_btnRemoveOneTime.insets = new Insets(0, 0, 5, 5);
        gbc_btnRemoveOneTime.gridx = 1;
        gbc_btnRemoveOneTime.gridy = 2;
        add(btnRemoveOneTime, gbc_btnRemoveOneTime);

        JLabel lblEmpty = new JLabel(Empty);
        GridBagConstraints gbc_lblEmpty = new GridBagConstraints();
        gbc_lblEmpty.weighty = 1000.0;
        gbc_lblEmpty.gridx = 1;
        gbc_lblEmpty.gridy = 3;
        add(lblEmpty, gbc_lblEmpty);
    }

    /**
     * Applies one root-supplied identity and Roster projection without selecting or
     * subscribing to an Admiral.
     * Lightweight faction metadata is refreshed before checking Roster identity so
     * Add One-Time Ship dialogs stay current without re-sorting unchanged Ship Filter
     * views. When the Roster revision changes, One-Time Ship presentation updates
     * only if its card list changed (or on the initial projection).
     *
     * @param view complete immutable workspace projection
     * @throws NullPointerException  if {@code view} is {@code null}
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void render(AdmiralWorkspaceView view) {
        Swing.requireEventDispatchThread("project One-Time Ship state");
        Objects.requireNonNull(view, "view");
        // Refresh lightweight faction metadata before the O(1) Roster identity return
        // so Add One-Time Ship dialogs stay current after faction edits.
        faction = view.faction();
        RosterView previousRoster = rosterView;
        RosterView nextRoster = view.roster();
        if (nextRoster == previousRoster) {
            return;
        }
        rosterView = nextRoster;
        // RosterCard uses identity equality and Roster preserves identical One-Time card
        // instances across reusable-only mutations; treat initial null as changed so empty
        // Rosters still format the "(0 ships)" HTML header label.
        List<RosterCard> cards = nextRoster.getOneTimeCards();
        if (previousRoster == null || !cards.equals(previousRoster.getOneTimeCards())) {
            oneTimeView.present(cards);
            lblOnetimeShips.setText(String.format(HtmlOneTimeShips, cards.size()));
        }
    }

    /**
     * Retains one representative card per present One-Time Ship type for quantity
     * removal dialogs.
     *
     * @param roster immutable view supplying independently selectable One-Time copies
     * @return one identity-bearing card for each present One-Time Ship type
     */
    private static List<RosterCard> oneTimeShipTypes(RosterView roster) {
        Set<String> includedShipNames = new HashSet<String>();
        List<RosterCard> cardTypes = new ArrayList<RosterCard>();
        for (RosterCard card : roster.getOneTimeCards()) {
            if (includedShipNames.add(card.getShip().getName())) {
                cardTypes.add(card);
            }
        }
        return cardTypes;
    }

    private class AddOneTimeShipAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = -9000567166027604196L;

        public AddOneTimeShipAction() {
            super(LabelShip, Images.ICON_ADD);
            putValue(SHORT_DESCRIPTION, DescAddOneTimeShips);
        }

        /**
         * Increments every selected One-Time Ship type in one Admiral operation.
         */
        @Override
        public void actionPerformed(ActionEvent e) {
            Window window = SwingUtilities.getWindowAncestor((Component) e.getSource());
            List<Ship> ships = dialogs.chooseOneTimeShips(
                    window,
                    faction,
                    gameData.ships());
            if (!ships.isEmpty()) {
                actions.adjustOneTimeShipQuantities(ships, 1);
            }
        }
    }

    private class RemoveOneTimeShipAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = -5773265252031585211L;

        public RemoveOneTimeShipAction() {
            super(LabelShip, Images.ICON_REMOVE);
            putValue(SHORT_DESCRIPTION, DescRemoveOneTimeShips);
        }

        /**
         * Decrements every selected One-Time Ship type in one Admiral operation.
         */
        @Override
        public void actionPerformed(ActionEvent e) {
            Window window = SwingUtilities.getWindowAncestor((Component) e.getSource());
            List<RosterCard> cards = dialogs.chooseRosterCards(
                    window,
                    oneTimeShipTypes(rosterView),
                    TitleRemoveOneTimeShips);
            if (!cards.isEmpty()) {
                actions.adjustOneTimeShipQuantities(
                        cards.stream().map(RosterCard::getShip).toList(),
                        -1);
            }
        }
    }

}
