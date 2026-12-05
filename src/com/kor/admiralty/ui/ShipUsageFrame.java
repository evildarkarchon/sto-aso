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

import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Swing;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.Serial;
import java.util.Objects;

import static com.kor.admiralty.ui.resources.Strings.ShipStatistics.Title;

/**
 * Native window hosting the shared, testable Ship usage content.
 */
public final class ShipUsageFrame extends JFrame {

    @Serial
    private static final long serialVersionUID = -7842523811419803589L;
    private final ShipUsagePanel content;

    /**
     * Builds a usage window from the same Admirals and Ship Artwork lifetime
     * supplied by its application root.
     *
     * @param admirals current Roster and usage state to present
     * @param artwork  artwork owned by the constructing root
     * @throws NullPointerException  if either dependency is null
     * @throws IllegalStateException if construction is off the event-dispatch thread
     */
    ShipUsageFrame(Admirals admirals, ShipArtwork artwork) {
        Swing.requireEventDispatchThread("construct ShipUsageFrame");
        Objects.requireNonNull(admirals, "admirals");
        Objects.requireNonNull(artwork, "artwork");
        super();
        setTitle(Title);
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        this.content = new ShipUsagePanel(admirals, artwork);
        getContentPane().add(content, BorderLayout.CENTER);
        addComponentListener(new ComponentAdapter() {
            /** Refreshes history changed while this window was hidden. */
            @Override
            public void componentShown(ComponentEvent event) {
                content.refresh();
            }
        });

        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        int w = (int) (screen.getWidth() * 0.4);
        int h = (int) (screen.getHeight() - 34);
        int x = (int) ((screen.getWidth() - w) / 2);
        setSize(w, h);
        setLocation(x, 0);
    }

    /**
     * Launches the standalone Ship usage window through the shared mutating
     * desktop session coordinator so cleared Ship usage history persists and
     * session-owned resources close when the window closes.
     *
     * @param args ignored command-line arguments
     */
    static void main(String[] args) {
        DesktopLaunch.launchMutating(session -> new ShipUsageFrame(session.admirals(), session.shipArtwork()));
    }

    /**
     * Toggles the visibility of this usage window directly on the Swing
     * event-dispatch thread.
     *
     * @throws IllegalStateException if called outside the event-dispatch thread
     */
    public void toggleVisibility() {
        Swing.requireEventDispatchThread("toggle ShipUsageFrame visibility");
        if (isVisible()) {
            setVisible(false);
        } else {
            setVisible(true);
            toFront();
            repaint();
        }
    }

    /**
     * Releases usage-panel domain listeners before disposing the native window.
     */
    @Override
    public void dispose() {
        try {
            content.dispose();
        } finally {
            super.dispose();
        }
    }
}
