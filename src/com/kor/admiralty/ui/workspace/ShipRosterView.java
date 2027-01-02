/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.RosterTextTransfer;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import com.kor.admiralty.ui.workspace.AdmiralWorkspaceDialogs.RosterFileOutcome;
import javafx.event.EventTarget;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;

import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;

/**
 * Passive {@code Primary Ships} workspace view presenting a horizontal command
 * bar, dual Active Ships / Maintenance Ships {@link ShipFilterView} panes with
 * live filtered count pills, filter-aware 4-arrow transfer rail, keyboard
 * movement ({@code Enter} / {@code Shortcut+A}), and value-based Export/Import
 * with in-session directory memory (#117, ADR-0009).
 */
final class ShipRosterView extends VBox {

    private static final System.Logger LOGGER = System.getLogger(ShipRosterView.class.getName());
    private static final String EMPTY_ACTIVE_MESSAGE =
            "No Active Ships — click Add Ship or move cards from Maintenance";
    private static final String EMPTY_MAINTENANCE_MESSAGE = "No Maintenance Ships";
    private static final String INTERACTION_HINT =
            "Double-click a Ship card or press Enter to move between Active and Maintenance";

    private final GameData gameData;
    private final AdmiralWorkspaceDialogs dialogs;
    private final AdmiralWorkspaceActions actions;
    private final ShipFilterView<RosterCard, ShipSortOrder> activeView;
    private final ShipFilterView<RosterCard, ShipSortOrder> maintenanceView;
    private final Label activeCountBadge;
    private final Label maintenanceCountBadge;
    private final Button removeShipButton;
    private final Button exportButton;
    private final Button allToActiveButton;
    private final Button selectedToActiveButton;
    private final Button selectedToMaintenanceButton;
    private final Button allToMaintenanceButton;
    private final Tooltip allToActiveTooltip;
    private final Tooltip allToMaintenanceTooltip;

    private Path lastDirectory;
    private String admiralName = "";
    private PlayerFaction faction = PlayerFaction.Federation;
    private RosterView rosterView;

