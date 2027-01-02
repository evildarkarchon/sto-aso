/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TitledPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Objects;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.ErrorDialog.*;

/**
 * Modal JavaFX error dialog replacing legacy Swing {@code ExceptionDialog}.
 * Uses {@code StageStyle.DECORATED} ({@code initOwner(primaryStage)} when shown,
 * unparented for pre-stage bootstrap errors), wrapped message, collapsible
 * read-only monospace stack trace, {@code Copy Details} clipboard button, and
 * default/cancel {@code OK} button (#117, #127).
 */
final class ErrorDialog {

    private static final double DIALOG_WIDTH = 560.0;
    private static final double STACK_TRACE_HEIGHT = 200.0;

    private ErrorDialog() {
    }

    /**
     * Presents the modal error dialog with ASO's default unexpected-error heading.
     *
     * @param owner owning window when shown, or {@code null} for pre-stage errors
     * @param cause unexpected failure to display
     */
    static void show(Window owner, Throwable cause) {
        show(owner, Strings.AdmiraltyConsole.TitleError, cause);
    }

    /**
     * Presents the modal error dialog with an explicit summary heading.
     *
     * @param owner      owning window when shown, or {@code null} for pre-stage errors
     * @param headerText summary heading
     * @param cause      unexpected failure to display
     */
    static void show(Window owner, String headerText, Throwable cause) {
        FxThread.requireApplicationThread("show ErrorDialog");
        Stage stage = createStage(owner, headerText, cause);
        stage.showAndWait();
    }

    /**
     * Creates the configured modal {@code StageStyle.DECORATED} stage without
     * blocking on {@code showAndWait()}, enabling Headless Glass verification.
     */
    static Stage createStage(Window owner, String headerText, Throwable cause) {
        FxThread.requireApplicationThread("create ErrorDialog stage");
        Objects.requireNonNull(headerText, "headerText");
        Objects.requireNonNull(cause, "cause");

        Stage stage = new Stage(StageStyle.DECORATED);
        stage.initModality(Modality.WINDOW_MODAL);
        if (owner != null && owner.isShowing()) {
            stage.initOwner(owner);
        }
        stage.setTitle(TitleError);
        stage.setResizable(true);
        stage.setMinWidth(460.0);
        stage.getIcons().setAll(UiImages.appImage());

        Parent content = buildContent(
                headerText,
                cause,
                ErrorDialog::copyToSystemClipboard,
                stage::close);
        Scene scene = new Scene(content);
        FluentThemeController.propagateTheme(owner, scene);
        stage.setScene(scene);
        stage.sizeToScene();
        return stage;
    }

    /**
     * Builds the pure-JavaFX error presentation with an injectable clipboard
     * writer for deterministic Headless Glass tests.
     */
    static VBox buildContent(
            String headerText,
            Throwable cause,
            Consumer<String> clipboardCopier,
            Runnable onClose) {
        FxThread.requireApplicationThread("build ErrorDialog content");
        Objects.requireNonNull(headerText, "headerText");
        Objects.requireNonNull(cause, "cause");
        Objects.requireNonNull(clipboardCopier, "clipboardCopier");
        Objects.requireNonNull(onClose, "onClose");

        StackPane errorBadge = new StackPane(FluentIcon.DISMISS.node(16));
        errorBadge.getStyleClass().add("aso-error-badge");

        String messageText = resolveMessage(cause);
        Label headingLabel = new Label(headerText);
        headingLabel.getStyleClass().add("aso-section-title");
        headingLabel.setWrapText(true);
        headingLabel.setMinHeight(Region.USE_PREF_SIZE);

        Label messageLabel = new Label(messageText);
        messageLabel.getStyleClass().add("aso-details-value");
        messageLabel.setWrapText(true);
        messageLabel.setMaxWidth(Double.MAX_VALUE);
        messageLabel.setMinHeight(Region.USE_PREF_SIZE);

        VBox messageColumn = new VBox(6, headingLabel, messageLabel);
        HBox.setHgrow(messageColumn, Priority.ALWAYS);

        HBox header = new HBox(14, errorBadge, messageColumn);
        header.setAlignment(Pos.TOP_LEFT);

        String stackTraceText = formatStackTrace(cause);
        TextArea stackTraceArea = new TextArea(stackTraceText);
        stackTraceArea.setEditable(false);
        stackTraceArea.setWrapText(false);
        stackTraceArea.setPrefHeight(STACK_TRACE_HEIGHT);
        stackTraceArea.getStyleClass().add("aso-stack-trace");

        TitledPane detailsPane = new TitledPane(LabelErrorDetails, stackTraceArea);
        detailsPane.getStyleClass().add("aso-filter-pane");
        detailsPane.setExpanded(false);
        detailsPane.setAnimated(!Platform.getPreferences().isReducedMotion());
        detailsPane.expandedProperty().addListener((obs, oldVal, newVal) -> {
            if (detailsPane.getScene() != null && detailsPane.getScene().getWindow() instanceof Stage windowStage) {
                windowStage.sizeToScene();
            }
        });

        VBox body = new VBox(14, header, detailsPane);
        body.setPadding(new Insets(18, 20, 16, 20));
        body.setPrefWidth(DIALOG_WIDTH);
        VBox.setVgrow(body, Priority.ALWAYS);

        String clipboardPayload = headerText + "\n" + messageText + "\n\n" + stackTraceText;
        Button copyButton = new Button(LabelCopyDetails);
        copyButton.getStyleClass().add("aso-subtle-button");
        copyButton.setMinWidth(Region.USE_PREF_SIZE);
        copyButton.setOnAction(event -> clipboardCopier.accept(clipboardPayload));

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        Button okButton = new Button(LabelOkay);
        okButton.getStyleClass().add("aso-accent-button");
        okButton.setMinWidth(Region.USE_PREF_SIZE);
        okButton.setDefaultButton(true);
        okButton.setCancelButton(true);
        okButton.setOnAction(event -> onClose.run());

        HBox footer = new HBox(8, copyButton, footerSpacer, okButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("aso-dialog-footer");

        VBox root = new VBox(body, footer);
        root.getStyleClass().add("aso-shell-root");
        root.setPrefWidth(DIALOG_WIDTH);
        return root;
    }

    private static String resolveMessage(Throwable cause) {
        String message = cause.getMessage();
        return (message == null || message.isBlank()) ? cause.getClass().getSimpleName() : message;
    }

    private static String formatStackTrace(Throwable cause) {
        StringWriter writer = new StringWriter();
        try (PrintWriter printWriter = new PrintWriter(writer)) {
            cause.printStackTrace(printWriter);
        }
        return writer.toString();
    }

    private static void copyToSystemClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
