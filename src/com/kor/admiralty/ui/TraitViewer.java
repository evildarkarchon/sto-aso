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
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Images;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;

import javax.swing.*;
import java.awt.*;
import java.io.Serial;
import java.util.Collection;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.Title;

public class TraitViewer extends JFrame {

    @Serial
    private static final long serialVersionUID = -1956005915682128915L;

    /**
     * Creates the standalone GameData Starship Trait viewer with the artwork
     * lifetime supplied by its owning root. Construction requires the Swing
     * event-dispatch thread.
     *
     * @param ships canonical GameData Ships to present
     * @param artwork shared Ship Artwork for generic trait presentation
     * @throws NullPointerException if either argument or a Ship is null
     * @throws IllegalStateException if construction is off the event thread
     */
    public TraitViewer(Collection<Ship> ships, ShipArtwork artwork) {
        setTitle(Title);
        setIconImage(Images.IMG_ASO);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(640, 480);
        getContentPane().setLayout(new BorderLayout(0, 0));

        getContentPane().add(presentation(ships, artwork));
    }

    /**
     * Builds the established standalone GameData Starship Trait content without
     * requiring a native frame.
     *
     * @param ships        GameData Ships from which trait-bearing entries are shown
     * @param shipArtwork  application-owned artwork for generic Ship presentation
     * @return named Ship Filter presentation for standalone Starship Traits
     * @throws NullPointerException  if an argument or Ship is null
     * @throws IllegalStateException if called outside the event-dispatch thread
     */
    static ShipFilterView<Ship, ShipSortOrder> presentation(Collection<Ship> ships, ShipArtwork shipArtwork) {
        return new ShipFilterViews(shipArtwork).gameDataStarshipTraits(ships);
    }

    /**
     * Launches the standalone GameData Starship Trait viewer through the shared
     * read-only desktop session coordinator.
     *
     * @param args ignored command-line arguments
     */
    static void main(String[] args) {
        DesktopLaunch.launchReadOnly(session -> new TraitViewer(session.gameData().ships(), session.shipArtwork()));
    }

}
