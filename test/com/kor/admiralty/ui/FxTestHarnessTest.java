/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TitledPane;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the {@link FxToolkitExtension} lifecycle guarantees and
 * {@link FxTestNodes} scene-graph, artwork, TextFlow, and ComboBox utilities.
 */
@FxTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FxTestHarnessTest {

    @Test
    @Order(1)
    void opensTrackedStageAndSetsUserAgentStylesheetForCleanupCheck() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Application.setUserAgentStylesheet(Application.STYLESHEET_MODENA);
            Stage stage = FxTestNodes.mountInStage(new VBox(new Label("Mounted")), 1280, 800);
            assertTrue(stage.isShowing());
            assertEquals(1280.0, stage.getScene().getWidth());
            assertEquals(800.0, stage.getScene().getHeight());
        });
    }

    @Test
    @Order(2)
    void afterEachClosesPreviousStagesAndResetsUserAgentStylesheet() {
        FxToolkitExtension.fxRunAndWait(() -> {
            assertTrue(Window.getWindows().isEmpty(),
                    "All stages from the prior test must be closed in @AfterEach");
            assertNull(Application.getUserAgentStylesheet(),
                    "User-agent stylesheet must be reset in @AfterEach");
        });
    }

    @Test
    void propagatesAssertionErrorsAndRuntimeExceptionsDirectly() {
        AssertionError assertion = assertThrows(AssertionError.class, () ->
                FxToolkitExtension.fxRunAndWait(() -> {
                    throw new AssertionError("boom-assert");
                }));
        assertEquals("boom-assert", assertion.getMessage());

        IllegalArgumentException runtime = assertThrows(IllegalArgumentException.class, () ->
                FxToolkitExtension.fxCall(() -> {
                    throw new IllegalArgumentException("boom-runtime");
                }));
        assertEquals("boom-runtime", runtime.getMessage());
    }

    @Test
    void traversesWrappedContainersLocatesArtworkExtractsTextFlowAndDrivesComboBox() {
        FxToolkitExtension.fxRunAndWait(() -> {
            ImageView statGlyph = new ImageView(new WritableImage(16, 16));
            statGlyph.setFitWidth(16);
            statGlyph.setFitHeight(16);
            ImageView shipArtwork = new ImageView(new WritableImage(64, 64));
            shipArtwork.setFitWidth(64);
            shipArtwork.setFitHeight(64);

            TextFlow flow = new TextFlow(new Text("Enhanced "), new Text("Power"), new Text(" Condensers"));
            ComboBox<String> comboBox = new ComboBox<>();
            comboBox.setEditable(true);
            comboBox.getItems().addAll("Alpha", "Beta");

            AtomicReference<KeyCode> receivedKey = new AtomicReference<>();
            FxTestNodes.comboBoxEditor(comboBox).setOnKeyPressed(event -> receivedKey.set(event.getCode()));

            Button actionButton = new Button("Go");
            TitledPane titled = new TitledPane("Details", new VBox(statGlyph, shipArtwork, flow, comboBox, actionButton));
            ScrollPane root = new ScrollPane(titled);
            FxTestNodes.mountInScene(root, 800, 600);

            assertEquals(List.of(actionButton), FxTestNodes.descendants(root, Button.class));
            assertSame(shipArtwork, FxTestNodes.shipArtworkView(root));
            assertEquals("Enhanced Power Condensers", FxTestNodes.textFlowPlainText(flow));
            assertEquals("Enhanced Power Condensers", FxTestNodes.textFlowsPlainText(root));

            FxTestNodes.setComboBoxText(comboBox, "Al");
            assertEquals("Al", FxTestNodes.comboBoxEditor(comboBox).getText());

            FxTestNodes.fireKeyPressed(FxTestNodes.comboBoxEditor(comboBox), KeyCode.ENTER);
            assertEquals(KeyCode.ENTER, receivedKey.get());
        });
        FxToolkitExtension.drainFxQueue();
        assertFalse(Platform.isFxApplicationThread());
    }
}