    ShipRosterView(
            GameData gameData,
            Path dataDirectory,
            ShipArtwork shipArtwork,
            AdmiralWorkspaceDialogs dialogs,
            AdmiralWorkspaceActions actions) {
        super(10);
        FxThread.requireApplicationThread("construct ShipRosterView");
        this.gameData = Objects.requireNonNull(gameData, "gameData");
        this.lastDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.dialogs = Objects.requireNonNull(dialogs, "dialogs");
        this.actions = Objects.requireNonNull(actions, "actions");

        Button addShipButton = new Button(LabelAddShip, FluentIcon.ADD.node(14));
        addShipButton.getStyleClass().add("aso-accent-button");
        addShipButton.setMinWidth(Region.USE_PREF_SIZE);
        addShipButton.setTooltip(new Tooltip(DescAddActiveShips));
        addShipButton.setOnAction(event -> handleAddShip());

        this.removeShipButton = new Button(LabelRemoveShip, FluentIcon.DELETE.node(14));
        this.removeShipButton.getStyleClass().add("aso-subtle-button");
        this.removeShipButton.setMinWidth(Region.USE_PREF_SIZE);
        this.removeShipButton.setTooltip(new Tooltip(DescRemoveActiveShips));
        this.removeShipButton.setDisable(true);
        this.removeShipButton.setOnAction(event -> handleRemoveShip());

        this.exportButton = new Button(LabelExportShips, FluentIcon.EXPORT.node(14));
        this.exportButton.getStyleClass().add("aso-subtle-button");
        this.exportButton.setMinWidth(Region.USE_PREF_SIZE);
        this.exportButton.setTooltip(new Tooltip(DescExportShips));
        this.exportButton.setDisable(true);
        this.exportButton.setOnAction(event -> handleExportShips());

        Button importButton = new Button(LabelImportShips, FluentIcon.IMPORT.node(14));
        importButton.getStyleClass().add("aso-subtle-button");
        importButton.setMinWidth(Region.USE_PREF_SIZE);
        importButton.setTooltip(new Tooltip(DescImportShips));
        importButton.setOnAction(event -> handleImportShips());

        Region cmdSpacer = new Region();
        HBox.setHgrow(cmdSpacer, Priority.ALWAYS);

        Label hintLabel = new Label(INTERACTION_HINT);
        hintLabel.getStyleClass().add("aso-muted-label");

        HBox commandBar = new HBox(8,
                addShipButton,
                removeShipButton,
                exportButton,
                importButton,
                cmdSpacer,
                hintLabel);
        commandBar.setAlignment(Pos.CENTER_LEFT);

        ShipFilterViews filterViews = new ShipFilterViews(shipArtwork);
        this.activeView = filterViews.reusableRoster(List.of());
        this.activeView.setEmptySourceMessage(EMPTY_ACTIVE_MESSAGE);
        this.activeView.onActivation(card -> actions.moveReusableCards(List.of(card), RosterState.MAINTENANCE));
        this.activeView.addEventFilter(KeyEvent.KEY_PRESSED,
                event -> handleListKeyEvent(event, activeView, RosterState.MAINTENANCE));
        VBox.setVgrow(this.activeView, Priority.ALWAYS);

        this.maintenanceView = filterViews.reusableRoster(List.of());
        this.maintenanceView.setEmptySourceMessage(EMPTY_MAINTENANCE_MESSAGE);
        this.maintenanceView.onActivation(card -> actions.moveReusableCards(List.of(card), RosterState.ACTIVE));
        this.maintenanceView.addEventFilter(KeyEvent.KEY_PRESSED,
                event -> handleListKeyEvent(event, maintenanceView, RosterState.ACTIVE));
        VBox.setVgrow(this.maintenanceView, Priority.ALWAYS);

        Label activeTitle = new Label(LabelActiveShips);
        activeTitle.getStyleClass().add("aso-pane-title");
        this.activeCountBadge = new Label("0 ships");
        this.activeCountBadge.getStyleClass().add("aso-count-badge");
        HBox activeHeader = new HBox(8, activeTitle, activeCountBadge);
        activeHeader.setAlignment(Pos.CENTER_LEFT);

        VBox activePane = new VBox(8, activeHeader, activeView);
        activePane.getStyleClass().add("aso-card-panel");
        activePane.setMinWidth(0);
        HBox.setHgrow(activePane, Priority.ALWAYS);

        Label maintenanceTitle = new Label(LabelMaintenanceShips);
        maintenanceTitle.getStyleClass().add("aso-pane-title");
        this.maintenanceCountBadge = new Label("0 ships");
        this.maintenanceCountBadge.getStyleClass().add("aso-neutral-badge");
        HBox maintenanceHeader = new HBox(8, maintenanceTitle, maintenanceCountBadge);
        maintenanceHeader.setAlignment(Pos.CENTER_LEFT);

        VBox maintenancePane = new VBox(8, maintenanceHeader, maintenanceView);
        maintenancePane.getStyleClass().add("aso-card-panel");
        maintenancePane.setMinWidth(0);
        HBox.setHgrow(maintenancePane, Priority.ALWAYS);

        this.allToActiveTooltip = new Tooltip("Move all Maintenance Ships to Active");
        this.allToActiveButton = createTransferButton(
                FluentIcon.CHEVRON_DOUBLE_LEFT,
                "Move all visible Maintenance Ships to Active",
                allToActiveTooltip,
                () -> moveVisible(maintenanceView, RosterState.ACTIVE));

        this.selectedToActiveButton = createTransferButton(
                FluentIcon.CHEVRON_LEFT,
                "Move selected Maintenance Ships to Active",
                new Tooltip(DescMaintenanceToActive),
                () -> maintenanceView.actOnSelection(cards -> actions.moveReusableCards(cards, RosterState.ACTIVE)));

        this.selectedToMaintenanceButton = createTransferButton(
                FluentIcon.CHEVRON_RIGHT,
                "Move selected Active Ships to Maintenance",
                new Tooltip(DescActiveToMaintenance),
                () -> activeView.actOnSelection(cards -> actions.moveReusableCards(cards, RosterState.MAINTENANCE)));

        this.allToMaintenanceTooltip = new Tooltip("Move all Active Ships to Maintenance");
        this.allToMaintenanceButton = createTransferButton(
                FluentIcon.CHEVRON_DOUBLE_RIGHT,
                "Move all visible Active Ships to Maintenance",
                allToMaintenanceTooltip,
                () -> moveVisible(activeView, RosterState.MAINTENANCE));

        VBox transferRail = new VBox(8,
                allToActiveButton,
                selectedToActiveButton,
                selectedToMaintenanceButton,
                allToMaintenanceButton);
        transferRail.setAlignment(Pos.CENTER);
        transferRail.setPadding(new Insets(0, 4, 0, 4));

        HBox splitArea = new HBox(8, activePane, transferRail, maintenancePane);
        VBox.setVgrow(splitArea, Priority.ALWAYS);

        activeView.visibleCountProperty().addListener((obs, oldV, newV) -> refreshActiveIndicators());
        activeView.totalCountProperty().addListener((obs, oldV, newV) -> refreshActiveIndicators());
        activeView.filteredProperty().addListener((obs, oldV, newV) -> refreshActiveIndicators());
        activeView.selectedCountProperty().addListener((obs, oldV, newV) -> refreshActiveIndicators());

        maintenanceView.visibleCountProperty().addListener((obs, oldV, newV) -> refreshMaintenanceIndicators());
        maintenanceView.totalCountProperty().addListener((obs, oldV, newV) -> refreshMaintenanceIndicators());
        maintenanceView.filteredProperty().addListener((obs, oldV, newV) -> refreshMaintenanceIndicators());
        maintenanceView.selectedCountProperty().addListener((obs, oldV, newV) -> refreshMaintenanceIndicators());

        refreshActiveIndicators();
        refreshMaintenanceIndicators();

        getChildren().addAll(commandBar, splitArea);
    }

