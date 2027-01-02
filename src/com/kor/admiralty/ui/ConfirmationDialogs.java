/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;

/**
 * Shared Cancel-default destructive confirmation dialog helper for top-level
 * {@code com.kor.admiralty.ui} hosts and views (#117, #127).
 */
final class ConfirmationDialogs {

    private static final double DIALOG_WIDTH = 430.0;

    private ConfirmationDialogs() {
    }

    /**
     * Presents a modal {@link StageStyle#DECORATED} {@link Modality#WINDOW_MODAL}
     * Cancel-default destructive confirmation dialog anchored to {@code owner}.
     *
     * @param owner              owning window, or {@code null}
     * @param titleText          dialog window title and heading text
     * @param messageText        plain-text confirmation prompt
     * @param confirmActionLabel destructive action button label
     * @return {@code true} only if the user explicitly confirms the destructive action
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    static boolean showDestructive(
            Window owner,
            String titleText,
            String messageText,
            String confirmActionLabel) {
        FxThread.requireApplicationThread("show destructive confirmation dialog");
        AtomicBoolean confirmed = new AtomicBoolean(false);
        Stage dialog = createDestructiveStage(
                owner,
                titleText,
                messageText,
                confirmActionLabel,
                accepted -> confirmed.set(Boolean.TRUE.equals(accepted)));
        dialog.showAndWait();
        return confirmed.get();
    }

    /**
     * Creates a configured modal Cancel-default destructive confirmation stage
     * without blocking on {@code showAndWait()}, enabling Headless Glass verification.
     */
    static Stage createDestructiveStage(
            Window owner,
            String titleText,
            String messageText,
            String confirmActionLabel,
            Consumer<Boolean> onResult) {
        FxThread.requireApplicationThread("create destructive confirmation dialog stage");
        Objects.requireNonNull(titleText, "titleText");
        Objects.requireNonNull(messageText, "messageText");
        Objects.requireNonNull(confirmActionLabel, "confirmActionLabel");
        Objects.requireNonNull(onResult, "onResult");

        Stage dialog = new Stage(StageStyle.DECORATED);
        dialog.initModality(Modality.WINDOW_MODAL);
        if (owner != null && owner.isShowing()) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(titleText);
        dialog.setResizable(false);
        dialog.getIcons().setAll(UiImages.appImage());

        Parent content = buildDestructiveContent(
                titleText,
                messageText,
                confirmActionLabel,
                accepted -> {
                    onResult.accept(accepted);
                    dialog.close();
                });
        Scene scene = new Scene(content);
        FluentThemeController.propagateTheme(owner, scene);
        dialog.setScene(scene);
        dialog.sizeToScene();
        return dialog;
    }

    /**
     * Builds the Cancel-default destructive confirmation content pane with
     * {@code Cancel} as both {@code defaultButton} and {@code cancelButton} and
     * a non-default danger confirmation action.
     */
    static Parent buildDestructiveContent(
            String titleText,
            String messageText,
            String confirmActionLabel,
            Consumer<Boolean> onResult) {
        FxThread.requireApplicationThread("build destructive confirmation content");
        Objects.requireNonNull(titleText, "titleText");
        Objects.requireNonNull(messageText, "messageText");
        Objects.requireNonNull(confirmActionLabel, "confirmActionLabel");
        Objects.requireNonNull(onResult, "onResult");

        Label title = new Label(titleText);
        title.getStyleClass().add("aso-section-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label message = new Label(messageText);
        message.getStyleClass().add("aso-details-value");
        message.setWrapText(true);
        message.setMaxWidth(Double.MAX_VALUE);
        message.setMinHeight(Region.USE_PREF_SIZE);

        VBox body = new VBox(10, title, message);
        body.setPadding(new Insets(18, 20, 16, 20));
        body.setPrefWidth(DIALOG_WIDTH);

        Button cancelButton = new Button(LabelCancel);
        cancelButton.getStyleClass().add("aso-subtle-button");
        cancelButton.setMinWidth(Region.USE_PREF_SIZE);
        cancelButton.setDefaultButton(true);
        cancelButton.setCancelButton(true);
        cancelButton.setOnAction(event -> onResult.accept(false));

        Button confirmButton = new Button(confirmActionLabel);
        confirmButton.getStyleClass().add("aso-danger-button");
        confirmButton.setMinWidth(Region.USE_PREF_SIZE);
        confirmButton.setDefaultButton(false);
        confirmButton.setOnAction(event -> onResult.accept(true));

        HBox footer = new HBox(8, cancelButton, confirmButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("aso-dialog-footer");

        VBox root = new VBox(body, footer);
        root.getStyleClass().add("aso-shell-root");
        return root;
    }
}
