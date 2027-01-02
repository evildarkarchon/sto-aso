/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;

/**
 * Pure JavaFX {@code About} modal dialog presenting ASO identity, non-null
 * {@link Strings#Version()}, credits, trademark notice, a non-closing
 * {@code Open Data Folder} action with inline non-fatal warning fallback, and
 * a default/cancel {@code Close} button (#117, #127).
 */
final class AboutDialog {

    private static final double DIALOG_WIDTH = 520.0;
    private static final double APP_ICON_SIZE = 48.0;

    private AboutDialog() {
    }

    /**
     * Presents the modal About dialog anchored to {@code owner}.
     *
     * @param owner          owning window, or {@code null}
     * @param dataDirectory  active application data directory opened on demand
     * @param openDataFolder HostServices-backed callback opening the data folder
     */
    static void show(Window owner, Path dataDirectory, Consumer<Path> openDataFolder) {
        FxThread.requireApplicationThread("show AboutDialog");
        Stage stage = createStage(owner, dataDirectory, openDataFolder);
        stage.showAndWait();
    }

    /**
     * Creates the configured modal {@code StageStyle.DECORATED} stage without
     * blocking on {@code showAndWait()}, enabling Headless Glass verification.
     */
    static Stage createStage(Window owner, Path dataDirectory, Consumer<Path> openDataFolder) {
        FxThread.requireApplicationThread("create AboutDialog stage");
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(openDataFolder, "openDataFolder");

        Stage stage = new Stage(StageStyle.DECORATED);
        stage.initModality(Modality.WINDOW_MODAL);
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setTitle(DescInfo);
        stage.setResizable(false);
        stage.getIcons().setAll(UiImages.appImage());

        Parent content = buildContent(dataDirectory, openDataFolder, stage::close);
        Scene scene = new Scene(content);
        FluentThemeController.propagateTheme(owner, scene);
        stage.setScene(scene);
        stage.sizeToScene();
        return stage;
    }

    /**
     * Builds the pure-JavaFX {@link VBox} content layout for {@code AboutDialog}.
     */
    static VBox buildContent(Path dataDirectory, Consumer<Path> openDataFolder, Runnable onClose) {
        FxThread.requireApplicationThread("build AboutDialog content");
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(openDataFolder, "openDataFolder");
        Objects.requireNonNull(onClose, "onClose");

        ImageView icon = UiImages.appIcon(APP_ICON_SIZE);

        Label heading = new Label(AboutHeading);
        heading.getStyleClass().add("aso-section-title");
        heading.setWrapText(true);
        heading.setMinHeight(Region.USE_PREF_SIZE);

        Label versionLabel = new Label(AboutVersionLabel + " " + Strings.Version());
        versionLabel.getStyleClass().add("aso-pane-title");

        Label authorLabel = new Label(AboutAuthorLabel + " " + AboutAuthor);
        authorLabel.getStyleClass().add("aso-muted-label");

        VBox titleColumn = new VBox(3, heading, versionLabel, authorLabel);
        titleColumn.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(titleColumn, Priority.ALWAYS);

        HBox header = new HBox(14, icon, titleColumn);
        header.setAlignment(Pos.CENTER_LEFT);

        Label summaryLabel = wrappedLabel(AboutSummary, "aso-details-value");
        Label creditsLabel = wrappedLabel(AboutCredits, "aso-details-value");
        Label trademarksLabel = wrappedLabel(AboutTrademarks, "aso-muted-label");

        Label openFolderWarning = new Label();
        openFolderWarning.getStyleClass().add("aso-warning-label");
        openFolderWarning.setWrapText(true);
        openFolderWarning.setMaxWidth(Double.MAX_VALUE);
        openFolderWarning.setVisible(false);
        openFolderWarning.setManaged(false);

        VBox body = new VBox(
                12,
                header,
                new Separator(),
                summaryLabel,
                creditsLabel,
                trademarksLabel,
                openFolderWarning);
        body.setPadding(new Insets(18, 20, 16, 20));
        body.setPrefWidth(DIALOG_WIDTH);

        Button openFolderButton = new Button(LabelOpenDataFolder);
        openFolderButton.getStyleClass().add("aso-subtle-button");
        openFolderButton.setMinWidth(Region.USE_PREF_SIZE);
        openFolderButton.setOnAction(event -> {
            try {
                openDataFolder.accept(dataDirectory);
                openFolderWarning.setVisible(false);
                openFolderWarning.setManaged(false);
            } catch (RuntimeException failure) {
                openFolderWarning.setText("Unable to open data folder automatically. Location: " + dataDirectory);
                openFolderWarning.setVisible(true);
                openFolderWarning.setManaged(true);
            }
        });

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        Button closeButton = new Button(LabelClose);
        closeButton.getStyleClass().add("aso-accent-button");
        closeButton.setMinWidth(Region.USE_PREF_SIZE);
        closeButton.setDefaultButton(true);
        closeButton.setCancelButton(true);
        closeButton.setOnAction(event -> onClose.run());

        HBox footer = new HBox(8, openFolderButton, footerSpacer, closeButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("aso-dialog-footer");

        VBox root = new VBox(body, footer);
        root.getStyleClass().add("aso-shell-root");
        root.setPrefWidth(DIALOG_WIDTH);
        return root;
    }

    private static Label wrappedLabel(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
