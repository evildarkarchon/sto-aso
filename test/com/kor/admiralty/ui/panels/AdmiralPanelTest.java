/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui.panels;

import com.kor.admiralty.Globals;
import com.kor.admiralty.beans.*;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.enums.*;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.AssignmentPanel;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.renderers.ShipCellRenderer;
import com.kor.admiralty.ui.resources.Images;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiralPanel.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies the lifetime-bound Admiral workspace through its production root seam.
 */
class AdmiralPanelTest {

    @TempDir
    Path tempDir;
    private final List<ShipArtwork> openedArtworks = new ArrayList<>();
    private final Map<GameData, ShipArtwork> artworkByGameData = new IdentityHashMap<>();

    /**
     * Returns one componentized child with the requested role.
     *
     * @param root      component tree to search
     * @param childType requested child type
     * @param <T>       concrete child type
     * @return matching production child
     * @throws java.util.NoSuchElementException if the child is absent
     */
    private static <T extends Component> T child(Container root, Class<T> childType) {
        for (Component component : root.getComponents()) {
            if (childType.isInstance(component)) {
                return childType.cast(component);
            }
            if (component instanceof Container container) {
                try {
                    return child(container, childType);
                } catch (java.util.NoSuchElementException ignored) {
                    // Continue through sibling containers until the requested child is found.
                }
            }
        }
        throw new java.util.NoSuchElementException(childType.getName());
    }

    /**
     * Finds a production action button by its user-facing description.
     *
     * @param root        component tree to search
     * @param description action description identifying the button
     * @return matching button
     * @throws AssertionError if no matching button exists
     */
    private static AbstractButton buttonWithDescription(Container root, String description) {
        for (Component component : root.getComponents()) {
            if (component instanceof AbstractButton button) {
                Action action = button.getAction();
                if (action != null && description.equals(action.getValue(Action.SHORT_DESCRIPTION))) {
                    return button;
                }
            }
            if (component instanceof Container container) {
                try {
                    return buttonWithDescription(container, description);
                } catch (AssertionError ignored) {
                    // Continue through sibling containers until the requested control is found.
                }
            }
        }
        throw new AssertionError("No button found with description: " + description);
    }

    /**
     * Searches a rendered Swing subtree for an exact user-visible label.
     *
     * @param root         component subtree to inspect
     * @param expectedText exact label text expected
     * @return true when the label is present
     */
    private static boolean hasLabel(Component root, String expectedText) {
        if (root instanceof JLabel label && expectedText.equals(label.getText())) {
            return true;
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                if (hasLabel(child, expectedText)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Collects every component of one type from a Swing subtree in display order.
     *
     * @param root          component subtree to inspect
     * @param componentType requested Swing component type
     * @param <T>           concrete component type
     * @return matching components in depth-first order
     */
    private static <T extends Component> List<T> components(Container root, Class<T> componentType) {
        List<T> matches = new ArrayList<T>();
        for (Component component : root.getComponents()) {
            if (componentType.isInstance(component)) {
                matches.add(componentType.cast(component));
            }
            if (component instanceof Container container) {
                matches.addAll(components(container, componentType));
            }
        }
        return matches;
    }

    /**
     * Finds the ENG summary label inside an Assignment editor.
     * On an unslotted editor, {@link AssignmentPanel#setAssignment} resets this
     * label unconditionally, letting workspace tests verify untouched slots
     * without production test hooks.
     *
     * @param editor Assignment editor subtree
     * @return ENG summary label
     * @throws java.util.NoSuchElementException if the label is absent
     */
    private static JLabel summaryEngLabel(AssignmentPanel editor) {
        return components(editor, JLabel.class).stream()
                .filter(label -> label.getText() != null && label.getText().startsWith("<html>ENG:"))
                .findFirst()
                .orElseThrow();
    }

    /**
     * Verifies the 1 / 2 / 3 Assignment count toggle buttons and Assignment
     * editor visibility and enabled state match the expected active count.
     *
     * @param assignments   Assignment selection panel under test
     * @param toggles       1 / 2 / 3 count toggle buttons in display order
     * @param expectedCount expected active Assignment count
     */
    private static void assertActiveAssignmentSlots(
            AssignmentSelectionPanel assignments,
            List<JToggleButton> toggles,
            int expectedCount) {
        assertEquals(Globals.MAX_ASSIGNMENTS, toggles.size());
        assertEquals(Globals.MAX_ASSIGNMENTS, assignments.pnlAssignments.length);
        List<Executable> checks = new ArrayList<>();
        for (int index = 0; index < Globals.MAX_ASSIGNMENTS; index++) {
            int slot = index;
            boolean expectedSelected = slot == expectedCount - 1;
            boolean expectedActive = slot < expectedCount;
            checks.add(() -> assertEquals(expectedSelected, toggles.get(slot).isSelected(),
                    () -> "Unexpected toggle selection at slot " + slot));
            checks.add(() -> assertEquals(expectedActive, assignments.pnlAssignments[slot].isVisible(),
                    () -> "Unexpected editor visibility at slot " + slot));
            checks.add(() -> assertEquals(expectedActive, assignments.pnlAssignments[slot].isEnabled(),
                    () -> "Unexpected editor enabled state at slot " + slot));
        }
        assertAll(checks);
    }

    /**
     * Finds a displayed Roster list by its order within the consumer's Swing tree.
     *
     * @param root consumer panel containing only Roster-card lists
     * @param index zero-based list position in display order
     * @return the displayed Roster list without accessing consumer implementation fields
     */
    @SuppressWarnings("unchecked")
    private static JList<RosterCard> rosterList(Container root, int index) {
        return (JList<RosterCard>) components(root, JList.class).get(index);
    }

    /**
     * Selects the combo-box option whose rendered label matches one supplied
     * GameData entry name.
     *
     * @param root          Assignment editor subtree
     * @param expectedLabel display label of the option to select
     * @throws AssertionError if no combo contains the label
     */
    private static void selectComboLabel(Container root, String expectedLabel) {
        for (JComboBox<?> combo : components(root, JComboBox.class)) {
            for (int index = 0; index < combo.getItemCount(); index++) {
                Object item = combo.getItemAt(index);
                if (item != null && expectedLabel.equals(item.toString())) {
                    combo.setSelectedIndex(index);
                    return;
                }
            }
        }
        throw new AssertionError("No combo contains supplied GameData entry: " + expectedLabel);
    }

    /**
     * Returns the visible editor text of an editable combo box.
     *
     * @param comboBox editable combo box to inspect
     * @return current text displayed by the combo box's editor component
     */
    private static String comboEditorText(JComboBox<?> comboBox) {
        return assertInstanceOf(JTextComponent.class, comboBox.getEditor().getEditorComponent()).getText();
    }

    /**
     * Finds one manual numeric field by its stable GridBag position in Assignment
     * statistics.
     *
     * @param root  Assignment editor subtree
     * @param gridx field column
     * @param gridy field row
     * @return matching editable field
     * @throws AssertionError if the field is absent
     */
    private static JFormattedTextField formattedFieldAt(Container root, int gridx, int gridy) {
        for (JFormattedTextField field : components(root, JFormattedTextField.class)) {
            Container parent = field.getParent();
            if (parent.getLayout() instanceof GridBagLayout layout) {
                GridBagConstraints constraints = layout.getConstraints(field);
                if (constraints.gridx == gridx && constraints.gridy == gridy) {
                    return field;
                }
            }
        }
        throw new AssertionError("No formatted field at " + gridx + "," + gridy);
    }

    /**
     * Renders one Roster card through its production list renderer.
     *
     * @param list production Roster list
     * @param card immutable card to render
     * @return rendered component subtree
     */
    private static Component renderCard(JList<RosterCard> list, RosterCard card) {
        return list.getCellRenderer().getListCellRendererComponent(list, card, 0, false, false);
    }

    /**
     * Finds the primary 64-pixel Ship artwork inside a rendered card.
     *
     * @param component rendered card subtree
     * @return primary Ship artwork
     * @throws AssertionError if the artwork label is absent
     */
    private static Icon primaryShipIcon(Component component) {
        if (component instanceof JLabel label
                && label.getPreferredSize().width == 64
                && label.getPreferredSize().height == 64) {
            return label.getIcon();
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                try {
                    return primaryShipIcon(child);
                } catch (AssertionError ignored) {
                    // Continue through sibling components until the artwork label is found.
                }
            }
        }
        throw new AssertionError("Rendered card has no primary Ship artwork label");
    }

    /**
     * Creates a listener that counts every model event during an artwork-only update.
     *
     * @param count counter shared by the observed Roster lists
     * @return listener to attach to each observed list model
     */
    private static ListDataListener countingModelListener(AtomicInteger count) {
        return new ListDataListener() {
            /** Counts inserted rows from any artwork-driven projection. */
            @Override
            public void intervalAdded(ListDataEvent event) {
                count.incrementAndGet();
            }

            /** Counts removed rows from any artwork-driven projection. */
            @Override
            public void intervalRemoved(ListDataEvent event) {
                count.incrementAndGet();
            }

            /** Counts changed rows from any artwork-driven projection. */
            @Override
            public void contentsChanged(ListDataEvent event) {
                count.incrementAndGet();
            }
        };
    }

    /**
     * Creates canonical test Ship facts.
     *
     * @param name canonical Ship name
     * @return Ship fixture for GameData construction
     */
    private static Ship ship(String name) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                name,
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.none());
    }

