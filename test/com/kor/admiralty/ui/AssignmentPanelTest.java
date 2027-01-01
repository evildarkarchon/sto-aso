/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentSolution;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.enums.EventReward;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises the reversible editor binding through immutable Assignments and real Swing controls.
 */
class AssignmentPanelTest {
    private static final Assignment INITIAL = new Assignment(11, 22, 33, 4, 5, 6, 7, 20, 95);
    @TempDir
    Path tempDir;
    private final List<ShipArtwork> openedArtworks = new ArrayList<>();

    /**
     * Opens real offline artwork for exactly the editor's canonical GameData.
     *
     * @param gameData reference data supplied to the editor
     * @return test-owned artwork lifetime
     */
    private ShipArtwork artwork(GameData gameData) {
        ShipArtwork result = ShipArtworkTestFixture.offline(
                tempDir.resolve("assignment-artwork-" + openedArtworks.size()), gameData);
        openedArtworks.add(result);
        return result;
    }

    /** Releases every artwork lifetime opened by one test. */
    @AfterEach
    void closeArtwork() {
        openedArtworks.forEach(ShipArtwork::close);
        openedArtworks.clear();
    }

    /** Creates a real unbound editor with isolated reference data and artwork. */
    private AssignmentPanel editor() {
        GameData gameData = GameData.builder().build();
        return new AssignmentPanel(gameData, artwork(gameData));
    }

    /** Construction rejects off-thread use without relying on a subclass hook. */
    @Test
    void constructionRejectsOffThreadCalls() {
        assertFalse(SwingUtilities.isEventDispatchThread());
        GameData gameData = GameData.builder().build();
        ShipArtwork shipArtwork = artwork(gameData);
        assertThrows(IllegalStateException.class,
                () -> new AssignmentPanel(gameData, shipArtwork));
    }

    /** Lists surviving mutations that must reject calls before changing editor state. */
    private static Stream<Arguments> offThreadMutations() {
        return Stream.of(
                Arguments.of("setAssignment", (Consumer<AssignmentPanel>) editor ->
                        editor.setAssignment(INITIAL.withRequiredEng(99), ignored -> fail("Wrong owner"))),
                Arguments.of("setAssignment(null)", (Consumer<AssignmentPanel>) editor ->
                        editor.setAssignment(null, null)),
                Arguments.of("setAssignmentSolution", (Consumer<AssignmentPanel>) editor ->
                        editor.setAssignmentSolution(null)));
    }

    /** Calculates a real Solution for the initial Assignment using the supplied fixture Ships. */
    private static AssignmentSolution solution(GameData gameData) {
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(gameData.ships(), RosterState.ACTIVE);
        admiral.setAssignment(0, INITIAL);
        return admiral.solveAssignments().getFirst().getSolution(0);
    }

    /** One real numeric-control mutation and its independently expected complete intent. */
    private record NumericControlEdit(
            String name,
            BiConsumer<AssignmentPanel.NumericControls, Integer> mutation,
            int value,
            Assignment expected) {

        /** Applies this case through the real formatted control. */
        private void apply(AssignmentPanel.NumericControls controls) {
            mutation.accept(controls, value);
        }

        /** Returns the control name used by the parameterized test display. */
        @Override
        public String toString() {
            return name;
        }
    }