    /**
     * Applies one root-supplied immutable workspace projection with O(1) Roster
     * reference-identity skip while refreshing name and faction metadata used by
     * dialogs.
     */
    void render(AdmiralWorkspaceView view) {
        FxThread.requireApplicationThread("project reusable Roster state");
        Objects.requireNonNull(view, "view");
        admiralName = view.name();
        faction = view.faction();
        RosterView previousRoster = rosterView;
        RosterView nextRoster = view.roster();
        if (nextRoster == previousRoster) {
            return;
        }
        rosterView = nextRoster;
        List<RosterCard> activeCards = nextRoster.getActiveCards();
        if (previousRoster == null || !activeCards.equals(previousRoster.getActiveCards())) {
            activeView.present(activeCards);
        }
        List<RosterCard> maintenanceCards = nextRoster.getMaintenanceCards();
        if (previousRoster == null || !maintenanceCards.equals(previousRoster.getMaintenanceCards())) {
            maintenanceView.present(maintenanceCards);
        }
        boolean reusableEmpty = nextRoster.getReusableCards().isEmpty();
        removeShipButton.setDisable(reusableEmpty);
        exportButton.setDisable(reusableEmpty);
        refreshActiveIndicators();
        refreshMaintenanceIndicators();
    }

    void dispose() {
        FxThread.requireApplicationThread("dispose ShipRosterView");
        activeView.dispose();
        maintenanceView.dispose();
    }

    private void refreshActiveIndicators() {
        activeCountBadge.setText(activeView.formatCount("ships"));
        int visible = activeView.visibleCount();
        allToMaintenanceButton.setDisable(visible == 0);
        selectedToMaintenanceButton.setDisable(activeView.selectedCount() == 0);
        allToMaintenanceTooltip.setText(activeView.isFiltered()
                ? "Move all " + visible + " visible Active Ships to Maintenance"
                : "Move all Active Ships to Maintenance");
    }

    private void refreshMaintenanceIndicators() {
        maintenanceCountBadge.setText(maintenanceView.formatCount("ships"));
        int visible = maintenanceView.visibleCount();
        allToActiveButton.setDisable(visible == 0);
        selectedToActiveButton.setDisable(maintenanceView.selectedCount() == 0);
        allToActiveTooltip.setText(maintenanceView.isFiltered()
                ? "Move all " + visible + " visible Maintenance Ships to Active"
                : "Move all Maintenance Ships to Active");
    }

    private void moveVisible(ShipFilterView<RosterCard, ShipSortOrder> sourceView, RosterState destination) {
        List<RosterCard> visibleCards = sourceView.visibleEntries();
        if (!visibleCards.isEmpty()) {
            actions.moveReusableCards(visibleCards, destination);
        }
    }

    private void handleListKeyEvent(
            KeyEvent event,
            ShipFilterView<RosterCard, ShipSortOrder> sourceView,
            RosterState destination) {
        if (event.isConsumed() || !isInsideListView(event.getTarget())) {
            return;
        }
        if (event.getCode() == KeyCode.ENTER
                && !event.isShortcutDown()
                && !event.isControlDown()
                && !event.isAltDown()
                && !event.isMetaDown()) {
            sourceView.actOnSelection(cards -> actions.moveReusableCards(cards, destination));
            event.consume();
        } else if (event.getCode() == KeyCode.A
                && event.isShortcutDown()
                && !event.isShiftDown()
                && !event.isAltDown()) {
            sourceView.selectAllVisible();
            event.consume();
        }
    }

