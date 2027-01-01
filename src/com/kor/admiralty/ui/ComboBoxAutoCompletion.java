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
    private static final Object INSTALLED_KEY = ComboBoxAutoCompletion.class;

    private final JComboBox<E> comboBox;
    private final KeyListener editorKeyListener;
    private final FocusListener editorFocusListener;
    private JTextComponent editor;
    private boolean selecting;
    private boolean hitBackspace;
    private boolean hitBackspaceOnSelection;

    private ComboBoxAutoCompletion(JComboBox<E> comboBox) {
        this.comboBox = comboBox;
        comboBox.addActionListener(e -> {
            if (!selecting) {
                clearBackspaceState();
                highlightCompletedText(0);
            }
        });
        comboBox.addPropertyChangeListener("editor", e -> {
            if ("editor".equals(e.getPropertyName())) {
                configureEditor(e.getNewValue() instanceof ComboBoxEditor nextEditor ? nextEditor : null);
            }
        });
        comboBox.addPropertyChangeListener("model", e -> {
            if ("model".equals(e.getPropertyName())) {
                clearBackspaceState();
                syncEditorText(comboBox.getSelectedItem());
                highlightCompletedText(0);
            }
        });
        editorKeyListener = new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (comboBox.isDisplayable()) {
                    comboBox.setPopupVisible(true);
                }
                clearBackspaceState();
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_BACK_SPACE -> {
                        if (editor != null
                                && (editor.getSelectionStart() != editor.getSelectionEnd()
                                        || editor.getCaretPosition() > 0)) {
                            hitBackspace = true;
                            hitBackspaceOnSelection = editor.getSelectionStart() != editor.getSelectionEnd();
                        }
                    }
                    case KeyEvent.VK_DELETE -> {
                        e.consume();
                        provideErrorFeedback();
                    }
                    default -> {
                        // Other keys use standard Swing text editing.
                    }
                }
            }
        };
        editorFocusListener = new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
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
     * listeners or documents.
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

    @Override
    public void remove(int offs, int len) throws BadLocationException {
        if (selecting) {
            return;
        }
        if (hitBackspace) {
            boolean backspaceOnSelection = hitBackspaceOnSelection;
            clearBackspaceState();
            if (offs > 0) {
                if (backspaceOnSelection) {
                    offs--;
                }
            } else {
                provideErrorFeedback();
            }
            highlightCompletedText(offs);
        } else {
            super.remove(offs, len);
        }
    }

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

    private void clearBackspaceState() {
        hitBackspace = false;
        hitBackspaceOnSelection = false;
    }

    private void setText(String text) {
        try {
            super.remove(0, getLength());
            super.insertString(0, text, null);
        } catch (BadLocationException e) {
            throw new IllegalStateException("Failed to synchronize combo-box editor text", e);
        }
    }

    private void provideErrorFeedback() {
        LookAndFeel lookAndFeel = UIManager.getLookAndFeel();
        if (lookAndFeel != null) {
            lookAndFeel.provideErrorFeedback(comboBox);
        }
    }

    private void highlightCompletedText(int start) {
        if (editor == null) {
            return;
        }
        int length = getLength();
        editor.setCaretPosition(length);
        editor.moveCaretPosition(Math.clamp(start, 0, length));
    }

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

    private Object lookupItem(String pattern) {
        ComboBoxModel<E> model = comboBox.getModel();
        if (model == null) {
            return null;
        }
        Object selectedItem = model.getSelectedItem();
        if (selectedItem != null) {
            String selectedText = selectedItem.toString();
            if (selectedText != null && startsWithIgnoreCase(selectedText, pattern)) {
                return selectedItem;
            }
        }
        for (int i = 0, n = model.getSize(); i < n; i++) {
            Object currentItem = model.getElementAt(i);
            if (currentItem != null) {
                String currentText = currentItem.toString();
                if (currentText != null && startsWithIgnoreCase(currentText, pattern)) {
                    return currentItem;
                }
            }
        }
        return null;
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
