/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.ui.resources.FxThread;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.util.Locale;
import java.util.Objects;

/**
 * Package-private prefix auto-completion adapter for editable JavaFX
 * {@link ComboBox} controls in {@code com.kor.admiralty.ui.workspace}
 * alongside its sole caller {@link AssignmentEditor} (Blueprint §1.3).
 *
 * <p>Provides {@link Locale#ROOT} case-insensitive prefix matching preferring
 * the currently selected item, suffix highlighting, Backspace prefix rewind
 * without mutating item text, Enter commit + select-all, Escape popup close +
 * pre-edit selection restore, and authoritative reconciliation when synchronous
 * owner listeners override the selection.
 *
 * @param <E> combo-box item type
 */
final class ComboBoxAutoCompletion<E> {

    private static final Object INSTALLED_KEY = ComboBoxAutoCompletion.class;
    private static final Object POPUP_FILTER_INSTALLED_KEY = new Object();

    private final ComboBox<E> comboBox;
    private final TextField editor;

    private boolean selecting;
    private boolean suppressingEditorSync;
    private boolean allowingDirectSync;
    private boolean editingSessionActive;
    private boolean cancellingEscape;
    private boolean controlFocused;
    private boolean pendingInitialHighlight;
    private E preEditSelection;

    private ComboBoxAutoCompletion(ComboBox<E> comboBox) {
        this.comboBox = comboBox;
        this.editor = Objects.requireNonNull(comboBox.getEditor(), "ComboBox editor");
        this.preEditSelection = comboBox.getValue();

        comboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(E item) {
                return itemText(item);
            }

            @Override
            public E fromString(String text) {
                if (text == null) {
                    return null;
                }
                E exact = lookupExact(text);
                if (exact != null) {
                    return exact;
                }
                E prefix = lookupItem(text);
                return prefix != null ? prefix : comboBox.getValue();
            }
        });

        editor.setTextFormatter(new TextFormatter<>(this::filterEdit));

        comboBox.valueProperty().addListener((obs, oldValue, newValue) -> {
            if (selecting) {
                return;
            }
            pendingInitialHighlight = false;
            if (!editingSessionActive) {
                preEditSelection = newValue;
            }
            syncEditorText(newValue);
            highlightCompletedText(0);
        });

        comboBox.itemsProperty().addListener((obs, oldItems, newItems) -> {
            syncEditorText(comboBox.getValue());
            highlightCompletedText(0);
        });

        comboBox.addEventHandler(ComboBoxBase.ON_SHOWN, event -> {
            beginEditingSessionIfNeeded();
            attachPopupKeyFilter();
        });
        comboBox.showingProperty().addListener((obs, wasShowing, nowShowing) -> {
            if (nowShowing) {
                beginEditingSessionIfNeeded();
            } else if (!cancellingEscape && editingSessionActive) {
                preEditSelection = comboBox.getValue();
                editingSessionActive = false;
                syncEditorText(preEditSelection);
                if (isControlFocused()) {
                    armInitialHighlight();
                } else {
                    highlightCompletedText(0);
                }
            }
        });

        // Register on both comboBox and editor: when a ComboBoxListViewSkin is active,
        // ComboBoxPopupControl forwards non-ESCAPE/ENTER keys to editor as unconsumed copies,
        // so comboBox handles ESCAPE/ENTER (and unskinned events) while editor handles the rest once.
        comboBox.addEventFilter(KeyEvent.KEY_PRESSED, this::handleComboBoxKeyPressed);
        editor.addEventFilter(KeyEvent.KEY_PRESSED, this::handleEditorKeyPressed);

        comboBox.focusedProperty().addListener((obs, wasFocused, nowFocused) -> handleFocusChanged());
        editor.focusedProperty().addListener((obs, wasFocused, nowFocused) -> handleFocusChanged());

        syncEditorText(comboBox.getValue());
        highlightCompletedText(0);
    }

    /**
     * Enables prefix auto-completion on {@code comboBox}. Calling this method
     * repeatedly on the same combo box keeps it editable without attaching
     * duplicate listeners or formatters.
     *
     * @param comboBox target combo box
     * @param <E>      combo-box item type
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     * @throws NullPointerException  if {@code comboBox} is {@code null}
     */
    static <E> void enable(ComboBox<E> comboBox) {
        FxThread.requireApplicationThread("enable combo-box auto-completion");
        Objects.requireNonNull(comboBox, "comboBox");
        comboBox.setEditable(true);
        if (comboBox.getProperties().containsKey(INSTALLED_KEY)) {
            return;
        }
        comboBox.getProperties().put(INSTALLED_KEY, new ComboBoxAutoCompletion<>(comboBox));
    }

    private TextFormatter.Change filterEdit(TextFormatter.Change change) {
        if (allowingDirectSync) {
            return change;
        }
        if (suppressingEditorSync) {
            // Suppress re-entrant ComboBoxListViewSkin editor.setText(...) while
            // the outer edit is still being applied to TextInputControl's Content.
            return null;
        }
        if (!change.isContentChange()) {
            return change;
        }

        // Preserve selection when JavaFX's ComboBox skin mirrors the already-active
        // item text after programmatic setValue(...) or selection changes.
        String currentItemText = itemText(comboBox.getValue());
        if (change.getRangeStart() == 0
                && change.getRangeEnd() == change.getControlText().length()
                && change.getText().equals(currentItemText)
                && change.getControlText().equals(currentItemText)
                && change.getText().length() > 1) {
            return null;
        }

        if (change.isAdded()) {
            return handleInsertion(change);
        }
        if (change.isDeleted()) {
            return handleDeletion(change);
        }
        return change;
    }

    private TextFormatter.Change handleInsertion(TextFormatter.Change change) {
        String inserted = change.getText();
        if (inserted.isEmpty()) {
            return change;
        }
        boolean replaceFullLabel = pendingInitialHighlight
                && editor.getSelection().getLength() == 0
                && change.getControlText().equals(itemText(comboBox.getValue()));
        pendingInitialHighlight = false;
        int offs = replaceFullLabel ? 0 : change.getRangeStart();
        String candidate = replaceFullLabel ? inserted : change.getControlNewText();
        E matched = lookupItem(candidate);
        if (matched != null) {
            beginEditingSessionIfNeeded();
            selectItem(matched);
            // Re-read authoritative selection in case a synchronous owner listener
            // replaced or normalized the selected item.
            E authoritative = comboBox.getValue();
            if (Objects.equals(authoritative, matched)) {
                String fullText = itemText(matched);
                int highlightStart = Math.clamp(offs + inserted.length(), 0, fullText.length());
                return rewriteChange(change, fullText, highlightStart);
            }
            String authText = itemText(authoritative);
            return rewriteChange(change, authText, 0);
        }

        E current = comboBox.getValue();
        String currentText = itemText(current);
        int highlightStart = current == null ? 0 : Math.clamp(offs, 0, currentText.length());
        return rewriteChange(change, currentText, highlightStart);
    }

    private TextFormatter.Change handleDeletion(TextFormatter.Change change) {
        pendingInitialHighlight = false;
        E current = comboBox.getValue();
        String currentText = itemText(current);
        int rangeStart = change.getRangeStart();
        boolean hadSelection = editor.getSelection().getLength() > 0;
        int rewindOffset = rangeStart;
        if (rewindOffset > 0 && hadSelection) {
            rewindOffset--;
        }
        return rewriteChange(change, currentText, Math.clamp(rewindOffset, 0, currentText.length()));
    }

    private void handleComboBoxKeyPressed(KeyEvent event) {
        if (event.getTarget() == editor) {
            return;
        }
        KeyCode code = event.getCode();
        if (comboBox.getSkin() != null && code != KeyCode.ESCAPE && code != KeyCode.ENTER) {
            return;
        }
        handleKeyPressed(event);
    }

    private void handleEditorKeyPressed(KeyEvent event) {
        handleKeyPressed(event);
    }

    private void handleKeyPressed(KeyEvent event) {
        if (event.isConsumed() || !canEditEditor()) {
            return;
        }
        KeyCode code = event.getCode();
        switch (code) {
            case BACK_SPACE -> {
                if (event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
                    event.consume();
                    return;
                }
                showPopupIfShowingWindow();
                rewindSelectionOnBackspace();
                event.consume();
            }
            case DELETE -> event.consume();
            case DOWN -> {
                if (!hasNavigationModifiers(event)) {
                    stepSelection(1);
                    event.consume();
                }
            }
            case UP -> {
                if (!hasNavigationModifiers(event)) {
                    stepSelection(-1);
                    event.consume();
                }
            }
            case ENTER -> {
                commitCurrentSelection();
                event.consume();
            }
            case ESCAPE -> {
                cancelAndRestorePreEditSelection();
                event.consume();
            }
            default -> {
                if (isTypingKey(event)) {
                    showPopupIfShowingWindow();
                }
            }
        }
    }

    private void rewindSelectionOnBackspace() {
        pendingInitialHighlight = false;
        E current = comboBox.getValue();
        String currentText = itemText(current);
        int start = editor.getSelection().getStart();
        int end = editor.getSelection().getEnd();
        boolean hasSelection = start != end;
        int nextOffset;
        if (hasSelection) {
            nextOffset = start > 0 ? start - 1 : 0;
        } else {
            int caret = editor.getCaretPosition();
            nextOffset = caret > 0 ? caret - 1 : 0;
        }
        syncEditorText(current);
        highlightCompletedText(Math.clamp(nextOffset, 0, currentText.length()));
    }

    private void commitCurrentSelection() {
        pendingInitialHighlight = false;
        if (comboBox.isShowing()) {
            comboBox.hide();
        }
        preEditSelection = comboBox.getValue();
        editingSessionActive = false;
        syncEditorText(preEditSelection);
        highlightCompletedText(0);
    }

    private void stepSelection(int delta) {
        ObservableList<E> items = comboBox.getItems();
        if (items == null || items.isEmpty()) {
            return;
        }
        pendingInitialHighlight = false;
        beginEditingSessionIfNeeded();
        int currentIndex = comboBox.getSelectionModel().getSelectedIndex();
        if (currentIndex < 0 && comboBox.getValue() != null) {
            currentIndex = items.indexOf(comboBox.getValue());
        }
        int nextIndex = currentIndex < 0
                ? 0
                : Math.clamp(currentIndex + delta, 0, items.size() - 1);
        if (nextIndex != currentIndex) {
            comboBox.getSelectionModel().select(nextIndex);
        }
        syncEditorText(comboBox.getValue());
        highlightCompletedText(0);
    }

    private void handleFocusChanged() {
        boolean nowFocused = isControlFocused();
        if (nowFocused == controlFocused) {
            return;
        }
        controlFocused = nowFocused;
        if (nowFocused) {
            beginEditingSessionIfNeeded();
            armInitialHighlight();
        } else {
            pendingInitialHighlight = false;
            preEditSelection = comboBox.getValue();
            editingSessionActive = false;
            syncEditorText(comboBox.getValue());
        }
    }

    private boolean isControlFocused() {
        return comboBox.isFocused() || editor.isFocused();
    }

    private void armInitialHighlight() {
        pendingInitialHighlight = true;
        highlightCompletedText(0);
        // TextFieldBehavior clears FakeFocusTextField's selection on Scene.focusOwner
        // changes (because focusOwner is the ComboBox) and on mousePressed. Re-apply
        // full selection on the next FX pulse unless the user already interacted.
        Platform.runLater(() -> {
            if (pendingInitialHighlight && isControlFocused()) {
                pendingInitialHighlight = false;
                highlightCompletedText(0);
            }
        });
    }

    private void attachPopupKeyFilter() {
        Window ownerWindow = comboBox.getScene() == null ? null : comboBox.getScene().getWindow();
        if (ownerWindow == null) {
            return;
        }
        for (Window window : Window.getWindows()) {
            if (window instanceof PopupWindow popup
                    && !(window instanceof Tooltip)
                    && popup.isShowing()
                    && (popup.getOwnerNode() == comboBox
                            || (popup.getOwnerNode() == null && popup.getOwnerWindow() == ownerWindow))
                    && !popup.getProperties().containsKey(POPUP_FILTER_INSTALLED_KEY)) {
                popup.getProperties().put(POPUP_FILTER_INSTALLED_KEY, Boolean.TRUE);
                // Disable PopupWindow's built-in dispatcher-level Escape swallow so
                // our filter intercepts Escape, closes the popup, and restores pre-edit state.
                popup.setHideOnEscape(false);
                popup.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                    if (comboBox.isShowing() && event.getCode() == KeyCode.ESCAPE) {
                        cancelAndRestorePreEditSelection();
                        event.consume();
                    }
                });
            }
        }
    }

    private void cancelAndRestorePreEditSelection() {
        pendingInitialHighlight = false;
        cancellingEscape = true;
        try {
            if (comboBox.isShowing()) {
                comboBox.hide();
            }
            if (editingSessionActive) {
                E restore = preEditSelection;
                editingSessionActive = false;
                restoreSelection(restore);
            } else {
                syncEditorText(comboBox.getValue());
                highlightCompletedText(0);
            }
        } finally {
            cancellingEscape = false;
        }
    }

    private void restoreSelection(E restore) {
        if (!Objects.equals(comboBox.getValue(), restore)) {
            if (restore == null) {
                comboBox.getSelectionModel().clearSelection();
                comboBox.setValue(null);
            } else {
                comboBox.getSelectionModel().select(restore);
                if (!Objects.equals(comboBox.getValue(), restore)) {
                    comboBox.setValue(restore);
                }
            }
        }
        syncEditorText(comboBox.getValue());
        highlightCompletedText(0);
    }

    private void selectItem(E item) {
        selecting = true;
        suppressingEditorSync = true;
        try {
            comboBox.getSelectionModel().select(item);
            if (!Objects.equals(comboBox.getValue(), item)) {
                comboBox.setValue(item);
            }
        } finally {
            suppressingEditorSync = false;
            selecting = false;
        }
    }

    private void beginEditingSessionIfNeeded() {
        if (!editingSessionActive) {
            preEditSelection = comboBox.getValue();
            editingSessionActive = true;
        }
    }

    private void syncEditorText(E item) {
        String expected = itemText(item);
        if (expected.equals(editor.getText())) {
            return;
        }
        allowingDirectSync = true;
        try {
            editor.setText(expected);
        } finally {
            allowingDirectSync = false;
        }
    }

    private void highlightCompletedText(int start) {
        int length = editor.getText() == null ? 0 : editor.getText().length();
        int clampedStart = Math.clamp(start, 0, length);
        editor.selectRange(length, clampedStart);
    }

    private TextFormatter.Change rewriteChange(TextFormatter.Change change, String fullText, int highlightStart) {
        int clampedStart = Math.clamp(highlightStart, 0, fullText.length());
        change.setRange(0, change.getControlText().length());
        change.setText(fullText);
        change.setAnchor(fullText.length());
        change.setCaretPosition(clampedStart);
        return change;
    }

    private void showPopupIfShowingWindow() {
        if (!comboBox.isShowing()
                && comboBox.getScene() != null
                && comboBox.getScene().getWindow() != null
                && comboBox.getScene().getWindow().isShowing()) {
            comboBox.show();
        }
    }

    private boolean canEditEditor() {
        return !comboBox.isDisabled()
                && comboBox.isEditable()
                && !editor.isDisabled()
                && editor.isEditable();
    }

    private E lookupExact(String text) {
        E current = comboBox.getValue();
        if (current != null && text.equals(itemText(current))) {
            return current;
        }
        ObservableList<E> items = comboBox.getItems();
        if (items == null) {
            return null;
        }
        for (E item : items) {
            if (item != null && text.equals(itemText(item))) {
                return item;
            }
        }
        return null;
    }

    private E lookupItem(String pattern) {
        E selectedItem = comboBox.getValue();
        if (matchesPattern(selectedItem, pattern)) {
            return selectedItem;
        }
        ObservableList<E> items = comboBox.getItems();
        if (items == null) {
            return null;
        }
        for (E item : items) {
            if (matchesPattern(item, pattern)) {
                return item;
            }
        }
        return null;
    }

    private static boolean hasNavigationModifiers(KeyEvent event) {
        return event.isControlDown() || event.isAltDown() || event.isMetaDown() || event.isShiftDown();
    }

    private static boolean isTypingKey(KeyEvent event) {
        if (event.isControlDown() || event.isAltDown() || event.isMetaDown() || event.isShortcutDown()) {
            return false;
        }
        KeyCode code = event.getCode();
        return code.isLetterKey() || code.isDigitKey() || code == KeyCode.SPACE;
    }

    private static boolean matchesPattern(Object item, String pattern) {
        if (item == null) {
            return false;
        }
        String text = item.toString();
        return text != null && startsWithIgnoreCase(text, pattern);
    }

    private static boolean startsWithIgnoreCase(String candidate, String prefix) {
        return candidate.toUpperCase(Locale.ROOT).startsWith(prefix.toUpperCase(Locale.ROOT));
    }

    private static String itemText(Object item) {
        if (item == null) {
            return "";
        }
        String text = item.toString();
        return text == null ? "" : text;
    }
}
