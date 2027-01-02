/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.Strings;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.resources.Strings.ErrorDialog.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for {@link ErrorDialog}: modal {@code StageStyle.DECORATED}
 * presentation (both owned and unparented for pre-stage bootstrap errors),
 * wrapped error message, collapsible read-only monospace stack trace,
 * {@code Copy Details} clipboard action, default/cancel {@code OK} button, and
 * FX-thread confinement (#117, #127).
 */
@FxTest
class ErrorDialogTest {

    @Test
    void constructionAndStageCreationRequireFxApplicationThread() {
        RuntimeException cause = new RuntimeException("boom");
        assertAll(
                () -> assertThrows(IllegalStateException.class,
                        () -> ErrorDialog.buildContent(Strings.AdmiraltyConsole.TitleError, cause, text -> {}, () -> {})),
                () -> assertThrows(IllegalStateException.class,
                        () -> ErrorDialog.createStage(null, Strings.AdmiraltyConsole.TitleError, cause)));
    }

    @Test
    void displaysWrappedMessageCollapsibleReadOnlyStackTraceCopyDetailsAndOkDefaultCancel() {
        IOException rootCause = new IOException("Disk full while writing admirals.xml");
        IllegalStateException topFailure = new IllegalStateException("Unable to open session", rootCause);
        AtomicReference<String> copied = new AtomicReference<>();
        AtomicBoolean closed = new AtomicBoolean();

        FxToolkitExtension.fxRunAndWait(() -> {
            Parent content = ErrorDialog.buildContent(
                    Strings.AdmiraltyConsole.TitleError,
                    topFailure,
                    copied::set,
                    () -> closed.set(true));
            FxTestNodes.mountInScene(content, 540, 320);

            boolean hasHeader = FxTestNodes.descendants(content, Label.class).stream()
                    .anyMatch(l -> Strings.AdmiraltyConsole.TitleError.equals(l.getText()));
            Label messageLabel = FxTestNodes.descendants(content, Label.class).stream()
                    .filter(l -> "Unable to open session".equals(l.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing exception message label"));
            assertAll(
                    () -> assertTrue(hasHeader),
                    () -> assertTrue(messageLabel.isWrapText(), "Error message must wrap"));

            TitledPane detailsPane = FxTestNodes.descendants(content, TitledPane.class).stream()
                    .filter(tp -> LabelErrorDetails.equals(tp.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing collapsible Error Details TitledPane"));
            assertFalse(detailsPane.isExpanded(), "Error Details must start collapsed");

            TextArea stackTrace = FxTestNodes.descendants(detailsPane, TextArea.class).stream()
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing stack trace TextArea"));
            assertAll(
                    () -> assertFalse(stackTrace.isEditable(), "Stack trace TextArea must be read-only"),
                    () -> assertTrue(stackTrace.getStyleClass().contains("aso-stack-trace")),
                    () -> assertTrue(stackTrace.getText().contains("IllegalStateException")),
                    () -> assertTrue(stackTrace.getText().contains("Disk full while writing admirals.xml")));

            Button copyBtn = findButton(content, LabelCopyDetails);
            Button okBtn = findButton(content, LabelOkay);
            assertAll(
                    () -> assertTrue(okBtn.isDefaultButton(), "OK must be defaultButton"),
                    () -> assertTrue(okBtn.isCancelButton(), "OK must be cancelButton"));

            copyBtn.fire();
            assertNotNull(copied.get());
            assertTrue(copied.get().contains(Strings.AdmiraltyConsole.TitleError));
            assertTrue(copied.get().contains("Unable to open session"));
            assertTrue(copied.get().contains("Disk full while writing admirals.xml"));
            assertFalse(closed.get(), "Copy Details must not close ErrorDialog");

            okBtn.fire();
            assertTrue(closed.get());
        });
    }

    @Test
    void createsDecoratedModalStageUnparentedForPreStageFailureAndOwnedWhenStageShown() {
        RuntimeException failure = new RuntimeException((String) null);
        FxToolkitExtension.fxRunAndWait(() -> {
            Stage preStageDialog = FxToolkitExtension.trackStage(
                    ErrorDialog.createStage(null, Strings.AdmiraltyConsole.TitleError, failure));
            assertAll(
                    () -> assertEquals(StageStyle.DECORATED, preStageDialog.getStyle()),
                    () -> assertEquals(Modality.WINDOW_MODAL, preStageDialog.getModality()),
                    () -> assertNull(preStageDialog.getOwner()),
                    () -> assertEquals(TitleError, preStageDialog.getTitle()));

            // Null exception message falls back gracefully to simple class name
            boolean hasSimpleNameFallback = FxTestNodes.descendants(preStageDialog.getScene().getRoot(), Label.class)
                    .stream()
                    .anyMatch(l -> "RuntimeException".equals(l.getText()));
            assertTrue(hasSimpleNameFallback);

            Stage owner = FxTestNodes.mountInStage(new VBox(), 640, 480);
            Stage ownedDialog = FxToolkitExtension.trackStage(
                    ErrorDialog.createStage(owner, Strings.AdmiraltyConsole.TitleError, failure));
            assertSame(owner, ownedDialog.getOwner());
        });
    }

    private static Button findButton(Parent root, String label) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: " + label));
    }
}
