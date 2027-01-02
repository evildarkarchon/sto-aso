/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.Objects;

/**
 * Embedded Always-Dark STO Ship card displaying framed logical 64x64 Ship Artwork,
 * rarity-colored name, ENG/TAC/SCI stat pills, Tier/Faction metadata, and Special
 * Ability text. Reused across {@code AssignmentEditor} slots and pooled list cells
 * without reallocating child nodes (ADR-0004, ADR-0009).
 */
public final class ShipCardView extends HBox {

    private static final String EMPTY_SLOT_TITLE = "Empty Slot";
    private static final String EMPTY_SLOT_HINT = "Click Plan to assign a Ship";
    private static final double STAT_ICON_SIZE = 14.0;

    private final ShipArtworkBinding artworkBinding;
    private final Label nameLabel;
    private final HBox statsRow;
    private final Label engValueLabel;
    private final Label tacValueLabel;
    private final Label sciValueLabel;
    private final Label metaLabel;
    private final Label abilityLabel;

    /**
     * Constructs an Always-Dark STO Ship card initialized in its empty-slot state.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @throws NullPointerException  if {@code artwork} is null
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public ShipCardView(ShipArtwork artwork) {
        super(10);
        FxThread.requireApplicationThread("construct ShipCardView");
        this.artworkBinding = new ShipArtworkBinding(Objects.requireNonNull(artwork, "artwork"));

        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("aso-ship-card");

        VBox details = new VBox(4);
        details.setAlignment(Pos.CENTER_LEFT);
        details.setMinWidth(0);
        HBox.setHgrow(details, Priority.ALWAYS);

        this.nameLabel = new Label();
        this.nameLabel.getStyleClass().add("aso-ship-name");
        this.nameLabel.setWrapText(false);
        this.nameLabel.setMaxWidth(Double.MAX_VALUE);

        this.engValueLabel = createStatValueLabel();
        this.tacValueLabel = createStatValueLabel();
        this.sciValueLabel = createStatValueLabel();

        this.metaLabel = new Label();
        this.metaLabel.getStyleClass().add("aso-ship-meta-tag");

        this.statsRow = new HBox(
                6,
                createStatPill("eng", engValueLabel),
                createStatPill("tac", tacValueLabel),
                createStatPill("sci", sciValueLabel),
                metaLabel);
        this.statsRow.setAlignment(Pos.CENTER_LEFT);

        this.abilityLabel = new Label();
        this.abilityLabel.getStyleClass().add("aso-ship-ability");
        this.abilityLabel.setWrapText(false);
        this.abilityLabel.setMaxWidth(Double.MAX_VALUE);

        details.getChildren().addAll(nameLabel, statsRow, abilityLabel);
        getChildren().addAll(artworkBinding.frame(), details);

        applyEmptyState();
    }

    /**
     * Displays one immutable {@link RosterCard} using reusable {@code SPECIFIC}
     * artwork or One-Time {@code GENERIC} artwork with the {@code "(1x) "} prefix,
     * or restores the empty-slot placeholder when {@code card} is {@code null}.
     *
     * @param card Roster card to present, or {@code null} for an empty slot
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void setRosterCard(RosterCard card) {
        FxThread.requireApplicationThread("update ShipCardView");
        if (card == null) {
            applyEmptyState();
            return;
        }
        display(
                card.getShip(),
                RosterCardPresentation.displayName(card),
                RosterCardPresentation.artworkPresentation(card));
    }

    /**
     * Displays one canonical GameData {@link Ship} with offline {@code LOCAL_SPECIFIC}
     * Ship Artwork (using locally available icons without network requests), or
     * restores the empty-slot placeholder when {@code ship} is {@code null}.
     *
     * @param ship canonical Ship to present, or {@code null} for an empty slot
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void setShip(Ship ship) {
        FxThread.requireApplicationThread("update ShipCardView");
        if (ship == null) {
            applyEmptyState();
            return;
        }
        display(ship, ship.getName(), ShipArtwork.Presentation.LOCAL_SPECIFIC);
    }

    /**
     * Clears this card back to its empty-slot placeholder, unbinding and nulling
     * its {@code ImageView} artwork binding.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void clear() {
        FxThread.requireApplicationThread("clear ShipCardView");
        applyEmptyState();
    }

    /**
     * Releases any live {@link ShipArtwork} property binding held by this card.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void dispose() {
        FxThread.requireApplicationThread("dispose ShipCardView");
        applyEmptyState();
    }

    /**
     * Updates the allocated card nodes in place for a non-null canonical Ship,
     * display name, and explicit artwork presentation.
     */
    void display(Ship ship, String displayName, ShipArtwork.Presentation presentation) {
        Objects.requireNonNull(ship, "ship");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(presentation, "presentation");

        getStyleClass().remove("empty-slot");
        artworkBinding.bind(ship, presentation);
        nameLabel.setText(displayName);
        applyRarityStyle(ship.getRarity());

        engValueLabel.setText(String.valueOf(ship.getEng()));
        tacValueLabel.setText(String.valueOf(ship.getTac()));
        sciValueLabel.setText(String.valueOf(ship.getSci()));
        metaLabel.setText(ship.getTier() + " · " + RosterCardPresentation.factionLabel(ship.getFaction()));
        statsRow.setVisible(true);
        statsRow.setManaged(true);

        abilityLabel.setText(ship.getSpecialAbility().toString());
    }

    /** Toggles the selected card visual highlight without reallocating nodes. */
    void setCardSelected(boolean selected) {
        if (selected) {
            if (!getStyleClass().contains("selected")) {
                getStyleClass().add("selected");
            }
        } else {
            getStyleClass().remove("selected");
        }
    }

    /** Appends an optional trailing region (used by pooled Ship Usage cells). */
    void addTrailingNode(Node trailing) {
        getChildren().add(Objects.requireNonNull(trailing, "trailing"));
    }

    private void applyEmptyState() {
        artworkBinding.clear();
        setCardSelected(false);
        if (!getStyleClass().contains("empty-slot")) {
            getStyleClass().add("empty-slot");
        }
        nameLabel.setText(EMPTY_SLOT_TITLE);
        applyRarityStyle(null);
        statsRow.setVisible(false);
        statsRow.setManaged(false);
        abilityLabel.setText(EMPTY_SLOT_HINT);
    }

    private void applyRarityStyle(Rarity rarity) {
        nameLabel.getStyleClass().removeAll(RosterCardPresentation.ALL_RARITY_STYLE_CLASSES);
        nameLabel.getStyleClass().add(RosterCardPresentation.rarityStyleClass(rarity));
    }

    private static Label createStatValueLabel() {
        Label label = new Label("0");
        label.getStyleClass().add("aso-ship-stat-value");
        return label;
    }

    private static HBox createStatPill(String statName, Label valueLabel) {
        HBox pill = new HBox(4, UiImages.statIcon(statName, STAT_ICON_SIZE), valueLabel);
        pill.setAlignment(Pos.CENTER_LEFT);
        pill.getStyleClass().add("aso-ship-stat-pill");
        return pill;
    }
}
