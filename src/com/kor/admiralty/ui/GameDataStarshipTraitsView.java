/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.Objects;

/**
 * Lazy-retained top-level {@code GameData Starship Traits} reference view
 * rendering trait-bearing GameData Ships with offline {@code LOCAL_SPECIFIC}
 * Ship Artwork (showing locally available icons without network requests),
 * cached CommonMark {@code StarshipTraitTextFlow}, and a collapsible Ship
 * Filter. Accessible even when zero Admirals exist (#117, #127).
 */
final class GameDataStarshipTraitsView extends BorderPane {

    private static final String TITLE = "GameData Starship Traits";
    private static final String SUBTITLE = "Complete Star Trek Online Starship Trait reference from GameData";

    private final ShipFilterView<Ship, ShipSortOrder> traitsView;
    private final Label countBadge = new Label();
    private boolean disposed;

    /**
     * Constructs the GameData Starship Traits reference view on the FX Application Thread.
     *
     * @param gameData    read-only GameData containing reference Ships and Starship Traits
     * @param shipArtwork shared application Ship Artwork lifetime
     * @throws NullPointerException  if any dependency is {@code null}
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    GameDataStarshipTraitsView(GameData gameData, ShipArtwork shipArtwork) {
        FxThread.requireApplicationThread("construct GameDataStarshipTraitsView");
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(shipArtwork, "shipArtwork");

        setPadding(new Insets(14, 16, 16, 16));

        Label titleLabel = new Label(TITLE);
        titleLabel.getStyleClass().add("aso-section-title");

        countBadge.getStyleClass().add("aso-count-badge");

        HBox titleRow = new HBox(10, FluentIcon.BOOK_STAR.node(18), titleLabel, countBadge);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label subtitleLabel = new Label(SUBTITLE);
        subtitleLabel.getStyleClass().add("aso-muted-label");

        VBox header = new VBox(4, titleRow, subtitleLabel);
        setTop(header);
        BorderPane.setMargin(header, new Insets(0, 0, 10, 0));

        this.traitsView = new ShipFilterViews(shipArtwork).gameDataStarshipTraits(gameData.ships());
        this.traitsView.visibleCountProperty().addListener((obs, oldVal, newVal) -> refreshCountBadge());
        this.traitsView.totalCountProperty().addListener((obs, oldVal, newVal) -> refreshCountBadge());
        setCenter(traitsView);

        refreshCountBadge();
    }

    /**
     * Idempotently disposes the embedded Ship Filter view and releases artwork bindings.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    void dispose() {
        FxThread.requireApplicationThread("dispose GameDataStarshipTraitsView");
        if (disposed) {
            return;
        }
        disposed = true;
        traitsView.dispose();
        setDisable(true);
    }

    private void refreshCountBadge() {
        countBadge.setText(traitsView.formatCount("traits"));
    }
}
