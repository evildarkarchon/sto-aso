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
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.ui.resources.Swing;

import javax.swing.*;
import java.awt.Component;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.Serial;
import java.util.Objects;

/**
 * Single-column {@link JList} for Starship Trait presentations that tracks its
 * scroll viewport width and recalculates variable row heights on resize or
 * visibility changes. Construction and listener attachment are confined to the
 * Swing event-dispatch thread.
 *
 * @param <E> element type displayed by the list model
 */
final class TraitColumnList<E> extends JList<E> {

    @Serial
    private static final long serialVersionUID = 1L;

    private final ComponentAdapter cellHeightRecalculator = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent event) {
            recalculateCellHeights();
        }

        @Override
        public void componentShown(ComponentEvent event) {
            recalculateCellHeights();
        }
    };

    /**
     * Creates a viewport-tracking Starship Trait list backed by the supplied model.
     *
     * @param model list model supplying visible entries
     * @throws IllegalStateException if called outside the event-dispatch thread
     * @throws NullPointerException  if {@code model} is null
     */
    TraitColumnList(ListModel<E> model) {
        Swing.requireEventDispatchThread("construct a TraitColumnList");
        Objects.requireNonNull(model, "model");
        super(model);
        addComponentListener(cellHeightRecalculator);
    }

    /**
     * Tracks scroll viewport width so wrapped HTML Starship Trait descriptions
     * fit within the visible column without horizontal scrolling.
     *
     * @return always {@code true}
     */
    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    /**
     * Attaches cell-height recalculation to an owning container so tab switches
     * and container resizes recompute variable row heights.
     *
     * @param container owning component whose resize and show events trigger recalculation
     * @throws IllegalStateException if called outside the event-dispatch thread
     * @throws NullPointerException  if {@code container} is null
     */
    void recalculateCellHeightsOn(Component container) {
        Swing.requireEventDispatchThread("attach TraitColumnList height recalculation");
        Objects.requireNonNull(container, "container");
        container.addComponentListener(cellHeightRecalculator);
    }

    /**
     * Forces Swing's list UI to recompute variable cell heights after layout
     * width or visibility changes.
     */
    private void recalculateCellHeights() {
        setFixedCellHeight(10);
        setFixedCellHeight(-1);
    }
}
