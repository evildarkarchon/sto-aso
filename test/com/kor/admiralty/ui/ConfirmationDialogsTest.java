/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.application.ColorScheme;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for shared package-private {@link ConfirmationDialogs}:
 * Cancel-default destructive pane wiring, {@code StageStyle.DECORATED} +
 * {@code Modality.WINDOW_MODAL} stage configuration, app icon, Light/Dark theme
 * propagation, and FX-thread confinement.
 */
@FxTest
class ConfirmationDialogsTest {

    @Test
    void confirmationDialogEntryPointsRequireFxApplicationThread() {
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ConfirmationDialogs.buildDestructiveContent(
                        "Title", "Message", "Confirm", ignored -> {})),
                () -> assertThrows(IllegalStateException.class, () -> ConfirmationDialogs.createDestructiveStage(
                        null, "Title", "Message", "Confirm", ignored -> {})),
                () -> assertThrows(IllegalStateException.class, () -> ConfirmationDialogs.showDestructive(
                        null, "Title", "Message", "Confirm")));
    }

    @Test
    void buildsCancelDefaultDangerPaneAndConfiguredWindowModalStageWithThemePropagation() {
        FxToolkitExtension.fxRunAndWait(() -> {
            AtomicReference<Boolean> outcome = new AtomicReference<>();
            Parent content = ConfirmationDialogs.buildDestructiveContent(
                    "Confirm Action",
                    "Are you sure you want to proceed?",
                    "Destroy",
                    outcome::set);
            FxTestNodes.mountInScene(content, 440, 200);

            Button cancelBtn = findButton(content, LabelCancel);
            Button dangerBtn = findButton(content, "Destroy");
            List<String> labels = FxTestNodes.descendants(content, Label.class).stream()
                    .map(Label::getText)
                    .toList();

            assertAll(
                    () -> assertTrue(labels.contains("Confirm Action")),
                    () -> assertTrue(labels.contains("Are you sure you want to proceed?")),
                    () -> assertTrue(cancelBtn.isDefaultButton()),
                    () -> assertTrue(cancelBtn.isCancelButton()),
                    () -> assertFalse(dangerBtn.isDefaultButton()),
                    () -> assertTrue(dangerBtn.getStyleClass().contains("aso-danger-button")));

            cancelBtn.fire();
            assertEquals(Boolean.FALSE, outcome.get());
            dangerBtn.fire();
            assertEquals(Boolean.TRUE, outcome.get());

            String overridesCss = Strings.class.getResource("fluent-overrides.css").toExternalForm();

            // Light showing owner propagates owner, app icon, theme-light, and ColorScheme.LIGHT
            StackPane lightOwnerRoot = new StackPane();
            lightOwnerRoot.getStyleClass().add("theme-light");
            Stage lightOwner = FxToolkitExtension.trackStage(new Stage());
            Scene lightOwnerScene = new Scene(lightOwnerRoot, 400, 300);
            lightOwnerScene.getStylesheets().add(overridesCss);
            lightOwnerScene.getPreferences().setColorScheme(ColorScheme.LIGHT);
            lightOwner.setScene(lightOwnerScene);
            lightOwner.show();

            Stage lightDialog = FxToolkitExtension.trackStage(ConfirmationDialogs.createDestructiveStage(
                    lightOwner, "Confirm Action", "Body text", "Destroy", ignored -> {}));
            assertAll(
                    () -> assertEquals(StageStyle.DECORATED, lightDialog.getStyle()),
                    () -> assertEquals(Modality.WINDOW_MODAL, lightDialog.getModality()),
                    () -> assertSame(lightOwner, lightDialog.getOwner()),
                    () -> assertEquals("Confirm Action", lightDialog.getTitle()),
                    () -> assertFalse(lightDialog.isResizable()),
                    () -> assertEquals(List.of(UiImages.appImage()), lightDialog.getIcons()),
                    () -> assertTrue(lightDialog.getScene().getRoot().getStyleClass().contains("theme-light")),
                    () -> assertFalse(lightDialog.getScene().getRoot().getStyleClass().contains("theme-dark")),
                    () -> assertEquals(ColorScheme.LIGHT, lightDialog.getScene().getPreferences().getColorScheme()));

            // Dark showing owner propagates theme-dark and ColorScheme.DARK
            StackPane darkOwnerRoot = new StackPane();
            darkOwnerRoot.getStyleClass().add("theme-dark");
            Stage darkOwner = FxToolkitExtension.trackStage(new Stage());
            Scene darkOwnerScene = new Scene(darkOwnerRoot, 400, 300);
            darkOwnerScene.getStylesheets().add(overridesCss);
            darkOwnerScene.getPreferences().setColorScheme(ColorScheme.DARK);
            darkOwner.setScene(darkOwnerScene);
            darkOwner.show();

            Stage darkDialog = FxToolkitExtension.trackStage(ConfirmationDialogs.createDestructiveStage(
                    darkOwner, "Confirm Action", "Body text", "Destroy", ignored -> {}));
            assertAll(
                    () -> assertSame(darkOwner, darkDialog.getOwner()),
                    () -> assertTrue(darkDialog.getScene().getRoot().getStyleClass().contains("theme-dark")),
                    () -> assertFalse(darkDialog.getScene().getRoot().getStyleClass().contains("theme-light")),
                    () -> assertEquals(ColorScheme.DARK, darkDialog.getScene().getPreferences().getColorScheme()));
        });
    }

    private static Button findButton(Parent root, String label) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: " + label));
    }
}
