/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui;

import javax.swing.*;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.text.JTextComponent;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Package-private Swing combo-box test helpers shared by UI tests in
 * {@code com.kor.admiralty.ui}.
 */
final class ComboBoxTestSupport {

    private ComboBoxTestSupport() {
        // Static test helper class.
    }

    /**
     * Runs a Swing test action on the event-dispatch thread under a
     * {@link MetalLookAndFeel} that records {@code provideErrorFeedback} targets.
     *
     * @param action test callback receiving the mutable error-feedback target list
     * @throws Exception if Swing event-thread dispatch fails
     */
    static void withRecordingLookAndFeel(Consumer<List<Component>> action) throws Exception {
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

    /**
     * Returns the {@link JTextComponent} backing a standard editable combo box.
     *
     * @param comboBox editable combo box to inspect
     * @return text editor component
     */
    static JTextComponent editorComponent(JComboBox<?> comboBox) {
        return assertInstanceOf(JTextComponent.class, comboBox.getEditor().getEditorComponent());
    }

    /**
     * Delivers a synthetic key or focus event directly to a headless Swing component.
     *
     * @param target Swing target component
     * @param event  synthetic AWT event to dispatch
     */
    static void dispatch(Component target, AWTEvent event) {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(target, event);
    }

    /**
     * Creates an unmodified {@link KeyEvent#KEY_PRESSED} event targeting {@code target}.
     *
     * @param target  Swing target component
     * @param keyCode virtual key code
     * @return synthetic key-pressed event
     */
    static KeyEvent keyPressed(Component target, int keyCode) {
        return keyPressed(target, keyCode, 0);
    }

    /**
     * Creates a {@link KeyEvent#KEY_PRESSED} event with explicit modifiers targeting {@code target}.
     *
     * @param target    Swing target component
     * @param keyCode   virtual key code
     * @param modifiers {@link java.awt.event.InputEvent} modifier mask
     * @return synthetic key-pressed event
     */
    static KeyEvent keyPressed(Component target, int keyCode, int modifiers) {
        return new KeyEvent(target, KeyEvent.KEY_PRESSED, 0L, modifiers, keyCode, KeyEvent.CHAR_UNDEFINED);
    }

    /**
     * Creates an unmodified {@link KeyEvent#KEY_RELEASED} event targeting {@code target}.
     *
     * @param target  Swing target component
     * @param keyCode virtual key code
     * @return synthetic key-released event
     */
    static KeyEvent keyReleased(Component target, int keyCode) {
        return new KeyEvent(target, KeyEvent.KEY_RELEASED, 0L, 0, keyCode, KeyEvent.CHAR_UNDEFINED);
    }
}
