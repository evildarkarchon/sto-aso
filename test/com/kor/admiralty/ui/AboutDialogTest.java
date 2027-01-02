/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.Strings;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for {@link AboutDialog}: pure-JavaFX layout, 48x48
 * {@code aso.png} icon, non-null version and credits/trademark copy, non-closing
 * {@code Open Data Folder} callback with non-fatal inline warning on failure,
 * default/cancel {@code Close} button, modal stage properties, and FX-thread
 * confinement (#117, #127).
 */
@FxTest
class AboutDialogTest {

    @TempDir
    Path dataDir;

    @Test
    void constructionAndStageCreationRequireFxApplicationThread() {
        assertAll(
                () -> assertThrows(IllegalStateException.class,
                        () -> AboutDialog.buildContent(dataDir, path -> {}, () -> {})),
                () -> assertThrows(IllegalStateException.class,
                        () -> AboutDialog.createStage(null, dataDir, path -> {})));
    }

    @Test
    void displaysIconVersionCreditsTrademarkAndKeepsDialogOpenWhenOpeningDataFolder() {
        AtomicReference<Path> openedPath = new AtomicReference<>();
        AtomicBoolean closed = new AtomicBoolean();

        FxToolkitExtension.fxRunAndWait(() -> {
            Parent content = AboutDialog.buildContent(dataDir, openedPath::set, () -> closed.set(true));
            assertInstanceOf(VBox.class, content);
            FxTestNodes.mountInScene(content, 520, 440);

            ImageView appIcon = FxTestNodes.descendants(content, ImageView.class).stream()
                    .filter(iv -> iv.getFitWidth() == 48.0 && iv.getFitHeight() == 48.0)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing 48x48 aso.png ImageView"));
            assertNotNull(appIcon.getImage());

            String allText = FxTestNodes.descendants(content, Label.class).stream()
                    .filter(Label::isVisible)
                    .map(Label::getText)
                    .collect(Collectors.joining("\n"));

            assertAll(
                    () -> assertTrue(allText.contains(AboutHeading)),
                    () -> assertTrue(allText.contains(AboutVersionLabel + " " + Strings.Version())),
                    () -> assertNotNull(Strings.Version()),
                    () -> assertFalse(Strings.Version().isBlank()),
                    () -> assertTrue(allText.contains(AboutAuthor)),
                    () -> assertTrue(allText.contains("@daBelgrave")),
                    () -> assertTrue(allText.contains("@UniversalSpartan")),
                    () -> assertTrue(allText.contains("CBS Studios")),
                    () -> assertFalse(allText.contains("<html>"), "AboutDialog must use pure JavaFX, not HTML"));

            Button openFolderBtn = findButton(content, LabelOpenDataFolder);
            Button closeBtn = findButton(content, LabelClose);
            assertAll(
                    () -> assertFalse(openFolderBtn.isDefaultButton()),
                    () -> assertTrue(closeBtn.isDefaultButton(), "Close must be defaultButton"),
                    () -> assertTrue(closeBtn.isCancelButton(), "Close must be cancelButton"));

            openFolderBtn.fire();
            assertAll(
                    () -> assertEquals(dataDir, openedPath.get()),
                    () -> assertFalse(closed.get(), "Open Data Folder must keep AboutDialog open"));

            closeBtn.fire();
            assertTrue(closed.get());
        });
    }

    @Test
    void showsInlineNonFatalWarningWhenOpenDataFolderFailsWithoutClosing() {
        AtomicBoolean closed = new AtomicBoolean();
        FxToolkitExtension.fxRunAndWait(() -> {
            Parent content = AboutDialog.buildContent(
                    dataDir,
                    path -> {
                        throw new IllegalStateException("File manager unavailable");
                    },
                    () -> closed.set(true));
            FxTestNodes.mountInScene(content, 520, 440);

            Button openFolderBtn = findButton(content, LabelOpenDataFolder);
            assertDoesNotThrow(openFolderBtn::fire);

            Label warning = FxTestNodes.descendants(content, Label.class).stream()
                    .filter(label -> label.getStyleClass().contains("aso-warning-label"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing inline warning label"));

            assertAll(
                    () -> assertTrue(warning.isVisible(), "Inline warning must become visible on failure"),
                    () -> assertTrue(warning.isManaged()),
                    () -> assertTrue(warning.getText().contains(dataDir.toString())),
                    () -> assertFalse(closed.get(), "Open Data Folder failure must stay non-fatal and keep dialog open"));
        });
    }

    @Test
    void createsWindowModalDecoratedStageAnchoredToOwner() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Stage owner = FxTestNodes.mountInStage(new VBox(), 640, 480);
            Stage dialogStage = FxToolkitExtension.trackStage(
                    AboutDialog.createStage(owner, dataDir, path -> {}));

            assertAll(
                    () -> assertEquals(StageStyle.DECORATED, dialogStage.getStyle()),
                    () -> assertEquals(Modality.WINDOW_MODAL, dialogStage.getModality()),
                    () -> assertSame(owner, dialogStage.getOwner()),
                    () -> assertEquals(DescInfo, dialogStage.getTitle()));
        });
    }

    private static Button findButton(Parent root, String label) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: " + label));
    }
}
