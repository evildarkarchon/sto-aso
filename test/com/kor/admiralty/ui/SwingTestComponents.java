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
package com.kor.admiralty.ui;

import javax.swing.Icon;
import javax.swing.JLabel;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Shared test helpers for inspecting public Swing component hierarchies without
 * reaching into private or package-private UI fields.
 */
public final class SwingTestComponents {

    private static final int SHIP_ARTWORK_SIZE = 64;

    private SwingTestComponents() {
        // Static test helper class.
    }

    /**
     * Collects all components matching {@code type} strictly beneath {@code root}
     * in visual containment traversal order.
     *
     * @param root container whose subtree is traversed
     * @param type target component class
     * @param <T>  component type to collect
     * @return immutable list of matching descendant components
     */
    public static <T extends Component> List<T> descendants(Container root, Class<T> type) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(type, "type");
        List<T> found = new ArrayList<>();
        collectDescendants(root, type, found);
        return List.copyOf(found);
    }

    /**
     * Collects all components matching {@code type} within the subtree rooted at
     * {@code root} (including {@code root} itself when it matches) in visual
     * containment traversal order.
     *
     * @param root root component of the subtree to traverse
     * @param type target component class
     * @param <T>  component type to collect
     * @return immutable list of matching components
     */
    public static <T extends Component> List<T> selfAndDescendants(Component root, Class<T> type) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(type, "type");
        List<T> found = new ArrayList<>();
        if (type.isInstance(root)) {
            found.add(type.cast(root));
        }
        if (root instanceof Container container) {
            collectDescendants(container, type, found);
        }
        return List.copyOf(found);
    }

    /**
     * Locates the 64x64 Ship Artwork {@link Icon} displayed inside a Ship details
     * container, excluding smaller statistic glyphs.
     *
     * @param detailsContainer container presenting Ship details and Ship Artwork
     * @return the first 64x64 {@link Icon} found on a {@link JLabel} in the subtree
     * @throws AssertionError if no 64x64 Ship Artwork icon is present
     */
    public static Icon detailsArtworkIcon(Container detailsContainer) {
        return selfAndDescendants(detailsContainer, JLabel.class).stream()
                .map(JLabel::getIcon)
                .filter(icon -> icon != null
                        && icon.getIconWidth() == SHIP_ARTWORK_SIZE
                        && icon.getIconHeight() == SHIP_ARTWORK_SIZE)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing 64 x 64 Ship Artwork icon"));
    }

    /**
     * Recursively visits children of {@code container} via {@link Container#getComponents()}
     * and appends matches of {@code type} to {@code found}.
     *
     * @param container parent container to traverse
     * @param type      target component class
     * @param found     accumulator for discovered components
     * @param <T>       component type to collect
     */
    private static <T extends Component> void collectDescendants(
            Container container,
            Class<T> type,
            List<T> found) {
        for (Component child : container.getComponents()) {
            if (type.isInstance(child)) {
                found.add(type.cast(child));
            }
            if (child instanceof Container nested) {
                collectDescendants(nested, type, found);
            }
        }
    }
}
