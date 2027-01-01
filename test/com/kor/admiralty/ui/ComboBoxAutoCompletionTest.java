/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui;

import org.junit.jupiter.api.Test;

import javax.swing.*;
import javax.swing.plaf.basic.BasicComboBoxEditor;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.event.ActionListener;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.ComboBoxTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises synthetic edge cases of {@link ComboBoxAutoCompletion} that cannot be
 * triggered through {@link AssignmentPanel}'s always-populated combo boxes.
 */
class ComboBoxAutoCompletionTest {

    /**
     * Enabling auto-completion rejects a null combo box on the Swing event thread.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void enableRejectsNullComboBox() throws Exception {
        SwingUtilities.invokeAndWait(() ->
                assertThrows(NullPointerException.class, () -> ComboBoxAutoCompletion.enable(null)));
    }

    /**
     * Enabling auto-completion outside the Swing event thread fails without mutating the combo box.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void enableRejectsOffThreadCalls() throws Exception {
        AtomicReference<JComboBox<String>> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ref.set(new JComboBox<>(new String[]{"Alpha", "Beta"})));

        assertFalse(SwingUtilities.isEventDispatchThread());
        JComboBox<String> comboBox = ref.get();
        assertThrows(IllegalStateException.class, () -> ComboBoxAutoCompletion.enable(comboBox));

        SwingUtilities.invokeAndWait(() -> assertFalse(comboBox.isEditable()));
    }

    /**
     * Enabling auto-completion makes the combo box editable, highlights the initial selection,
     * and stays idempotent across repeat calls without duplicating listeners.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void enableMakesComboBoxEditableSyncsInitialSelectionAndIsIdempotent() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta"});
            assertFalse(comboBox.isEditable());

            ComboBoxAutoCompletion.enable(comboBox);

            JTextComponent editor = editorComponent(comboBox);
            Document document = editor.getDocument();
            int actionListeners = comboBox.getActionListeners().length;
            int propertyListeners = comboBox.getPropertyChangeListeners().length;
            int keyListeners = editor.getKeyListeners().length;
            int focusListeners = editor.getFocusListeners().length;

            assertAll(
                    () -> assertTrue(comboBox.isEditable()),
                    () -> assertEquals("Alpha", editor.getText()),
                    () -> assertEquals(0, editor.getSelectionStart()),
                    () -> assertEquals("Alpha".length(), editor.getSelectionEnd()));

            ComboBoxAutoCompletion.enable(comboBox);

            assertAll(
                    () -> assertSame(document, editor.getDocument()),
                    () -> assertEquals(actionListeners, comboBox.getActionListeners().length),
                    () -> assertEquals(propertyListeners, comboBox.getPropertyChangeListeners().length),
                    () -> assertEquals(keyListeners, editor.getKeyListeners().length),
                    () -> assertEquals(focusListeners, editor.getFocusListeners().length));
        });
    }

    /**
     * Prefix typing completes case-insensitively, keeps the currently selected item while it
     * still matches, and switches to the first matching model item otherwise.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void prefixTypingCompletesCaseInsensitivelyAndKeepsMatchingSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta", "Betamax"});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            editor.replaceSelection("b");
            assertAll(
                    () -> assertEquals("Beta", comboBox.getSelectedItem()),
                    () -> assertEquals("Beta", editor.getText()),
                    () -> assertEquals(1, editor.getSelectionStart()),
                    () -> assertEquals(4, editor.getSelectionEnd()));

            // Continue typing into the highlighted suffix to narrow from Beta to Betamax.
            editor.replaceSelection("etam");
            assertAll(
                    () -> assertEquals("Betamax", comboBox.getSelectedItem()),
                    () -> assertEquals("Betamax", editor.getText()),
                    () -> assertEquals(5, editor.getSelectionStart()),
                    () -> assertEquals(7, editor.getSelectionEnd()));

            // While Betamax is already selected, a matching prefix keeps Betamax instead of jumping to Beta.
            editor.selectAll();
            editor.replaceSelection("BE");
            assertAll(
                    () -> assertEquals("Betamax", comboBox.getSelectedItem()),
                    () -> assertEquals("Betamax", editor.getText()),
                    () -> assertEquals(2, editor.getSelectionStart()),
                    () -> assertEquals(7, editor.getSelectionEnd()));
        });
    }

    /**
     * Prefix case folding uses {@link Locale#ROOT} regardless of the JVM default locale.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void prefixMatchingUsesLocaleRootUnderTurkishDefaultLocale() throws Exception {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.of("tr", "TR"));
            SwingUtilities.invokeAndWait(() -> {
                JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Ion Storm", "ion cloud"});
                ComboBoxAutoCompletion.enable(comboBox);
                JTextComponent editor = editorComponent(comboBox);

                editor.replaceSelection("i");
                assertAll(
                        () -> assertEquals("Ion Storm", comboBox.getSelectedItem()),
                        () -> assertEquals("Ion Storm", editor.getText()),
                        () -> assertEquals(1, editor.getSelectionStart()),
                        () -> assertEquals("Ion Storm".length(), editor.getSelectionEnd()));

                editor.selectAll();
                editor.replaceSelection("ION C");
                assertAll(
                        () -> assertEquals("ion cloud", comboBox.getSelectedItem()),
                        () -> assertEquals("ion cloud", editor.getText()),
                        () -> assertEquals(5, editor.getSelectionStart()),
                        () -> assertEquals("ion cloud".length(), editor.getSelectionEnd()));
            });
        } finally {
            Locale.setDefault(previous);
        }
    }

    /**
     * Lookup skips null model entries and items whose {@code toString()} returns null.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void lookupSkipsNullModelElementsAndNullTextItems() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Object nullTextItem = new Object() {
                @Override
                public String toString() {
                    return null;
                }
            };
            DefaultComboBoxModel<Object> model = new DefaultComboBoxModel<>(
                    new Object[]{null, nullTextItem, "Nebula"});
            JComboBox<Object> comboBox = new JComboBox<>(model);
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            editor.replaceSelection("n");
            assertAll(
                    () -> assertEquals("Nebula", comboBox.getSelectedItem()),
                    () -> assertEquals("Nebula", editor.getText()),
                    () -> assertEquals(1, editor.getSelectionStart()),
                    () -> assertEquals("Nebula".length(), editor.getSelectionEnd()));
        });
    }

    /**
     * Inserting a null or empty string into the document is a safe no-op.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void insertStringIgnoresNullAndEmptyStrings() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta"});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);
            Document document = editor.getDocument();

            assertDoesNotThrow(() -> {
                try {
                    document.insertString(0, null, null);
                    document.insertString(0, "", null);
                } catch (BadLocationException e) {
                    throw new AssertionError(e);
                }
            });

            assertAll(
                    () -> assertEquals("Alpha", comboBox.getSelectedItem()),
                    () -> assertEquals("Alpha", editor.getText()));
        });
    }

    /**
     * Unmatched typing on empty models, null selections, and populated selections never throws
     * and delegates error feedback to the active LookAndFeel.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void unmatchedTypingHandlesEmptyAndNullSelectionsWithLookAndFeelFeedback() throws Exception {
        withRecordingLookAndFeel(feedback -> {
            JComboBox<String> emptyCombo = new JComboBox<>();
            ComboBoxAutoCompletion.enable(emptyCombo);
            JTextComponent emptyEditor = editorComponent(emptyCombo);

            emptyEditor.replaceSelection("z");
            assertAll(
                    () -> assertNull(emptyCombo.getSelectedItem()),
                    () -> assertEquals("", emptyEditor.getText()),
                    () -> assertEquals(0, emptyEditor.getCaretPosition()),
                    () -> assertEquals(List.of(emptyCombo), feedback));

            JComboBox<String> populatedCombo = new JComboBox<>(new String[]{"Alpha", "Beta"});
            ComboBoxAutoCompletion.enable(populatedCombo);
            JTextComponent populatedEditor = editorComponent(populatedCombo);
            populatedCombo.setSelectedItem(null);
            feedback.clear();

            populatedEditor.replaceSelection("z");
            assertAll(
                    () -> assertNull(populatedCombo.getSelectedItem()),
                    () -> assertEquals("", populatedEditor.getText()),
                    () -> assertEquals(0, populatedEditor.getCaretPosition()),
                    () -> assertEquals(List.of(populatedCombo), feedback));

            populatedCombo.setSelectedItem("Alpha");
            feedback.clear();
            populatedEditor.selectAll();
            populatedEditor.replaceSelection("z");
            assertAll(
                    () -> assertEquals("Alpha", populatedCombo.getSelectedItem()),
                    () -> assertEquals("Alpha", populatedEditor.getText()),
                    () -> assertEquals(0, populatedEditor.getSelectionStart()),
                    () -> assertEquals("Alpha".length(), populatedEditor.getSelectionEnd()),
                    () -> assertEquals(List.of(populatedCombo), feedback));
        });
    }

    /**
     * Caret highlighting clamps safely to document bounds when the fallback selected item is
     * shorter than the rejected insertion offset.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void caretHighlightingClampsSafelyWhenSelectedItemShortens() throws Exception {
        withRecordingLookAndFeel(feedback -> {
            AtomicReference<String> label = new AtomicReference<>("Hello");
            Object dynamicItem = new Object() {
                @Override
                public String toString() {
                    return label.get();
                }
            };
            JComboBox<Object> comboBox = new JComboBox<>(new Object[]{dynamicItem});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);
            assertEquals("Hello", editor.getText());

            label.set("Hi");
            assertDoesNotThrow(() -> {
                try {
                    editor.getDocument().insertString(4, "z", null);
                } catch (BadLocationException e) {
                    throw new AssertionError(e);
                }
            });

            assertAll(
                    () -> assertEquals("Hi", editor.getText()),
                    () -> assertEquals(2, editor.getSelectionStart()),
                    () -> assertEquals(2, editor.getSelectionEnd()),
                    () -> assertEquals(List.of(comboBox), feedback));
        });
    }

    /**
     * Backspace rewinds the completed highlight without clearing the matched item and never leaves
     * sticky state behind for subsequent programmatic selection updates.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void backspaceRewindsSelectionAndClearsStateForProgrammaticReset() throws Exception {
        withRecordingLookAndFeel(feedback -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Placeholder", "Charter", "Delta"});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            editor.replaceSelection("ch");
            assertEquals("Charter", comboBox.getSelectedItem());
            assertEquals(2, editor.getSelectionStart());

            dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE));
            assertAll(
                    () -> assertEquals("Charter", comboBox.getSelectedItem()),
                    () -> assertEquals("Charter", editor.getText()),
                    () -> assertEquals(1, editor.getSelectionStart()),
                    () -> assertEquals("Charter".length(), editor.getSelectionEnd()),
                    () -> assertTrue(feedback.isEmpty()));

            dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE));
            assertAll(
                    () -> assertEquals("Charter", comboBox.getSelectedItem()),
                    () -> assertEquals("Charter", editor.getText()),
                    () -> assertEquals(0, editor.getSelectionStart()),
                    () -> assertEquals("Charter".length(), editor.getSelectionEnd()),
                    () -> assertTrue(feedback.isEmpty()));

            dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE));
            assertAll(
                    () -> assertEquals("Charter", comboBox.getSelectedItem()),
                    () -> assertEquals("Charter", editor.getText()),
                    () -> assertEquals(0, editor.getSelectionStart()),
                    () -> assertEquals("Charter".length(), editor.getSelectionEnd()),
                    () -> assertEquals(List.of(comboBox), feedback));

            // Immediately resetting programmatically (as a mouse click on Clear does) must succeed cleanly.
            feedback.clear();
            comboBox.setSelectedItem("Placeholder");
            assertAll(
                    () -> assertEquals("Placeholder", comboBox.getSelectedItem()),
                    () -> assertEquals("Placeholder", editor.getText()),
                    () -> assertEquals(0, editor.getSelectionStart()),
                    () -> assertEquals("Placeholder".length(), editor.getSelectionEnd()),
                    () -> assertTrue(feedback.isEmpty()));

            // Backspace at caret 0 with no selection (where Swing skips Document.remove) must not stick either.
            editor.setCaretPosition(0);
            dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE));
            feedback.clear();
            comboBox.setSelectedItem("Delta");
            assertAll(
                    () -> assertEquals("Delta", comboBox.getSelectedItem()),
                    () -> assertEquals("Delta", editor.getText()),
                    () -> assertTrue(feedback.isEmpty()));
        });
    }

    /**
     * Modified {@code VK_BACK_SPACE} events that do not invoke {@code delete-previous}
     * ({@code Ctrl}, {@code Alt}, {@code Meta}) never corrupt editor text or leave
     * {@code hitBackspace} sticky, while {@code Shift+Backspace} follows Swing's
     * {@code delete-previous} binding cleanly.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void modifiedBackspaceDoesNotLeaveStickyStateAndShiftBackspaceRewindsCleanly() throws Exception {
        withRecordingLookAndFeel(feedback -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Placeholder", "Charter", "Delta"});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            // Shift+Backspace is bound to delete-previous in Swing's InputMap and rewinds like plain Backspace.
            editor.replaceSelection("ch");
            assertEquals("Charter", comboBox.getSelectedItem());
            dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE, InputEvent.SHIFT_DOWN_MASK));
            assertAll(
                    () -> assertEquals("Charter", comboBox.getSelectedItem()),
                    () -> assertEquals("Charter", editor.getText()),
                    () -> assertEquals(1, editor.getSelectionStart()),
                    () -> assertEquals("Charter".length(), editor.getSelectionEnd()),
                    () -> assertTrue(feedback.isEmpty()));

            comboBox.setSelectedItem("Placeholder");
            assertAll(
                    () -> assertEquals("Placeholder", editor.getText()),
                    () -> assertTrue(feedback.isEmpty()));

            int[] unhandledModifiers = {
                    InputEvent.CTRL_DOWN_MASK,
                    InputEvent.ALT_DOWN_MASK,
                    InputEvent.META_DOWN_MASK
            };
            for (int modifier : unhandledModifiers) {
                // Full-selection state (caret at 0, selection 0..len).
                comboBox.setSelectedItem("Charter");
                feedback.clear();
                dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE, modifier));
                assertAll(
                        () -> assertEquals("Charter", comboBox.getSelectedItem()),
                        () -> assertEquals("Charter", editor.getText()),
                        () -> assertTrue(feedback.isEmpty()));

                comboBox.setSelectedItem("Placeholder");
                assertAll(
                        () -> assertEquals("Placeholder", comboBox.getSelectedItem()),
                        () -> assertEquals("Placeholder", editor.getText()),
                        () -> assertTrue(feedback.isEmpty()));

                // Mid-typing state (caret at 2, selection 2..len).
                editor.selectAll();
                editor.replaceSelection("ch");
                feedback.clear();
                dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE, modifier));
                assertAll(
                        () -> assertEquals("Charter", comboBox.getSelectedItem()),
                        () -> assertEquals("Charter", editor.getText()),
                        () -> assertTrue(feedback.isEmpty()));

                comboBox.setSelectedItem("Placeholder");
                assertAll(
                        () -> assertEquals("Placeholder", comboBox.getSelectedItem()),
                        () -> assertEquals("Placeholder", editor.getText()),
                        () -> assertTrue(feedback.isEmpty()));
            }
        });
    }

    /**
     * Consumed, disabled, and non-editable {@code VK_BACK_SPACE} events never arm sticky
     * backspace state, and {@code keyReleased} clears backspace state even if a later
     * listener consumes {@code KEY_PRESSED}.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void consumedDisabledAndNonEditableBackspaceDoNotLeaveStickyState() throws Exception {
        withRecordingLookAndFeel(feedback -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Placeholder", "Charter", "Delta"});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            // Already-consumed Backspace key event.
            editor.selectAll();
            editor.replaceSelection("ch");
            feedback.clear();
            KeyEvent consumed = keyPressed(editor, KeyEvent.VK_BACK_SPACE);
            consumed.consume();
            dispatch(editor, consumed);
            comboBox.setSelectedItem("Placeholder");
            assertAll(
                    () -> assertEquals("Placeholder", editor.getText()),
                    () -> assertTrue(feedback.isEmpty()));

            // Disabled combo box receiving Backspace.
            editor.selectAll();
            editor.replaceSelection("ch");
            feedback.clear();
            comboBox.setEnabled(false);
            dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE));
            comboBox.setSelectedItem("Placeholder");
            comboBox.setEnabled(true);
            assertAll(
                    () -> assertEquals("Placeholder", editor.getText()),
                    () -> assertTrue(feedback.isEmpty()));

            // Non-editable editor receiving Backspace: Swing's own DeletePrevCharAction may beep
            // on the read-only editor, but ComboBoxAutoCompletion must not emit feedback or stick.
            editor.selectAll();
            editor.replaceSelection("ch");
            feedback.clear();
            editor.setEditable(false);
            dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE));
            assertFalse(feedback.contains(comboBox),
                    "ComboBoxAutoCompletion must not emit error feedback on a non-editable editor");
            feedback.clear();
            editor.setEditable(true);
            comboBox.setSelectedItem("Placeholder");
            assertAll(
                    () -> assertEquals("Placeholder", editor.getText()),
                    () -> assertTrue(feedback.isEmpty()));

            // Later KeyListener consumes VK_BACK_SPACE; keyReleased clears state before programmatic reset.
            KeyAdapter consumingLaterListener = new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
                        e.consume();
                    }
                }
            };
            editor.addKeyListener(consumingLaterListener);
            try {
                editor.selectAll();
                editor.replaceSelection("ch");
                feedback.clear();
                dispatch(editor, keyPressed(editor, KeyEvent.VK_BACK_SPACE));
                dispatch(editor, keyReleased(editor, KeyEvent.VK_BACK_SPACE));
                comboBox.setSelectedItem("Placeholder");
                assertAll(
                        () -> assertEquals("Placeholder", editor.getText()),
                        () -> assertTrue(feedback.isEmpty()));
            } finally {
                editor.removeKeyListener(consumingLaterListener);
            }
        });
    }

    /**
     * Pressing Delete is consumed with LookAndFeel error feedback while preserving selection and text.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void deleteKeyIsConsumedWithLookAndFeelFeedbackWithoutChangingSelection() throws Exception {
        withRecordingLookAndFeel(feedback -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta"});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            KeyEvent deleteEvent = keyPressed(editor, KeyEvent.VK_DELETE);
            dispatch(editor, deleteEvent);

            assertAll(
                    () -> assertTrue(deleteEvent.isConsumed()),
                    () -> assertEquals("Alpha", comboBox.getSelectedItem()),
                    () -> assertEquals("Alpha", editor.getText()),
                    () -> assertEquals(List.of(comboBox), feedback));
        });
    }

    /**
     * Key presses open the popup when the combo box is displayable, focus gain highlights all text,
     * and focus loss does not run the retired Java 1.5 popup-hiding workaround.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void keyPressOpensDisplayablePopupAndFocusGainHighlightsAllText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<Boolean> popupTransitions = new ArrayList<>();
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta"}) {
                @Override
                public boolean isDisplayable() {
                    return true;
                }

                @Override
                public void setPopupVisible(boolean visible) {
                    popupTransitions.add(visible);
                }
            };
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            editor.setCaretPosition(2);
            assertEquals(2, editor.getSelectionStart());
            assertEquals(2, editor.getSelectionEnd());

            dispatch(editor, new FocusEvent(editor, FocusEvent.FOCUS_GAINED));
            assertAll(
                    () -> assertEquals(0, editor.getSelectionStart()),
                    () -> assertEquals("Alpha".length(), editor.getSelectionEnd()));

            dispatch(editor, keyPressed(editor, KeyEvent.VK_A));
            dispatch(editor, new FocusEvent(editor, FocusEvent.FOCUS_LOST));
            assertEquals(List.of(true), popupTransitions);
        });
    }

    /**
     * When a synchronous action listener reconciles the combo-box selection during prefix
     * completion, the editor synchronizes to the authoritative post-listener selection and
     * highlights from index 0 instead of overwriting with the stale typed match.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void synchronousSelectionOverrideDuringTypingReconcilesEditorTextAndHighlightsAll() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"~~ Select ~~", "Alpha", "Beta"});
            ComboBoxAutoCompletion.enable(comboBox);
            comboBox.addActionListener(e -> {
                if ("Alpha".equals(comboBox.getSelectedItem())) {
                    comboBox.setSelectedItem("~~ Select ~~");
                } else if ("Beta".equals(comboBox.getSelectedItem())) {
                    comboBox.setSelectedItem(null);
                }
            });
            JTextComponent editor = editorComponent(comboBox);

            editor.replaceSelection("a");
            assertAll(
                    () -> assertEquals("~~ Select ~~", comboBox.getSelectedItem()),
                    () -> assertEquals("~~ Select ~~", editor.getText()),
                    () -> assertEquals(0, editor.getSelectionStart()),
                    () -> assertEquals("~~ Select ~~".length(), editor.getSelectionEnd()));

            editor.replaceSelection("b");
            assertAll(
                    () -> assertNull(comboBox.getSelectedItem()),
                    () -> assertEquals("", editor.getText()),
                    () -> assertEquals(0, editor.getSelectionStart()),
                    () -> assertEquals(0, editor.getSelectionEnd()));
        });
    }

    /**
     * Swapping combo-box editors detaches listeners from prior editors, tolerates non-text
     * and null editors without crashing, preserves idempotency, and restores completion on a
     * subsequent JTextComponent editor.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void swappingEditorsDetachesOldListenersGuardsNonTextAndNullEditorsAndRestoresCompletion()
            throws Exception {
        withRecordingLookAndFeel(feedback -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta"});
            JTextComponent firstEditor = editorComponent(comboBox);
            int initialKeyListeners = firstEditor.getKeyListeners().length;
            int initialFocusListeners = firstEditor.getFocusListeners().length;

            ComboBoxAutoCompletion.enable(comboBox);
            int actionListeners = comboBox.getActionListeners().length;
            int propertyListeners = comboBox.getPropertyChangeListeners().length;
            assertEquals(initialKeyListeners + 1, firstEditor.getKeyListeners().length);

            BasicComboBoxEditor secondComboEditor = new BasicComboBoxEditor();
            JTextComponent secondEditor = assertInstanceOf(
                    JTextComponent.class, secondComboEditor.getEditorComponent());
            int secondInitialKeys = secondEditor.getKeyListeners().length;
            int secondInitialFocus = secondEditor.getFocusListeners().length;
            comboBox.setEditor(secondComboEditor);

            // Detached editor must have no completion listeners or shared document left behind.
            dispatch(firstEditor, keyPressed(firstEditor, KeyEvent.VK_DELETE));
            firstEditor.setText("b");
            assertAll(
                    () -> assertFalse(feedback.contains(comboBox)),
                    () -> assertNotSame(secondEditor.getDocument(), firstEditor.getDocument()),
                    () -> assertEquals(initialKeyListeners, firstEditor.getKeyListeners().length),
                    () -> assertEquals(initialFocusListeners, firstEditor.getFocusListeners().length),
                    () -> assertEquals(secondInitialKeys + 1, secondEditor.getKeyListeners().length),
                    () -> assertEquals("Alpha", comboBox.getSelectedItem()),
                    () -> assertEquals("Alpha", secondEditor.getText()));

            secondEditor.selectAll();
            secondEditor.replaceSelection("b");
            assertEquals("Beta", comboBox.getSelectedItem());
            assertEquals("Beta", secondEditor.getText());

            // Non-JTextComponent editor must detach old listeners and avoid ClassCastException.
            ComboBoxEditor labelEditor = new LabelComboBoxEditor();
            assertDoesNotThrow(() -> comboBox.setEditor(labelEditor));
            assertAll(
                    () -> assertEquals(secondInitialKeys, secondEditor.getKeyListeners().length),
                    () -> assertEquals(secondInitialFocus, secondEditor.getFocusListeners().length));
            assertDoesNotThrow(() -> comboBox.setSelectedItem("Alpha"));

            // Repeating enable(...) while a non-text editor is installed must stay idempotent.
            ComboBoxAutoCompletion.enable(comboBox);
            assertAll(
                    () -> assertEquals(actionListeners, comboBox.getActionListeners().length),
                    () -> assertEquals(propertyListeners, comboBox.getPropertyChangeListeners().length));

            // Null editor component must not throw.
            ComboBoxEditor nullComponentEditor = new NullComponentComboBoxEditor();
            assertDoesNotThrow(() -> comboBox.setEditor(nullComponentEditor));
            assertDoesNotThrow(() -> comboBox.setSelectedItem("Beta"));

            // Restoring a text editor synchronizes to the current selection and resumes completion.
            BasicComboBoxEditor thirdComboEditor = new BasicComboBoxEditor();
            comboBox.setEditor(thirdComboEditor);
            JTextComponent thirdEditor = assertInstanceOf(
                    JTextComponent.class, thirdComboEditor.getEditorComponent());
            assertEquals("Beta", thirdEditor.getText());

            // A null editor property-change value must detach the active editor without NPE.
            PropertyChangeEvent nullEditorEvent = new PropertyChangeEvent(
                    comboBox, "editor", thirdComboEditor, null);
            for (PropertyChangeListener listener : comboBox.getPropertyChangeListeners("editor")) {
                assertDoesNotThrow(() -> listener.propertyChange(nullEditorEvent));
            }
            assertEquals(secondInitialKeys, thirdEditor.getKeyListeners().length);
            assertDoesNotThrow(() -> comboBox.setSelectedItem("Alpha"));

            // Re-attaching a text editor resumes completion cleanly.
            BasicComboBoxEditor fourthComboEditor = new BasicComboBoxEditor();
            comboBox.setEditor(fourthComboEditor);
            JTextComponent fourthEditor = assertInstanceOf(
                    JTextComponent.class, fourthComboEditor.getEditorComponent());
            assertEquals("Alpha", fourthEditor.getText());
            fourthEditor.selectAll();
            fourthEditor.replaceSelection("b");
            assertAll(
                    () -> assertEquals("Beta", comboBox.getSelectedItem()),
                    () -> assertEquals("Beta", fourthEditor.getText()));
        });
    }

    /**
     * Enabling auto-completion on a combo box whose editor is null does not throw and
     * later activates completion if a text editor is installed.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void enableHandlesInitiallyNullEditorSafely() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta"});
            comboBox.setUI(null);
            comboBox.setEditor(null);

            assertDoesNotThrow(() -> ComboBoxAutoCompletion.enable(comboBox));
            assertTrue(comboBox.isEditable());
            assertDoesNotThrow(() -> comboBox.setSelectedItem("Beta"));

            BasicComboBoxEditor textEditor = new BasicComboBoxEditor();
            comboBox.setEditor(textEditor);
            JTextComponent field = assertInstanceOf(JTextComponent.class, textEditor.getEditorComponent());
            assertEquals("Beta", field.getText());
            field.selectAll();
            field.replaceSelection("a");
            assertAll(
                    () -> assertEquals("Alpha", comboBox.getSelectedItem()),
                    () -> assertEquals("Alpha", field.getText()));
        });
    }

    /**
     * Swapping the combo-box model updates completion targets and editor text cleanly without
     * spurious error feedback.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void swappingModelUpdatesCompletionTargetsAndEditorTextWithoutSpuriousFeedback() throws Exception {
        withRecordingLookAndFeel(feedback -> {
            JComboBox<String> comboBox = new JComboBox<>(new String[]{"Alpha", "Beta"});
            ComboBoxAutoCompletion.enable(comboBox);
            JTextComponent editor = editorComponent(comboBox);

            comboBox.setModel(new DefaultComboBoxModel<>(new String[]{"Gamma", "Delta"}));
            assertAll(
                    () -> assertTrue(feedback.isEmpty()),
                    () -> assertEquals("Gamma", comboBox.getSelectedItem()),
                    () -> assertEquals("Gamma", editor.getText()));

            editor.selectAll();
            editor.replaceSelection("d");
            assertAll(
                    () -> assertTrue(feedback.isEmpty()),
                    () -> assertEquals("Delta", comboBox.getSelectedItem()),
                    () -> assertEquals("Delta", editor.getText()));

            comboBox.setModel(new DefaultComboBoxModel<>());
            assertAll(
                    () -> assertTrue(feedback.isEmpty()),
                    () -> assertNull(comboBox.getSelectedItem()),
                    () -> assertEquals("", editor.getText()));
        });
    }

    /**
     * PropertyChangeEvents with a null property name do not cause a NullPointerException.
     *
     * @throws Exception if Swing event-thread dispatch fails
     */
    @Test
    void nullPropertyNameEventDoesNotThrowNullPointerException() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            class InspectableComboBox extends JComboBox<String> {
                InspectableComboBox(String[] items) {
                    super(items);
                }

                void fireNullPropertyChange() {
                    firePropertyChange(null, "old", "new");
                }
            }
            InspectableComboBox comboBox = new InspectableComboBox(new String[]{"Alpha", "Beta"});
            ComboBoxAutoCompletion.enable(comboBox);