    private void handleAddShip() {
        if (rosterView == null) {
            return;
        }
        TreeSet<Ship> candidates = new TreeSet<>(gameData.ships());
        for (RosterCard card : rosterView.getReusableCards()) {
            candidates.remove(card.getShip());
        }
        List<Ship> selected = dialogs.chooseReusableShips(ownerWindow(), faction, candidates);
        if (!selected.isEmpty()) {
            actions.addReusableShips(selected, RosterState.ACTIVE);
        }
    }

    private void handleRemoveShip() {
        if (rosterView == null || rosterView.getReusableCards().isEmpty()) {
            return;
        }
        List<RosterCard> selected = dialogs.chooseRosterCards(
                ownerWindow(),
                rosterView.getReusableCards(),
                TitleRemoveShips);
        if (!selected.isEmpty()) {
            actions.removeReusableCards(selected);
        }
    }

    private void handleExportShips() {
        if (rosterView == null || rosterView.getReusableCards().isEmpty()) {
            return;
        }
        Window owner = ownerWindow();
        Optional<Path> chosen = dialogs.chooseExportFile(
                owner,
                lastDirectory,
                AdmiralWorkspaceDialogs.sanitizeExportFileName(admiralName));
        if (chosen.isEmpty()) {
            return;
        }
        Path file = chosen.get();
        rememberDirectory(file);
        dialogs.showRosterFileOutcome(owner, exportRoster(file));
    }

    private void handleImportShips() {
        Window owner = ownerWindow();
        Optional<Path> chosen = dialogs.chooseImportFile(owner, lastDirectory);
        if (chosen.isEmpty()) {
            return;
        }
        Path file = chosen.get();
        rememberDirectory(file);
        dialogs.showRosterFileOutcome(owner, importRoster(file));
    }

    private RosterFileOutcome exportRoster(Path file) {
        TreeSet<Ship> ships = new TreeSet<>();
        for (RosterCard card : rosterView.getReusableCards()) {
            ships.add(card.getShip());
        }
        String filename = displayFileName(file);
        try {
            RosterTextTransfer.exportShips(file, ships);
            return new RosterFileOutcome(
                    RosterFileOutcome.Type.SUCCESS,
                    String.format(MsgExportSuccessful, filename),
                    TitleExportShips);
        } catch (IOException cause) {
            LOGGER.log(System.Logger.Level.WARNING, "Unable to export Roster Ship names to " + file, cause);
            return new RosterFileOutcome(
                    RosterFileOutcome.Type.FAILURE,
                    String.format(MsgExportFailed, filename),
                    TitleExportShips);
        }
    }

    private RosterFileOutcome importRoster(Path file) {
        String filename = displayFileName(file);
        List<Ship> importedShips;
        try {
            importedShips = RosterTextTransfer.importShips(file, gameData);
        } catch (IOException cause) {
            LOGGER.log(System.Logger.Level.WARNING, "Unable to import Roster Ship names from " + file, cause);
            return new RosterFileOutcome(
                    RosterFileOutcome.Type.FAILURE,
                    String.format(MsgImportFailed, filename),
                    TitleImportShips);
        }
        if (importedShips.isEmpty()) {
            return new RosterFileOutcome(
                    RosterFileOutcome.Type.NO_OP,
                    String.format(MsgNoImport, filename),
                    TitleImportShips);
        }
        actions.addReusableShips(importedShips, RosterState.ACTIVE);
        return new RosterFileOutcome(
                RosterFileOutcome.Type.SUCCESS,
                String.format(MsgImportSuccessful, importedShips.size(), filename),
                TitleImportShips);
    }

    private void rememberDirectory(Path file) {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            lastDirectory = parent;
        }
    }

    private Window ownerWindow() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private static String displayFileName(Path file) {
        Path fileName = file.getFileName();
        return fileName == null ? file.toString() : fileName.toString();
    }

    private static Button createTransferButton(
            FluentIcon icon,
            String accessibleText,
            Tooltip tooltip,
            Runnable action) {
        Button button = new Button("", icon.node(16));
        button.getStyleClass().add("aso-icon-button");
        button.setAccessibleText(accessibleText);
        button.setTooltip(tooltip);
        button.setDisable(true);
        button.setOnAction(event -> action.run());
        return button;
    }

    private static boolean isInsideListView(EventTarget target) {
        if (target instanceof TextInputControl) {
            return false;
        }
        if (target instanceof Node node) {
            for (Node current = node; current != null; current = current.getParent()) {
                if (current instanceof ListView<?>) {
                    return true;
                }
            }
        }
        return false;
    }
}
