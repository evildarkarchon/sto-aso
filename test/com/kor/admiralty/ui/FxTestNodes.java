/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToolBar;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Shared JavaFX scene-graph test helpers for inspecting public node hierarchies,
 * mounting views with explicit dimensions on Headless Glass, locating 64x64
 * Ship Artwork views, extracting {@link TextFlow} text, and driving editable
 * {@link ComboBox} controls.
 */
public final class FxTestNodes {

    private static final double SHIP_ARTWORK_SIZE = 64.0;

    private FxTestNodes() {
    }

    /**
     * Collects all nodes matching {@code type} strictly beneath {@code root} in
     * containment traversal order.
     *
     * @param root subtree root node
     * @param type target node class
     * @param <T>  node type to collect
     * @return immutable list of matching descendant nodes
     */
    public static <T extends Node> List<T> descendants(Node root, Class<T> type) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(type, "type");
        List<T> found = new ArrayList<>();
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        visited.add(root);
        collectChildren(root, type, visited, found);
        return List.copyOf(found);
    }

    /**
     * Collects all nodes matching {@code type} within the subtree rooted at
     * {@code root}, including {@code root} itself when it matches.
     *
     * @param root subtree root node
     * @param type target node class
     * @param <T>  node type to collect
     * @return immutable list of matching nodes
     */
    public static <T extends Node> List<T> selfAndDescendants(Node root, Class<T> type) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(type, "type");
        List<T> found = new ArrayList<>();
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        visit(root, type, visited, found);
        return List.copyOf(found);
    }

    /**
     * Mounts {@code root} inside a {@link Scene} with explicit logical dimensions
     * and forces immediate CSS and layout passes (avoiding Headless Glass's
     * default screen clip).
     *
     * @param root   root parent node
     * @param width  explicit scene width in logical pixels
     * @param height explicit scene height in logical pixels
     * @return mounted scene
     */
    public static Scene mountInScene(Parent root, double width, double height) {
        requireFxThread("mountInScene");
        Objects.requireNonNull(root, "root");
        Scene scene = new Scene(root, width, height);
        root.applyCss();
        root.layout();
        return scene;
    }

    /**
     * Mounts {@code root} inside a tracked {@link Stage} with explicit logical
     * dimensions, shows it, and forces immediate CSS and layout passes. The stage
     * is automatically closed by {@link FxToolkitExtension} after the test.
     *
     * @param root   root parent node
     * @param width  explicit stage and scene width in logical pixels
     * @param height explicit stage and scene height in logical pixels
     * @return tracked, shown stage
     */
    public static Stage mountInStage(Parent root, double width, double height) {
        requireFxThread("mountInStage");
        Objects.requireNonNull(root, "root");
        Stage stage = FxToolkitExtension.trackStage(new Stage());
        Scene scene = new Scene(root, width, height);
        stage.setScene(scene);
        stage.setWidth(width);
        stage.setHeight(height);
        stage.show();
        root.applyCss();
        root.layout();
        return stage;
    }

    /**
     * Collects all 64x64 Ship Artwork {@link ImageView} nodes within {@code root},
     * excluding smaller stat glyphs.
     *
     * @param root subtree root node
     * @return immutable list of matching 64x64 artwork views
     */
    public static List<ImageView> shipArtworkViews(Node root) {
        return selfAndDescendants(root, ImageView.class).stream()
                .filter(FxTestNodes::isShipArtworkView)
                .toList();
    }

    /**
     * Locates the first 64x64 Ship Artwork {@link ImageView} within {@code root}.
     *
     * @param root container presenting Ship Artwork
     * @return the first 64x64 {@link ImageView} in the subtree
     * @throws AssertionError if no 64x64 Ship Artwork view is present
     */
    public static ImageView shipArtworkView(Node root) {
        return shipArtworkViews(root).stream()
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing 64x64 Ship Artwork ImageView"));
    }

    /**
     * Extracts plain concatenated text from one {@link TextFlow}.
     *
     * @param flow text flow node
     * @return concatenated text of all {@link Text} children in order
     */
    public static String textFlowPlainText(TextFlow flow) {
        Objects.requireNonNull(flow, "flow");
        StringBuilder builder = new StringBuilder();
        for (Text text : descendants(flow, Text.class)) {
            if (text.getText() != null) {
                builder.append(text.getText());
            }
        }
        return builder.toString();
    }

    /**
     * Extracts plain text across all {@link TextFlow} nodes within {@code root},
     * separated by newlines when multiple flows exist.
     *
     * @param root subtree containing one or more {@link TextFlow} nodes
     * @return combined plain text
     */
    public static String textFlowsPlainText(Node root) {
        List<TextFlow> flows = selfAndDescendants(root, TextFlow.class);
        List<String> lines = new ArrayList<>(flows.size());
        for (TextFlow flow : flows) {
            lines.add(textFlowPlainText(flow));
        }
        return String.join("\n", lines);
    }

    /**
     * Returns the {@link TextField} editor backing a {@link ComboBox}.
     *
     * @param comboBox editable combo box
     * @return non-null editor text field
     */
    public static TextField comboBoxEditor(ComboBox<?> comboBox) {
        Objects.requireNonNull(comboBox, "comboBox");
        TextField editor = comboBox.getEditor();
        assertNotNull(editor, "ComboBox has no TextField editor");
        return editor;
    }

    /**
     * Replaces the current text in an editable {@link ComboBox} editor on the FX thread.
     *
     * @param comboBox editable combo box
     * @param text     replacement text
     */
    public static void setComboBoxText(ComboBox<?> comboBox, String text) {
        requireFxThread("setComboBoxText");
        TextField editor = comboBoxEditor(comboBox);
        editor.setText(Objects.requireNonNull(text, "text"));
        editor.positionCaret(text.length());
    }

    /**
     * Fires an unmodified {@link KeyEvent#KEY_PRESSED} event on {@code target}.
     *
     * @param target node receiving the synthetic key event
     * @param code   JavaFX key code
     */
    public static void fireKeyPressed(Node target, KeyCode code) {
        fireKeyPressed(target, code, false, false);
    }

    /**
     * Fires a {@link KeyEvent#KEY_PRESSED} event with optional shortcut/shift
     * modifiers on {@code target}.
     *
     * @param target       node receiving the synthetic key event
     * @param code         JavaFX key code
     * @param shortcutDown whether the platform shortcut key is held
     * @param shiftDown    whether Shift is held
     */
    public static void fireKeyPressed(Node target, KeyCode code, boolean shortcutDown, boolean shiftDown) {
        requireFxThread("fireKeyPressed");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(code, "code");
        boolean mac = System.getProperty("os.name", "").toLowerCase().contains("mac");
        KeyEvent event = new KeyEvent(
                KeyEvent.KEY_PRESSED,
                KeyEvent.CHAR_UNDEFINED,
                "",
                code,
                shiftDown,
                shortcutDown && !mac,
                false,
                shortcutDown && mac);
        Event.fireEvent(target, event);
    }

    /**
     * Fires a {@link KeyEvent#KEY_TYPED} event carrying {@code character} on {@code target}.
     *
     * @param target    node receiving the synthetic key event
     * @param character typed character string
     */
    public static void fireKeyTyped(Node target, String character) {
        requireFxThread("fireKeyTyped");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(character, "character");
        KeyEvent event = new KeyEvent(
                KeyEvent.KEY_TYPED,
                character,
                character,
                KeyCode.UNDEFINED,
                false,
                false,
                false,
                false);
        Event.fireEvent(target, event);
    }

    private static boolean isShipArtworkView(ImageView view) {
        if (view.getFitWidth() == SHIP_ARTWORK_SIZE && view.getFitHeight() == SHIP_ARTWORK_SIZE) {
            return true;
        }
        Image image = view.getImage();
        return image != null
                && image.getWidth() == SHIP_ARTWORK_SIZE
                && image.getHeight() == SHIP_ARTWORK_SIZE
                && view.getFitWidth() <= 0
                && view.getFitHeight() <= 0;
    }

    private static <T extends Node> void visit(
            Node node,
            Class<T> type,
            Set<Node> visited,
            List<T> found) {
        if (node == null || !visited.add(node)) {
            return;
        }
        if (type.isInstance(node)) {
            found.add(type.cast(node));
        }
        collectChildren(node, type, visited, found);
    }

    private static <T extends Node> void collectChildren(
            Node node,
            Class<T> type,
            Set<Node> visited,
            List<T> found) {
        if (node instanceof ScrollPane scrollPane) {
            visit(scrollPane.getContent(), type, visited, found);
        }
        if (node instanceof TitledPane titledPane) {
            visit(titledPane.getGraphic(), type, visited, found);
            visit(titledPane.getContent(), type, visited, found);
        }
        if (node instanceof SplitPane splitPane) {
            for (Node item : splitPane.getItems()) {
                visit(item, type, visited, found);
            }
        }
        if (node instanceof TabPane tabPane) {
            for (Tab tab : tabPane.getTabs()) {
                visit(tab.getGraphic(), type, visited, found);
                visit(tab.getContent(), type, visited, found);
            }
        }
        if (node instanceof ToolBar toolBar) {
            for (Node item : toolBar.getItems()) {
                visit(item, type, visited, found);
            }
        }
        if (node instanceof Labeled labeled) {
            visit(labeled.getGraphic(), type, visited, found);
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                visit(child, type, visited, found);
            }
        }
    }

    private static void requireFxThread(String operation) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("FxTestNodes." + operation + " requires the FX Application Thread");
        }
    }
}
