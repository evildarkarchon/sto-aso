/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;

/**
 * Passive {@code One-Time Ships} workspace view displaying one row per One-Time
 * copy with {@code "(1x) "} labels, offline {@code GENERIC} artwork, live count
 * pill, and Add ({@code +1}) / Remove ({@code -1}) actions (#117, ADR-0009).
 */
final class OneTimeShipView extends VBox {

    private final GameData gameData;
    private final AdmiralWorkspaceDialogs dialogs;
    private final AdmiralWorkspaceActions actions;
    private final ShipFilterView<RosterCard, ShipSortOrder> oneTimeView;
    private final Label countBadge;
    private final Button removeButton;

    private PlayerFaction faction = PlayerFaction.Federation;
    private RosterView rosterView;

    OneTimeShipView(
            GameData gameData,
            ShipArtwork shipArtwork,
            AdmiralWorkspaceDialogs dialogs,
            AdmiralWorkspaceActions actions) {
        super(10);
        FxThread.requireApplicationThread("construct OneTimeShipView");
        this.gameData = Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.dialogs = Objects.requireNonNull(dialogs, "dialogs");
        this.actions = Objects.requireNonNull(actions, "actions");

        getStyleClass().add("aso-card-panel");

        Label title = new Label(LabelOneTimeShips);
        title.getStyleClass().add("aso-pane-title");

        this.countBadge = new Label("0 ships");
        this.countBadge.getStyleClass().add("aso-count-badge");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button addButton = new Button(LabelAddOneTimeShip, FluentIcon.ADD.node(14));
        addButton.getStyleClass().add("aso-accent-button");
        addButton.setMinWidth(Region.USE_PREF_SIZE);
        addButton.setTooltip(new Tooltip(DescAddOneTimeShips));
        addButton.setOnAction(event -> handleAddOneTimeShips());

        this.removeButton = new Button(LabelRemoveOneTimeShip, FluentIcon.DELETE.node(14));
        this.removeButton.getStyleClass().add("aso-subtle-button");
        this.removeButton.setMinWidth(Region.USE_PREF_SIZE);
        this.removeButton.setTooltip(new Tooltip(DescRemoveOneTimeShips));
        this.removeButton.setDisable(true);
        this.removeButton.setOnAction(event -> handleRemoveOneTimeShips());

        HBox header = new HBox(8, title, countBadge, spacer, addButton, removeButton);
        header.setAlignment(Pos.CENTER_LEFT);

        this.oneTimeView = new ShipFilterViews(shipArtwork).oneTimeRoster(List.of());
        VBox.setVgrow(this.oneTimeView, Priority.ALWAYS);

        this.oneTimeView.visibleCountProperty().addListener((obs, oldV, newV) -> refreshCountBadge());
        this.oneTimeView.totalCountProperty().addListener((obs, oldV, newV) -> refreshCountBadge());

        getChildren().addAll(header, oneTimeView);
    }

    void render(AdmiralWorkspaceView view) {
        FxThread.requireApplicationThread("project One-Time Ship state");
        Objects.requireNonNull(view, "view");
        faction = view.faction();
        RosterView previousRoster = rosterView;
        RosterView nextRoster = view.roster();
        if (nextRoster == previousRoster) {
            return;
        }
        rosterView = nextRoster;
        List<RosterCard> cards = nextRoster.getOneTimeCards();
        if (previousRoster == null || !cards.equals(previousRoster.getOneTimeCards())) {
            oneTimeView.present(cards);
        }
        removeButton.setDisable(cards.isEmpty());
        refreshCountBadge();
    }

    void dispose() {
        FxThread.requireApplicationThread("dispose OneTimeShipView");
        oneTimeView.dispose();
    }

    private void refreshCountBadge() {
        countBadge.setText(oneTimeView.formatCount("ships"));
    }

    private void handleAddOneTimeShips() {
        List<Ship> ships = dialogs.chooseOneTimeShips(ownerWindow(), faction, gameData.ships());
        if (!ships.isEmpty()) {
            actions.adjustOneTimeShipQuantities(ships, 1);
        }
    }

    private void handleRemoveOneTimeShips() {
        if (rosterView == null || rosterView.getOneTimeCards().isEmpty()) {
            return;
        }
        List<RosterCard> selected = dialogs.chooseRosterCards(
                ownerWindow(),
                oneTimeShipTypes(rosterView),
                TitleRemoveOneTimeShips);
        if (!selected.isEmpty()) {
            actions.adjustOneTimeShipQuantities(
                    selected.stream().map(RosterCard::getShip).toList(),
                    -1);
        }
    }

    private Window ownerWindow() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private static List<RosterCard> oneTimeShipTypes(RosterView roster) {
        Set<String> includedNames = new HashSet<>();
        List<RosterCard> types = new ArrayList<>();
        for (RosterCard card : roster.getOneTimeCards()) {
            if (includedNames.add(card.getShip().getName())) {
                types.add(card);
            }
        }
        return types;
    }
}
