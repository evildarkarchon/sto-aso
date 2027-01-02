/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Objects;

/**
 * Passive per-Admiral {@code Starship Traits} workspace view presenting
 * trait-bearing reusable Roster cards with {@code SPECIFIC} Ship Artwork,
 * cached CommonMark {@code StarshipTraitTextFlow}, collapsible Ship Filter,
 * and live filtered count pill (#117, ADR-0009).
 */
final class StarshipTraitsView extends VBox {

    private static final String HEADING = "Unlockable Starship Traits";

    private final ShipFilterView<RosterCard, ShipSortOrder> traitsView;
    private final Label countBadge;
    private RosterView rosterView;

    StarshipTraitsView(ShipArtwork shipArtwork) {
        super(10);
        FxThread.requireApplicationThread("construct StarshipTraitsView");
        Objects.requireNonNull(shipArtwork, "shipArtwork");

        getStyleClass().add("aso-card-panel");

        Label title = new Label(HEADING);
        title.getStyleClass().add("aso-pane-title");

        this.countBadge = new Label("0 traits");
        this.countBadge.getStyleClass().add("aso-count-badge");

        HBox header = new HBox(8, title, countBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        this.traitsView = new ShipFilterViews(shipArtwork).rosterStarshipTraits(List.of());
        VBox.setVgrow(this.traitsView, Priority.ALWAYS);

        this.traitsView.visibleCountProperty().addListener((obs, oldV, newV) -> refreshCountBadge());
        this.traitsView.totalCountProperty().addListener((obs, oldV, newV) -> refreshCountBadge());

        getChildren().addAll(header, traitsView);
    }

    void render(AdmiralWorkspaceView view) {
        FxThread.requireApplicationThread("project Starship Trait state");
        Objects.requireNonNull(view, "view");
        RosterView previousRoster = rosterView;
        RosterView nextRoster = view.roster();
        if (nextRoster == previousRoster) {
            return;
        }
        rosterView = nextRoster;
        List<RosterCard> reusableCards = nextRoster.getReusableCards();
        if (previousRoster == null || !reusableCards.equals(previousRoster.getReusableCards())) {
            traitsView.present(reusableCards);
        }
        refreshCountBadge();
    }

    void dispose() {
        FxThread.requireApplicationThread("dispose StarshipTraitsView");
        traitsView.dispose();
    }

    private void refreshCountBadge() {
        countBadge.setText(traitsView.formatCount("traits"));
    }
}
