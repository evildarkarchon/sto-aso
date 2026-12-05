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
package com.kor.admiralty.ui.panels;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import static com.kor.admiralty.ui.resources.Strings.AdmiralPanel.TitleAddActiveShips;
import static com.kor.admiralty.ui.resources.Strings.AdmiralPanel.TitleAddOneTimeShips;

/**
 * Consolidated modal interaction seam for an Admiral workspace.
 * Production binds one shared {@link ShipArtwork} instance to the native Swing
 * chooser, message, and Ship Filter dialogs while headless root integration
 * tests supply deterministic answers without opening native windows.
 */
interface AdmiralWorkspaceDialogs {

    /**
     * Returns the production Swing dialog adapter bound to one shared Ship Artwork
     * lifetime.
     *
     * @param shipArtwork shared artwork for reusable and One-Time Ship dialogs
     * @return adapter delegating every modal interaction to native Swing dialogs
     * @throws NullPointerException if {@code shipArtwork} is {@code null}
     */
    static AdmiralWorkspaceDialogs swing(ShipArtwork shipArtwork) {
        ShipFilterViews shipFilterViews = new ShipFilterViews(
                Objects.requireNonNull(shipArtwork, "shipArtwork"));
        return new AdmiralWorkspaceDialogs() {
            @Override
            public File chooseFile(Window owner, JFileChooser chooser, String approveLabel) {
                int result = chooser.showDialog(owner, approveLabel);
                return result == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
            }

            @Override
            public void showRosterFileOutcome(Window owner, RosterFileOutcome outcome) {
                JOptionPane.showMessageDialog(
                        owner,
                        outcome.message(),
                        outcome.title(),
                        outcome.messageType());
            }

            @Override
            public void showMessage(Window owner, Object message) {
                JOptionPane.showMessageDialog(owner, message);
            }

            @Override
            public List<Ship> chooseReusableShips(
                    Window owner,
                    PlayerFaction faction,
                    Collection<Ship> candidates) {
                return shipFilterViews.chooseReusableShips(
                        owner,
                        faction,
                        candidates,
                        TitleAddActiveShips);
            }

            @Override
            public List<Ship> chooseOneTimeShips(
                    Window owner,
                    PlayerFaction faction,
                    Collection<Ship> candidates) {
                return shipFilterViews.chooseOneTimeShips(
                        owner,
                        faction,
                        candidates,
                        TitleAddOneTimeShips);
            }

            @Override
            public List<RosterCard> chooseRosterCards(
                    Window owner,
                    List<RosterCard> candidates,
                    String title) {
                return shipFilterViews.chooseRosterCards(owner, candidates, title);
            }
        };
    }

    /**
     * Presents one configured Roster text-file chooser.
     *
     * @param owner        dialog owner derived from Swing ancestry
     * @param chooser      configured Roster text-file chooser
     * @param approveLabel established approve-button label
     * @return selected file, or {@code null} when the user cancels
     */
    File chooseFile(Window owner, JFileChooser chooser, String approveLabel);

    /**
     * Presents one structured Roster file-operation outcome.
     *
     * @param owner   dialog owner derived from Swing ancestry
     * @param outcome success, no-op, or failure presentation
     */
    void showRosterFileOutcome(Window owner, RosterFileOutcome outcome);

    /**
     * Presents one Assignment or deployment message relative to the workspace's
     * owning window.
     *
     * @param owner   dialog owner derived from Swing ancestry
     * @param message dialog-ready message owned by the UI layer
     */
    void showMessage(Window owner, Object message);

    /**
     * Selects reusable Ships from the supplied GameData candidates.
     *
     * @param owner      owning workspace window, or {@code null} before attachment
     * @param faction    fixed Admiral faction used by the selector
     * @param candidates reusable Ships not already present in the Roster
     * @return selected Ships in dialog order, or an empty list when cancelled
     */
    List<Ship> chooseReusableShips(
            Window owner,
            PlayerFaction faction,
            Collection<Ship> candidates);

    /**
     * Selects One-Time Ship quantities from the supplied GameData candidates.
     * Repeated Ship entries represent quantities greater than one.
     *
     * @param owner      owning workspace window, or {@code null} before attachment
     * @param faction    fixed Admiral faction used by the selector
     * @param candidates all Ships available from GameData
     * @return selected Ship occurrences in dialog order, or an empty list when cancelled
     */
    List<Ship> chooseOneTimeShips(
            Window owner,
            PlayerFaction faction,
            Collection<Ship> candidates);

    /**
     * Selects exact displayed Roster cards for a removal action.
     *
     * @param owner      owning workspace window, or {@code null} before attachment
     * @param candidates exact reusable cards or representative One-Time card types
     * @param title      action-specific dialog title
     * @return selected card identities in dialog order, or an empty list when cancelled
     */
    List<RosterCard> chooseRosterCards(
            Window owner,
            List<RosterCard> candidates,
            String title);

    /**
     * Captures one file-operation meaning and its established dialog presentation.
     */
    record RosterFileOutcome(Type type, String message, String title) {

        /**
         * Validates complete outcome presentation at construction.
         *
         * @throws NullPointerException if {@code type}, {@code message}, or
         *                              {@code title} is {@code null}
         */
        public RosterFileOutcome {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(message, "message");
            Objects.requireNonNull(title, "title");
        }

        /**
         * Returns the Swing severity implied by this semantic outcome.
         *
         * @return one of the {@link JOptionPane} message constants
         */
        int messageType() {
            return type.messageType();
        }

        /**
         * Established semantic categories shared by import and export.
         */
        enum Type {
            SUCCESS(JOptionPane.INFORMATION_MESSAGE),
            NO_OP(JOptionPane.INFORMATION_MESSAGE),
            FAILURE(JOptionPane.ERROR_MESSAGE);

            private final int messageType;

            /**
             * Captures the Swing severity implied by this semantic outcome.
             *
             * @param messageType one of the {@link JOptionPane} message constants
             */
            Type(int messageType) {
                this.messageType = messageType;
            }

            /**
             * Returns the established Swing presentation severity.
             *
             * @return one of the {@link JOptionPane} message constants
             */
            int messageType() {
                return messageType;
            }
        }
    }
}
