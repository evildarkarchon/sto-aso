/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;

/**
 * Pure value-based modal interaction seam for an {@link AdmiralWorkspace}.
 * Production delegates to native JavaFX {@link FileChooser}, plain-text
 * {@link Alert}s, and resizable {@link ShipFilterViews} modal dialogs while
 * Headless Glass tests inject deterministic responses without blocking windows.
 */
interface AdmiralWorkspaceDialogs {

    String FALLBACK_EXPORT_FILENAME = "admiral-ships.txt";
    Pattern ILLEGAL_FILENAME_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]+");
    Pattern RESERVED_WINDOWS_NAME = Pattern.compile("^(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])$");

    /**
     * Returns the production JavaFX dialog adapter bound to one shared
     * {@link ShipArtwork} lifetime.
     *
     * @param shipArtwork shared artwork for reusable and One-Time Ship dialogs
     * @return adapter delegating every modal interaction to native JavaFX dialogs
     * @throws NullPointerException if {@code shipArtwork} is {@code null}
     */
    static AdmiralWorkspaceDialogs javafx(ShipArtwork shipArtwork) {
        ShipFilterViews shipFilterViews = new ShipFilterViews(
                Objects.requireNonNull(shipArtwork, "shipArtwork"));
        return new AdmiralWorkspaceDialogs() {
            @Override
            public Optional<Path> chooseExportFile(
                    Window owner,
                    Path initialDirectory,
                    String suggestedFileName) {
                FxThread.requireApplicationThread("open Export Ships file chooser");
                FileChooser chooser = createRosterFileChooser(TitleExportShips, initialDirectory);
                chooser.setInitialFileName(
                        suggestedFileName == null || suggestedFileName.isBlank()
                                ? FALLBACK_EXPORT_FILENAME
                                : suggestedFileName);
                File selected = chooser.showSaveDialog(owner);
                return selected == null ? Optional.empty() : Optional.of(selected.toPath());
            }

            @Override
            public Optional<Path> chooseImportFile(Window owner, Path initialDirectory) {
                FxThread.requireApplicationThread("open Import Ships file chooser");
                FileChooser chooser = createRosterFileChooser(TitleImportShips, initialDirectory);
                File selected = chooser.showOpenDialog(owner);
                return selected == null ? Optional.empty() : Optional.of(selected.toPath());
            }

            @Override
            public void showRosterFileOutcome(Window owner, RosterFileOutcome outcome) {
                FxThread.requireApplicationThread("show Roster file outcome alert");
                Objects.requireNonNull(outcome, "outcome");
                showPlainTextAlert(owner, outcome.alertType(), outcome.title(), outcome.message());
            }

            @Override
            public void showMessage(Window owner, String title, String message) {
                FxThread.requireApplicationThread("show Admiral workspace message alert");
                Objects.requireNonNull(title, "title");
                Objects.requireNonNull(message, "message");
                showPlainTextAlert(owner, Alert.AlertType.INFORMATION, title, message);
            }

            @Override
            public List<Ship> chooseReusableShips(
                    Window owner,
                    PlayerFaction faction,
                    Collection<Ship> candidates) {
                return shipFilterViews.chooseReusableShips(
                        owner,
                        faction,
                        candidates,
                        TitleAddActiveShips);
            }

            @Override
            public List<Ship> chooseOneTimeShips(
                    Window owner,
                    PlayerFaction faction,
                    Collection<Ship> candidates) {
                return shipFilterViews.chooseOneTimeShips(
                        owner,
                        faction,
                        candidates,
                        TitleAddOneTimeShips);
            }

            @Override
            public List<RosterCard> chooseRosterCards(
                    Window owner,
                    List<RosterCard> candidates,
                    String title) {
                return shipFilterViews.chooseRosterCards(owner, candidates, title);
            }
        };
    }

    /**
     * Sanitizes an Admiral name into a cross-platform {@code .txt} filename,
     * falling back to {@code "admiral-ships.txt"} when blank, punctuation-only,
     * or a reserved Windows device name.
     *
     * @param admiralName raw Admiral display name, possibly blank or {@code null}
     * @return safe filename ending with {@code ".txt"}
     */
    static String sanitizeExportFileName(String admiralName) {
        if (admiralName == null) {
            return FALLBACK_EXPORT_FILENAME;
        }
        String sanitized = ILLEGAL_FILENAME_CHARS.matcher(admiralName.trim()).replaceAll("_");
        // Strip leading/trailing whitespace and dots forbidden on Windows filenames.
        int start = 0;
        int end = sanitized.length();
        while (start < end && (sanitized.charAt(start) == '.' || Character.isWhitespace(sanitized.charAt(start)))) {
            start++;
        }
        while (end > start && (sanitized.charAt(end - 1) == '.' || Character.isWhitespace(sanitized.charAt(end - 1)))) {
            end--;
        }
        sanitized = sanitized.substring(start, end);
        if (sanitized.isEmpty() || onlyUnderscores(sanitized)) {
            return FALLBACK_EXPORT_FILENAME;
        }
        if (RESERVED_WINDOWS_NAME.matcher(sanitized.toUpperCase(Locale.ROOT)).matches()) {
            return FALLBACK_EXPORT_FILENAME;
        }
        return sanitized + ".txt";
    }

    private static boolean onlyUnderscores(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) != '_') {
                return false;
            }
        }
        return true;
    }

    private static FileChooser createRosterFileChooser(String title, Path initialDirectory) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().setAll(
                new FileChooser.ExtensionFilter("Text files (*.txt)", "*.txt"),
                new FileChooser.ExtensionFilter("All files (*.*)", "*.*"));
        if (initialDirectory != null && Files.isDirectory(initialDirectory)) {
            chooser.setInitialDirectory(initialDirectory.toFile());
        }
        return chooser;
    }

    /**
     * Creates a configured plain-text operational {@link Alert} using
     * {@link StageStyle#DECORATED}, {@link Modality#WINDOW_MODAL}, OK as both
     * default and cancel button, and owner theme propagation without blocking on
     * {@code showAndWait()}.
     */
    static Alert createPlainTextAlert(
            Window owner,
            Alert.AlertType alertType,
            String title,
            String message) {
        FxThread.requireApplicationThread("create plain-text Alert");
        Objects.requireNonNull(alertType, "alertType");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(message, "message");
        Alert alert = new Alert(alertType, message, ButtonType.OK);
        alert.initStyle(StageStyle.DECORATED);
        alert.initModality(Modality.WINDOW_MODAL);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(null);
        DialogPane pane = alert.getDialogPane();
        if (pane.lookupButton(ButtonType.OK) instanceof Button okButton) {
            okButton.setDefaultButton(true);
            okButton.setCancelButton(true);
        }
        Scene alertScene = pane.getScene();
        if (alertScene != null) {
            propagateTheme(owner, alertScene);
        }
        return alert;
    }

    private static void showPlainTextAlert(
            Window owner,
            Alert.AlertType alertType,
            String title,
            String message) {
        createPlainTextAlert(owner, alertType, title, message).showAndWait();
    }

    private static void propagateTheme(Window owner, Scene targetScene) {
        FxThread.requireApplicationThread("propagate theme");
        Objects.requireNonNull(targetScene, "targetScene");
        if (owner != null && owner.getScene() != null) {
            Scene ownerScene = owner.getScene();
            if (!ownerScene.getStylesheets().isEmpty()) {
                for (String stylesheet : ownerScene.getStylesheets()) {
                    if (!targetScene.getStylesheets().contains(stylesheet)) {
                        targetScene.getStylesheets().add(stylesheet);
                    }
                }
            } else {
                addDefaultStylesheet(targetScene);
            }
            if (ownerScene.getRoot() != null && targetScene.getRoot() != null) {
                targetScene.getRoot().getStyleClass().removeAll("theme-dark", "theme-light");
                if (ownerScene.getRoot().getStyleClass().contains("theme-dark")) {
                    targetScene.getRoot().getStyleClass().add("theme-dark");
                } else if (ownerScene.getRoot().getStyleClass().contains("theme-light")) {
                    targetScene.getRoot().getStyleClass().add("theme-light");
                }
            }
            targetScene.getPreferences().setColorScheme(ownerScene.getPreferences().getColorScheme());
        } else {
            addDefaultStylesheet(targetScene);
        }
    }

    private static void addDefaultStylesheet(Scene scene) {
        URL overrides = Strings.class.getResource("fluent-overrides.css");
        if (overrides != null && !scene.getStylesheets().contains(overrides.toExternalForm())) {
            scene.getStylesheets().add(overrides.toExternalForm());
        }
    }

    /** Presents a save-file chooser rooted at {@code initialDirectory} with {@code suggestedFileName}. */
    Optional<Path> chooseExportFile(Window owner, Path initialDirectory, String suggestedFileName);

    /** Presents an open-file chooser rooted at {@code initialDirectory}. */
    Optional<Path> chooseImportFile(Window owner, Path initialDirectory);

    /** Presents a structured Export/Import outcome alert. */
    void showRosterFileOutcome(Window owner, RosterFileOutcome outcome);

    /** Presents a plain-text operational alert (No Solution or Deployment outcome). */
    void showMessage(Window owner, String title, String message);

    /** Selects reusable Ships from GameData candidates not already in the Roster. */
    List<Ship> chooseReusableShips(
            Window owner,
            PlayerFaction faction,
            Collection<Ship> candidates);

    /** Selects One-Time Ships from GameData candidates. */
    List<Ship> chooseOneTimeShips(
            Window owner,
            PlayerFaction faction,
            Collection<Ship> candidates);

    /** Selects exact displayed Roster cards for a removal action. */
    List<RosterCard> chooseRosterCards(
            Window owner,
            List<RosterCard> candidates,
            String title);

    /** Captures one file-operation outcome category and its plain-text alert presentation. */
    record RosterFileOutcome(Type type, String message, String title) {

        public RosterFileOutcome {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(message, "message");
            Objects.requireNonNull(title, "title");
        }

        Alert.AlertType alertType() {
            return type.alertType();
        }

        /** Semantic categories shared by Roster export and import. */
        enum Type {
            SUCCESS(Alert.AlertType.INFORMATION),
            NO_OP(Alert.AlertType.INFORMATION),
            FAILURE(Alert.AlertType.ERROR);

            private final Alert.AlertType alertType;

            Type(Alert.AlertType alertType) {
                this.alertType = alertType;
            }

            Alert.AlertType alertType() {
                return alertType;
            }
        }
    }
}
