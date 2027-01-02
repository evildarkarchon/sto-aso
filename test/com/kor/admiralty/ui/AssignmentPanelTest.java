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
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.kor.admiralty.ui.ComboBoxTestSupport.*;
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
            switch (component) {
                case JLabel label -> {
                    values.add(label.getText());
                    values.add(label.getIcon());
                }
                case JFormattedTextField field -> values.add(field.getValue());
                case JSlider slider -> values.add(slider.getValue());
                case JComboBox<?> combo -> values.add(combo.getSelectedItem());
                case null, default -> {}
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
            List<JComboBox> combos = components(editor, JComboBox.class);
            assertEquals(2, combos.size());
            JComboBox<?> assignmentCombo = combos.getFirst();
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
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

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
            KeyEvent deleteEvent = keyPressed(assignmentField, KeyEvent.VK_DELETE);
            dispatch(assignmentField, deleteEvent);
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
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(INITIAL, owner);

            assignmentField.selectAll();
            assignmentField.replaceSelection("ch");
            dispatch(assignmentField, keyPressed(assignmentField, KeyEvent.VK_BACK_SPACE));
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
            dispatch(eventField, keyPressed(eventField, KeyEvent.VK_BACK_SPACE));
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

    /** Collects all components of one type inside a container in visual traversal order. */
    private static <T extends Component> List<T> components(Container container, Class<T> componentType) {
        List<T> found = new ArrayList<>();
        for (Component component : container.getComponents()) {
            if (componentType.isInstance(component)) {
                found.add(componentType.cast(component));
            }
            if (component instanceof Container child) {
                found.addAll(components(child, componentType));
            }
        }
        return found;
    }

    /**
     * A freshly constructed unbound editor initializes every numeric control with
     * a real numeric zero so inspecting {@link AssignmentPanel.NumericControls#values()}
     * before binding never throws a {@link NullPointerException}.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void unboundEditorNumericControlsInitializeToZero() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            assertEquals(
                    new AssignmentPanel.NumericControlValues(0, 0, 0, 0, 0, 0, 0),
                    editor.numericControls().values());
        });
    }

    /**
     * Unrelated Swing property changes and null or non-numeric {@code "value"}
     * transitions on all seven numeric controls emit no Assignment intents, while
     * numeric {@code "value"} edits continue to report complete intended state.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void nonValueAndNullNumericFieldPropertyChangesEmitNoIntents() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            List<Assignment> edits = new ArrayList<>();
            editor.setAssignment(INITIAL, edits::add);

            List<JFormattedTextField> fields = components(editor, JFormattedTextField.class);
            assertEquals(7, fields.size());
            for (JFormattedTextField field : fields) {
                field.setEnabled(false);
                field.setEnabled(true);
                field.setEditable(false);
                field.setEditable(true);
                field.setFont(field.getFont().deriveFont(Font.ITALIC));
                field.setText("not-a-number");
                field.setValue(null);
                for (PropertyChangeListener listener : field.getPropertyChangeListeners("value")) {
                    listener.propertyChange(new PropertyChangeEvent(field, "value", 0, "non-numeric"));
                    listener.propertyChange(new PropertyChangeEvent(field, null, 0, 99));
                }
            }
            assertTrue(edits.isEmpty(),
                    "Non-value, null-name, null-value, and non-Number property changes must emit zero intents");

            editor.numericControls().setAssignmentEng(81);
            assertEquals(List.of(new Assignment(81, 22, 33, 4, 5, 6, 7, 20, 95)), edits);
        });
    }

    /**
     * Projecting {@link Assignment#empty()} silently resets both combo boxes to their
     * placeholders and skips redundant placeholder updates when already reset.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void projectingEmptyAssignmentResetsBothComboBoxesSilently() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    edits.add(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(Assignment.empty(), owner);
            assignmentCombo.setSelectedIndex(1);
            eventCombo.setSelectedIndex(1);
            edits.clear();

            editor.setAssignment(Assignment.empty(), owner);
            assertAll(
                    () -> assertTrue(edits.isEmpty(), "Clearing via projection must emit zero intents"),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()));

            List<Object> redundantComboActions = new ArrayList<>();
            ActionListener recorder = e -> redundantComboActions.add(e.getSource());
            assignmentCombo.addActionListener(recorder);
            eventCombo.addActionListener(recorder);

            editor.setAssignment(Assignment.empty(), owner);
            assertAll(
                    () -> assertTrue(redundantComboActions.isEmpty(),
                            "Re-projecting empty Assignment must skip redundant placeholder sets"),
                    () -> assertTrue(edits.isEmpty()));
        });
    }

    /**
     * Manually diverging a required stat resets only the Assignment Template combo box,
     * while diverging an Event modifier resets only the Event combo box, both silently.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void manualStatDivergenceResetsOnlyMismatchedComboBoxSilently() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    edits.add(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(Assignment.empty(), owner);
            assignmentCombo.setSelectedIndex(1);
            eventCombo.setSelectedIndex(1);
            edits.clear();

            editor.numericControls().setAssignmentEng(99);
            assertAll(
                    () -> assertEquals(1, edits.size(), "Reconciling cbxAssignment must emit no extra intent"),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals(ionStorm.name(), eventCombo.getSelectedItem().toString()),
                    () -> assertEquals(ionStorm.name(), eventField.getText()));

            assignmentCombo.setSelectedIndex(1);
            edits.clear();

            editor.numericControls().setEventCritRate(99);
            assertAll(
                    () -> assertEquals(1, edits.size(), "Reconciling cbxEvent must emit no extra intent"),
                    () -> assertEquals(chart.name(), assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals(chart.name(), assignmentField.getText()),
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()));
        });
    }

    /**
     * Adjusting the target critical-chance slider preserves both the selected
     * Assignment Template and Event.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void targetCritChanceSliderPreservesSelectedTemplateAndEvent() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JSlider slider = components(editor, JSlider.class).getFirst();

            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    edits.add(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(Assignment.empty(), owner);
            assignmentCombo.setSelectedIndex(1);
            eventCombo.setSelectedIndex(1);
            edits.clear();

            slider.setValue(40);
            assertAll(
                    () -> assertEquals(1, edits.size()),
                    () -> assertEquals(40, edits.getFirst().targetCritChance()),
                    () -> assertEquals(chart.name(), assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals(ionStorm.name(), eventCombo.getSelectedItem().toString()));
        });
    }

    /**
     * Duplicate-stat Assignment Templates and Events keep the exact user-selected option
     * across reprojections, and projecting raw matching numbers never auto-selects an entry.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void duplicateStatTemplatesAndEventsRetainExactSelectionAndNeverAutoGuess() throws Exception {
        AssignmentTemplate escortAlpha = new AssignmentTemplate(
                "Escort Convoy Alpha", Rarity.Rare, 45, 45, 45, 4, 0);
        AssignmentTemplate escortBeta = new AssignmentTemplate(
                "Escort Convoy Beta", Rarity.Rare, 45, 45, 45, 4, 0);
        Event bonusAlpha = new Event("Bonus Alpha", 0, 0, 0, 5, EventReward.EcS);
        Event bonusBeta = new Event("Bonus Beta", 0, 0, 0, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(escortAlpha, escortBeta))
                .events(List.of(bonusAlpha, bonusBeta))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JSlider slider = components(editor, JSlider.class).getFirst();

            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    editor.setAssignment(intended, this);
                }
            };
            Assignment matchingNumbers = new Assignment(45, 45, 45, 0, 0, 0, 5, 20, 240);
            editor.setAssignment(matchingNumbers, owner);
            assertAll(
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString(),
                            "Projection must never auto-guess an Assignment Template"),
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString(),
                            "Projection must never auto-guess an Event"));

            assignmentCombo.setSelectedIndex(2);
            eventCombo.setSelectedIndex(2);
            slider.setValue(30);
            assertAll(
                    () -> assertEquals(escortBeta.name(), assignmentCombo.getSelectedItem().toString(),
                            "Exact user-selected duplicate-stat Template must be retained"),
                    () -> assertEquals(bonusBeta.name(), eventCombo.getSelectedItem().toString(),
                            "Exact user-selected duplicate-stat Event must be retained"));
        });
    }

    /**
     * Rebinding to an Assignment that disagrees on Template requirements (including duration)
     * or Event modifiers resets only the mismatched combo box silently, while unbinding via
     * {@code setAssignment(null, ...)} leaves both combo boxes frozen.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void rebindingToNonMatchingAssignmentResetsMismatchedCombosSilentlyWhileUnbindingKeepsCombosFrozen()
            throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    edits.add(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(Assignment.empty(), owner);
            assignmentCombo.setSelectedIndex(1);
            eventCombo.setSelectedIndex(1);
            edits.clear();

            // Same ENG/TAC/SCI and Event stats, but duration differs from 150 min -> Template mismatch only.
            editor.setAssignment(new Assignment(45, 40, 65, -10, 15, -5, 5, 20, 180), owner);
            assertAll(
                    () -> assertTrue(edits.isEmpty()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals(ionStorm.name(), eventCombo.getSelectedItem().toString()),
                    () -> assertEquals(ionStorm.name(), eventField.getText()));

            assignmentCombo.setSelectedIndex(1);
            edits.clear();

            // Matches Template exactly, but Event critRate differs -> Event mismatch only.
            editor.setAssignment(new Assignment(45, 40, 65, -10, 15, -5, 25, 20, 150), owner);
            assertAll(
                    () -> assertTrue(edits.isEmpty()),
                    () -> assertEquals(chart.name(), assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals(chart.name(), assignmentField.getText()),
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()));

            eventCombo.setSelectedIndex(1);
            edits.clear();

            editor.setAssignment(null, null);
            assertAll(
                    () -> assertFalse(editor.hasAssignment()),
                    () -> assertTrue(edits.isEmpty()),
                    () -> assertEquals(chart.name(), assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals(chart.name(), assignmentField.getText()),
                    () -> assertEquals(ionStorm.name(), eventCombo.getSelectedItem().toString()),
                    () -> assertEquals(ionStorm.name(), eventField.getText()));
        });
    }

    /**
     * Pressing Backspace while typing in either combo box and then clearing via an empty
     * Assignment projection resets both combo selections and editor text cleanly without
     * look-and-feel error feedback or emitted intents.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void backspaceFollowedByEmptyAssignmentProjectionResetsComboBoxesCleanly() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        withRecordingLookAndFeel(feedback -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

            List<Assignment> edits = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    edits.add(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(Assignment.empty(), owner);

            assignmentField.selectAll();
            assignmentField.replaceSelection("ch");
            dispatch(assignmentField, keyPressed(assignmentField, KeyEvent.VK_BACK_SPACE));

            eventField.selectAll();
            eventField.replaceSelection("io");
            dispatch(eventField, keyPressed(eventField, KeyEvent.VK_BACK_SPACE));

            edits.clear();
            feedback.clear();
            editor.setAssignment(Assignment.empty(), owner);

            assertAll(
                    () -> assertTrue(edits.isEmpty()),
                    () -> assertTrue(feedback.isEmpty(),
                            "Clearing after Backspace must not emit error feedback"),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()));
        });
    }

    /**
     * When a synchronous owner normalizes an autocomplete-selected Assignment Template or
     * Event so its stats no longer match, both the combo-box selection and its editor text
     * reconcile cleanly to the placeholder rather than retaining the stale typed match.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void reentrantOwnerNormalizationDuringAutocompleteReconcilesComboSelectionAndEditorText() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

            Consumer<Assignment> normalizingOwner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    Assignment normalized = intended;
                    if (intended.requiredEng() == chart.eng()) {
                        normalized = normalized.withRequiredEng(chart.eng() + 1);
                    }
                    if (intended.eventCritRate() == ionStorm.critRate()) {
                        normalized = normalized.withEventCritRate(ionStorm.critRate() + 1);
                    }
                    editor.setAssignment(normalized, this);
                }
            };
            editor.setAssignment(Assignment.empty(), normalizingOwner);

            assignmentField.selectAll();
            assignmentField.replaceSelection("ch");
            assertAll(
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals(0, assignmentField.getSelectionStart()),
                    () -> assertEquals("~~ Select Assignment ~~".length(), assignmentField.getSelectionEnd()),
                    () -> assertEquals(chart.eng() + 1, editor.numericControls().values().assignmentEng()));

            eventField.selectAll();
            eventField.replaceSelection("io");
            assertAll(
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()),
                    () -> assertEquals(0, eventField.getSelectionStart()),
                    () -> assertEquals("~~ Select Event ~~".length(), eventField.getSelectionEnd()),
                    () -> assertEquals(ionStorm.critRate() + 1, editor.numericControls().values().eventCritRate()));
        });
    }

    /**
     * Projecting a non-empty Assignment when either combo box holds a non-option
     * selection (neither an Assignment Template option nor an Event option, including
     * raw strings or {@code null}) silently reconciles both combo boxes back to their
     * placeholders.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void projectingNonEmptyAssignmentReconcilesNonOptionComboSelectionsToPlaceholdersSilently() throws Exception {
        AssignmentTemplate chart = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        Event ionStorm = new Event("Ion Storm", -10, 15, -5, 5, EventReward.DilithiumS);
        GameData gameData = GameData.builder()
                .assignmentTemplates(List.of(chart))
                .events(List.of(ionStorm))
                .build();

        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = new AssignmentPanel(gameData, artwork(gameData));
            List<JComboBox> combos = components(editor, JComboBox.class);
            JComboBox<?> assignmentCombo = combos.getFirst();
            JComboBox<?> eventCombo = combos.get(1);
            JTextComponent assignmentField = editorComponent(assignmentCombo);
            JTextComponent eventField = editorComponent(eventCombo);

            List<Assignment> edits = new ArrayList<>();
            // Keep the non-option selections in place before projecting (avoid synchronous owner reprojection
            // resetting them during setSelectedItem).
            assignmentCombo.setSelectedItem("Custom Assignment");
            eventCombo.setSelectedItem("Custom Event");
            assertEquals("Custom Assignment", assignmentCombo.getSelectedItem());
            assertEquals("Custom Event", eventCombo.getSelectedItem());

            editor.setAssignment(INITIAL, edits::add);
            assertAll(
                    () -> assertTrue(edits.isEmpty(), "Reconciliation must emit zero intents"),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()));

            // Null selections on editable combo boxes must also reconcile silently to placeholders.
            assignmentCombo.setSelectedItem(null);
            eventCombo.setSelectedItem(null);
            assertNull(assignmentCombo.getSelectedItem());
            assertNull(eventCombo.getSelectedItem());
            edits.clear();

            editor.setAssignment(INITIAL.withEventCritRate(25), edits::add);
            assertAll(
                    () -> assertTrue(edits.isEmpty(), "Reconciliation must emit zero intents"),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Assignment ~~", assignmentField.getText()),
                    () -> assertEquals("~~ Select Event ~~", eventCombo.getSelectedItem().toString()),
                    () -> assertEquals("~~ Select Event ~~", eventField.getText()));
        });
    }

    /**
     * Unslotted summary labels color {@code CRIT} green whenever the Event critical
     * rating meets or exceeds the Assignment's target critical rating and black when
     * below it, while unmet ENG, TAC, and SCI totals remain black.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void unslottedCritSummaryColorsGreenWhenEventCritMeetsOrExceedsTargetAndBlackWhenBelow() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AssignmentPanel editor = editor();
            Consumer<Assignment> noEdits = ignored -> fail("Projection must not report an edit");

            // Total stats = 10 + 85 + 10 = 105; at 20% targetCritChance, critRate() == 52.
            Assignment exceedsTarget = new Assignment(10, 10, 10, 0, 75, 0, 100, 20, 1200);
            assertEquals(52, exceedsTarget.critRate());
            editor.setAssignment(exceedsTarget, noEdits);
            List<Object> exceedsPresentation = presentation(editor);
            assertAll(
                    () -> assertTrue(exceedsPresentation.contains(
                            "<html>ENG: <font color=\"black\"><b>0</b></font> / <b>10</b></html>")),
                    () -> assertTrue(exceedsPresentation.contains(
                            "<html>TAC: <font color=\"black\"><b>0</b></font> / <b>85</b></html>")),
                    () -> assertTrue(exceedsPresentation.contains(
                            "<html>SCI: <font color=\"black\"><b>0</b></font> / <b>10</b></html>")),
                    () -> assertTrue(exceedsPresentation.contains(
                            "<html>CRIT: <font color=\"green\"><b>100</b></font> / <b>52</b></html>")));

            Assignment meetsTarget = exceedsTarget.withEventCritRate(52);
            editor.setAssignment(meetsTarget, noEdits);
            assertTrue(presentation(editor).contains(
                    "<html>CRIT: <font color=\"green\"><b>52</b></font> / <b>52</b></html>"));

            Assignment belowTarget = exceedsTarget.withEventCritRate(51);
            editor.setAssignment(belowTarget, noEdits);
            assertTrue(presentation(editor).contains(
                    "<html>CRIT: <font color=\"black\"><b>51</b></font> / <b>52</b></html>"));

            editor.setAssignment(Assignment.empty(), noEdits);
            assertTrue(presentation(editor).contains(
                    "<html>CRIT: <font color=\"green\"><b>0</b></font> / <b>0</b></html>"));
        });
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