            assertDoesNotThrow(comboBox::fireNullPropertyChange);
            PropertyChangeEvent nullNameEvent = new PropertyChangeEvent(comboBox, null, null, null);
            for (PropertyChangeListener listener : comboBox.getPropertyChangeListeners()) {
                assertDoesNotThrow(() -> listener.propertyChange(nullNameEvent));
            }

            JTextComponent editor = editorComponent(comboBox);
            editor.selectAll();
            editor.replaceSelection("b");
            assertEquals("Beta", comboBox.getSelectedItem());
        });
    }

    /** Minimal ComboBoxEditor returning a null editor component to verify null guards. */
    private static final class NullComponentComboBoxEditor implements ComboBoxEditor {
        private Object item;

        @Override
        public Component getEditorComponent() {
            return null;
        }

        @Override
        public void setItem(Object anObject) {
            item = anObject;
        }

        @Override
        public Object getItem() {
            return item;
        }

        @Override
        public void selectAll() {
            // No editor component.
        }

        @Override
        public void addActionListener(ActionListener l) {
            // No editor component.
        }

        @Override
        public void removeActionListener(ActionListener l) {
            // No editor component.
        }
    }

    /** Minimal non-JTextComponent ComboBoxEditor used to test non-text editor safety. */
    private static final class LabelComboBoxEditor implements ComboBoxEditor {
        private final JLabel label = new JLabel();
        private Object item;

        @Override
        public Component getEditorComponent() {
            return label;
        }

        @Override
        public void setItem(Object anObject) {
            item = anObject;
            label.setText(anObject == null ? "" : anObject.toString());
        }

        @Override
        public Object getItem() {
            return item;
        }

        @Override
        public void selectAll() {
            // Labels have no text selection.
        }

        @Override
        public void addActionListener(ActionListener l) {
            // Not needed for non-text editor test.
        }

        @Override
        public void removeActionListener(ActionListener l) {
            // Not needed for non-text editor test.
        }
    }
}
