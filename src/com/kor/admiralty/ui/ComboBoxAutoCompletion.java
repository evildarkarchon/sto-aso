/*******************************************************************************
 * Copyright (C) 2015, 2019 Dave Kor
 * Copyright (C) 2026 Dave Kor
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *******************************************************************************/
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.Swing;

import javax.swing.*;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.JTextComponent;
import javax.swing.text.PlainDocument;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.io.Serial;
import java.util.Locale;
import java.util.Objects;

/**
 * Package-private prefix auto-completion document for editable {@link JComboBox}
 * controls in {@code com.kor.admiralty.ui}.
 *
 * @param <E> combo-box item type
 */
final class ComboBoxAutoCompletion<E> extends PlainDocument {

    @Serial
    private static final long serialVersionUID = 1L;
    /**
     * Client-property key stored on the {@link JComboBox} itself so repeated
     * {@link #enable(JComboBox)} calls stay idempotent even across editor swaps
     * (including swaps to non-text or {@code null} editors).
     */
    private static final Object INSTALLED_KEY = ComboBoxAutoCompletion.class;

    private final JComboBox<E> comboBox;
    private final KeyListener editorKeyListener;
    private final FocusListener editorFocusListener;
    private JTextComponent editor;
    /**
     * Flag set while {@link #setSelectedItem(Object)} mutates the combo-box model;
     * subsequent re-entrant {@link #remove(int, int)} and
     * {@link #insertString(int, String, AttributeSet)} calls from Swing editor
     * synchronization are ignored while this flag is {@code true}.
     */
    private boolean selecting;
    /**
     * Tracks an active Backspace key press that Swing will dispatch to
     * {@link DefaultEditorKit#deletePrevCharAction} so {@link #remove(int, int)}
     * rewinds the completed selection instead of deleting characters from the
     * selected item.
     */
    private boolean hitBackspace;
    private boolean hitBackspaceOnSelection;