    /** Lists each numeric-control edit and its complete intended Assignment state. */
    private static Stream<NumericControlEdit> numericControlEdits() {
        return Stream.of(
                new NumericControlEdit("Assignment ENG",
                        (BiConsumer<AssignmentPanel.NumericControls, Integer>)
                                AssignmentPanel.NumericControls::setAssignmentEng,
                        81, new Assignment(81, 22, 33, 4, 5, 6, 7, 20, 95)),
                new NumericControlEdit("Assignment TAC",
                        (BiConsumer<AssignmentPanel.NumericControls, Integer>)
                                AssignmentPanel.NumericControls::setAssignmentTac,
                        82, new Assignment(11, 82, 33, 4, 5, 6, 7, 20, 95)),
                new NumericControlEdit("Assignment SCI",
                        (BiConsumer<AssignmentPanel.NumericControls, Integer>)
                                AssignmentPanel.NumericControls::setAssignmentSci,
                        83, new Assignment(11, 22, 83, 4, 5, 6, 7, 20, 95)),
                new NumericControlEdit("Event ENG",
                        (BiConsumer<AssignmentPanel.NumericControls, Integer>)
                                AssignmentPanel.NumericControls::setEventEng,
                        14, new Assignment(11, 22, 33, 14, 5, 6, 7, 20, 95)),
                new NumericControlEdit("Event TAC",
                        (BiConsumer<AssignmentPanel.NumericControls, Integer>)
                                AssignmentPanel.NumericControls::setEventTac,
                        15, new Assignment(11, 22, 33, 4, 15, 6, 7, 20, 95)),
                new NumericControlEdit("Event SCI",
                        (BiConsumer<AssignmentPanel.NumericControls, Integer>)
                                AssignmentPanel.NumericControls::setEventSci,
                        16, new Assignment(11, 22, 33, 4, 5, 16, 7, 20, 95)),
                new NumericControlEdit("Event CRIT",
                        (BiConsumer<AssignmentPanel.NumericControls, Integer>)
                                AssignmentPanel.NumericControls::setEventCritRate,
                        17, new Assignment(11, 22, 33, 4, 5, 6, 17, 20, 95)));
    }

    /**
     * Every numeric seam mutation traverses its real control and reports complete intent.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @ParameterizedTest(name = "{0} reports complete intent")
    @MethodSource("numericControlEdits")
    void numericControlsReportCompleteAssignmentIntent(NumericControlEdit edit) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            List<Assignment> edits = new ArrayList<>();
            editor.setAssignment(INITIAL, edits::add);

            edit.apply(editor.numericControls());

            assertEquals(List.of(edit.expected()), edits, edit.name());
        });
    }

    /**
     * Failed surviving mutations preserve visible presentation, controls, and callback ownership.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @ParameterizedTest(name = "{0} rejects off-thread mutation without partial changes")
    @MethodSource("offThreadMutations")
    void survivingMutationsRejectOffThreadCallsWithoutPartialChanges(
            String operation, Consumer<AssignmentPanel> mutation) throws Exception {
        GameData gameData = GameData.load(Path.of("test", "resources", "gamedata"));
        AtomicReference<AssignmentPanel> reference = new AtomicReference<>();
        List<Assignment> edits = new ArrayList<>();
        List<Object> displayed = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            editor.setAssignment(INITIAL, edits::add);
            editor.setAssignmentSolution(solution(gameData));
            displayed.addAll(presentation(editor));
            reference.set(editor);
        });

        assertFalse(SwingUtilities.isEventDispatchThread());
        assertThrows(IllegalStateException.class, () -> mutation.accept(reference.get()), operation);
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = reference.get();
            assertAll(
                    () -> assertTrue(editor.hasAssignment()),
                    () -> assertEquals(displayed, presentation(editor)),
                    () -> assertTrue(edits.isEmpty()));
            editor.numericControls().setAssignmentTac(88);
            assertEquals(List.of(new Assignment(11, 88, 33, 4, 5, 6, 7, 20, 95)), edits);
        });
    }

    /**
     * Complete Solution projection and clearing are observable through the visible component tree.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void completeSolutionProjectionAndClearingUpdateVisiblePresentation() throws Exception {
        GameData gameData = GameData.load(Path.of("test", "resources", "gamedata"));
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<Assignment> edits = new ArrayList<>();
            editor.setAssignment(INITIAL, edits::add);
            editor.setAssignmentSolution(null);
            List<Object> cleared = presentation(editor);

            AssignmentSolution solution = solution(gameData);
            editor.setAssignmentSolution(solution);
            List<Object> projected = presentation(editor);
            assertNotEquals(cleared, projected);
            for (RosterCard card : solution.getRosterCards()) {
                if (card != null) {
                    assertTrue(projected.contains(card.getShip().getName()));
                }
            }

            editor.setAssignmentSolution(null);
            assertAll(
                    () -> assertEquals(cleared, presentation(editor)),
                    () -> assertTrue(edits.isEmpty()),
                    () -> assertTrue(editor.hasAssignment()));
        });
    }

    /**
     * A new Assignment projection refreshes its visible requirement summary after
     * the owning workspace has cleared the previous Solution.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void projectedRequirementUpdatesUnslottedSummaryImmediately() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            editor.setAssignment(INITIAL, ignored -> fail("Projection must not report an edit"));
            editor.setAssignmentSolution(null);

            editor.setAssignment(INITIAL.withRequiredEng(50),
                    ignored -> fail("Projection must not report an edit"));

            assertTrue(presentation(editor).contains(
                    "<html>ENG: <font color=\"black\"><b>0</b></font> / <b>54</b></html>"));
        });
    }

    /** Records displayed values without relying on component positions or layout. */
    private static List<Object> presentation(Container container) {
        List<Object> values = new ArrayList<>();
        for (Component component : container.getComponents()) {
            if (!component.isVisible()) {
                continue;
            }
            if (component instanceof JLabel label) {
                values.add(label.getText());
                values.add(label.getIcon());
            } else if (component instanceof JFormattedTextField field) {
                values.add(field.getValue());
            } else if (component instanceof JSlider slider) {
                values.add(slider.getValue());
            } else if (component instanceof JComboBox<?> combo) {
                values.add(combo.getSelectedItem());
            }
            if (component instanceof Container child) {
                values.addAll(presentation(child));
            }
        }
        return values;
    }

