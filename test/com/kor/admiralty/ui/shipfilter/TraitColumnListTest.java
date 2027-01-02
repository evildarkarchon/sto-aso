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

import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Starship Trait column-list viewport tracking, event-thread guards,
 * and variable cell-height recalculation behavior.
 */
class TraitColumnListTest {

    /**
     * Construction rejects off-EDT calls and null models, and a constructed list
     * tracks its scroll viewport width while exposing the supplied model.
     *
     * @throws Exception if Swing event dispatch fails
     */
    @Test
    void constructionRequiresEventThreadNonNullModelAndTracksViewportWidth() throws Exception {
        DefaultListModel<String> model = new DefaultListModel<>();
        model.addElement("Emergency Weapon Cycle");

        assertThrows(IllegalStateException.class, () -> new TraitColumnList<>(model));

        SwingUtilities.invokeAndWait(() -> {
            assertThrows(NullPointerException.class, () -> new TraitColumnList<String>(null));

            TraitColumnList<String> list = new TraitColumnList<>(model);
            assertSame(model, list.getModel());
            assertTrue(list.getScrollableTracksViewportWidth());
        });
    }

    /**
     * Resizing or showing the list cycles fixed cell height through 10 and back
     * to -1 so wrapped Starship Trait rows recalculate variable heights.
     *
     * @throws Exception if Swing event dispatch fails
     */
    @Test
    void resizingOrShowingListRecalculatesVariableCellHeights() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TraitColumnList<String> list = new TraitColumnList<>(new DefaultListModel<>());
            List<Integer> heights = new ArrayList<>();
            list.addPropertyChangeListener("fixedCellHeight",
                    event -> heights.add((Integer) event.getNewValue()));

            list.dispatchEvent(new ComponentEvent(list, ComponentEvent.COMPONENT_RESIZED));
            assertEquals(List.of(10, -1), heights);
            assertEquals(-1, list.getFixedCellHeight());

            heights.clear();
            list.dispatchEvent(new ComponentEvent(list, ComponentEvent.COMPONENT_SHOWN));
            assertEquals(List.of(10, -1), heights);
            assertEquals(-1, list.getFixedCellHeight());

            heights.clear();
            list.dispatchEvent(new ComponentEvent(list, ComponentEvent.COMPONENT_MOVED));
            list.dispatchEvent(new ComponentEvent(list, ComponentEvent.COMPONENT_HIDDEN));
            assertTrue(heights.isEmpty());
        });
    }

    /**
     * Attaching an owning container requires the event thread and a non-null
     * container, and triggers cell-height recalculation when that container is
     * resized or shown.
     *
     * @throws Exception if Swing event dispatch fails
     */
    @Test
    void attachedContainerTriggersCellHeightRecalculationAndEnforcesGuards() throws Exception {
        AtomicReference<TraitColumnList<String>> listRef = new AtomicReference<>();
        AtomicReference<JPanel> ownerRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            TraitColumnList<String> list = new TraitColumnList<>(new DefaultListModel<>());
            JPanel owner = new JPanel();
            assertThrows(NullPointerException.class, () -> list.recalculateCellHeightsOn(null));

            List<Integer> heights = new ArrayList<>();
            list.addPropertyChangeListener("fixedCellHeight",
                    event -> heights.add((Integer) event.getNewValue()));

            list.recalculateCellHeightsOn(owner);

            owner.dispatchEvent(new ComponentEvent(owner, ComponentEvent.COMPONENT_RESIZED));
            assertEquals(List.of(10, -1), heights);
            assertEquals(-1, list.getFixedCellHeight());

            heights.clear();
            owner.dispatchEvent(new ComponentEvent(owner, ComponentEvent.COMPONENT_SHOWN));
            assertEquals(List.of(10, -1), heights);
            assertEquals(-1, list.getFixedCellHeight());

            listRef.set(list);
            ownerRef.set(owner);
        });

        assertThrows(IllegalStateException.class, () -> listRef.get().recalculateCellHeightsOn(ownerRef.get()));
    }
}