    /**
     * Installs auto-completion listeners on {@code comboBox} and attaches this
     * document to its current text editor if one is available.
     *
     * @param comboBox editable target combo box
     */
    private ComboBoxAutoCompletion(JComboBox<E> comboBox) {
        this.comboBox = comboBox;
        comboBox.addActionListener(e -> {
            if (!selecting) {
                clearBackspaceState();
                highlightCompletedText(0);
            }
        });
        comboBox.addPropertyChangeListener("editor", e -> {
            // PropertyChangeSupport forwards null-named wildcard events to named listeners,
            // so re-check the property name before detaching or re-attaching the editor.
            if ("editor".equals(e.getPropertyName())) {
                configureEditor(e.getNewValue() instanceof ComboBoxEditor nextEditor ? nextEditor : null);
            }
        });
        comboBox.addPropertyChangeListener("model", e -> {
            // Re-check property name to ignore null-named wildcard PropertyChangeEvents.
            if ("model".equals(e.getPropertyName())) {
                clearBackspaceState();
                syncEditorText(comboBox.getSelectedItem());
                highlightCompletedText(0);
            }
        });
        editorKeyListener = new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                clearBackspaceState();
                if (e.isConsumed() || !canEditEditor()) {
                    return;
                }
                if (comboBox.isDisplayable()) {
                    comboBox.setPopupVisible(true);
                }
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_BACK_SPACE -> handleBackspaceKeyPressed(e);
                    case KeyEvent.VK_DELETE -> {
                        // Ignore Delete so the editor text stays consistent with the selected item.
                        e.consume();
                        provideErrorFeedback();
                    }
                    default -> {
                        // Other keys use standard Swing text editing.
                    }
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                // Belt-and-suspenders cleanup if a later KeyListener consumed VK_BACK_SPACE
                // before Swing's InputMap action could run Document.remove(...).
                clearBackspaceState();
            }
        };
        editorFocusListener = new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                // Highlight the entire completed label when the editor gains focus.
                highlightCompletedText(0);
            }

            @Override
            public void focusLost(FocusEvent e) {
                clearBackspaceState();
            }
        };
        configureEditor(comboBox.getEditor());
    }

    /**
     * Enables prefix auto-completion on {@code comboBox}. Calling this method more
     * than once for the same combo box keeps it editable without attaching duplicate
     * listeners or documents, even after editor swaps.
     *
     * @param comboBox target combo box
     * @param <E>      combo-box item type
     * @throws IllegalStateException if called outside the Swing event thread
     * @throws NullPointerException  if {@code comboBox} is {@code null}
     */
    static <E> void enable(JComboBox<E> comboBox) {
        Swing.requireEventDispatchThread("enable combo-box auto-completion");
        Objects.requireNonNull(comboBox, "comboBox");
        comboBox.setEditable(true);
        if (comboBox.getClientProperty(INSTALLED_KEY) != null) {
            return;
        }
        comboBox.putClientProperty(INSTALLED_KEY, new ComboBoxAutoCompletion<>(comboBox));
    }

    /**
     * Suppresses document edits while model selection is in progress, rewinds the
     * completed highlight on an armed Backspace press without altering the selected
     * item's text, and delegates all other removals to {@link PlainDocument}.
     *
     * @param offs starting offset
     * @param len  number of characters to remove
     * @throws BadLocationException if the removal range is invalid
     */
    @Override
    public void remove(int offs, int len) throws BadLocationException {
        // Return immediately when selecting an item so Swing's editor sync does not re-enter.
        if (selecting) {
            return;
        }
        if (hitBackspace) {
            // Rewind the completed highlight backwards while keeping the current item selected.
            // Clear backspace state immediately so subsequent programmatic resets never see stale state.
            boolean backspaceOnSelection = hitBackspaceOnSelection;
            clearBackspaceState();
            if (offs > 0) {
                if (backspaceOnSelection) {
                    offs--;
                }
            } else {
                // Backspace at offset 0 cannot rewind further; report error feedback.
                provideErrorFeedback();
            }
            highlightCompletedText(offs);
        } else {
            super.remove(offs, len);
        }
    }

    /**
     * Inserts typed text, selects the first prefix-matching combo-box item (preferring
     * the currently selected item if it still matches), synchronizes the editor text
     * to the authoritative post-selection item, and highlights the completed suffix.
     *
     * @param offs insertion offset
     * @param str  string to insert; {@code null} and empty strings are ignored
     * @param a    optional text attributes
     * @throws BadLocationException if the insertion offset is invalid
     */
    @Override
    public void insertString(int offs, String str, AttributeSet a) throws BadLocationException {
        if (selecting || str == null || str.isEmpty()) {
            return;
        }
        clearBackspaceState();
        super.insertString(offs, str, a);
        Object item = lookupItem(getText(0, getLength()));
        if (item != null) {
            setSelectedItem(item);
            // Re-read the authoritative selection because a synchronous owner listener
            // (such as AssignmentPanel reconciling normalized state) may replace the item.
            Object authoritative = comboBox.getSelectedItem();
            if (Objects.equals(authoritative, item)) {
                setText(itemText(item));
                highlightCompletedText(offs + str.length());
            } else {
                setText(itemText(authoritative));
                highlightCompletedText(0);
            }
        } else {
            provideErrorFeedback();
            item = comboBox.getSelectedItem();
            if (item == null) {
                setText("");
                highlightCompletedText(0);
            } else {
                setText(itemText(item));
                highlightCompletedText(offs);
            }
        }
    }

    /**
     * Detaches listeners and this document from any previously configured text editor,
     * then attaches them to {@code newEditor} if its component is a {@link JTextComponent}.
     *
     * @param newEditor newly installed combo-box editor, or {@code null}
     */
    private void configureEditor(ComboBoxEditor newEditor) {
        if (editor != null) {
            editor.removeKeyListener(editorKeyListener);
            editor.removeFocusListener(editorFocusListener);
            if (editor.getDocument() == this) {
                editor.setDocument(new PlainDocument());
            }
        }
        editor = null;
        clearBackspaceState();
        if (newEditor != null && newEditor.getEditorComponent() instanceof JTextComponent textComponent) {
            editor = textComponent;
            editor.addKeyListener(editorKeyListener);
            editor.addFocusListener(editorFocusListener);
            editor.setDocument(this);
            syncEditorText(comboBox.getSelectedItem());
            highlightCompletedText(0);
        }
    }

    /**
     * Replaces the document text with the display label of {@code selectedItem}
     * only when the current document text differs.
     *
     * @param selectedItem authoritative combo-box selection, or {@code null}
     */
    private void syncEditorText(Object selectedItem) {
        String expected = itemText(selectedItem);
        try {
            if (!expected.equals(getText(0, getLength()))) {
                setText(expected);
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException("Failed to read combo-box editor text", e);
        }
    }

    /**
     * Clears any armed Backspace rewind state.
     */
    private void clearBackspaceState() {
        hitBackspace = false;
        hitBackspaceOnSelection = false;
    }

    /**
     * Returns whether the combo box and its attached text editor can currently accept
     * keyboard edits against this completion document.
     *
     * @return {@code true} when keyboard editing is active for this document
     */
    private boolean canEditEditor() {
        return comboBox.isEnabled()
                && comboBox.isEditable()
                && editor != null
                && editor.isEnabled()
                && editor.isEditable()
                && editor.getDocument() == this;
    }

    /**
     * Arms Backspace rewind state only when Swing's focused {@link InputMap}/{@link ActionMap}
     * maps {@code e} to an enabled {@link DefaultEditorKit#deletePrevCharAction} and the
     * editor has either a non-empty selection or a positive caret position so
     * {@link #remove(int, int)} is guaranteed to execute. Other bound Backspace actions
     * (such as {@code Ctrl+Backspace} word deletion) are consumed without arming
     * {@code hitBackspace} so they cannot mutate editor text out of sync with the selection.
     *
     * @param e unconsumed {@link KeyEvent#VK_BACK_SPACE} key-pressed event
     */
    private void handleBackspaceKeyPressed(KeyEvent e) {
        InputMap inputMap = editor.getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap actionMap = editor.getActionMap();
        if (inputMap == null || actionMap == null) {
            return;
        }
        Object actionKey = inputMap.get(KeyStroke.getKeyStrokeForEvent(e));
        Action action = actionKey == null ? null : actionMap.get(actionKey);
        if (action == null || !action.isEnabled()) {
            return;
        }
        if (DefaultEditorKit.deletePrevCharAction.equals(actionKey)) {
            // Only arm hitBackspace when DeletePrevCharAction will actually call Document.remove(...);
            // at caret 0 with no selection, Swing skips Document.remove and would leave hitBackspace stuck.
            boolean hasSelection = editor.getSelectionStart() != editor.getSelectionEnd();
            if (hasSelection || editor.getCaretPosition() > 0) {
                hitBackspace = true;
                hitBackspaceOnSelection = hasSelection;
            }
        } else {
            e.consume();
        }
    }

    /**
     * Replaces the entire document contents directly through {@link PlainDocument}
     * without re-entering auto-completion logic.
     *
     * @param text replacement text
     */
    private void setText(String text) {
        try {
            super.remove(0, getLength());
            super.insertString(0, text, null);
        } catch (BadLocationException e) {
            throw new IllegalStateException("Failed to synchronize combo-box editor text", e);
        }
    }

    /**
     * Delegates error feedback for rejected input to the active {@link LookAndFeel}
     * when one is installed.
     */
    private void provideErrorFeedback() {
        LookAndFeel lookAndFeel = UIManager.getLookAndFeel();
        if (lookAndFeel != null) {
            lookAndFeel.provideErrorFeedback(comboBox);
        }
    }

    /**
     * Selects the completed suffix from {@code start} (clamped to document bounds)
     * through the end of the document so subsequent typing replaces the completion.
     *
     * @param start desired start offset of the highlighted suffix
     */
    private void highlightCompletedText(int start) {
        if (editor == null) {
            return;
        }
        int length = getLength();
        editor.setCaretPosition(length);
        editor.moveCaretPosition(Math.clamp(start, 0, length));
    }

    /**
     * Updates the combo-box model selection while suppressing re-entrant document edits.
     *
     * @param item item to select in the combo-box model
     */
    private void setSelectedItem(Object item) {
        ComboBoxModel<E> model = comboBox.getModel();
        if (model == null) {
            return;
        }
        selecting = true;
        try {
            model.setSelectedItem(item);
        } finally {
            selecting = false;
        }
    }

    /**
     * Finds the combo-box item matching {@code pattern} by case-insensitive prefix.
     * Keeps the currently selected item if it still matches before scanning model
     * elements in order.
     *
     * @param pattern typed prefix to match
     * @return matching combo-box item, or {@code null} if no item matches
     */
    private Object lookupItem(String pattern) {
        ComboBoxModel<E> model = comboBox.getModel();
        if (model == null) {
            return null;
        }
        // Only search for a different item if the currently selected item no longer matches.
        Object selectedItem = model.getSelectedItem();
        if (matchesPattern(selectedItem, pattern)) {
            return selectedItem;
        }
        for (int i = 0, n = model.getSize(); i < n; i++) {
            Object currentItem = model.getElementAt(i);
            if (matchesPattern(currentItem, pattern)) {
                return currentItem;
            }
        }
        return null;
    }

    /**
     * Returns whether {@code item} has a non-null display label starting with
     * {@code pattern} under locale-independent case folding.
     *
     * @param item    candidate combo-box item, or {@code null}
     * @param pattern typed prefix to match
     * @return {@code true} if {@code item} matches {@code pattern}
     */
    private static boolean matchesPattern(Object item, String pattern) {
        if (item == null) {
            return false;
        }
        String text = item.toString();
        return text != null && startsWithIgnoreCase(text, pattern);
    }

    /**
     * Returns whether {@code candidate} starts with {@code prefix} using
     * {@link Locale#ROOT} case folding.
     *
     * @param candidate full item label
     * @param prefix    typed prefix
     * @return {@code true} if {@code candidate} begins with {@code prefix}
     */
    private static boolean startsWithIgnoreCase(String candidate, String prefix) {
        return candidate.toUpperCase(Locale.ROOT).startsWith(prefix.toUpperCase(Locale.ROOT));
    }

    /**
     * Converts a combo-box item to a non-null display string.
     *
     * @param item combo-box item, or {@code null}
     * @return item's {@code toString()} value, or {@code ""} if {@code null}
     */
    private static String itemText(Object item) {
        if (item == null) {
            return "";
        }
        String text = item.toString();
        return text == null ? "" : text;
    }
}