    /**
     * Waits briefly for weakly reachable former owners to be collected.
     * Explicit collection is limited to this lifetime assertion because the
     * editor intentionally exposes no callback or retained-Solution inspection.
     *
     * @param references former owner objects that must no longer be retained
     * @throws InterruptedException if the wait is interrupted
     */
    private static void assertEventuallyReleased(List<WeakReference<?>> references) throws InterruptedException {
        for (int attempt = 0; attempt < 40; attempt++) {
            System.gc();
            if (references.stream().allMatch(reference -> reference.get() == null)) {
                return;
            }
            Thread.sleep(25);
        }
        fail("Unbinding must release the former callback owner and retained Solution");
    }

    /**
     * Projection changes all seven numeric controls silently.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void projectionDoesNotEmitEdits() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            List<Assignment> edits = new ArrayList<>();
            editor.setAssignment(INITIAL, edits::add);
            editor.setAssignment(new Assignment(71, 72, 73, 14, 15, 16, 17, 60, 120), edits::add);

            assertAll(
                    () -> assertTrue(edits.isEmpty()),
                    () -> assertEquals(
                            new AssignmentPanel.NumericControlValues(71, 72, 73, 14, 15, 16, 17),
                            editor.numericControls().values()));
        });
    }

    /**
     * Edits arrive before control mutation returns and use the owner's latest projection.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void editsEmitCompleteStateSynchronouslyAndUseAuthoritativeReprojection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                /** Reprojects normalized owner state before the control edit returns. */
                @Override
                public void accept(Assignment intended) {
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    edits.add(intended);
                    // The owner may normalize an edit; the next edit must use that projection.
                    editor.setAssignment(intended.withRequiredEng(80), this);
                }
            };
            editor.setAssignment(INITIAL, owner);
            editor.numericControls().setAssignmentEng(81);
            assertEquals(List.of(new Assignment(81, 22, 33, 4, 5, 6, 7, 20, 95)), edits);
            editor.numericControls().setEventTac(19);
            assertEquals(List.of(
                    new Assignment(81, 22, 33, 4, 5, 6, 7, 20, 95),
                    new Assignment(80, 22, 33, 4, 19, 6, 7, 20, 95)), edits);
        });
    }

    /**
     * Reporting intent alone never commits optimistic editor-owned state.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void editsWithoutReprojectionStillUseTheLastAuthoritativeAssignment() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            List<Assignment> edits = new ArrayList<>();
            editor.setAssignment(INITIAL, edits::add);
            editor.numericControls().setAssignmentEng(81);
            editor.numericControls().setEventTac(19);
            assertEquals(new Assignment(11, 22, 33, 4, 19, 6, 7, 20, 95), edits.getLast());
        });
    }

    /**
     * Unbinding freezes controls, releases old owners, and supports an exclusive later owner.
     *
     * @throws Exception if Swing dispatch or the bounded release wait fails
     */
    @Test
    void reversibleUnbindingFreezesControlsAndTransfersOwnership() throws Exception {
        GameData gameData = GameData.load(Path.of("test", "resources", "gamedata"));
        AtomicReference<AssignmentPanel> reference = new AtomicReference<>();
        AtomicReference<AssignmentPanel.NumericControlValues> controls = new AtomicReference<>();
        List<Object> displayed = new ArrayList<>();
        List<Assignment> oldEdits = new ArrayList<>();
        List<Assignment> newEdits = new ArrayList<>();
        List<WeakReference<?>> formerOwners = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            Consumer<Assignment> oldOwner = oldEdits::add;
            AssignmentSolution oldSolution = solution(gameData);
            formerOwners.add(new WeakReference<>(oldOwner));
            formerOwners.add(new WeakReference<>(oldSolution));
            editor.setAssignment(INITIAL, oldOwner);
            editor.setAssignmentSolution(oldSolution);
            displayed.addAll(presentation(editor));
            controls.set(editor.numericControls().values());

            editor.setAssignment(null, ignored -> fail("Unbinding must ignore the supplied callback"));
            assertAll(
                    () -> assertFalse(editor.hasAssignment()),
                    () -> assertEquals(displayed, presentation(editor)),
                    () -> assertEquals(controls.get(), editor.numericControls().values()),
                    () -> assertThrows(IllegalStateException.class, () -> editor.setAssignmentSolution(null)));
            editor.numericControls().setAssignmentEng(99);
            assertTrue(oldEdits.isEmpty());
            reference.set(editor);
        });

        assertEventuallyReleased(formerOwners);

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = reference.get();
            Assignment rebound = new Assignment(31, 32, 33, 1, 2, 3, 4, 40, 65);
            editor.setAssignment(rebound, newEdits::add);
            editor.setAssignmentSolution(null);
            editor.numericControls().setAssignmentTac(88);

            assertAll(
                    () -> assertTrue(oldEdits.isEmpty()),
                    () -> assertEquals(
                            List.of(new Assignment(31, 88, 33, 1, 2, 3, 4, 40, 65)),
                            newEdits));
        });
    }

    /**
     * Failed binding leaves prior controls, visible presentation, and owner intact.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void nullCallbackFailurePreservesPreviousAssignmentAndOwner() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            List<Assignment> edits = new ArrayList<>();
            editor.setAssignment(INITIAL, edits::add);
            List<Object> displayed = presentation(editor);
            AssignmentPanel.NumericControlValues controls = editor.numericControls().values();
            assertThrows(NullPointerException.class, () -> editor.setAssignment(
                    new Assignment(91, 92, 93, 14, 15, 16, 17, 60, 120), null));
            assertAll(
                    () -> assertEquals(displayed, presentation(editor)),
                    () -> assertEquals(controls, editor.numericControls().values()),
                    () -> assertTrue(editor.hasAssignment()));
            editor.numericControls().setAssignmentTac(88);
            assertEquals(List.of(new Assignment(11, 88, 33, 4, 5, 6, 7, 20, 95)), edits);
        });
    }

    /**
     * Verifies combo-box placeholders stay at index 0 with the established labels,
     * selecting a real Assignment Template or Event emits its canonical fields,
     * and returning to the placeholder emits all-zero requirements or Event modifiers.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void assignmentAndEventComboPlaceholdersAndSelectionsReportCanonicalIntents() throws Exception {
        AssignmentTemplate template = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event event = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(template))
                .events(List.of(event))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox<?>> combos = comboBoxes(editor);
            assertEquals(2, combos.size());
            JComboBox<?> assignmentCombo = combos.get(0);
            JComboBox<?> eventCombo = combos.get(1);

            assertEquals("~~ Select Assignment ~~", assignmentCombo.getItemAt(0).toString());
            assertEquals(template.name(), assignmentCombo.getItemAt(1).toString());
            assertEquals("~~ Select Event ~~", eventCombo.getItemAt(0).toString());
            assertEquals(event.name(), eventCombo.getItemAt(1).toString());

            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    edits.add(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(INITIAL, owner);

            assignmentCombo.setSelectedIndex(1);
            assertEquals(
                    new Assignment(45, 40, 65, 4, 5, 6, 7, 20, 150),
                    edits.getLast());

            eventCombo.setSelectedIndex(1);
            assertEquals(
                    new Assignment(45, 40, 65, -10, 15, -5, 5, 20, 150),
                    edits.getLast());

            assignmentCombo.setSelectedIndex(0);
            assertEquals(
                    new Assignment(0, 0, 0, -10, 15, -5, 5, 20, 0),
                    edits.getLast());

            eventCombo.setSelectedIndex(0);
            assertEquals(
                    new Assignment(0, 0, 0, 0, 0, 0, 0, 20, 0),
                    edits.getLast());
            assertEquals(4, edits.size());
        });
    }

    /**
     * Verifies integrated keyboard prefix completion through AssignmentPanel's real combo boxes
     * reports canonical Assignment Template and Event intents, while Delete and non-matching
     * input preserve the current selection without emitting spurious intents.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void keyboardPrefixCompletionReportsCanonicalIntentsAndRejectsDeleteOrUnmatchedInput() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        AssignmentTemplate patrol = new AssignmentTemplate(
                "Patrol Distant Colonies", Rarity.Rare, 50, 50, 50, 0, 45);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        Event pirates = new Event("Pirate Raiding Party", 0, 10, 0, 5, EventReward.EcS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart, patrol))
                .events(List.of(ionStorm, pirates))
                .build();

        withRecordingLookAndFeel(feedback -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox<?>> combos = comboBoxes(editor);
            JComboBox<?> assignmentCombo = combos.get(0);
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = comboEditorField(assignmentCombo);
            JTextComponent eventField = comboEditorField(eventCombo);

            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    edits.add(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(INITIAL, owner);

            assignmentField.selectAll();
            assignmentField.replaceSelection("ch");
            assertAll(
                    () -> assertEquals(chart.name(), assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals(chart.name(), assignmentField.getText()),
                    () -> assertEquals(2, assignmentField.getSelectionStart()),
                    () -> assertEquals(chart.name().length(), assignmentField.getSelectionEnd()),
                    () -> assertEquals(new Assignment(45, 40, 65, 4, 5, 6, 7, 20, 150), edits.getLast()),
                    () -> assertTrue(feedback.isEmpty()));

            eventField.selectAll();
            eventField.replaceSelection("ION");
            assertAll(
                    () -> assertEquals(ionStorm.name(), eventCombo.getSelectedItem().toString()),
                    () -> assertEquals(ionStorm.name(), eventField.getText()),
                    () -> assertEquals(3, eventField.getSelectionStart()),
                    () -> assertEquals(ionStorm.name().length(), eventField.getSelectionEnd()),
                    () -> assertEquals(new Assignment(45, 40, 65, -10, 15, -5, 5, 20, 150), edits.getLast()),
                    () -> assertTrue(feedback.isEmpty()));

            edits.clear();
            feedback.clear();
            KeyEvent deleteEvent = new KeyEvent(
                    assignmentField, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_DELETE, KeyEvent.CHAR_UNDEFINED);
            KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(assignmentField, deleteEvent);
            assertAll(
                    () -> assertTrue(deleteEvent.isConsumed()),
                    () -> assertEquals(chart.name(), assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals(chart.name(), assignmentField.getText()),
                    () -> assertEquals(List.of(assignmentCombo), feedback),
                    () -> assertTrue(edits.isEmpty()));

            feedback.clear();
            eventField.selectAll();
            eventField.replaceSelection("z");
            assertAll(
                    () -> assertEquals(ionStorm.name(), eventCombo.getSelectedItem().toString()),
                    () -> assertEquals(ionStorm.name(), eventField.getText()),
                    () -> assertEquals(List.of(eventCombo), feedback),
                    () -> assertTrue(edits.isEmpty()));
        });
    }

    /**
     * Pressing Backspace in an Assignment Template or Event combo box must not leave sticky
     * state that blocks a subsequent programmatic reset to the placeholder label.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void backspaceFollowedByProgrammaticPlaceholderSelectionResetsComboEditorTextCleanly() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        withRecordingLookAndFeel(feedback -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox<?>> combos = comboBoxes(editor);
            JComboBox<?> assignmentCombo = combos.get(0);
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = comboEditorField(assignmentCombo);
            JTextComponent eventField = comboEditorField(eventCombo);

            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(INITIAL, owner);

            assignmentField.selectAll();
            assignmentField.replaceSelection("ch");
            KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(
                    assignmentField,
                    new KeyEvent(assignmentField, KeyEvent.KEY_PRESSED, 0L, 0,
                            KeyEvent.VK_BACK_SPACE, KeyEvent.CHAR_UNDEFINED));
            assertEquals(1, assignmentField.getSelectionStart());

            List<String> assignmentSnapshots = recordDocumentSnapshots(assignmentField);
            feedback.clear();
            assignmentCombo.setSelectedIndex(0);
            assertAll(
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals("", assignmentSnapshots.getFirst(),
                            "Sticky Backspace must not block clearing the prior editor text"),
                    () -> assertTrue(feedback.isEmpty()));

            eventField.selectAll();
            eventField.replaceSelection("io");
            KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(
                    eventField,
                    new KeyEvent(eventField, KeyEvent.KEY_PRESSED, 0L, 0,
                            KeyEvent.VK_BACK_SPACE, KeyEvent.CHAR_UNDEFINED));
            assertEquals(1, eventField.getSelectionStart());

            List<String> eventSnapshots = recordDocumentSnapshots(eventField);
            feedback.clear();
            eventCombo.setSelectedIndex(0);
            assertAll(
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()),
                    () -> assertEquals("", eventSnapshots.getFirst(),
                            "Sticky Backspace must not block clearing the prior editor text"),
                    () -> assertTrue(feedback.isEmpty()));
        });
    }

    /** Records editor text snapshots as document mutations occur during a programmatic reset. */
    private static List<String> recordDocumentSnapshots(JTextComponent field) {
        List<String> snapshots = new ArrayList<>();
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                snapshots.add(field.getText());
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                snapshots.add(field.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // PlainDocument does not emit attribute-only updates.
            }
        });
        return snapshots;
    }

    /** Runs a Swing test action under a LookAndFeel that records error-feedback targets. */
    private static void withRecordingLookAndFeel(Consumer<List<Component>> action) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel previous = UIManager.getLookAndFeel();
            List<Component> feedbackTargets = new ArrayList<>();
            try {
                UIManager.setLookAndFeel(new MetalLookAndFeel() {
                    @Override
                    public void provideErrorFeedback(Component component) {
                        feedbackTargets.add(component);
                    }
                });
                action.accept(feedbackTargets);
            } catch (UnsupportedLookAndFeelException e) {
                throw new AssertionError(e);
            } finally {
                try {
                    UIManager.setLookAndFeel(previous);
                } catch (UnsupportedLookAndFeelException e) {
                    throw new AssertionError(e);
                }
            }
        });
    }

    /** Returns the editable text component backing a combo box. */
    private static JTextComponent comboEditorField(JComboBox<?> comboBox) {
        return assertInstanceOf(JTextComponent.class, comboBox.getEditor().getEditorComponent());
    }

    /** Collects all combo boxes in visual traversal order inside the editor. */
    private static List<JComboBox<?>> comboBoxes(Container container) {
        List<JComboBox<?>> combos = new ArrayList<>();
        for (Component component : container.getComponents()) {
            if (component instanceof JComboBox<?> combo) {
                combos.add(combo);
            }
            if (component instanceof Container child) {
                combos.addAll(comboBoxes(child));
            }
        }
        return combos;
    }

    /**
     * Constructor dependencies and unbound complete-Solution projection remain enforced.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void dependenciesAndUnboundSolutionRequirementRemainEnforced() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GameData gameData = GameData.builder().build();
            ShipArtwork shipArtwork = artwork(gameData);
            assertThrows(NullPointerException.class, () -> new AssignmentPanel(null, shipArtwork));
            assertThrows(NullPointerException.class, () -> new AssignmentPanel(GameData.builder().build(), null));
            AssignmentPanel editor = editor();
            assertThrows(IllegalStateException.class, () -> editor.setAssignmentSolution(null));
        });
    }
}
