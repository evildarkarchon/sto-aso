/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import javafx.scene.control.IndexRange;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies JavaFX {@link ComboBoxAutoCompletion} prefix completion,
 * {@link Locale#ROOT} case-folding, suffix highlighting, Backspace rewind,
 * Enter commit, Escape restore, authoritative selection reconciliation, and
 * FX-thread confinement.
 */
@FxTest
class ComboBoxAutoCompletionTest {

    private record NamedOption(String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    @Test
    void enableRejectsNullAndOffFxThreadCallsWithoutMutatingComboBox() {
        ComboBox<String> comboBox = FxToolkitExtension.fxCall(
                () -> new ComboBox<>(FXCollections.observableArrayList("Alpha", "Beta")));

        assertThrows(IllegalStateException.class, () -> ComboBoxAutoCompletion.enable(comboBox));

        FxToolkitExtension.fxRunAndWait(() -> {
            assertFalse(comboBox.isEditable());
            assertThrows(NullPointerException.class, () -> ComboBoxAutoCompletion.enable(null));
        });
    }

    @Test
    void enableMakesEditableSyncsInitialSelectionInstallsSafeConverterAndIsIdempotent() {
        FxToolkitExtension.fxRunAndWait(() -> {
            NamedOption first = new NamedOption("Alpha");
            NamedOption second = new NamedOption("Beta");
            ComboBox<NamedOption> comboBox = new ComboBox<>(FXCollections.observableArrayList(first, second));
            comboBox.setValue(first);

            ComboBoxAutoCompletion.enable(comboBox);
            ComboBoxAutoCompletion.enable(comboBox);

            TextField editor = FxTestNodes.comboBoxEditor(comboBox);
            assertAll(
                    () -> assertTrue(comboBox.isEditable()),
                    () -> assertEquals("Alpha", editor.getText()),
                    () -> assertEquals(new IndexRange(0, "Alpha".length()), editor.getSelection()),
                    () -> assertSame(second, comboBox.getConverter().fromString("Beta")),
                    () -> assertSame(first, comboBox.getConverter().fromString("unmatched")));

            // Repeated enable must not duplicate listeners: one selection change notifies once.
            AtomicInteger changes = new AtomicInteger();
            comboBox.valueProperty().addListener((obs, oldVal, newVal) -> changes.incrementAndGet());
            editor.selectAll();
            editor.replaceSelection("b");
            assertEquals(1, changes.get());
            assertSame(second, comboBox.getValue());
        });
    }

    @Test
    void prefixTypingMatchesCaseInsensitivelyPrefersCurrentSelectionAndUsesLocaleRoot() {
        Locale previousLocale = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            FxToolkitExtension.fxRunAndWait(() -> {
                ComboBox<String> comboBox = new ComboBox<>(FXCollections.observableArrayList(
                        "Inspect Alpha", "Inspect Beta", "Inventory", "Beta"));
                comboBox.setValue("Inspect Beta");
                ComboBoxAutoCompletion.enable(comboBox);
                TextField editor = FxTestNodes.comboBoxEditor(comboBox);

                // Typing lowercase "i" under Turkish locale matches "Inspect Beta" (current selection preferred!)
                editor.selectAll();
                editor.replaceSelection("i");
                assertAll(
                        () -> assertEquals("Inspect Beta", comboBox.getValue()),
                        () -> assertEquals("Inspect Beta", editor.getText()),
                        () -> assertEquals(new IndexRange(1, "Inspect Beta".length()), editor.getSelection()));

                // Continuing with "n" keeps "Inspect Beta", refining suffix highlight to [2, len]
                editor.replaceSelection("n");
                assertAll(
                        () -> assertEquals("Inspect Beta", comboBox.getValue()),
                        () -> assertEquals("Inspect Beta", editor.getText()),
                        () -> assertEquals(new IndexRange(2, "Inspect Beta".length()), editor.getSelection()));

                // Continuing with "v" switches to "Inventory" with highlight [3, len]
                editor.replaceSelection("v");
                assertAll(
                        () -> assertEquals("Inventory", comboBox.getValue()),
                        () -> assertEquals("Inventory", editor.getText()),
                        () -> assertEquals(new IndexRange(3, "Inventory".length()), editor.getSelection()));
            });
        } finally {
            Locale.setDefault(previousLocale);
        }
    }

    @Test
    void skipsNullItemsAndNullLabelsAndRejectsUnmatchedInputCleanly() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Object nullLabel = new Object() {
                @Override
                public String toString() {
                    return null;
                }
            };
            ComboBox<Object> comboBox = new ComboBox<>(FXCollections.observableArrayList(
                    Arrays.asList(null, nullLabel, "Alpha", "Beta")));
            comboBox.setValue("Alpha");
            ComboBoxAutoCompletion.enable(comboBox);
            TextField editor = FxTestNodes.comboBoxEditor(comboBox);

            editor.selectAll();
            editor.replaceSelection("b");
            assertEquals("Beta", comboBox.getValue());
            assertEquals("Beta", editor.getText());
            assertEquals(new IndexRange(1, 4), editor.getSelection());

            // Unmatched next character keeps "Beta" intact and keeps highlight at [1, 4]
            editor.replaceSelection("z");
            assertAll(
                    () -> assertEquals("Beta", comboBox.getValue()),
                    () -> assertEquals("Beta", editor.getText()),
                    () -> assertEquals(new IndexRange(1, 4), editor.getSelection()));

            // Unmatched typing with null selection keeps empty editor
            comboBox.setValue(null);
            editor.replaceSelection("z");
            assertAll(
                    () -> assertNull(comboBox.getValue()),
                    () -> assertEquals("", editor.getText()));
        });
    }

    @Test
    void backspaceRewindsHighlightWithoutMutatingTextAndDeleteIsConsumed() {
        FxToolkitExtension.fxRunAndWait(() -> {
            ComboBox<String> comboBox = new ComboBox<>(FXCollections.observableArrayList("Alpha", "Beta", "Beryllium"));
            comboBox.setValue("Alpha");
            ComboBoxAutoCompletion.enable(comboBox);
            FxTestNodes.mountInStage(new VBox(comboBox), 320, 120);
            TextField editor = FxTestNodes.comboBoxEditor(comboBox);
            editor.requestFocus();

            editor.selectAll();
            editor.replaceSelection("b");
            editor.replaceSelection("e");
            assertEquals("Beta", comboBox.getValue());
            assertEquals(new IndexRange(2, 4), editor.getSelection());

            // Backspace rewinds highlight from [2, 4] -> [1, 4] -> [0, 4] -> stays [0, 4]
            FxTestNodes.fireKeyPressed(editor, KeyCode.BACK_SPACE);
            assertEquals("Beta", comboBox.getValue());
            assertEquals("Beta", editor.getText());
            assertEquals(new IndexRange(1, 4), editor.getSelection());

            FxTestNodes.fireKeyPressed(editor, KeyCode.BACK_SPACE);
            assertEquals("Beta", editor.getText());
            assertEquals(new IndexRange(0, 4), editor.getSelection());

            FxTestNodes.fireKeyPressed(editor, KeyCode.BACK_SPACE);
            assertEquals("Beta", editor.getText());
            assertEquals(new IndexRange(0, 4), editor.getSelection());

            // Delete and Ctrl+Backspace must not mutate text out of sync with selection
            FxTestNodes.fireKeyPressed(editor, KeyCode.DELETE);
            assertEquals("Beta", editor.getText());
            FxTestNodes.fireKeyPressed(editor, KeyCode.BACK_SPACE, true, false);
            assertEquals("Beta", editor.getText());

            // Programmatic selection reset still updates editor cleanly after Backspace
            comboBox.setValue("Alpha");
            assertEquals("Alpha", editor.getText());
            assertEquals(new IndexRange(0, 5), editor.getSelection());
        });
    }

    @Test
    void enterCommitsAndSelectsAllWhileEscapeClosesPopupAndRestoresPreEditSelection() {
        FxToolkitExtension.fxRunAndWait(() -> {
            NamedOption none = new NamedOption("None — Select Assignment Template");
            NamedOption alpha = new NamedOption("Alpha Strike");
            NamedOption beta = new NamedOption("Beta Patrol");
            ComboBox<NamedOption> comboBox = new ComboBox<>(FXCollections.observableArrayList(none, alpha, beta));
            comboBox.setValue(none);
            ComboBoxAutoCompletion.enable(comboBox);
            FxTestNodes.mountInStage(new VBox(comboBox), 360, 140);
            TextField editor = FxTestNodes.comboBoxEditor(comboBox);
            editor.requestFocus();

            // Type "b" -> matches Beta Patrol, then press Escape -> closes popup & restores pre-edit "None"
            comboBox.show();
            assertTrue(comboBox.isShowing());
            editor.selectAll();
            editor.replaceSelection("b");
            assertSame(beta, comboBox.getValue());
            assertEquals("Beta Patrol", editor.getText());

            List<NamedOption> observedAfterEscape = new ArrayList<>();
            comboBox.valueProperty().addListener((obs, oldVal, newVal) -> observedAfterEscape.add(newVal));
            FxTestNodes.fireKeyPressed(editor, KeyCode.ESCAPE);

            assertAll(
                    () -> assertFalse(comboBox.isShowing(), "Escape must close the popup"),
                    () -> assertSame(none, comboBox.getValue(), "Escape must restore pre-edit selection"),
                    () -> assertEquals(none.label(), editor.getText()),
                    () -> assertEquals(new IndexRange(0, none.label().length()), editor.getSelection()),
                    () -> assertEquals(List.of(none), observedAfterEscape));

            // Type "a" -> matches Alpha Strike, press Enter -> commits, closes popup, selects all
            comboBox.show();
            editor.selectAll();
            editor.replaceSelection("a");
            assertSame(alpha, comboBox.getValue());
            FxTestNodes.fireKeyPressed(editor, KeyCode.ENTER);

            assertAll(
                    () -> assertFalse(comboBox.isShowing(), "Enter must close the popup"),
                    () -> assertSame(alpha, comboBox.getValue()),
                    () -> assertEquals("Alpha Strike", editor.getText()),
                    () -> assertEquals(new IndexRange(0, "Alpha Strike".length()), editor.getSelection()));

            // Subsequent Escape after commit must keep the committed Alpha Strike
            FxTestNodes.fireKeyPressed(editor, KeyCode.ESCAPE);
            assertSame(alpha, comboBox.getValue());
            assertEquals("Alpha Strike", editor.getText());
        });
    }

    @Test
    void reconcilesAuthoritativeSelectionWhenOwnerListenerOverridesDuringTyping() {
        FxToolkitExtension.fxRunAndWait(() -> {
            NamedOption fallback = new NamedOption("Fallback");
            NamedOption alpha = new NamedOption("Alpha");
            NamedOption beta = new NamedOption("Beta");
            ComboBox<NamedOption> comboBox = new ComboBox<>(FXCollections.observableArrayList(fallback, alpha, beta));
            comboBox.setValue(alpha);
            ComboBoxAutoCompletion.enable(comboBox);
            FxTestNodes.mountInStage(new VBox(comboBox), 320, 120);
            TextField editor = FxTestNodes.comboBoxEditor(comboBox);

            // Owner listener synchronously overrides "Beta" back to "Fallback"
            comboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal == beta) {
                    comboBox.setValue(fallback);
                }
            });

            editor.selectAll();
            editor.replaceSelection("b");

            assertAll(
                    () -> assertSame(fallback, comboBox.getValue()),
                    () -> assertEquals("Fallback", editor.getText()),
                    () -> assertEquals(new IndexRange(0, "Fallback".length()), editor.getSelection()));
        });
    }

    @Test
    void swappingItemsUpdatesCompletionTargetsAndEditorTextCleanly() {
        FxToolkitExtension.fxRunAndWait(() -> {
            ComboBox<String> comboBox = new ComboBox<>(FXCollections.observableArrayList("Alpha", "Beta"));
            comboBox.setValue("Alpha");
            ComboBoxAutoCompletion.enable(comboBox);
            TextField editor = FxTestNodes.comboBoxEditor(comboBox);

            comboBox.setItems(FXCollections.observableArrayList("Gamma", "Delta"));
            comboBox.setValue("Gamma");
            assertEquals("Gamma", editor.getText());

            editor.selectAll();
            editor.replaceSelection("d");
            assertEquals("Delta", comboBox.getValue());
            assertEquals("Delta", editor.getText());

            comboBox.setItems(FXCollections.observableArrayList());
            comboBox.setValue(null);
            assertEquals("", editor.getText());
        });
    }

    @Test
    void focusingComboBoxOrClickingEditorAllowsImmediatePrefixTypingWithoutSwallowingFirstCharacter() {
        List<ComboBox<String>> comboRef = new ArrayList<>();
        List<TextField> otherFieldRef = new ArrayList<>();

        FxToolkitExtension.fxRunAndWait(() -> {
            ComboBox<String> comboBox = new ComboBox<>(FXCollections.observableArrayList(
                    "None — Select Assignment Template", "Alpha Patrol", "Beta Rescue", "Gamma Survey"));
            comboBox.setValue("None — Select Assignment Template");
            ComboBoxAutoCompletion.enable(comboBox);
            TextField otherField = new TextField("other");
            FxTestNodes.mountInStage(new VBox(comboBox, otherField), 380, 160);
            comboRef.add(comboBox);
            otherFieldRef.add(otherField);

            // 1. Real ComboBox keyboard focus (where Scene.focusOwner is comboBox, not FakeFocusTextField)
            otherField.requestFocus();
            comboBox.requestFocus();
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.B);
            FxTestNodes.fireKeyTyped(comboBox, "b");

            TextField editor = FxTestNodes.comboBoxEditor(comboBox);
            assertAll(
                    () -> assertEquals("Beta Rescue", comboBox.getValue(),
                            "First keystroke after ComboBox focus must match immediately"),
                    () -> assertEquals("Beta Rescue", editor.getText()),
                    () -> assertEquals(new IndexRange(1, "Beta Rescue".length()), editor.getSelection()));

            // 2. Real mouse click mid-string in unfocused editor followed by immediate typing
            comboBox.hide();
            otherField.requestFocus();
            fireEditorMouseClick(editor, 40, 10);
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.G);
            FxTestNodes.fireKeyTyped(comboBox, "g");
            assertAll(
                    () -> assertEquals("Gamma Survey", comboBox.getValue(),
                            "Typing immediately after clicking inside editor must replace full label"),
                    () -> assertEquals("Gamma Survey", editor.getText()),
                    () -> assertEquals(new IndexRange(1, "Gamma Survey".length()), editor.getSelection()));

            // 3. Mouse click mid-string in unfocused editor selects all after focus transfer completes
            comboBox.hide();
            otherField.requestFocus();
            fireEditorMouseClick(editor, 40, 10);
        });

        FxToolkitExtension.drainFxQueue();

        FxToolkitExtension.fxRunAndWait(() -> {
            ComboBox<String> comboBox = comboRef.getFirst();
            TextField editor = FxTestNodes.comboBoxEditor(comboBox);
            assertEquals(new IndexRange(0, "Gamma Survey".length()), editor.getSelection(),
                    "Mouse click into editable ComboBox must retain full-text selection");

            FxTestNodes.fireKeyPressed(comboBox, KeyCode.A);
            FxTestNodes.fireKeyTyped(comboBox, "a");
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.L);
            FxTestNodes.fireKeyTyped(comboBox, "l");
            assertAll(
                    () -> assertEquals("Alpha Patrol", comboBox.getValue()),
                    () -> assertEquals("Alpha Patrol", editor.getText()),
                    () -> assertEquals(new IndexRange(2, "Alpha Patrol".length()), editor.getSelection()));

            // Single Backspace on focused ComboBox rewinds by exactly 1 character (never double-handled)
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.BACK_SPACE);
            assertEquals(new IndexRange(1, "Alpha Patrol".length()), editor.getSelection(),
                    "Backspace on mounted ComboBox must rewind by exactly 1 character");
        });
    }

    @Test
    void upAndDownArrowKeysNavigateItemsWhenPopupIsClosedOrOpen() {
        FxToolkitExtension.fxRunAndWait(() -> {
            ComboBox<String> comboBox = new ComboBox<>(FXCollections.observableArrayList(
                    "None — Select Assignment Template", "Alpha Patrol", "Beta Rescue"));
            comboBox.setValue("None — Select Assignment Template");
            ComboBoxAutoCompletion.enable(comboBox);
            FxTestNodes.mountInStage(new VBox(comboBox), 380, 160);
            TextField editor = FxTestNodes.comboBoxEditor(comboBox);
            comboBox.requestFocus();

            // Popup closed: DOWN advances by 1, UP retreats by 1, clamped at bounds
            assertFalse(comboBox.isShowing());
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.DOWN);
            assertAll(
                    () -> assertEquals("Alpha Patrol", comboBox.getValue()),
                    () -> assertEquals("Alpha Patrol", editor.getText()));

            FxTestNodes.fireKeyPressed(comboBox, KeyCode.DOWN);
            assertEquals("Beta Rescue", comboBox.getValue());

            FxTestNodes.fireKeyPressed(comboBox, KeyCode.DOWN);
            assertEquals("Beta Rescue", comboBox.getValue(), "DOWN at last item must clamp");

            FxTestNodes.fireKeyPressed(comboBox, KeyCode.UP);
            assertEquals("Alpha Patrol", comboBox.getValue());

            // Commit via Enter, then open popup and step DOWN by exactly 1 item
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.ENTER);
            comboBox.show();
            assertTrue(comboBox.isShowing());
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.DOWN);
            assertAll(
                    () -> assertEquals("Beta Rescue", comboBox.getValue(),
                            "DOWN while popup is open must advance by exactly 1 item"),
                    () -> assertEquals("Beta Rescue", editor.getText()));

            // Escape closes popup and restores the committed pre-edit selection ("Alpha Patrol")
            FxTestNodes.fireKeyPressed(comboBox, KeyCode.ESCAPE);
            assertAll(
                    () -> assertFalse(comboBox.isShowing()),
                    () -> assertEquals("Alpha Patrol", comboBox.getValue()),
                    () -> assertEquals("Alpha Patrol", editor.getText()));
        });
    }

    private static void fireEditorMouseClick(TextField editor, double x, double y) {
        javafx.event.Event.fireEvent(editor, new javafx.scene.input.MouseEvent(
                javafx.scene.input.MouseEvent.MOUSE_PRESSED, x, y, x, y,
                javafx.scene.input.MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, false,
                new javafx.scene.input.PickResult(editor, x, y)));
        javafx.event.Event.fireEvent(editor, new javafx.scene.input.MouseEvent(
                javafx.scene.input.MouseEvent.MOUSE_RELEASED, x, y, x, y,
                javafx.scene.input.MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, false, false, false,
                new javafx.scene.input.PickResult(editor, x, y)));
        javafx.event.Event.fireEvent(editor, new javafx.scene.input.MouseEvent(
                javafx.scene.input.MouseEvent.MOUSE_CLICKED, x, y, x, y,
                javafx.scene.input.MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, false, false, false,
                new javafx.scene.input.PickResult(editor, x, y)));
    }
}