    /**
     * Opens deterministic Ship Artwork for the workspace's canonical GameData
     * without application bootstrap or remote acquisition.
     *
     * @param gameData canonical reference data supplied to the workspace
     * @return test-owned artwork lifetime
     */
    private ShipArtwork testArtwork(GameData gameData) {
        ShipArtwork existing = artworkByGameData.get(gameData);
        if (existing != null) {
            return existing;
        }
        ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("panel-artwork-" + openedArtworks.size()), gameData);
        openedArtworks.add(artwork);
        artworkByGameData.put(gameData, artwork);
        return artwork;
    }

    /**
     * Selects the exact displayed Roster card for one Ship.
     */
    private static void selectShip(JList<RosterCard> list, Ship ship) {
        for (int index = 0; index < list.getModel().getSize(); index++) {
            if (list.getModel().getElementAt(index).getShip() == ship) {
                list.setSelectedIndex(index);
                return;
            }
        }
        throw new AssertionError("Missing displayed Ship: " + ship.getName());
    }

    /**
     * Delivers a double-click to one visible card row without opening a native
     * window.
     *
     * @param list  production Roster list
     * @param index visible card index to activate
     */
    private static void doubleClick(JList<RosterCard> list, int index) {
        list.setFixedCellHeight(76);
        list.setSize(320, 240);
        MouseEvent event = new MouseEvent(
                list,
                MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(),
                0,
                1,
                index * 76 + 1,
                2,
                false,
                MouseEvent.BUTTON1);
        list.dispatchEvent(event);
    }

    /**
     * Constructs the production root with an explicit modal-dialog seam on the
     * Swing event thread.
     *
     * @param admiral  fixed Admiral for the workspace lifetime
     * @param gameData reference data supplied to every child panel
     * @param artwork  canonical Ship Artwork lifetime
     * @param dialogs  consolidated workspace modal-dialog seam
     * @return constructed production root
     * @throws Exception if event-thread dispatch fails
     */
    private AdmiralPanel createRootOnEventThread(
            Admiral admiral,
            GameData gameData,
            ShipArtwork artwork,
            AdmiralWorkspaceDialogs dialogs) throws Exception {
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> rootReference.set(new AdmiralPanel(
                admiral,
                gameData,
                tempDir,
                artwork,
                dialogs)));
        return rootReference.get();
    }

    /** Closes every test-owned artwork lifetime after the workspace assertions. */
    @AfterEach
    void closeArtwork() {
        openedArtworks.forEach(ShipArtwork::close);
        openedArtworks.clear();
        artworkByGameData.clear();
    }

    /**
     * Verifies the root exposes no Admiral lookup or rebinding operation and
     * remains
     * isolated from changes to another Admiral after construction.
     *
     * @throws Exception if Swing event-thread dispatch or reflection fails
     */
    @Test
    void workspaceIsPermanentlyBoundToConstructionTimeAdmiral() throws Exception {
        Ship firstShip = ship("First Admiral Ship");
        Ship secondShip = ship("Second Admiral Ship");
        GameData gameData = GameData.builder().ships(List.of(firstShip, secondShip)).build();
        ShipArtwork artwork = testArtwork(gameData);
        Admiral first = new Admiral(gameData);
        Admiral second = new Admiral(gameData);
        first.addReusableShips(List.of(firstShip), RosterState.ACTIVE);
        second.addReusableShips(List.of(secondShip), RosterState.ACTIVE);
        first.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));

        AtomicReference<AdmiralPanel> panelReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> panelReference.set(
                new AdmiralPanel(first, gameData, tempDir, artwork)));
        AdmiralPanel panel = panelReference.get();
        ShipRosterPanel rosterPanel = child(panel, ShipRosterPanel.class);
        AssignmentSelectionPanel assignmentPanel = child(panel, AssignmentSelectionPanel.class);

        SwingUtilities.invokeAndWait(() -> buttonWithDescription(assignmentPanel, DescPlanAssignments).doClick());
        assertTrue(hasLabel(assignmentPanel.pnlAssignments[0], firstShip.getName()));
        SwingUtilities.invokeAndWait(() -> second.moveReusableCards(
                second.getRoster().getActiveCards(),
                RosterState.MAINTENANCE));

        RosterCard renderedCard = assertInstanceOf(
                RosterCard.class,
                rosterList(rosterPanel, 0).getModel().getElementAt(0));
        assertAll(
                () -> assertSame(first.getRoster().getActiveCards().getFirst(), renderedCard),
                () -> assertTrue(hasLabel(assignmentPanel.pnlAssignments[0], firstShip.getName())),
                () -> assertThrows(NoSuchMethodException.class, () -> AdmiralPanel.class.getMethod("getAdmiral")),
                () -> assertThrows(
                        NoSuchMethodException.class,
                        () -> AdmiralPanel.class.getMethod("setAdmiral", Admiral.class)));
    }

    /**
     * Verifies the visible name, faction, and Ship-priority controls report user
     * intent to the fixed Admiral and retain the committed values.
     *
     * @throws Exception if persistence initialization or event-thread dispatch fails
     */
    @Test
    void identityControlsUpdateTheFixedAdmiral() throws Exception {
        GameData gameData = GameData.builder().build();
        Admiral admiral = new Admiral(gameData);
        admiral.setName("Initial Admiral");
        AdmiralPanel[] root = new AdmiralPanel[1];

        SwingUtilities.invokeAndWait(() -> root[0] = new AdmiralPanel(
                admiral,
                gameData,
                tempDir,
                testArtwork(gameData)));

        assertAll(
                () -> assertEquals("Initial Admiral", root[0].txtName.getText()),
                () -> assertEquals(PlayerFaction.Federation, root[0].cbxFaction.getSelectedItem()),
                () -> assertEquals(ShipPriority.Active, root[0].cbxShipPriority.getSelectedItem()));

        SwingUtilities.invokeAndWait(() -> {
            root[0].txtName.setText("Edited Admiral");
            root[0].cbxFaction.setSelectedItem(PlayerFaction.RomulanFed);
            root[0].cbxShipPriority.setSelectedItem(ShipPriority.OneTime);
        });

        assertAll(
                () -> assertEquals("Edited Admiral", admiral.getName()),
                () -> assertEquals(PlayerFaction.RomulanFed, admiral.getFaction()),
                () -> assertFalse(admiral.getPrioritizeActive()),
                () -> assertEquals(ShipPriority.OneTime, root[0].cbxShipPriority.getSelectedItem()));
    }

    /**
     * Verifies the root owns exactly one subscription of each kind, releases both
     * once, and cannot be updated by its Admiral after idempotent disposal.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void disposalReleasesSoleListenerOwnershipExactlyOnce() throws Exception {
        Ship initialShip = ship("Initial Bound Ship");
        Ship laterShip = ship("Later Bound Ship");
        GameData gameData = GameData.builder().ships(List.of(initialShip, laterShip)).build();
        TrackingAdmiral admiral = new TrackingAdmiral(gameData);
        admiral.setName("Bound Admiral");
        admiral.addReusableShips(List.of(initialShip), RosterState.ACTIVE);

        AtomicReference<AdmiralPanel> panelReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> panelReference.set(new AdmiralPanel(
                admiral,
                gameData,
                tempDir,
                testArtwork(gameData))));
        AdmiralPanel panel = panelReference.get();
        ShipRosterPanel rosterPanel = child(panel, ShipRosterPanel.class);
        AssignmentSelectionPanel assignmentPanel = child(panel, AssignmentSelectionPanel.class);
        JFormattedTextField assignmentEng = formattedFieldAt(assignmentPanel.pnlAssignments[0], 1, 3);

        assertAll(
                () -> assertEquals(1, admiral.propertyListenerAdds),
                () -> assertEquals(1, admiral.rosterListenerAdds));

        SwingUtilities.invokeAndWait(() -> {
            panel.dispose();
            panel.dispose();
            admiral.setName("Changed After Disposal");
            admiral.addReusableShips(List.of(laterShip), RosterState.ACTIVE);
            admiral.setAssignment(0, Assignment.empty().withRequiredEng(77));
        });

        assertAll(
                () -> assertEquals(1, admiral.propertyListenerRemoves),
                () -> assertEquals(1, admiral.rosterListenerRemoves),
                () -> assertEquals("Bound Admiral", panel.txtName.getText()),
                () -> assertEquals(1, rosterList(rosterPanel, 0).getModel().getSize()),
                () -> assertEquals(0, ((Number) assignmentEng.getValue()).intValue()),
                () -> assertSame(
                        initialShip,
                        rosterList(rosterPanel, 0).getModel().getElementAt(0).getShip()));
    }

    /**
     * Verifies successive manual edits are committed and reprojected before each
     * control returns, preserving earlier values in the correct Assignment slot.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void successiveManualAssignmentEditsSynchronouslyReachTheCorrectSlot() throws Exception {
        GameData gameData = GameData.builder().build();
        TrackingAdmiral admiral = new TrackingAdmiral(gameData);
        admiral.setAssignmentCount(3);
        admiral.setAssignment(1, Assignment.empty().withDuration(120));
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();

        SwingUtilities.invokeAndWait(() -> rootReference.set(new AdmiralPanel(
                admiral,
                gameData,
                tempDir,
                testArtwork(gameData))));
        AssignmentSelectionPanel assignments = child(rootReference.get(), AssignmentSelectionPanel.class);
        AssignmentPanel editor = assignments.pnlAssignments[1];
        Assignment firstSlot = admiral.getAssignment(0);
        Assignment lastSlot = admiral.getAssignment(2);
        admiral.assignmentUpdates = 0;

        SwingUtilities.invokeAndWait(() -> {
            formattedFieldAt(editor, 1, 3).setValue(42);
            assertEquals(42, admiral.getAssignment(1).requiredEng());
            formattedFieldAt(editor, 1, 4).setValue(23);
            assertEquals(42, admiral.getAssignment(1).requiredEng());
            assertEquals(23, admiral.getAssignment(1).requiredTac());
            formattedFieldAt(editor, 1, 5).setValue(14);
            formattedFieldAt(editor, 2, 3).setValue(5);
            formattedFieldAt(editor, 2, 4).setValue(6);
            formattedFieldAt(editor, 2, 5).setValue(7);
            formattedFieldAt(editor, 2, 6).setValue(8);
            child(editor, JSlider.class).setValue(30);
            assertEquals(new Assignment(42, 23, 14, 5, 6, 7, 8, 30, 120),
                    admiral.getAssignment(1));
            assertEquals(42, ((Number) formattedFieldAt(editor, 1, 3).getValue()).intValue());
        });

        assertAll(
                () -> assertEquals(8, admiral.assignmentUpdates),
                () -> assertEquals(firstSlot, admiral.getAssignment(0)),
                () -> assertEquals(lastSlot, admiral.getAssignment(2)));
    }

    /**
     * Verifies disposal releases Solutions, root listeners, and editor ownership
     * before disabling can synchronously generate further control interactions.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void disposalUnbindsBeforeSynchronousDisableEventsAndRejectsStaleEdits() throws Exception {
        Ship plannedShip = ship("Closing Workspace Ship");
        GameData gameData = GameData.builder().ships(List.of(plannedShip)).build();
        TrackingAdmiral admiral = new TrackingAdmiral(gameData);
        admiral.addReusableShips(List.of(plannedShip), RosterState.ACTIVE);
        admiral.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);
        AssignmentPanel editor = assignments.pnlAssignments[0];
        JFormattedTextField engineering = formattedFieldAt(editor, 1, 3);
        Assignment before = admiral.getAssignment(0);
        AtomicInteger disableEvents = new AtomicInteger();

        SwingUtilities.invokeAndWait(() -> {
            buttonWithDescription(assignments, DescPlanAssignments).doClick();
            assertFalse(assignments.solutions.isEmpty());
            assertTrue(hasLabel(editor, plannedShip.getName()));
            engineering.addPropertyChangeListener("enabled", event -> {
                if (Boolean.FALSE.equals(event.getNewValue())) {
                    disableEvents.incrementAndGet();
                    assertEquals(1, admiral.propertyListenerRemoves);
                    assertEquals(1, admiral.rosterListenerRemoves);
                    assertTrue(assignments.solutions.isEmpty());
                    for (AssignmentPanel retainedEditor : assignments.pnlAssignments) {
                        assertFalse(retainedEditor.hasAssignment());
                    }
                    // A disable notification can synchronously fire value events before dispose returns.
                    engineering.setValue(99);
                    assertEquals(before, admiral.getAssignment(0));
                }
            });
            root.dispose();
            root.dispose();
            assertEquals(1, disableEvents.get());
            assertFalse(engineering.isEnabled());
            assertFalse(hasLabel(editor, plannedShip.getName()));
            for (AssignmentPanel retainedEditor : assignments.pnlAssignments) {
                assertFalse(retainedEditor.hasAssignment());
            }
            engineering.setValue(88);
            child(editor, JSlider.class).setValue(40);
            assertEquals(before, admiral.getAssignment(0));
            assertEquals(1, admiral.propertyListenerRemoves);
            assertEquals(1, admiral.rosterListenerRemoves);
        });
    }

    /**
     * Verifies one committed Roster change fans the exact same immutable
     * post-commit
     * view to Primary, One-Time Ships, Assignment/Solution, and Starship Traits.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void oneCommittedRosterChangeProjectsOneCoherentViewAcrossAllChildren() throws Exception {
        Ship traitShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                "Coherent Trait Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Coherent Starship Trait"));
        Ship oneTimeShip = ship("Coherent One-Time Ship");
        GameData gameData = GameData.builder().ships(List.of(traitShip, oneTimeShip)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(traitShip), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(oneTimeShip, 1);
        RosterCard activeCard = admiral.getRoster().getActiveCards().getFirst();
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        AtomicReference<RosterView> committedView = new AtomicReference<RosterView>();
        admiral.addRosterChangeListener(change -> committedView.set(change.getAfter()));

        SwingUtilities.invokeAndWait(() -> rootReference.set(new AdmiralPanel(
                admiral,
                gameData,
                tempDir,
                testArtwork(gameData))));
        AdmiralPanel root = rootReference.get();
        ShipRosterPanel primary = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTime = child(root, OneTimeShipPanel.class);
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);
        StarshipTraitsPanel traits = child(root, StarshipTraitsPanel.class);
        JLabel slot0Summary = summaryEngLabel(assignments.pnlAssignments[0]);

        SwingUtilities.invokeAndWait(() -> {
            slot0Summary.setText("UNTOUCHED_SENTINEL");
            admiral.moveReusableCards(
                    List.of(activeCard),
                    RosterState.MAINTENANCE);
        });
        RosterView after = committedView.get();

        assertAll(
                () -> assertSame(after, primary.rosterView),
                () -> assertSame(after, oneTime.rosterView),
                () -> assertSame(after, traits.rosterView),
                () -> assertThrows(
                        NoSuchFieldException.class,
                        () -> AssignmentSelectionPanel.class.getDeclaredField("rosterView")),
                () -> assertEquals("UNTOUCHED_SENTINEL", slot0Summary.getText()),
                () -> assertEquals(0, rosterList(primary, 0).getModel().getSize()),
                () -> assertSame(
                        after.getMaintenanceCards().getFirst(),
                        rosterList(primary, 1).getModel().getElementAt(0)),
                () -> assertSame(
                        after.getOneTimeCards().getFirst(),
                        rosterList(oneTime, 0).getModel().getElementAt(0)),
                () -> assertSame(
                        after.getReusableCards().getFirst(),
                        rosterList(traits, 0).getModel().getElementAt(0)));
    }

    /**
     * Verifies every reusable and One-Time Ship action crosses the production root
     * and preserves selected, bulk, quantity, and removal semantics.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void rosterControlsExerciseReusableAndOneTimeShipFlowsThroughTheRoot() throws Exception {
        Ship activeShip = ship("Active Flow Ship");
        Ship maintenanceShip = ship("Maintenance Flow Ship");
        Ship addedReusableShip = ship("Added Reusable Flow Ship");
        Ship oneTimeShip = ship("One-Time Flow Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(activeShip, maintenanceShip, addedReusableShip, oneTimeShip))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
        admiral.addReusableShips(List.of(maintenanceShip), RosterState.MAINTENANCE);
        RecordingRosterSelectionDialog selectionDialog = new RecordingRosterSelectionDialog(
                addedReusableShip,
                oneTimeShip);
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                selectionDialog);
        ShipRosterPanel reusable = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTime = child(root, OneTimeShipPanel.class);

        SwingUtilities.invokeAndWait(() -> {
            selectShip(rosterList(reusable, 0), activeShip);
            buttonWithDescription(root, DescActiveToMaintenance).doClick();
            assertEquals(RosterState.MAINTENANCE, admiral.getRoster().getReusableState(activeShip));

            selectShip(rosterList(reusable, 1), activeShip);
            buttonWithDescription(root, DescMaintenanceToActive).doClick();
            assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(activeShip));

            buttonWithDescription(root, DescAllActiveToMaintenance).doClick();
            assertEquals(2, admiral.getRoster().getMaintenanceCards().size());
            buttonWithDescription(root, DescAllMaintenanceToActive).doClick();
            assertEquals(2, admiral.getRoster().getActiveCards().size());

            buttonWithDescription(root, DescAddActiveShips).doClick();
            assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(addedReusableShip));
            buttonWithDescription(root, DescRemoveActiveShips).doClick();
            assertEquals(RosterState.ABSENT, admiral.getRoster().getReusableState(addedReusableShip));

            buttonWithDescription(root, DescAddOneTimeShips).doClick();
            assertEquals(2, admiral.getRoster().getOneTimeQuantity(oneTimeShip));
            buttonWithDescription(root, DescRemoveOneTimeShips).doClick();
            assertEquals(1, admiral.getRoster().getOneTimeQuantity(oneTimeShip));
            buttonWithDescription(root, DescRemoveOneTimeShips).doClick();
            assertEquals(0, admiral.getRoster().getOneTimeQuantity(oneTimeShip));
            assertEquals(0, rosterList(oneTime, 0).getModel().getSize());
        });

        assertAll(
                () -> assertEquals(1, selectionDialog.reusableAdditions),
                () -> assertEquals(1, selectionDialog.reusableRemovals),
                () -> assertEquals(1, selectionDialog.oneTimeAdditions),
                () -> assertEquals(2, selectionDialog.oneTimeRemovals));
    }

    /**
     * Verifies two simultaneous roots keep Roster, Assignment, retained Solution,
     * and Starship Trait state isolated by construction-time Admiral identity.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void independentWorkspacesCannotCrossContaminateAdmiralState() throws Exception {
        Ship firstShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                "First Isolated Ship",
                30,
                20,
                10,
                SpecialAbility.none(),
                StarshipTrait.named("First Isolated Trait"));
        Ship secondShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Sci,
                "Second Isolated Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Second Isolated Trait"));
        GameData gameData = GameData.builder().ships(List.of(firstShip, secondShip)).build();
        Admiral first = new Admiral(gameData);
        Admiral second = new Admiral(gameData);
        first.addReusableShips(List.of(firstShip), RosterState.ACTIVE);
        second.addReusableShips(List.of(secondShip), RosterState.ACTIVE);
        first.setAssignment(0, Assignment.empty().withRequirements(30, 20, 10, 0));
        second.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));
        AtomicReference<AdmiralPanel> firstRootReference = new AtomicReference<AdmiralPanel>();
        AtomicReference<AdmiralPanel> secondRootReference = new AtomicReference<AdmiralPanel>();

        SwingUtilities.invokeAndWait(() -> {
            firstRootReference.set(new AdmiralPanel(
                    first,
                    gameData,
                    tempDir,
                    testArtwork(gameData)));
            secondRootReference.set(new AdmiralPanel(
                    second,
                    gameData,
                    tempDir,
                    testArtwork(gameData)));
        });
        AdmiralPanel firstRoot = firstRootReference.get();
        AdmiralPanel secondRoot = secondRootReference.get();
        ShipRosterPanel firstRoster = child(firstRoot, ShipRosterPanel.class);
        ShipRosterPanel secondRoster = child(secondRoot, ShipRosterPanel.class);
        AssignmentSelectionPanel firstAssignments = child(firstRoot, AssignmentSelectionPanel.class);
        AssignmentSelectionPanel secondAssignments = child(secondRoot, AssignmentSelectionPanel.class);
        StarshipTraitsPanel firstTraits = child(firstRoot, StarshipTraitsPanel.class);
        StarshipTraitsPanel secondTraits = child(secondRoot, StarshipTraitsPanel.class);
        RosterCard firstCard = first.getRoster().getActiveCards().getFirst();
        RosterCard secondCard = second.getRoster().getActiveCards().getFirst();

        SwingUtilities.invokeAndWait(() -> {
            formattedFieldAt(firstAssignments.pnlAssignments[0], 1, 3).setValue(99);
            buttonWithDescription(firstAssignments, DescPlanAssignments).doClick();
            buttonWithDescription(secondAssignments, DescPlanAssignments).doClick();

            assertAll(
                    () -> assertEquals(99, first.getAssignment(0).requiredEng()),
                    () -> assertEquals(10, second.getAssignment(0).requiredEng()),
                    () -> assertTrue(hasLabel(firstAssignments.pnlAssignments[0], firstShip.getName())),
                    () -> assertFalse(hasLabel(firstAssignments.pnlAssignments[0], secondShip.getName())),
                    () -> assertTrue(hasLabel(secondAssignments.pnlAssignments[0], secondShip.getName())),
                    () -> assertFalse(hasLabel(secondAssignments.pnlAssignments[0], firstShip.getName())));

            first.removeReusableCards(List.of(firstCard));

            assertAll(
                    () -> assertEquals(0, rosterList(firstRoster, 0).getModel().getSize()),
                    () -> assertEquals(1, rosterList(secondRoster, 0).getModel().getSize()),
                    () -> assertSame(secondCard, rosterList(secondRoster, 0).getModel().getElementAt(0)),
                    () -> assertEquals(0, rosterList(firstTraits, 0).getModel().getSize()),
                    () -> assertEquals(1, rosterList(secondTraits, 0).getModel().getSize()),
                    () -> assertSame(secondCard, rosterList(secondTraits, 0).getModel().getElementAt(0)),
                    () -> assertTrue(hasLabel(firstAssignments.pnlAssignments[0], firstShip.getName())),
                    () -> assertTrue(hasLabel(secondAssignments.pnlAssignments[0], secondShip.getName())),
                    () -> assertFalse(hasLabel(secondAssignments.pnlAssignments[0], firstShip.getName())));
        });
    }

    /**
     * Verifies the root rejects construction and disposal off the Swing event
     * thread while projection, interaction, and card rendering remain event-thread
     * confined.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void workspaceLifecycleAndProjectionAreConfinedToTheSwingEventThread() throws Exception {
        Ship ship = ship("Event Thread Ship");
        GameData gameData = GameData.builder().ships(List.of(ship)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(ship), RosterState.ACTIVE);
        ShipArtwork artwork = testArtwork(gameData);

        assertThrows(
                IllegalStateException.class,
                () -> new AdmiralPanel(admiral, gameData, tempDir, artwork));

        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> rootReference.set(new AdmiralPanel(
                admiral,
                gameData,
                tempDir,
                artwork)));
        AdmiralPanel root = rootReference.get();
        ShipRosterPanel roster = child(root, ShipRosterPanel.class);
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);
        JFormattedTextField requiredEng = formattedFieldAt(assignments.pnlAssignments[0], 1, 3);

        assertThrows(IllegalStateException.class, root::dispose);

        SwingUtilities.invokeAndWait(() -> {
            admiral.setFaction(com.kor.admiralty.enums.PlayerFaction.Klingon);
            admiral.setAssignment(0, Assignment.empty().withRequiredEng(55));
            assertEquals(55, ((Number) requiredEng.getValue()).intValue());
            Component rendered = renderCard(rosterList(roster, 0), rosterList(roster, 0).getModel().getElementAt(0));
            assertTrue(SwingUtilities.isEventDispatchThread());
            assertSame(artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC), primaryShipIcon(rendered));
            root.dispose();
        });
    }

    /**
     * Verifies reusable, One-Time, and Starship Trait cards retain exact visual
     * facts and distinct text through the root-supplied Ship Artwork lifetime.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void rosterCardsUseTheSuppliedShipArtworkWithoutApplicationState() throws Exception {
        Ship ship = new Ship(
                ShipFaction.Romulan,
                Tier.Tier6,
                Rarity.UltraRare,
                Role.Sci,
                "Explicit Presentation Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("<html>Explicit Trait</html>"));
        GameData gameData = GameData.builder().ships(List.of(ship)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(ship), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(ship, 1);
        ShipArtwork artwork = testArtwork(gameData);

        AtomicReference<AdmiralPanel> panelReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(
                () -> panelReference.set(
                        new AdmiralPanel(admiral, gameData, tempDir, artwork)));
        AdmiralPanel panel = panelReference.get();
        ShipRosterPanel rosterPanel = child(panel, ShipRosterPanel.class);
        OneTimeShipPanel oneTimePanel = child(panel, OneTimeShipPanel.class);
        StarshipTraitsPanel traitsPanel = child(panel, StarshipTraitsPanel.class);

        SwingUtilities.invokeAndWait(() -> {
            RosterCard reusable = admiral.getRoster().getActiveCards().getFirst();
            RosterCard oneTime = admiral.getRoster().getOneTimeCards().getFirst();
            Component reusableCard = renderCard(rosterList(rosterPanel, 0), reusable);
            Component oneTimeCard = renderCard(rosterList(oneTimePanel, 0), oneTime);
            Component traitCard = renderCard(rosterList(traitsPanel, 0), reusable);

            assertAll(
                    () -> assertSame(artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC),
                            primaryShipIcon(reusableCard)),
                    () -> assertSame(artwork.forShip(ship, ShipArtwork.Presentation.GENERIC),
                            primaryShipIcon(oneTimeCard)),
                    () -> assertSame(artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC),
                            primaryShipIcon(traitCard)),
                    () -> assertTrue(hasLabel(reusableCard, ship.getName())),
                    () -> assertTrue(hasLabel(oneTimeCard, "(1x) " + ship.getName())));
        });
    }

    /**
     * Verifies a delayed image completion updates the reusable card in place
     * without projecting another Roster, changing selection, or replacing the
     * current Assignment Solution.
     *
     * @throws Exception if bounded acquisition or Swing event dispatch fails
     */
    @Test
    void liveArtworkCompletionLeavesWorkspaceStateAndOneTimePresentationUntouched() throws Exception {
        Ship ship = new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic,
                Role.Tac, "Live Workspace Artwork Ship", 10, 20, 30,
                SpecialAbility.none(), StarshipTrait.named("Live Workspace Trait"));
        GameData gameData = GameData.builder().ships(List.of(ship)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(ship), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(ship, 2);
        // Keep One-Time cards eligible while selecting the reusable card for the artwork slot.
        admiral.setPrioritizeActive(true);
        admiral.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        CountDownLatch requested = new CountDownLatch(1);

        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(
                tempDir.resolve("live-workspace-artwork"), gameData, (name, done) -> {
                    if (name.equals(ship.getIconName())) {
                        completion.set(done);
                        requested.countDown();
                    } else {
                        // Finish unrelated requests while the target image remains pending.
                        done.accept(null);
                    }
                })) {
            ImageIcon specific = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
            ImageIcon generic = artwork.forShip(ship, ShipArtwork.Presentation.GENERIC);
            AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
            SwingUtilities.invokeAndWait(() -> rootReference.set(
                    new AdmiralPanel(admiral, gameData, tempDir, artwork)));
            AdmiralPanel root = rootReference.get();
            assertTrue(requested.await(5, TimeUnit.SECONDS), "Specific artwork was not requested");

            ShipRosterPanel roster = child(root, ShipRosterPanel.class);
            OneTimeShipPanel oneTime = child(root, OneTimeShipPanel.class);
            StarshipTraitsPanel traits = child(root, StarshipTraitsPanel.class);
            AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);
            JList<RosterCard> reusableList = rosterList(roster, 0);
            JList<RosterCard> oneTimeList = rosterList(oneTime, 0);
            JList<RosterCard> traitList = rosterList(traits, 0);
            RosterView rosterBefore = admiral.getRoster();
            RosterCard reusable = rosterBefore.getActiveCards().getFirst();
            RosterCard oneTimeCard = rosterBefore.getOneTimeCards().getFirst();
            Assignment assignmentBefore = admiral.getAssignment(0);
            int specificPixelBefore = ((BufferedImage) specific.getImage()).getRGB(32, 32);
            int genericPixelBefore = ((BufferedImage) generic.getImage()).getRGB(32, 32);
            ListModel<RosterCard> reusableModel = reusableList.getModel();
            ListModel<RosterCard> oneTimeModel = oneTimeList.getModel();
            ListModel<RosterCard> traitModel = traitList.getModel();
            AtomicInteger modelEvents = new AtomicInteger();
            ListDataListener monitor = countingModelListener(modelEvents);

            SwingUtilities.invokeAndWait(() -> {
                reusableList.setSelectedValue(reusable, false);
                oneTimeList.setSelectedValue(oneTimeCard, false);
                buttonWithDescription(assignments, DescPlanAssignments).doClick();
                assertFalse(assignments.solutions.isEmpty());
                assertSame(specific, primaryShipIcon(renderCard(reusableList, reusable)));
                assertSame(generic, primaryShipIcon(renderCard(oneTimeList, oneTimeCard)));
                reusableModel.addListDataListener(monitor);
                oneTimeModel.addListDataListener(monitor);
                traitModel.addListDataListener(monitor);
            });
            List<CompositeSolution> solutionsBefore = List.copyOf(assignments.solutions);
            CompositeSolution solutionBefore = solutionsBefore.getFirst();
            int solutionIndexBefore = assignments.solutionIndex;
            RosterCard slottedCard = solutionBefore.getSolution(0).getRosterCards()[0];
            assertNotNull(slottedCard);
            assertSame(reusable, slottedCard);
            ShipCellRenderer slot = components(assignments.pnlAssignments[0], ShipCellRenderer.class).getFirst();
            assertSame(specific, primaryShipIcon(slot));
            List<String> assignmentLabelsBefore = components(assignments.pnlAssignments[0], JLabel.class)
                    .stream().map(JLabel::getText).toList();

            BufferedImage source = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = source.createGraphics();
            try {
                graphics.setColor(Color.MAGENTA);
                graphics.fillRect(0, 0, 64, 64);
            } finally {
                graphics.dispose();
            }
            completion.get().accept(source);

            SwingUtilities.invokeAndWait(() -> {
                assertNotEquals(specificPixelBefore, ((BufferedImage) specific.getImage()).getRGB(32, 32));
                assertSame(specific, artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC));
                assertSame(specific, primaryShipIcon(renderCard(reusableList, reusable)));
                assertSame(specific, primaryShipIcon(renderCard(traitList, reusable)));
                assertSame(generic, primaryShipIcon(renderCard(oneTimeList, oneTimeCard)));
                assertEquals(genericPixelBefore, ((BufferedImage) generic.getImage()).getRGB(32, 32));
                assertSame(rosterBefore, admiral.getRoster());
                assertSame(reusableModel, reusableList.getModel());
                assertSame(oneTimeModel, oneTimeList.getModel());
                assertSame(traitModel, traitList.getModel());
                assertSame(reusable, reusableList.getModel().getElementAt(0));
                assertSame(oneTimeCard, oneTimeList.getModel().getElementAt(0));
                assertSame(reusable, traitList.getModel().getElementAt(0));
                assertSame(reusable, reusableList.getSelectedValue());
                assertSame(oneTimeCard, oneTimeList.getSelectedValue());
                assertEquals(2, admiral.getRoster().getOneTimeQuantity(ship));
                assertEquals(assignmentBefore, admiral.getAssignment(0));
                assertEquals(solutionsBefore, assignments.solutions);
                assertSame(solutionBefore, assignments.solutions.getFirst());
                assertEquals(solutionIndexBefore, assignments.solutionIndex);
                assertSame(slottedCard, assignments.solutions.getFirst().getSolution(0).getRosterCards()[0]);
                assertSame(specific, primaryShipIcon(slot));
                assertEquals(assignmentLabelsBefore, components(assignments.pnlAssignments[0], JLabel.class)
                        .stream().map(JLabel::getText).toList());
                assertEquals(0, modelEvents.get());
            });
        }
    }

    /**
     * Verifies Assignment and Event lookup, manual value entry, and the
     * one-to-three-Assignment control all operate from root-supplied GameData on
     * the
     * Swing event thread.
     *
     * @throws Exception if GameData loading or Swing event-thread dispatch fails
     */
    @Test
    void assignmentInteractionsUseTheSuppliedGameDataAndPreserveManualEntry() throws Exception {
        GameData gameData = GameData.load(Path.of("test", "resources", "gamedata"));
        Admiral admiral = new Admiral(gameData);
        AssignmentTemplate assignmentChoice = gameData.assignmentTemplates().iterator().next();
        Event eventChoice = gameData.events().iterator().next();

        AtomicReference<AdmiralPanel> panelReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(
                () -> panelReference.set(
                        new AdmiralPanel(admiral, gameData, tempDir, testArtwork(gameData))));
        AdmiralPanel panel = panelReference.get();
        AssignmentSelectionPanel assignments = child(panel, AssignmentSelectionPanel.class);
        AssignmentPanel firstAssignment = assignments.pnlAssignments[0];
        List<PropertyChangeEvent> assignmentEvents = new ArrayList<>();
        admiral.addPropertyChangeListener(event -> {
            if (Admiral.PROP_ASSIGNMENTS.equals(event.getPropertyName())) {
                assignmentEvents.add(event);
            }
        });

        SwingUtilities.invokeAndWait(() -> {
            selectComboLabel(firstAssignment, assignmentChoice.name());
            assertEquals(1, assignmentEvents.size(),
                    "Selecting a multi-field Assignment must fire exactly one PROP_ASSIGNMENTS event");

            selectComboLabel(firstAssignment, eventChoice.name());
            assertEquals(2, assignmentEvents.size(),
                    "Selecting a multi-field Event must fire exactly one PROP_ASSIGNMENTS event");

            formattedFieldAt(firstAssignment, 1, 3).setValue(77);
            assertEquals(3, assignmentEvents.size(),
                    "A manual field edit must fire exactly one PROP_ASSIGNMENTS event");

            for (AbstractButton button : components(assignments, AbstractButton.class)) {
                Action action = button.getAction();
                if (action != null
                        && DescNumAssignments.equals(action.getValue(Action.SHORT_DESCRIPTION))
                        && "3".equals(action.getValue(Action.NAME))) {
                    button.doClick();
                }
            }
        });

        assertAll(
                () -> assertEquals(77, admiral.getAssignment(0).requiredEng()),
                () -> assertEquals(assignmentChoice.tac(), admiral.getAssignment(0).requiredTac()),
                () -> assertEquals(assignmentChoice.sci(), admiral.getAssignment(0).requiredSci()),
                () -> assertEquals(
                        assignmentChoice.duration(),
                        admiral.getAssignment(0).duration()),
                () -> assertEquals(eventChoice.eng(), admiral.getAssignment(0).eventEng()),
                () -> assertEquals(eventChoice.tac(), admiral.getAssignment(0).eventTac()),
                () -> assertEquals(eventChoice.sci(), admiral.getAssignment(0).eventSci()),
                () -> assertEquals(eventChoice.critRate(), admiral.getAssignment(0).eventCritRate()),
                () -> assertEquals(3, admiral.getAssignmentCount()),
                () -> assertTrue(assignments.pnlAssignments[0].isVisible()),
                () -> assertTrue(assignments.pnlAssignments[1].isVisible()),
                () -> assertTrue(assignments.pnlAssignments[2].isVisible()));
    }

    /**
     * Verifies supplied Event critical rating and the target critical chance reach
     * planning, rendered Solution totals, and edit-driven Ship invalidation.
     *
     * @throws Exception if GameData loading or Swing event-thread dispatch fails
     */
    @Test
    void plannedSolutionDisplaysEventCriticalRatingAndTargetAlongsideShipTotals() throws Exception {
        GameData gameData = GameData.load(Path.of("test", "resources", "gamedata"));
        Ship enterprise = gameData.ships().stream()
                .filter(candidate -> "U.S.S. Enterprise".equals(candidate.getName()))
                .findFirst().orElseThrow();
        Event eventChoice = gameData.events().iterator().next();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(enterprise), RosterState.ACTIVE);
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);
        AssignmentPanel editor = assignments.pnlAssignments[0];

        SwingUtilities.invokeAndWait(() -> {
            formattedFieldAt(editor, 1, 3).setValue(50);
            formattedFieldAt(editor, 1, 4).setValue(40);
            formattedFieldAt(editor, 1, 5).setValue(50);
            selectComboLabel(editor, eventChoice.name());
            child(editor, JSlider.class).setValue(20);
            assertEquals(20, admiral.getAssignment(0).targetCritChance());
            buttonWithDescription(assignments, DescPlanAssignments).doClick();

            // The fixture Ship exactly meets all three requirements; the Event supplies all five CRIT.
            assertTrue(hasLabel(editor, enterprise.getName()));
            for (String statistic : List.of("ENG", "TAC", "SCI")) {
                assertTrue(hasLabel(editor, "<html>" + statistic
                        + ": <font color=\"green\"><b>50</b></font> / <b>50</b></html>"));
            }
            assertTrue(hasLabel(editor,
                    "<html>CRIT: <font color=\"black\"><b>5</b></font> / <b>75</b></html>"));

            formattedFieldAt(editor, 2, 6).setValue(80);
            assertTrue(assignments.solutions.isEmpty());
            assertFalse(hasLabel(editor, enterprise.getName()));
            buttonWithDescription(assignments, DescPlanAssignments).doClick();
            assertTrue(hasLabel(editor, enterprise.getName()));
            assertTrue(hasLabel(editor,
                    "<html>CRIT: <font color=\"green\"><b>80</b></font> / <b>75</b></html>"));
        });
    }

    /**
     * Verifies that planning without a Solution reports the established message
     * through the root-supplied presenter instead of opening an untestable native
     * dialog.
     *
     * @throws Exception if persistence initialization or event-thread dispatch fails
     */
    @Test
    void planningWithoutASolutionUsesTheRootMessageSeam() throws Exception {
        GameData gameData = GameData.builder().build();
        Admiral admiral = new Admiral(gameData);
        RecordingAssignmentMessageDialog messageDialog = new RecordingAssignmentMessageDialog();
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                messageDialog);

        SwingUtilities.invokeAndWait(
                () -> buttonWithDescription(root, DescPlanAssignments).doClick());

        assertEquals(List.of(MsgNoSolution), messageDialog.messages);
    }

    /**
     * Verifies one-to-three-Assignment planning, every navigation shortcut,
     * previous-Solution navigation, invalidation, and the no-deployment message.
     *
     * @throws Exception if persistence initialization or event-thread dispatch fails
     */
    @Test
    void planningContractCoversCountsNavigationInvalidationMessagesAndShortcuts() throws Exception {
        Ship firstShip = ship("Planning Flow One");
        Ship secondShip = ship("Planning Flow Two");
        Ship thirdShip = ship("Planning Flow Three");
        GameData gameData = GameData.builder()
                .ships(List.of(firstShip, secondShip, thirdShip))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(firstShip, secondShip, thirdShip), RosterState.ACTIVE);
        for (int index = 0; index < 3; index++) {
            admiral.setAssignment(index, Assignment.empty().withRequirements(10, 20, 30, 0));
        }
        RecordingAssignmentMessageDialog messageDialog = new RecordingAssignmentMessageDialog();
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                messageDialog);
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);

        SwingUtilities.invokeAndWait(() -> {
            List<AbstractButton> buttons = components(assignments, AbstractButton.class);
            for (int count = 1; count <= 3; count++) {
                int expectedCount = count;
                AbstractButton countButton = buttons.stream()
                        .filter(button -> button.getAction() != null)
                        .filter(button -> DescNumAssignments.equals(
                                button.getAction().getValue(Action.SHORT_DESCRIPTION)))
                        .filter(button -> Integer.toString(expectedCount).equals(
                                button.getAction().getValue(Action.NAME)))
                        .findFirst()
                        .orElseThrow();
                assertEquals(KeyEvent.VK_0 + count, countButton.getAction().getValue(Action.MNEMONIC_KEY));
                countButton.doClick();
                buttonWithDescription(assignments, DescPlanAssignments).doClick();
                assertFalse(assignments.solutions.isEmpty());
                assertEquals(count, assignments.solutions.getFirst().size());
                CompositeSolution displayed = assignments.solutions.getFirst();
                for (int assignmentIndex = 0; assignmentIndex < count; assignmentIndex++) {
                    AssignmentSolution childSolution = displayed.getSolution(assignmentIndex);
                    AssignmentPanel editor = assignments.pnlAssignments[assignmentIndex];
                    assertTrue(hasLabel(editor, Double.toString(childSolution.getScore())));
                    for (RosterCard card : childSolution.getRosterCards()) {
                        if (card != null) {
                            assertTrue(hasLabel(editor, card.getShip().getName()));
                        }
                    }
                }
                if (count == 1) {
                    assertTrue(assignments.solutions.size() > 1);
                    buttonWithDescription(assignments, DescNext).doClick();
                    assertEquals(1, assignments.solutionIndex);
                    buttonWithDescription(assignments, DescPrev).doClick();
                    assertEquals(0, assignments.solutionIndex);
                }
            }

            assertEquals(
                    KeyEvent.VK_P,
                    buttonWithDescription(assignments, DescPlanAssignments)
                            .getAction().getValue(Action.MNEMONIC_KEY));
            assertEquals(
                    KeyEvent.VK_C,
                    buttonWithDescription(assignments, DescClearAssignments)
                            .getAction().getValue(Action.MNEMONIC_KEY));
            assertEquals(
                    KeyEvent.VK_COMMA,
                    buttonWithDescription(assignments, DescPrev)
                            .getAction().getValue(Action.MNEMONIC_KEY));
            assertEquals(
                    KeyEvent.VK_B,
                    buttonWithDescription(assignments, DescBest)
                            .getAction().getValue(Action.MNEMONIC_KEY));
            assertEquals(
                    KeyEvent.VK_PERIOD,
                    buttonWithDescription(assignments, DescNext)
                            .getAction().getValue(Action.MNEMONIC_KEY));
            assertEquals(
                    KeyEvent.VK_D,
                    buttonWithDescription(assignments, DescDeployShips)
                            .getAction().getValue(Action.MNEMONIC_KEY));

            formattedFieldAt(assignments.pnlAssignments[0], 1, 3).setValue(11);
            assertTrue(assignments.solutions.isEmpty());
            assertEquals(-1, assignments.solutionIndex);
            buttonWithDescription(assignments, DescDeployShips).doClick();
        });

        assertEquals(List.of(MsgNoShipsToDeploy), messageDialog.messages);
    }

    /**
     * Verifies workspace-owned clearing resets active Assignments and their
     * presentations while preserving inactive slots and removing Solutions.
     *
     * @throws Exception if persistence initialization or event-thread dispatch fails
     */
    @Test
    void clearAssignmentsResetsOnlyActiveSlotsAndSolutionPresentation() throws Exception {
        Ship firstShip = ship("Clear Flow One");
        Ship secondShip = ship("Clear Flow Two");
        Ship thirdShip = ship("Clear Flow Three");
        GameData gameData = GameData.builder()
                .ships(List.of(firstShip, secondShip, thirdShip))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(firstShip, secondShip, thirdShip), RosterState.ACTIVE);
        admiral.setAssignmentCount(2);
        Assignment active = new Assignment(10, 20, 30, 1, 2, 3, 4, 20, 60);
        Assignment inactive = new Assignment(71, 72, 73, 7, 8, 9, 10, 30, 120);
        admiral.setAssignment(0, active);
        admiral.setAssignment(1, active);
        admiral.setAssignment(2, inactive);
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);
        Assignment cleared = Assignment.empty();
        List<PropertyChangeEvent> assignmentEvents = new ArrayList<>();
        admiral.addPropertyChangeListener(event -> {
            if (Admiral.PROP_ASSIGNMENTS.equals(event.getPropertyName())) {
                assignmentEvents.add(event);
            }
        });

        SwingUtilities.invokeAndWait(() -> {
            buttonWithDescription(assignments, DescPlanAssignments).doClick();
            assertFalse(assignments.solutions.isEmpty());

            buttonWithDescription(assignments, DescClearAssignments).doClick();

            assertAll(
                    () -> assertEquals(1, assignmentEvents.size(),
                            "Clearing active Assignments must fire exactly one PROP_ASSIGNMENTS event"),
                    () -> assertEquals(List.of(active, active, inactive), assignmentEvents.getFirst().getOldValue()),
                    () -> assertEquals(List.of(cleared, cleared, inactive), assignmentEvents.getFirst().getNewValue()),
                    () -> assertEquals(cleared, admiral.getAssignment(0)),
                    () -> assertEquals(cleared, admiral.getAssignment(1)),
                    () -> assertEquals(inactive, admiral.getAssignment(2)),
                    () -> assertTrue(assignments.solutions.isEmpty()),
                    () -> assertEquals(-1, assignments.solutionIndex),
                    () -> assertEquals(0, ((Number) formattedFieldAt(
                            assignments.pnlAssignments[0], 1, 3).getValue()).intValue()),
                    () -> assertEquals(0, ((Number) formattedFieldAt(
                            assignments.pnlAssignments[1], 1, 3).getValue()).intValue()),
                    () -> assertEquals(71, ((Number) formattedFieldAt(
                            assignments.pnlAssignments[2], 1, 3).getValue()).intValue()),
                    () -> assertFalse(hasLabel(assignments.pnlAssignments[0], firstShip.getName())),
                    () -> assertFalse(hasLabel(assignments.pnlAssignments[1], secondShip.getName())));

            buttonWithDescription(assignments, DescClearAssignments).doClick();
            assertEquals(1, assignmentEvents.size(),
                    "Clearing already-empty active Assignments must not fire PROP_ASSIGNMENTS");
        });
    }

    /**
     * Verifies Clear Assignments resets active slots' Assignment Template and Event
     * combo boxes back to their placeholders while preserving inactive slots' combo
     * selections and stats with exactly one {@code PROP_ASSIGNMENTS} event.
     *
     * @throws Exception if workspace construction or Swing event-thread dispatch fails
     */
    @Test
    void clearAssignmentsResetsActiveComboBoxesWhilePreservingInactiveSlotsWithOneEvent() throws Exception {
        AssignmentTemplate activeTemplate = new AssignmentTemplate(
                "Active Recon Template", Rarity.Rare, 45, 40, 65, 2, 30);
        AssignmentTemplate inactiveTemplate = new AssignmentTemplate(
                "Inactive Patrol Template", Rarity.VeryRare, 71, 72, 73, 1, 15);
        Event activeEvent = new Event("Active Ion Storm", -10, 15, -5, 10, EventReward.DilithiumS);
        Event inactiveEvent = new Event("Inactive Ambush", 0, 75, 0, 100, EventReward.EcL);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(activeTemplate, inactiveTemplate))
                .events(List.of(activeEvent, inactiveEvent))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.setAssignmentCount(3);
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);
        List<PropertyChangeEvent> assignmentEvents = new ArrayList<>();

        SwingUtilities.invokeAndWait(() -> {
            selectComboLabel(assignments.pnlAssignments[0], activeTemplate.name());
            selectComboLabel(assignments.pnlAssignments[0], activeEvent.name());
            selectComboLabel(assignments.pnlAssignments[1], activeTemplate.name());
            selectComboLabel(assignments.pnlAssignments[1], activeEvent.name());
            selectComboLabel(assignments.pnlAssignments[2], inactiveTemplate.name());
            selectComboLabel(assignments.pnlAssignments[2], inactiveEvent.name());
            // Hide slot 2 so slots 0 and 1 are active while slot 2 stays inactive with its selections.
            admiral.setAssignmentCount(2);

            Assignment expectedInactive = new Assignment(71, 72, 73, 0, 75, 0, 100, 0, 75);
            assertEquals(expectedInactive, admiral.getAssignment(2));

            admiral.addPropertyChangeListener(event -> {
                if (Admiral.PROP_ASSIGNMENTS.equals(event.getPropertyName())) {
                    assignmentEvents.add(event);
                }
            });

            buttonWithDescription(assignments, DescClearAssignments).doClick();

            List<JComboBox> slot0Combos = components(assignments.pnlAssignments[0], JComboBox.class);
            List<JComboBox> slot1Combos = components(assignments.pnlAssignments[1], JComboBox.class);
            List<JComboBox> slot2Combos = components(assignments.pnlAssignments[2], JComboBox.class);
            assertAll(
                    () -> assertEquals(1, assignmentEvents.size(),
                            "Clearing active Assignments must emit exactly one PROP_ASSIGNMENTS event"),
                    () -> assertEquals(Assignment.empty(), admiral.getAssignment(0)),
                    () -> assertEquals(Assignment.empty(), admiral.getAssignment(1)),
                    () -> assertEquals(expectedInactive, admiral.getAssignment(2)),
                    () -> assertEquals("~~ Select Assignment ~~", slot0Combos.getFirst().getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", comboEditorText(slot0Combos.getFirst())),
                    () -> assertEquals("~~ Select Event ~~", slot0Combos.get(1).getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", comboEditorText(slot0Combos.get(1))),
                    () -> assertEquals("~~ Select Assignment ~~", slot1Combos.getFirst().getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", comboEditorText(slot1Combos.getFirst())),
                    () -> assertEquals("~~ Select Event ~~", slot1Combos.get(1).getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", comboEditorText(slot1Combos.get(1))),
                    () -> assertEquals(inactiveTemplate.name(), slot2Combos.getFirst().getSelectedItem().toString()),
                    () -> assertEquals(inactiveTemplate.name(), comboEditorText(slot2Combos.getFirst())),
                    () -> assertEquals(inactiveEvent.name(), slot2Combos.get(1).getSelectedItem().toString()),
                    () -> assertEquals(inactiveEvent.name(), comboEditorText(slot2Combos.get(1))),
                    () -> assertEquals(71, ((Number) formattedFieldAt(
                            assignments.pnlAssignments[2], 1, 3).getValue()).intValue()),
                    () -> assertEquals(100, ((Number) formattedFieldAt(
                            assignments.pnlAssignments[2], 2, 6).getValue()).intValue()));
        });
    }

    /**
     * Verifies the root supplies GameData and the resolved data directory to the
     * Roster controls, whose text-transfer operations preserve canonical names
     * and the established success, no-op, and failure meanings.
     *
     * @throws Exception if file setup or Swing event-thread dispatch fails
     */
    @Test
    void rosterImportExportUsesSuppliedDependenciesAndPreservesOutcomes() throws Exception {
        Ship exportedActive = ship("Exported Active Ship");
        Ship exportedMaintenance = ship("Exported Maintenance Ship");
        Ship canonicalImport = ship("Canonical Imported Ship");
        Ship oneTimeOnly = ship("One-Time Only Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(exportedActive, exportedMaintenance, canonicalImport, oneTimeOnly))
                .renamedShips(Map.of("Former Imported Ship", canonicalImport.getName()))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.setName("File Test Admiral");
        admiral.addReusableShips(List.of(exportedActive), RosterState.ACTIVE);
        admiral.addReusableShips(List.of(exportedMaintenance), RosterState.MAINTENANCE);
        admiral.adjustOneTimeShipQuantity(oneTimeOnly, 1);
        Path defaultRosterFile = tempDir.resolve(admiral.getName() + ".txt");
        Path rosterSubdirectory = Files.createDirectory(tempDir.resolve("nested-rosters"));
        File uppercaseTextFile = tempDir.resolve("EXPORTED.TXT").toFile();
        File xmlFile = tempDir.resolve("admirals.xml").toFile();
        File extensionlessFile = tempDir.resolve("roster").toFile();
        Path exportedFile = tempDir.resolve("exported.txt");
        Path noImportFile = tempDir.resolve("unknown.txt");
        Path missingFile = tempDir.resolve("missing.txt");
        Path unwritableExport = tempDir.resolve("missing-directory").resolve("exported.txt");
        Files.write(defaultRosterFile, List.of(
                "cAnOnIcAl ImPoRtEd ShIp",
                "Former Imported Ship",
                "Unknown Ship"));
        Files.write(noImportFile, List.of("Unknown Ship"));
        RecordingRosterFileDialog fileDialog = new RecordingRosterFileDialog(List.of(
                exportedFile.toFile(),
                unwritableExport.toFile(),
                defaultRosterFile.toFile(),
                noImportFile.toFile(),
                missingFile.toFile()));

        AtomicReference<AdmiralPanel> panelReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> panelReference.set(
                new AdmiralPanel(
                        admiral,
                        gameData,
                        tempDir,
                        testArtwork(gameData),
                        fileDialog)));
        AdmiralPanel panel = panelReference.get();

        SwingUtilities.invokeAndWait(() -> {
            AbstractButton exportButton = buttonWithDescription(panel, DescExportShips);
            AbstractButton importButton = buttonWithDescription(panel, DescImportShips);

            assertAll(
                    () -> assertEquals(LabelExportShips, exportButton.getText()),
                    () -> assertSame(Images.ICON_EXPORT, exportButton.getIcon()),
                    () -> assertEquals(0, exportButton.getMnemonic()),
                    () -> assertNull(exportButton.getAction().getValue(Action.MNEMONIC_KEY)),
                    () -> assertEquals(LabelImportShips, importButton.getText()),
                    () -> assertSame(Images.ICON_IMPORT, importButton.getIcon()),
                    () -> assertEquals(0, importButton.getMnemonic()),
                    () -> assertNull(importButton.getAction().getValue(Action.MNEMONIC_KEY)));

            exportButton.doClick();
            exportButton.doClick();
            importButton.doClick();
            importButton.doClick();
            importButton.doClick();
        });

        assertAll(
                () -> assertEquals(5, fileDialog.choosers.size()),
                () -> assertEquals(
                        List.of(
                                TitleExportShips,
                                TitleExportShips,
                                TitleImportShips,
                                TitleImportShips,
                                TitleImportShips),
                        fileDialog.choosers.stream().map(JFileChooser::getDialogTitle).toList()),
                () -> assertEquals(
                        List.of(
                                JFileChooser.SAVE_DIALOG,
                                JFileChooser.SAVE_DIALOG,
                                JFileChooser.OPEN_DIALOG,
                                JFileChooser.OPEN_DIALOG,
                                JFileChooser.OPEN_DIALOG),
                        fileDialog.choosers.stream().map(JFileChooser::getDialogType).toList()),
                () -> assertTrue(fileDialog.choosers.stream()
                        .allMatch(chooser -> tempDir.toFile().equals(chooser.getCurrentDirectory()))),
                () -> assertTrue(fileDialog.choosers.stream()
                        .allMatch(chooser -> defaultRosterFile.toFile().equals(chooser.getSelectedFile()))),
                () -> assertAll(fileDialog.choosers.stream().map(chooser -> () -> {
                    FileNameExtensionFilter filter = assertInstanceOf(
                            FileNameExtensionFilter.class,
                            chooser.getFileFilter());
                    assertAll(
                            () -> assertEquals("Text files", filter.getDescription()),
                            () -> assertArrayEquals(new String[]{"txt"}, filter.getExtensions()),
                            () -> assertTrue(chooser.isAcceptAllFileFilterUsed()),
                            () -> assertTrue(List.of(chooser.getChoosableFileFilters())
                                    .contains(chooser.getAcceptAllFileFilter())),
                            () -> assertTrue(filter.accept(rosterSubdirectory.toFile())),
                            () -> assertTrue(filter.accept(defaultRosterFile.toFile())),
                            () -> assertTrue(filter.accept(uppercaseTextFile)),
                            () -> assertFalse(filter.accept(xmlFile)),
                            () -> assertFalse(filter.accept(extensionlessFile)));
                })),
                () -> assertEquals(
                        List.of(
                                LabelExportShips,
                                LabelExportShips,
                                LabelImportShips,
                                LabelImportShips,
                                LabelImportShips),
                        fileDialog.approveLabels),
                () -> assertEquals(
                        List.of(
                                JOptionPane.INFORMATION_MESSAGE,
                                JOptionPane.ERROR_MESSAGE,
                                JOptionPane.INFORMATION_MESSAGE,
                                JOptionPane.INFORMATION_MESSAGE,
                                JOptionPane.ERROR_MESSAGE),
                        fileDialog.outcomes.stream()
                                .map(AdmiralWorkspaceDialogs.RosterFileOutcome::messageType)
                                .toList()),
                () -> assertEquals(
                        List.of(exportedActive.getName(), exportedMaintenance.getName()),
                        Files.readAllLines(exportedFile)),
                () -> assertSame(
                        canonicalImport,
                        admiral.getRoster().getActiveCards().stream()
                                .filter(card -> card.getShip().getName().equals(canonicalImport.getName()))
                                .findFirst()
                                .orElseThrow()
                                .getShip()),
                () -> assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(canonicalImport)),
                () -> assertFalse(Files.exists(tempDir.resolve("admirals.xml"))),
                () -> assertEquals(
                        new AdmiralWorkspaceDialogs.RosterFileOutcome(
                                AdmiralWorkspaceDialogs.RosterFileOutcome.Type.SUCCESS,
                                String.format(MsgExportSuccessful, exportedFile.getFileName()),
                                TitleExportShips),
                        fileDialog.outcomes.getFirst()),
                () -> assertEquals(
                        new AdmiralWorkspaceDialogs.RosterFileOutcome(
                                AdmiralWorkspaceDialogs.RosterFileOutcome.Type.FAILURE,
                                String.format(MsgExportFailed, unwritableExport.getFileName()),
                                TitleExportShips),
                        fileDialog.outcomes.get(1)),
                () -> assertEquals(
                        new AdmiralWorkspaceDialogs.RosterFileOutcome(
                                AdmiralWorkspaceDialogs.RosterFileOutcome.Type.SUCCESS,
                                String.format(MsgImportSuccessful, 2, defaultRosterFile.getFileName()),
                                TitleImportShips),
                        fileDialog.outcomes.get(2)),
                () -> assertEquals(
                        new AdmiralWorkspaceDialogs.RosterFileOutcome(
                                AdmiralWorkspaceDialogs.RosterFileOutcome.Type.NO_OP,
                                String.format(MsgNoImport, noImportFile.getFileName()),
                                TitleImportShips),
                        fileDialog.outcomes.get(3)),
                () -> assertEquals(
                        new AdmiralWorkspaceDialogs.RosterFileOutcome(
                                AdmiralWorkspaceDialogs.RosterFileOutcome.Type.FAILURE,
                                String.format(MsgImportFailed, missingFile.getFileName()),
                                TitleImportShips),
                        fileDialog.outcomes.get(4)));
    }

    /**
     * Verifies all three Roster lists retain their established wheel, unit, and
     * tracked block scrolling behavior through the production root.
     *
     * @throws Exception if persistence initialization or Swing event-thread
     *                   dispatch fails
     */
    @Test
    void rosterListsPreserveEstablishedScrollingIncrements() throws Exception {
        Ship activeShip = ship("Scrolling Active Ship");
        Ship maintenanceShip = ship("Scrolling Maintenance Ship");
        Ship oneTimeShip = ship("Scrolling One-Time Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(activeShip, maintenanceShip, oneTimeShip))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
        admiral.addReusableShips(List.of(maintenanceShip), RosterState.MAINTENANCE);
        admiral.adjustOneTimeShipQuantity(oneTimeShip, 1);

        AtomicReference<AdmiralPanel> panelReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> panelReference.set(
                new AdmiralPanel(admiral, gameData, tempDir, testArtwork(gameData))));
        AdmiralPanel panel = panelReference.get();
        ShipRosterPanel rosterPanel = child(panel, ShipRosterPanel.class);
        OneTimeShipPanel oneTimePanel = child(panel, OneTimeShipPanel.class);

        SwingUtilities.invokeAndWait(() -> {
            JScrollPane activePane = (JScrollPane) SwingUtilities.getAncestorOfClass(
                    JScrollPane.class,
                    rosterList(rosterPanel, 0));
            JScrollPane maintenancePane = (JScrollPane) SwingUtilities.getAncestorOfClass(
                    JScrollPane.class,
                    rosterList(rosterPanel, 1));
            JScrollPane oneTimePane = (JScrollPane) SwingUtilities.getAncestorOfClass(
                    JScrollPane.class,
                    rosterList(oneTimePanel, 0));
            JScrollBar activeBar = activePane.getVerticalScrollBar();
            JScrollBar maintenanceBar = maintenancePane.getVerticalScrollBar();
            JScrollBar oneTimeBar = oneTimePane.getVerticalScrollBar();

            assertAll(
                    () -> assertTrue(activePane.isWheelScrollingEnabled()),
                    () -> assertTrue(maintenancePane.isWheelScrollingEnabled()),
                    () -> assertTrue(oneTimePane.isWheelScrollingEnabled()),
                    () -> assertEquals(76, activeBar.getUnitIncrement()),
                    () -> assertEquals(76, activeBar.getUnitIncrement(1)),
                    () -> assertEquals(76, maintenanceBar.getUnitIncrement()),
                    () -> assertEquals(76, maintenanceBar.getUnitIncrement(1)),
                    // One-Time wheel movement remains row-derived rather than forcing 76.
                    () -> assertEquals(1, oneTimeBar.getUnitIncrement()));

            for (JScrollBar scrollBar : List.of(activeBar, maintenanceBar, oneTimeBar)) {
                scrollBar.setBlockIncrement(13);
                AdjustmentEvent unitEvent = new AdjustmentEvent(
                        scrollBar,
                        AdjustmentEvent.ADJUSTMENT_VALUE_CHANGED,
                        AdjustmentEvent.UNIT_INCREMENT,
                        scrollBar.getValue());
                for (AdjustmentListener listener : scrollBar.getAdjustmentListeners()) {
                    listener.adjustmentValueChanged(unitEvent);
                }
                assertEquals(13, scrollBar.getBlockIncrement());

                AdjustmentEvent trackEvent = new AdjustmentEvent(
                        scrollBar,
                        AdjustmentEvent.ADJUSTMENT_VALUE_CHANGED,
                        AdjustmentEvent.TRACK,
                        scrollBar.getValue());
                for (AdjustmentListener listener : scrollBar.getAdjustmentListeners()) {
                    listener.adjustmentValueChanged(trackEvent);
                }
                assertEquals(76, scrollBar.getBlockIncrement());
                assertEquals(76, scrollBar.getBlockIncrement(1));
            }
        });
    }

    /**
     * Verifies the componentized Swing flow solves through Admiral, displays exact
     * card identity, navigates
     * Solutions, deploys the selected One-Time Ship card, and reports a stale retry
     * without mutating the Roster.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void componentizedFlowSolvesNavigatesAndDeploysTheExactDisplayedRosterCard() throws Exception {
        Ship sharedShip = ship("Componentized Shared Ship");
        GameData gameData = GameData.builder().ships(List.of(sharedShip)).build();
        ShipArtwork artwork = testArtwork(gameData);
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(sharedShip), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(sharedShip, 1);
        admiral.setPrioritizeActive(false);
        admiral.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));
        double expectedBestScore = admiral.solveAssignments().getFirst().getScore();

        RecordingAssignmentMessageDialog messageDialog = new RecordingAssignmentMessageDialog();
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                artwork,
                messageDialog);
        AssignmentSelectionPanel panel = child(root, AssignmentSelectionPanel.class);

        SwingUtilities.invokeAndWait(() -> buttonWithDescription(panel, DescPlanAssignments).doClick());
        assertTrue(panel.solutions.size() > 1);
        assertEquals(expectedBestScore, panel.solutions.getFirst().getScore());
        RosterCard selectedCard = panel.solutions.getFirst().getRosterCards().getFirst();
        assertEquals(RosterCardKind.ONE_TIME, selectedCard.getKind());
        assertSame(sharedShip, selectedCard.getShip());
        assertTrue(hasLabel(panel.pnlAssignments[0], "(1x) Componentized Shared Ship"));

        SwingUtilities.invokeAndWait(() -> buttonWithDescription(panel, DescNext).doClick());
        assertEquals(1, panel.solutionIndex);
        SwingUtilities.invokeAndWait(() -> buttonWithDescription(panel, DescBest).doClick());
        assertEquals(0, panel.solutionIndex);
        assertTrue(hasLabel(panel.pnlAssignments[0], "(1x) Componentized Shared Ship"));

        SwingUtilities.invokeAndWait(() -> buttonWithDescription(panel, DescDeployShips).doClick());
        assertEquals(0, admiral.getRoster().getOneTimeQuantity(sharedShip));
        assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(sharedShip));
        assertEquals(1, admiral.getUsageCounts().get(sharedShip.getName()));
        assertTrue(messageDialog.messages.getFirst().toString().contains("One-time ship(s) assigned"));

        RosterView afterDeployment = admiral.getRoster();
        SwingUtilities.invokeAndWait(() -> buttonWithDescription(panel, DescDeployShips).doClick());
        assertSame(afterDeployment, admiral.getRoster());
        assertEquals(1, admiral.getUsageCounts().get(sharedShip.getName()));
        assertTrue(messageDialog.messages.get(1).toString().contains("Please plan again"));
    }

    /**
     * Verifies passive Active, Maintenance, One-Time, and Starship Trait lists
     * retain canonical ordering, exact card identities, and the established trait
     * scrolling layout.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void passiveShipPresentationsRetainOrderingIdentityAndTraitScrolling() throws Exception {
        Ship alpha = new Ship(
                ShipFaction.Federation,
                Tier.Tier1,
                Rarity.Common,
                Role.Eng,
                "Alpha",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Alpha Trait"));
        Ship beta = new Ship(
                ShipFaction.Federation,
                Tier.Tier2,
                Rarity.Uncommon,
                Role.Sci,
                "Beta",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Beta Trait"));
        Ship gamma = new Ship(
                ShipFaction.Federation,
                Tier.Tier3,
                Rarity.Rare,
                Role.Tac,
                "Gamma",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Gamma Trait"));
        Ship delta = new Ship(
                ShipFaction.Federation,
                Tier.Tier4,
                Rarity.VeryRare,
                Role.Eng,
                "Delta",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Delta Trait"));
        GameData gameData = GameData.builder().ships(List.of(delta, beta, gamma, alpha)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(beta, alpha), RosterState.ACTIVE);
        admiral.addReusableShips(List.of(delta, gamma), RosterState.MAINTENANCE);
        admiral.adjustOneTimeShipQuantity(beta, 1);
        admiral.adjustOneTimeShipQuantity(alpha, 1);
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> rootReference.set(
                new AdmiralPanel(admiral, gameData, tempDir, testArtwork(gameData))));
        AdmiralPanel root = rootReference.get();
        ShipRosterPanel roster = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTime = child(root, OneTimeShipPanel.class);
        StarshipTraitsPanel traits = child(root, StarshipTraitsPanel.class);

        assertAll(
                () -> assertSame(alpha, rosterList(roster, 0).getModel().getElementAt(0).getShip()),
                () -> assertSame(beta, rosterList(roster, 0).getModel().getElementAt(1).getShip()),
                () -> assertSame(gamma, rosterList(roster, 1).getModel().getElementAt(0).getShip()),
                () -> assertSame(delta, rosterList(roster, 1).getModel().getElementAt(1).getShip()),
                () -> assertSame(alpha, rosterList(oneTime, 0).getModel().getElementAt(0).getShip()),
                () -> assertSame(beta, rosterList(oneTime, 0).getModel().getElementAt(1).getShip()),
                () -> assertSame(alpha, rosterList(traits, 0).getModel().getElementAt(0).getShip()),
                () -> assertSame(beta, rosterList(traits, 0).getModel().getElementAt(1).getShip()),
                () -> assertSame(gamma, rosterList(traits, 0).getModel().getElementAt(2).getShip()),
                () -> assertSame(delta, rosterList(traits, 0).getModel().getElementAt(3).getShip()));

        JScrollPane traitPane = (JScrollPane) SwingUtilities.getAncestorOfClass(
                JScrollPane.class,
                rosterList(traits, 0));
        assertAll(
                () -> assertTrue(traitPane.isWheelScrollingEnabled()),
                () -> assertEquals(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER,
                        traitPane.getHorizontalScrollBarPolicy()),
                () -> assertEquals(JList.VERTICAL, rosterList(traits, 0).getLayoutOrientation()),
                () -> assertNotNull(rosterList(traits, 0).getCellRenderer()));
    }

    /**
     * Verifies double-click activation on each reusable Roster list moves the
     * exact visible card rather than whichever card previously occupied its index.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void rosterDoubleClickActivationUsesTheExactVisibleCard() throws Exception {
        Ship alpha = ship("Alpha Double Click");
        Ship beta = ship("Beta Double Click");
        GameData gameData = GameData.builder().ships(List.of(beta, alpha)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(beta, alpha), RosterState.ACTIVE);
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> rootReference.set(
                new AdmiralPanel(admiral, gameData, tempDir, testArtwork(gameData))));
        AdmiralPanel root = rootReference.get();
        ShipRosterPanel roster = child(root, ShipRosterPanel.class);

        SwingUtilities.invokeAndWait(() -> doubleClick(rosterList(roster, 0), 1));
        assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(alpha));
        assertEquals(RosterState.MAINTENANCE, admiral.getRoster().getReusableState(beta));

        SwingUtilities.invokeAndWait(() -> doubleClick(rosterList(roster, 1), 0));
        assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(alpha));
        assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(beta));
    }

    /**
     * Keeps selection attached to the selected card when a Roster refresh inserts
     * a card before it, then moves only that selected card through the root action.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void rosterSelectionSurvivesRefreshAndMovesTheExactSelectedCard() throws Exception {
        Ship alpha = ship("Alpha Refresh");
        Ship beta = ship("Beta Refresh");
        GameData gameData = GameData.builder().ships(List.of(beta, alpha)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(beta), RosterState.ACTIVE);
        RosterCard selectedCard = admiral.getRoster().getActiveCards().getFirst();
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> rootReference.set(
                new AdmiralPanel(admiral, gameData, tempDir, testArtwork(gameData))));
        AdmiralPanel root = rootReference.get();
        ShipRosterPanel roster = child(root, ShipRosterPanel.class);

        SwingUtilities.invokeAndWait(() -> {
            selectShip(rosterList(roster, 0), beta);
            admiral.addReusableShips(List.of(alpha), RosterState.ACTIVE);
            assertSame(selectedCard, rosterList(roster, 0).getSelectedValue());
            buttonWithDescription(roster, DescActiveToMaintenance).doClick();
            assertTrue(rosterList(roster, 0).isSelectionEmpty());
        });
        assertEquals(RosterState.ACTIVE, admiral.getRoster().getReusableState(alpha));
        assertEquals(RosterState.MAINTENANCE, admiral.getRoster().getReusableState(beta));
    }

    /**
     * Ignores double-clicks below the final visible card and in an empty Roster
     * list instead of moving a nearby card or resolving an invalid index.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void rosterBlankAreaDoubleClickDoesNotMoveCards() throws Exception {
        Ship alpha = ship("Alpha Blank Click");
        GameData gameData = GameData.builder().ships(List.of(alpha)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(alpha), RosterState.ACTIVE);
        RosterView beforeClick = admiral.getRoster();
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> rootReference.set(
                new AdmiralPanel(admiral, gameData, tempDir, testArtwork(gameData))));
        AdmiralPanel root = rootReference.get();
        ShipRosterPanel roster = child(root, ShipRosterPanel.class);

        SwingUtilities.invokeAndWait(() -> {
            doubleClick(rosterList(roster, 0), 2);
            assertSame(beforeClick, admiral.getRoster());
            doubleClick(rosterList(roster, 1), 0);
            assertSame(beforeClick, admiral.getRoster());
        });
    }

    /**
     * Verifies the NORTH Admiral header lays out all six identity controls across
     * six explicit GridBag columns in row zero with non-zero spacing insets,
     * including the Ship-priority label and combo box.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void headerPanelPlacesAllSixControlsInDistinctColumnsWithConfiguredInsets() throws Exception {
        GameData gameData = GameData.builder().build();
        Admiral admiral = new Admiral(gameData);
        AtomicReference<AdmiralPanel> rootReference = new AtomicReference<AdmiralPanel>();
        SwingUtilities.invokeAndWait(() -> rootReference.set(
                new AdmiralPanel(admiral, gameData, tempDir, testArtwork(gameData))));
        AdmiralPanel root = rootReference.get();

        SwingUtilities.invokeAndWait(() -> {
            BorderLayout rootLayout = assertInstanceOf(BorderLayout.class, root.getLayout());
            JPanel header = assertInstanceOf(JPanel.class, rootLayout.getLayoutComponent(BorderLayout.NORTH));
            GridBagLayout headerLayout = assertInstanceOf(GridBagLayout.class, header.getLayout());
            Component[] headerComponents = header.getComponents();

            assertAll(
                    () -> assertEquals(6, headerLayout.columnWidths.length),
                    () -> assertEquals(6, headerLayout.columnWeights.length),
                    () -> assertEquals(6, headerComponents.length));

            JLabel lblName = assertInstanceOf(JLabel.class, headerComponents[0]);
            JTextField txtName = assertInstanceOf(JTextField.class, headerComponents[1]);
            JLabel lblFaction = assertInstanceOf(JLabel.class, headerComponents[2]);
            JComboBox<?> cbxFaction = assertInstanceOf(JComboBox.class, headerComponents[3]);
            JLabel lblShipPriority = assertInstanceOf(JLabel.class, headerComponents[4]);
            JComboBox<?> cbxShipPriority = assertInstanceOf(JComboBox.class, headerComponents[5]);

            assertAll(
                    () -> assertEquals(LabelName, lblName.getText()),
                    () -> assertSame(root.txtName, txtName),
                    () -> assertEquals(LabelFaction, lblFaction.getText()),
                    () -> assertSame(root.cbxFaction, cbxFaction),
                    () -> assertEquals(LabelShipPriority, lblShipPriority.getText()),
                    () -> assertSame(root.cbxShipPriority, cbxShipPriority));

            for (int column = 0; column < headerComponents.length; column++) {
                Component component = headerComponents[column];
                GridBagConstraints constraints = headerLayout.getConstraints(component);
                int expectedColumn = column;
                assertAll(
                        () -> assertEquals(expectedColumn, constraints.gridx),
                        () -> assertEquals(0, constraints.gridy),
                        () -> assertTrue(constraints.insets.top > 0),
                        () -> assertTrue(constraints.insets.bottom > 0),
                        () -> assertTrue(constraints.insets.right > 0));
            }

            assertAll(
                    () -> assertEquals(new Insets(5, 5, 5, 5), headerLayout.getConstraints(lblName).insets),
                    () -> assertEquals(new Insets(5, 0, 5, 5), headerLayout.getConstraints(txtName).insets),
                    () -> assertEquals(new Insets(5, 5, 5, 5), headerLayout.getConstraints(lblFaction).insets),
                    () -> assertEquals(new Insets(5, 5, 5, 5), headerLayout.getConstraints(cbxFaction).insets),
                    () -> assertEquals(new Insets(5, 5, 5, 5), headerLayout.getConstraints(lblShipPriority).insets),
                    () -> assertEquals(new Insets(5, 5, 5, 5), headerLayout.getConstraints(cbxShipPriority).insets));
        });
    }

    /**
     * Verifies the production Swing modal-dialog factory rejects a null Ship
     * Artwork dependency.
     */
    @Test
    void swingWorkspaceDialogsRequireShipArtwork() {
        assertThrows(NullPointerException.class, () -> AdmiralWorkspaceDialogs.swing(null));
    }

    /**
     * Verifies initial empty-Roster projection formats all zero-count HTML headers
     * and subsequent Roster mutations re-project only the affected Ship Filter
     * slices while preserving exact post-commit card identities.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void rosterEditsReprojectOnlyAffectedShipFilterSlicesAndFormatInitialEmptyLabels() throws Exception {
        Ship activeTraitShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                "Slice Active Trait Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Slice Active Trait"));
        Ship extraActiveShip = ship("Slice Extra Active Ship");
        Ship maintenanceShip = ship("Slice Maintenance Ship");
        Ship oneTimeShip = ship("Slice One-Time Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(activeTraitShip, extraActiveShip, maintenanceShip, oneTimeShip))
                .build();
        Admiral admiral = new Admiral(gameData);
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        ShipRosterPanel rosterPanel = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTimePanel = child(root, OneTimeShipPanel.class);
        StarshipTraitsPanel traitsPanel = child(root, StarshipTraitsPanel.class);

        AtomicInteger activeEvents = new AtomicInteger();
        AtomicInteger maintenanceEvents = new AtomicInteger();
        AtomicInteger oneTimeEvents = new AtomicInteger();
        AtomicInteger traitsEvents = new AtomicInteger();

        SwingUtilities.invokeAndWait(() -> {
            assertAll(
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlActiveShips, 0))),
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlMaintenanceShips, 0))),
                    () -> assertTrue(hasLabel(oneTimePanel, String.format(HtmlOneTimeShips, 0))));

            rosterList(rosterPanel, 0).getModel().addListDataListener(countingModelListener(activeEvents));
            rosterList(rosterPanel, 1).getModel().addListDataListener(countingModelListener(maintenanceEvents));
            rosterList(oneTimePanel, 0).getModel().addListDataListener(countingModelListener(oneTimeEvents));
            rosterList(traitsPanel, 0).getModel().addListDataListener(countingModelListener(traitsEvents));

            // One-Time Ship edits update only OneTimeShipPanel.
            admiral.adjustOneTimeShipQuantity(oneTimeShip, 2);
            RosterView afterOneTimeAdd = admiral.getRoster();
            assertAll(
                    () -> assertEquals(0, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(1, oneTimeEvents.get()),
                    () -> assertEquals(0, traitsEvents.get()),
                    () -> assertTrue(hasLabel(oneTimePanel, String.format(HtmlOneTimeShips, 2))),
                    () -> assertSame(afterOneTimeAdd, rosterPanel.rosterView),
                    () -> assertSame(afterOneTimeAdd, oneTimePanel.rosterView),
                    () -> assertSame(afterOneTimeAdd, traitsPanel.rosterView));

            admiral.adjustOneTimeShipQuantity(oneTimeShip, -1);
            assertAll(
                    () -> assertEquals(0, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(2, oneTimeEvents.get()),
                    () -> assertEquals(0, traitsEvents.get()),
                    () -> assertTrue(hasLabel(oneTimePanel, String.format(HtmlOneTimeShips, 1))));

            // Active-only additions and removals update only Active and Starship Traits.
            admiral.addReusableShips(List.of(activeTraitShip), RosterState.ACTIVE);
            assertAll(
                    () -> assertEquals(1, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(2, oneTimeEvents.get()),
                    () -> assertEquals(1, traitsEvents.get()),
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlActiveShips, 1))),
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlMaintenanceShips, 0))));

            admiral.addReusableShips(List.of(extraActiveShip), RosterState.ACTIVE);
            RosterCard extraCard = admiral.getRoster().getActiveCards().stream()
                    .filter(card -> card.getShip() == extraActiveShip)
                    .findFirst()
                    .orElseThrow();
            admiral.removeReusableCards(List.of(extraCard));
            assertAll(
                    () -> assertEquals(3, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(2, oneTimeEvents.get()),
                    () -> assertEquals(3, traitsEvents.get()),
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlActiveShips, 1))));

            // Maintenance-only add updates only Maintenance and Starship Traits.
            admiral.addReusableShips(List.of(maintenanceShip), RosterState.MAINTENANCE);
            assertAll(
                    () -> assertEquals(3, activeEvents.get()),
                    () -> assertEquals(1, maintenanceEvents.get()),
                    () -> assertEquals(2, oneTimeEvents.get()),
                    () -> assertEquals(4, traitsEvents.get()),
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlMaintenanceShips, 1))));

            // Active-to-Maintenance move updates Active, Maintenance, and Starship Traits with
            // exact new card identities while leaving One-Time Ships untouched.
            RosterCard activeTraitCard = admiral.getRoster().getActiveCards().getFirst();
            admiral.moveReusableCards(List.of(activeTraitCard), RosterState.MAINTENANCE);
            RosterView afterMove = admiral.getRoster();
            RosterCard movedTraitCard = afterMove.getMaintenanceCards().stream()
                    .filter(card -> card.getShip() == activeTraitShip)
                    .findFirst()
                    .orElseThrow();
            assertAll(
                    () -> assertEquals(4, activeEvents.get()),
                    () -> assertEquals(2, maintenanceEvents.get()),
                    () -> assertEquals(2, oneTimeEvents.get()),
                    () -> assertEquals(5, traitsEvents.get()),
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlActiveShips, 0))),
                    () -> assertTrue(hasLabel(rosterPanel, String.format(HtmlMaintenanceShips, 2))),
                    () -> assertEquals(0, rosterList(rosterPanel, 0).getModel().getSize()),
                    () -> assertNotSame(activeTraitCard, movedTraitCard),
                    () -> assertSame(movedTraitCard, rosterList(rosterPanel, 1).getModel().getElementAt(0)),
                    () -> assertSame(movedTraitCard, rosterList(traitsPanel, 0).getModel().getElementAt(0)));
        });
    }

    /**
     * Verifies editing Admiral name, faction, or Ship priority emits zero
     * {@code ListDataEvent}s across all four Ship Filter lists, emits zero
     * spurious header combo {@code ActionEvent}s, keeps displayed Solutions
     * intact, and still feeds updated name and faction values to Export/Import
     * and Add Ship dialogs.
     *
     * @throws Exception if file setup or Swing event-thread dispatch fails
     */
    @Test
    void headerEditsSkipUnchangedControlsAndRosterListsWhileUpdatingDialogMetadata() throws Exception {
        Ship activeShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                "Header Active Trait Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Header Active Trait"));
        Ship maintenanceShip = ship("Header Maintenance Ship");
        Ship oneTimeShip = ship("Header One-Time Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(activeShip, maintenanceShip, oneTimeShip))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.setName("Original Admiral");
        admiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
        admiral.addReusableShips(List.of(maintenanceShip), RosterState.MAINTENANCE);
        admiral.adjustOneTimeShipQuantity(oneTimeShip, 1);
        admiral.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));

        List<JFileChooser> recordedChoosers = new ArrayList<JFileChooser>();
        List<PlayerFaction> reusableDialogFactions = new ArrayList<PlayerFaction>();
        List<PlayerFaction> oneTimeDialogFactions = new ArrayList<PlayerFaction>();
        AdmiralWorkspaceDialogs dialogs = new FailFastWorkspaceDialogs() {
            @Override
            public File chooseFile(Window owner, JFileChooser chooser, String approveLabel) {
                recordedChoosers.add(chooser);
                return null;
            }

            @Override
            public List<Ship> chooseReusableShips(
                    Window owner,
                    PlayerFaction faction,
                    Collection<Ship> candidates) {
                reusableDialogFactions.add(faction);
                return List.of();
            }

            @Override
            public List<Ship> chooseOneTimeShips(
                    Window owner,
                    PlayerFaction faction,
                    Collection<Ship> candidates) {
                oneTimeDialogFactions.add(faction);
                return List.of();
            }
        };

        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                dialogs);
        ShipRosterPanel rosterPanel = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTimePanel = child(root, OneTimeShipPanel.class);
        StarshipTraitsPanel traitsPanel = child(root, StarshipTraitsPanel.class);
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);

        AtomicInteger activeEvents = new AtomicInteger();
        AtomicInteger maintenanceEvents = new AtomicInteger();
        AtomicInteger oneTimeEvents = new AtomicInteger();
        AtomicInteger traitsEvents = new AtomicInteger();
        AtomicInteger factionActionEvents = new AtomicInteger();
        AtomicInteger priorityActionEvents = new AtomicInteger();

        Path renamedRosterFile = tempDir.resolve("Renamed Admiral.txt");
        Files.writeString(renamedRosterFile, activeShip.getName() + "\n");
        JLabel unslottedSlot1Summary = summaryEngLabel(assignments.pnlAssignments[1]);

        SwingUtilities.invokeAndWait(() -> {
            buttonWithDescription(assignments, DescPlanAssignments).doClick();
            assertFalse(assignments.solutions.isEmpty());
            assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName()));
            unslottedSlot1Summary.setText("UNTOUCHED_SENTINEL");

            rosterList(rosterPanel, 0).getModel().addListDataListener(countingModelListener(activeEvents));
            rosterList(rosterPanel, 1).getModel().addListDataListener(countingModelListener(maintenanceEvents));
            rosterList(oneTimePanel, 0).getModel().addListDataListener(countingModelListener(oneTimeEvents));
            rosterList(traitsPanel, 0).getModel().addListDataListener(countingModelListener(traitsEvents));
            root.cbxFaction.addActionListener(event -> factionActionEvents.incrementAndGet());
            root.cbxShipPriority.addActionListener(event -> priorityActionEvents.incrementAndGet());

            root.txtName.setText("Renamed Admiral");
            assertAll(
                    () -> assertEquals(0, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(0, oneTimeEvents.get()),
                    () -> assertEquals(0, traitsEvents.get()),
                    () -> assertEquals(0, factionActionEvents.get()),
                    () -> assertEquals(0, priorityActionEvents.get()),
                    () -> assertEquals("UNTOUCHED_SENTINEL", unslottedSlot1Summary.getText()),
                    () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())));

            buttonWithDescription(rosterPanel, DescExportShips).doClick();
            buttonWithDescription(rosterPanel, DescImportShips).doClick();
            assertAll(
                    () -> assertEquals(2, recordedChoosers.size()),
                    () -> assertEquals(renamedRosterFile.toFile(), recordedChoosers.getFirst().getSelectedFile()),
                    () -> assertEquals(renamedRosterFile.toFile(), recordedChoosers.get(1).getSelectedFile()));

            root.cbxFaction.setSelectedItem(PlayerFaction.Klingon);
            assertAll(
                    () -> assertEquals(PlayerFaction.Klingon, admiral.getFaction()),
                    () -> assertEquals(0, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(0, oneTimeEvents.get()),
                    () -> assertEquals(0, traitsEvents.get()),
                    () -> assertEquals(1, factionActionEvents.get()),
                    () -> assertEquals(0, priorityActionEvents.get()),
                    () -> assertEquals("UNTOUCHED_SENTINEL", unslottedSlot1Summary.getText()),
                    () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())));

            buttonWithDescription(rosterPanel, DescAddActiveShips).doClick();
            buttonWithDescription(oneTimePanel, DescAddOneTimeShips).doClick();
            assertAll(
                    () -> assertEquals(List.of(PlayerFaction.Klingon), reusableDialogFactions),
                    () -> assertEquals(List.of(PlayerFaction.Klingon), oneTimeDialogFactions));

            root.cbxShipPriority.setSelectedItem(ShipPriority.OneTime);
            assertAll(
                    () -> assertFalse(admiral.getPrioritizeActive()),
                    () -> assertEquals(0, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(0, oneTimeEvents.get()),
                    () -> assertEquals(0, traitsEvents.get()),
                    () -> assertEquals(1, factionActionEvents.get()),
                    () -> assertEquals(1, priorityActionEvents.get()),
                    () -> assertEquals("UNTOUCHED_SENTINEL", unslottedSlot1Summary.getText()),
                    () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())));

            admiral.setName("Programmatic Name");
            admiral.setFaction(PlayerFaction.RomulanKDF);
            admiral.setPrioritizeActive(true);
            assertAll(
                    () -> assertEquals("Programmatic Name", root.txtName.getText()),
                    () -> assertEquals(PlayerFaction.RomulanKDF, root.cbxFaction.getSelectedItem()),
                    () -> assertEquals(ShipPriority.Active, root.cbxShipPriority.getSelectedItem()),
                    () -> assertEquals(0, activeEvents.get()),
                    () -> assertEquals(0, maintenanceEvents.get()),
                    () -> assertEquals(0, oneTimeEvents.get()),
                    () -> assertEquals(0, traitsEvents.get()),
                    () -> assertEquals(2, factionActionEvents.get()),
                    () -> assertEquals(2, priorityActionEvents.get()),
                    () -> assertEquals("UNTOUCHED_SENTINEL", unslottedSlot1Summary.getText()),
                    () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())));
        });
    }

    /**
     * Verifies {@code Admiral.PROP_USAGE} short-circuits inside
     * {@link AdmiralPanel} after EDT and disposal checks: {@code clearUsage()}
     * performs zero workspace projections, emits zero Ship Filter
     * {@code ListDataEvent}s and zero spurious header {@code ActionEvent}s,
     * keeps displayed Solutions visible and deployable, {@code deploySolution()}
     * projects only once (from {@code RosterChange}), and off-EDT
     * {@code clearUsage()} still fails EDT confinement loudly.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void clearUsageAndDeploymentShortCircuitPropUsageWithoutRedundantProjection() throws Exception {
        Ship priorShip = ship("Usage Prior Ship");
        Ship activeShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                "Usage Active Trait Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Usage Active Trait"));
        Ship oneTimeShip = ship("Usage One-Time Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(priorShip, activeShip, oneTimeShip))
                .build();
        TrackingAdmiral admiral = new TrackingAdmiral(gameData);
        admiral.addReusableShips(List.of(priorShip), RosterState.ACTIVE);
        admiral.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));
        assertInstanceOf(Deployment.class, admiral.deploySolution(admiral.solveAssignments().getFirst()));
        admiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(oneTimeShip, 1);

        RecordingAssignmentMessageDialog messageDialog = new RecordingAssignmentMessageDialog();
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                messageDialog);
        ShipRosterPanel rosterPanel = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTimePanel = child(root, OneTimeShipPanel.class);
        StarshipTraitsPanel traitsPanel = child(root, StarshipTraitsPanel.class);
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);

        AtomicInteger activeEvents = new AtomicInteger();
        AtomicInteger maintenanceEvents = new AtomicInteger();
        AtomicInteger oneTimeEvents = new AtomicInteger();
        AtomicInteger traitsEvents = new AtomicInteger();
        AtomicInteger factionActionEvents = new AtomicInteger();
        AtomicInteger priorityActionEvents = new AtomicInteger();
        JLabel unslottedSlot1Summary = summaryEngLabel(assignments.pnlAssignments[1]);

        try {
            SwingUtilities.invokeAndWait(() -> {
                buttonWithDescription(assignments, DescPlanAssignments).doClick();
                assertFalse(assignments.solutions.isEmpty());
                assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName()));
                unslottedSlot1Summary.setText("UNTOUCHED_SENTINEL");

                rosterList(rosterPanel, 0).getModel().addListDataListener(countingModelListener(activeEvents));
                rosterList(rosterPanel, 1).getModel().addListDataListener(countingModelListener(maintenanceEvents));
                rosterList(oneTimePanel, 0).getModel().addListDataListener(countingModelListener(oneTimeEvents));
                rosterList(traitsPanel, 0).getModel().addListDataListener(countingModelListener(traitsEvents));
                root.cbxFaction.addActionListener(event -> factionActionEvents.incrementAndGet());
                root.cbxShipPriority.addActionListener(event -> priorityActionEvents.incrementAndGet());

                admiral.workspacePropertyReads = 0;
                admiral.assignmentSnapshotReads = 0;
                admiral.clearUsage();

                assertAll(
                        () -> assertEquals(Map.of(), admiral.getUsageCounts()),
                        () -> assertEquals(0, admiral.workspacePropertyReads,
                                "clearUsage() must short-circuit PROP_USAGE without re-projecting the workspace"),
                        () -> assertEquals(0, activeEvents.get()),
                        () -> assertEquals(0, maintenanceEvents.get()),
                        () -> assertEquals(0, oneTimeEvents.get()),
                        () -> assertEquals(0, traitsEvents.get()),
                        () -> assertEquals(0, factionActionEvents.get()),
                        () -> assertEquals(0, priorityActionEvents.get()),
                        () -> assertEquals("UNTOUCHED_SENTINEL", unslottedSlot1Summary.getText()),
                        () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())));

                // Displayed Solution remains deployable after clearUsage() and projects once
                // from RosterChange without a redundant second projection on PROP_USAGE.
                admiral.workspacePropertyReads = 0;
                admiral.assignmentSnapshotReads = 0;
                buttonWithDescription(assignments, DescDeployShips).doClick();

                assertAll(
                        () -> assertEquals(RosterState.MAINTENANCE, admiral.getRoster().getReusableState(activeShip)),
                        () -> assertEquals(Map.of(activeShip.getName(), 1), admiral.getUsageCounts()),
                        () -> assertEquals(1, messageDialog.messages.size()),
                        () -> assertEquals(1, admiral.assignmentSnapshotReads,
                                "deploySolution() must project once for RosterChange and skip PROP_USAGE"),
                        () -> assertEquals(0, factionActionEvents.get()),
                        () -> assertEquals(0, priorityActionEvents.get()),
                        () -> assertEquals("UNTOUCHED_SENTINEL", unslottedSlot1Summary.getText()));
            });

            // Off-EDT clearUsage() with non-empty usage still triggers EDT enforcement
            // before the PROP_USAGE short-circuit returns.
            assertFalse(SwingUtilities.isEventDispatchThread());
            assertThrows(IllegalStateException.class, admiral::clearUsage);
        } finally {
            SwingUtilities.invokeAndWait(root::dispose);
        }
    }

    /**
     * Verifies editing a single Assignment slot re-projects only that slot while
     * leaving sibling Assignment editors and all four Ship Filter lists untouched,
     * and partial active Clear re-projects only changed active slots while leaving
     * already-empty active slots and inactive slots untouched.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void assignmentSlotEditsAndPartialActiveClearReprojectOnlyChangedSlots() throws Exception {
        Ship activeShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                "Assignment Slice Trait Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Assignment Slice Trait"));
        Ship oneTimeShip = ship("Assignment Slice One-Time Ship");
        AssignmentTemplate firstTemplate = new AssignmentTemplate(
                "Slot Zero Recon", Rarity.Rare, 45, 40, 65, 2, 30);
        AssignmentTemplate inactiveTemplate = new AssignmentTemplate(
                "Slot Two Patrol", Rarity.VeryRare, 71, 72, 73, 1, 15);
        Event firstEvent = new Event("Slot Zero Ion Storm", -10, 15, -5, 10, EventReward.DilithiumS);
        Event inactiveEvent = new Event("Slot Two Ambush", 0, 75, 0, 100, EventReward.EcL);
        GameData gameData = GameData.builder()
                .ships(List.of(activeShip, oneTimeShip))
                .assignmentTemplates(List.of(firstTemplate, inactiveTemplate))
                .events(List.of(firstEvent, inactiveEvent))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(oneTimeShip, 1);
        admiral.setAssignmentCount(3);
        AdmiralPanel root = createRootOnEventThread(
                admiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        ShipRosterPanel rosterPanel = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTimePanel = child(root, OneTimeShipPanel.class);
        StarshipTraitsPanel traitsPanel = child(root, StarshipTraitsPanel.class);
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);

        AtomicInteger rosterEvents = new AtomicInteger();
        ListDataListener rosterMonitor = countingModelListener(rosterEvents);
        JLabel slot0Summary = summaryEngLabel(assignments.pnlAssignments[0]);
        JLabel slot1Summary = summaryEngLabel(assignments.pnlAssignments[1]);
        JLabel slot2Summary = summaryEngLabel(assignments.pnlAssignments[2]);

        SwingUtilities.invokeAndWait(() -> {
            selectComboLabel(assignments.pnlAssignments[2], inactiveTemplate.name());
            selectComboLabel(assignments.pnlAssignments[2], inactiveEvent.name());
            formattedFieldAt(assignments.pnlAssignments[1], 1, 3).setValue(33);

            rosterList(rosterPanel, 0).getModel().addListDataListener(rosterMonitor);
            rosterList(rosterPanel, 1).getModel().addListDataListener(rosterMonitor);
            rosterList(oneTimePanel, 0).getModel().addListDataListener(rosterMonitor);
            rosterList(traitsPanel, 0).getModel().addListDataListener(rosterMonitor);

            // Template selection on slot 0 re-projects slot 0 only.
            slot0Summary.setText("UNTOUCHED_0");
            slot1Summary.setText("UNTOUCHED_1");
            slot2Summary.setText("UNTOUCHED_2");
            selectComboLabel(assignments.pnlAssignments[0], firstTemplate.name());
            assertAll(
                    () -> assertTrue(slot0Summary.getText().startsWith("<html>ENG:")),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()),
                    () -> assertEquals(0, rosterEvents.get()));

            // Event selection on slot 0 re-projects slot 0 only.
            slot0Summary.setText("UNTOUCHED_0");
            selectComboLabel(assignments.pnlAssignments[0], firstEvent.name());
            assertAll(
                    () -> assertTrue(slot0Summary.getText().startsWith("<html>ENG:")),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()),
                    () -> assertEquals(0, rosterEvents.get()));

            // Manual stat entry on slot 0 re-projects slot 0 only.
            slot0Summary.setText("UNTOUCHED_0");
            formattedFieldAt(assignments.pnlAssignments[0], 1, 3).setValue(88);
            assertAll(
                    () -> assertTrue(slot0Summary.getText().startsWith("<html>ENG:")),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()),
                    () -> assertEquals(0, rosterEvents.get()));

            // Critical-chance slider edit on slot 0 re-projects slot 0 only.
            slot0Summary.setText("UNTOUCHED_0");
            child(assignments.pnlAssignments[0], JSlider.class).setValue(40);
            assertAll(
                    () -> assertTrue(slot0Summary.getText().startsWith("<html>ENG:")),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()),
                    () -> assertEquals(0, rosterEvents.get()));

            // Partial active Clear: slot 0 non-empty, slot 1 already empty, slot 2 inactive non-empty.
            admiral.setAssignment(1, Assignment.empty());
            admiral.setAssignmentCount(2);
            rosterEvents.set(0);
            slot0Summary.setText("UNTOUCHED_0");
            slot1Summary.setText("UNTOUCHED_1");
            slot2Summary.setText("UNTOUCHED_2");

            buttonWithDescription(assignments, DescClearAssignments).doClick();
            List<JComboBox> slot2Combos = components(assignments.pnlAssignments[2], JComboBox.class);
            assertAll(
                    () -> assertEquals(Assignment.empty(), admiral.getAssignment(0)),
                    () -> assertEquals(Assignment.empty(), admiral.getAssignment(1)),
                    () -> assertEquals(71, admiral.getAssignment(2).requiredEng()),
                    () -> assertTrue(slot0Summary.getText().startsWith("<html>ENG:")),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()),
                    () -> assertEquals(inactiveTemplate.name(), slot2Combos.getFirst().getSelectedItem().toString()),
                    () -> assertEquals(inactiveEvent.name(), slot2Combos.get(1).getSelectedItem().toString()),
                    () -> assertEquals(0, rosterEvents.get()));

            root.dispose();
            for (AssignmentPanel editor : assignments.pnlAssignments) {
                assertFalse(editor.hasAssignment());
            }
        });
    }

    /**
     * Verifies the 1 / 2 / 3 Assignment count toggle buttons synchronize with
     * {@code assignmentCount} at startup (for counts 2 and 3) and on programmatic
     * {@code setAssignmentCount(...)} updates without emitting duplicate
     * {@code PROP_ASSIGNMENTCOUNT} events, toggle {@code ActionEvent}s, Ship Filter
     * list events, or redundant Assignment editor re-projections.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void assignmentCountToggleButtonsSynchronizeOnStartupAndProgrammaticChangesWithoutDuplicateEvents()
            throws Exception {
        Ship activeShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                "Toggle Sync Trait Ship",
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.named("Toggle Sync Trait"));
        Ship oneTimeShip = ship("Toggle Sync One-Time Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(activeShip, oneTimeShip))
                .build();

        // Startup synchronization when Admiral begins with 2 active Assignments.
        Admiral twoSlotAdmiral = new Admiral(gameData);
        twoSlotAdmiral.setAssignmentCount(2);
        AdmiralPanel twoSlotRoot = createRootOnEventThread(
                twoSlotAdmiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        AssignmentSelectionPanel twoSlotAssignments = child(twoSlotRoot, AssignmentSelectionPanel.class);
        SwingUtilities.invokeAndWait(() -> {
            List<JToggleButton> toggles = components(twoSlotAssignments, JToggleButton.class);
            assertActiveAssignmentSlots(twoSlotAssignments, toggles, 2);
            twoSlotRoot.dispose();
        });

        // Startup synchronization when Admiral begins with 3 active Assignments, followed by
        // programmatic and user-clicked count transitions.
        Admiral threeSlotAdmiral = new Admiral(gameData);
        threeSlotAdmiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
        threeSlotAdmiral.adjustOneTimeShipQuantity(oneTimeShip, 1);
        threeSlotAdmiral.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));
        threeSlotAdmiral.setAssignmentCount(3);
        AdmiralPanel root = createRootOnEventThread(
                threeSlotAdmiral,
                gameData,
                testArtwork(gameData),
                new RecordingAssignmentMessageDialog());
        ShipRosterPanel rosterPanel = child(root, ShipRosterPanel.class);
        OneTimeShipPanel oneTimePanel = child(root, OneTimeShipPanel.class);
        StarshipTraitsPanel traitsPanel = child(root, StarshipTraitsPanel.class);
        AssignmentSelectionPanel assignments = child(root, AssignmentSelectionPanel.class);

        AtomicInteger countEvents = new AtomicInteger();
        AtomicInteger toggleActionEvents = new AtomicInteger();
        AtomicInteger rosterEvents = new AtomicInteger();
        ListDataListener rosterMonitor = countingModelListener(rosterEvents);
        JLabel slot1Summary = summaryEngLabel(assignments.pnlAssignments[1]);
        JLabel slot2Summary = summaryEngLabel(assignments.pnlAssignments[2]);

        SwingUtilities.invokeAndWait(() -> {
            List<JToggleButton> toggles = components(assignments, JToggleButton.class);
            assertActiveAssignmentSlots(assignments, toggles, 3);

            // Plan with 1 active Assignment so slot 0 displays a retained Solution while slots 1 and 2 stay unslotted.
            threeSlotAdmiral.setAssignmentCount(1);
            buttonWithDescription(assignments, DescPlanAssignments).doClick();
            assertFalse(assignments.solutions.isEmpty());
            assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName()));

            threeSlotAdmiral.addPropertyChangeListener(event -> {
                if (Admiral.PROP_ASSIGNMENTCOUNT.equals(event.getPropertyName())) {
                    countEvents.incrementAndGet();
                }
            });
            for (JToggleButton toggle : toggles) {
                toggle.addActionListener(event -> toggleActionEvents.incrementAndGet());
            }
            rosterList(rosterPanel, 0).getModel().addListDataListener(rosterMonitor);
            rosterList(rosterPanel, 1).getModel().addListDataListener(rosterMonitor);
            rosterList(oneTimePanel, 0).getModel().addListDataListener(rosterMonitor);
            rosterList(traitsPanel, 0).getModel().addListDataListener(rosterMonitor);
            slot1Summary.setText("UNTOUCHED_1");
            slot2Summary.setText("UNTOUCHED_2");

            threeSlotAdmiral.setAssignmentCount(3);
            assertAll(
                    () -> assertEquals(1, countEvents.get()),
                    () -> assertEquals(0, toggleActionEvents.get()),
                    () -> assertEquals(0, rosterEvents.get()),
                    () -> assertActiveAssignmentSlots(assignments, toggles, 3),
                    () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()));

            threeSlotAdmiral.setAssignmentCount(2);
            assertAll(
                    () -> assertEquals(2, countEvents.get()),
                    () -> assertEquals(0, toggleActionEvents.get()),
                    () -> assertEquals(0, rosterEvents.get()),
                    () -> assertActiveAssignmentSlots(assignments, toggles, 2),
                    () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()));

            toggles.getFirst().doClick();
            assertAll(
                    () -> assertEquals(1, threeSlotAdmiral.getAssignmentCount()),
                    () -> assertEquals(3, countEvents.get()),
                    () -> assertEquals(1, toggleActionEvents.get()),
                    () -> assertEquals(0, rosterEvents.get()),
                    () -> assertActiveAssignmentSlots(assignments, toggles, 1),
                    () -> assertTrue(hasLabel(assignments.pnlAssignments[0], activeShip.getName())),
                    () -> assertEquals("UNTOUCHED_1", slot1Summary.getText()),
                    () -> assertEquals("UNTOUCHED_2", slot2Summary.getText()));
            root.dispose();
        });
    }

    /**
     * Verifies {@link AdmiralWorkspaceView} validates non-null inputs, fixed
     * Assignment slot length, and active Assignment count bounds at construction,
     * while defensively copying mutable Assignment lists.
     */
    @Test
    void workspaceViewRejectsNullInputsInvalidAssignmentCountAndWrongSlotLength() {
        GameData gameData = GameData.builder().build();
        RosterView roster = new Admiral(gameData).getRoster();
        Assignment empty = Assignment.empty();
        List<Assignment> validSlots = new ArrayList<Assignment>(List.of(empty, empty, empty));
        List<Assignment> slotsWithNull = new ArrayList<Assignment>();
        slotsWithNull.add(empty);
        slotsWithNull.add(null);
        slotsWithNull.add(empty);

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceView(
                        null, PlayerFaction.Federation, true, 1, validSlots, roster)),
                () -> assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", null, true, 1, validSlots, roster)),
                () -> assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, 1, null, roster)),
                () -> assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, 1, slotsWithNull, roster)),
                () -> assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, 1, validSlots, null)),
                () -> assertThrows(IllegalArgumentException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, 0, validSlots, roster)),
                () -> assertThrows(IllegalArgumentException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, -1, validSlots, roster)),
                () -> assertThrows(IllegalArgumentException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, Globals.MAX_ASSIGNMENTS + 1, validSlots, roster)),
                () -> assertThrows(IllegalArgumentException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, 1, List.of(), roster)),
                () -> assertThrows(IllegalArgumentException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, 1, List.of(empty, empty), roster)),
                () -> assertThrows(IllegalArgumentException.class, () -> new AdmiralWorkspaceView(
                        "Admiral", PlayerFaction.Federation, true, 1, List.of(empty, empty, empty, empty), roster)));

        AdmiralWorkspaceView minCount = new AdmiralWorkspaceView(
                "Admiral", PlayerFaction.Federation, true, 1, validSlots, roster);
        AdmiralWorkspaceView maxCount = new AdmiralWorkspaceView(
                "Admiral", PlayerFaction.Klingon, false, Globals.MAX_ASSIGNMENTS, validSlots, roster);
        validSlots.set(0, empty.withRequiredEng(99));

        assertAll(
                () -> assertEquals(1, minCount.assignmentCount()),
                () -> assertEquals(Globals.MAX_ASSIGNMENTS, maxCount.assignmentCount()),
                () -> assertEquals(empty, minCount.assignments().getFirst()),
                () -> assertThrows(UnsupportedOperationException.class, () -> minCount.assignments().add(empty)));
    }

    /**
     * Verifies the workspace intent seam rejects null Admiral or lifecycle-gate
     * dependencies at construction.
     */
    @Test
    void workspaceActionsRejectNullDependencies() {
        Admiral admiral = new Admiral(GameData.builder().build());

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceActions(null, () -> true)),
                () -> assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceActions(admiral, null)));
    }

    /**
     * Verifies every workspace intent honors a rejected lifecycle gate on the Swing
     * event thread: the seven void intents are silent no-ops, planning returns an
     * empty list, and deployment throws an {@link IllegalStateException}.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void workspaceActionsGateAllOperationsWhenIntentIsRejected() throws Exception {
        WorkspaceActionsFixture fixture = WorkspaceActionsFixture.create("Gated");
        AdmiralWorkspaceActions actions = new AdmiralWorkspaceActions(fixture.admiral(), () -> false);

        SwingUtilities.invokeAndWait(() -> {
            actions.moveReusableCards(List.of(fixture.activeCard()), RosterState.MAINTENANCE);
            actions.addReusableShips(List.of(fixture.addedShip()), RosterState.ACTIVE);
            actions.removeReusableCards(List.of(fixture.activeCard()));
            actions.adjustOneTimeShipQuantities(List.of(fixture.oneTimeShip()), 2);
            actions.updateAssignment(0, Assignment.empty().withRequiredEng(99));
            actions.setAssignmentCount(3);
            actions.clearAssignments();

            List<CompositeSolution> solutions = actions.solveAssignments();
            IllegalStateException deployFailure = assertThrows(
                    IllegalStateException.class,
                    () -> actions.deploySolution(fixture.plannedSolution()));

            assertAll(
                    () -> assertEquals(List.of(), solutions),
                    () -> assertEquals("Cannot deploy from a disposed Admiral workspace", deployFailure.getMessage()),
                    fixture::assertStateUnchanged);
        });
    }

    /**
     * Verifies every workspace intent enforces the Swing event thread directly
     * before evaluating the lifecycle gate or touching the bound Admiral.
     */
    @Test
    void workspaceActionsRejectOffEventThreadCallsAcrossAllOperations() {
        assertFalse(SwingUtilities.isEventDispatchThread());
        WorkspaceActionsFixture fixture = WorkspaceActionsFixture.create("Off-EDT");

        AtomicInteger gateEvaluations = new AtomicInteger();
        AdmiralWorkspaceActions acceptingActions = new AdmiralWorkspaceActions(fixture.admiral(), () -> {
            gateEvaluations.incrementAndGet();
            return true;
        });
        AdmiralWorkspaceActions rejectingActions = new AdmiralWorkspaceActions(fixture.admiral(), () -> {
            gateEvaluations.incrementAndGet();
            return false;
        });

        for (AdmiralWorkspaceActions actions : List.of(acceptingActions, rejectingActions)) {
            assertAll(
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            () -> actions.moveReusableCards(List.of(fixture.activeCard()), RosterState.MAINTENANCE))
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            () -> actions.addReusableShips(List.of(fixture.addedShip()), RosterState.ACTIVE))
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            () -> actions.removeReusableCards(List.of(fixture.activeCard())))
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            () -> actions.adjustOneTimeShipQuantities(List.of(fixture.oneTimeShip()), 1))
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            () -> actions.updateAssignment(0, Assignment.empty().withRequiredEng(77)))
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            () -> actions.setAssignmentCount(2))
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            actions::solveAssignments)
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            actions::clearAssignments)
                            .getMessage().contains("Swing event thread")),
                    () -> assertTrue(assertThrows(
                            IllegalStateException.class,
                            () -> actions.deploySolution(fixture.plannedSolution()))
                            .getMessage().contains("Swing event thread")));
        }

        assertAll(
                () -> assertEquals(0, gateEvaluations.get()),
                fixture::assertStateUnchanged);
    }

    /**
     * Captures a prepared Admiral planning state and pre-action snapshots for
     * {@link AdmiralWorkspaceActions} contract tests.
     */
    private record WorkspaceActionsFixture(
            Admiral admiral,
            RosterCard activeCard,
            Ship addedShip,
            Ship oneTimeShip,
            CompositeSolution plannedSolution,
            RosterView beforeRoster,
            List<Assignment> beforeAssignments,
            int beforeAssignmentCount,
            Map<String, Integer> beforeUsageCounts) {

        /**
         * Builds a fixture with one active reusable Ship, one planned Solution,
         * and snapshots of all mutable Admiral state.
         *
         * @param shipPrefix prefix distinguishing Ship names per test scenario
         * @return prepared fixture for AdmiralWorkspaceActions tests
         */
        private static WorkspaceActionsFixture create(String shipPrefix) {
            Ship activeShip = ship(shipPrefix + " Active Ship");
            Ship addedShip = ship(shipPrefix + " Added Ship");
            Ship oneTimeShip = ship(shipPrefix + " One-Time Ship");
            GameData gameData = GameData.builder()
                    .ships(List.of(activeShip, addedShip, oneTimeShip))
                    .build();
            Admiral admiral = new Admiral(gameData);
            admiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
            admiral.setAssignment(0, Assignment.empty().withRequirements(10, 20, 30, 0));
            CompositeSolution plannedSolution = admiral.solveAssignments().getFirst();
            RosterView beforeRoster = admiral.getRoster();
            return new WorkspaceActionsFixture(
                    admiral,
                    beforeRoster.getActiveCards().getFirst(),
                    addedShip,
                    oneTimeShip,
                    plannedSolution,
                    beforeRoster,
                    admiral.getAssignments(),
                    admiral.getAssignmentCount(),
                    admiral.getUsageCounts());
        }

        /**
         * Asserts that Roster, Assignments, active Assignment count, and Ship
         * usage counts remain unchanged since fixture capture.
         */
        private void assertStateUnchanged() {
            assertAll(
                    () -> assertSame(beforeRoster, admiral.getRoster()),
                    () -> assertEquals(beforeAssignments, admiral.getAssignments()),
                    () -> assertEquals(beforeAssignmentCount, admiral.getAssignmentCount()),
                    () -> assertEquals(beforeUsageCounts, admiral.getUsageCounts()));
        }
    }

    /**
     * Fails immediately on any modal dialog method not explicitly overridden by a
     * test scenario.
     */
    private abstract static class FailFastWorkspaceDialogs implements AdmiralWorkspaceDialogs {

        @Override
        public File chooseFile(Window owner, JFileChooser chooser, String approveLabel) {
            throw new AssertionError("Unexpected chooseFile dialog: " + approveLabel);
        }

        @Override
        public void showRosterFileOutcome(Window owner, RosterFileOutcome outcome) {
            throw new AssertionError("Unexpected showRosterFileOutcome dialog: " + outcome);
        }

        @Override
        public void showMessage(Window owner, Object message) {
            throw new AssertionError("Unexpected showMessage dialog: " + message);
        }

        @Override
        public List<Ship> chooseReusableShips(
                Window owner,
                PlayerFaction faction,
                Collection<Ship> candidates) {
            throw new AssertionError("Unexpected chooseReusableShips dialog");
        }

        @Override
        public List<Ship> chooseOneTimeShips(
                Window owner,
                PlayerFaction faction,
                Collection<Ship> candidates) {
            throw new AssertionError("Unexpected chooseOneTimeShips dialog");
        }

        @Override
        public List<RosterCard> chooseRosterCards(
                Window owner,
                List<RosterCard> candidates,
                String title) {
            throw new AssertionError("Unexpected chooseRosterCards dialog: " + title);
        }
    }

    /**
     * Records Assignment and deployment dialogs at the root's Swing boundary.
     */
    private static final class RecordingAssignmentMessageDialog extends FailFastWorkspaceDialogs {

        private final List<Object> messages = new ArrayList<Object>();

        /**
         * Records dialog content without opening a native window.
         */
        @Override
        public void showMessage(Window owner, Object message) {
            messages.add(message);
        }
    }

    /**
     * Supplies deterministic selections to every Roster dialog action.
     */
    private static final class RecordingRosterSelectionDialog extends FailFastWorkspaceDialogs {

        private final Ship reusableShip;
        private final Ship oneTimeShip;
        private int reusableAdditions;
        private int reusableRemovals;
        private int oneTimeAdditions;
        private int oneTimeRemovals;

        /**
         * Creates one adapter around the Ships selected by the scenario.
         */
        private RecordingRosterSelectionDialog(Ship reusableShip, Ship oneTimeShip) {
            this.reusableShip = reusableShip;
            this.oneTimeShip = oneTimeShip;
        }

        /**
         * Returns the configured reusable Ship from the production candidate set.
         */
        @Override
        public List<Ship> chooseReusableShips(
                Window owner,
                PlayerFaction faction,
                Collection<Ship> candidates) {
            reusableAdditions++;
            assertTrue(candidates.contains(reusableShip));
            return List.of(reusableShip);
        }

        /**
         * Returns two copies so one action proves quantity accumulation.
         */
        @Override
        public List<Ship> chooseOneTimeShips(
                Window owner,
                PlayerFaction faction,
                Collection<Ship> candidates) {
            oneTimeAdditions++;
            assertTrue(candidates.contains(oneTimeShip));
            return List.of(oneTimeShip, oneTimeShip);
        }

        /**
         * Selects the configured reusable Ship once, then the One-Time type.
         */
        @Override
        public List<RosterCard> chooseRosterCards(
                Window owner,
                List<RosterCard> candidates,
                String title) {
            Ship selectedShip;
            if (reusableRemovals == 0) {
                reusableRemovals++;
                selectedShip = reusableShip;
            } else {
                oneTimeRemovals++;
                selectedShip = oneTimeShip;
            }
            return List.of(candidates.stream()
                    .filter(card -> card.getShip() == selectedShip)
                    .findFirst()
                    .orElseThrow());
        }
    }

    /**
     * Records the real chooser configuration and presents deterministic selections.
     */
    private static final class RecordingRosterFileDialog extends FailFastWorkspaceDialogs {

        private final List<File> selections;
        private final List<JFileChooser> choosers = new ArrayList<JFileChooser>();
        private final List<String> approveLabels = new ArrayList<String>();
        private final List<AdmiralWorkspaceDialogs.RosterFileOutcome> outcomes =
                new ArrayList<AdmiralWorkspaceDialogs.RosterFileOutcome>();
        private int selectionIndex;

        /**
         * Creates a headless dialog boundary that returns files in click order.
         *
         * @param selections selected files to return for successive chooser requests
         */
        private RecordingRosterFileDialog(List<File> selections) {
            this.selections = List.copyOf(selections);
        }

        /**
         * Records chooser state before returning the next deterministic selection.
         */
        @Override
        public File chooseFile(Window owner, JFileChooser chooser, String approveLabel) {
            choosers.add(chooser);
            approveLabels.add(approveLabel);
            return selections.get(selectionIndex++);
        }

        /**
         * Records one success, no-op, or failure presentation without opening a window.
         */
        @Override
        public void showRosterFileOutcome(Window owner, AdmiralWorkspaceDialogs.RosterFileOutcome outcome) {
            outcomes.add(outcome);
        }
    }

    /**
     * Records listener ownership while retaining the real Admiral behavior.
     */
    private static final class TrackingAdmiral extends Admiral {

        private int propertyListenerAdds;
        private int propertyListenerRemoves;
        private int rosterListenerAdds;
        private int rosterListenerRemoves;
        private int assignmentUpdates;
        private int workspacePropertyReads;
        private int assignmentSnapshotReads;

        /**
         * Creates a listener-observable Admiral over the supplied reference data.
         */
        private TrackingAdmiral(GameData gameData) {
            super(gameData);
        }

        /**
         * Records one property-listener acquisition before delegating to Admiral.
         */
        @Override
        public void addPropertyChangeListener(PropertyChangeListener listener) {
            propertyListenerAdds++;
            super.addPropertyChangeListener(listener);
        }

        /**
         * Records one property-listener release before delegating to Admiral.
         */
        @Override
        public void removePropertyChangeListener(PropertyChangeListener listener) {
            propertyListenerRemoves++;
            super.removePropertyChangeListener(listener);
        }

        /**
         * Records one Roster-listener acquisition before delegating to Admiral.
         */
        @Override
        public void addRosterChangeListener(RosterChangeListener listener) {
            rosterListenerAdds++;
            super.addRosterChangeListener(listener);
        }

        /**
         * Records one Roster-listener release before delegating to Admiral.
         */
        @Override
        public void removeRosterChangeListener(RosterChangeListener listener) {
            rosterListenerRemoves++;
            super.removeRosterChangeListener(listener);
        }

        /**
         * Records one root Assignment replacement carrying reported user intent.
         */
        @Override
        public void setAssignment(int index, Assignment assignment) {
            assignmentUpdates++;
            super.setAssignment(index, assignment);
        }

        /**
         * Records one workspace name read.
         */
        @Override
        public String getName() {
            workspacePropertyReads++;
            return super.getName();
        }

        /**
         * Records one workspace faction read.
         */
        @Override
        public PlayerFaction getFaction() {
            workspacePropertyReads++;
            return super.getFaction();
        }

        /**
         * Records one workspace Ship-priority read.
         */
        @Override
        public boolean getPrioritizeActive() {
            workspacePropertyReads++;
            return super.getPrioritizeActive();
        }

        /**
         * Records one workspace active Assignment-count read.
         */
        @Override
        public int getAssignmentCount() {
            workspacePropertyReads++;
            return super.getAssignmentCount();
        }

        /**
         * Records one workspace Assignment-snapshot read.
         */
        @Override
        public List<Assignment> getAssignments() {
            workspacePropertyReads++;
            assignmentSnapshotReads++;
            return super.getAssignments();
        }
    }
}
