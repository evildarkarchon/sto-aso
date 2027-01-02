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
}
