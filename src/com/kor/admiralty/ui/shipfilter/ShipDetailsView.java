/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Objects;

import static com.kor.admiralty.ui.resources.Strings.Empty;
import static com.kor.admiralty.ui.resources.Strings.ShipDetails.*;

/**
 * Displays reference facts and offline 64x64 Ship Artwork ({@code LOCAL_SPECIFIC}
 * for reusable selection or {@code GENERIC} for One-Time selection) for the
 * selected Ship in Add Ship dialogs, including the Ship's Starship Trait name
 * when present. Construction and updates are confined to the JavaFX Application Thread.
 */
final class ShipDetailsView extends VBox {

    private static final double ARTWORK_SIZE = 64.0;
    private static final double ARTWORK_FRAME_SIZE = 70.0;
    private static final double STAT_ICON_SIZE = 14.0;

    private final ShipArtwork artwork;
    private final ShipArtwork.Presentation artworkPresentation;
    private final ImageView artworkView;
    private final Label shipNameLabel;
    private final Label tierValueLabel;
    private final Label rarityValueLabel;
    private final Label engValueLabel;
    private final Label tacValueLabel;
    private final Label sciValueLabel;
    private final Label specialAbilityValueLabel;
    private final Label maintenanceValueLabel;
    private final VBox traitSection;
    private final Label traitValueLabel;
    private Ship boundShip;

    /**
     * Creates a Ship details panel initialized in a clean empty state using
     * offline {@code LOCAL_SPECIFIC} artwork.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @throws NullPointerException  if {@code artwork} is null
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    ShipDetailsView(ShipArtwork artwork) {
        this(artwork, ShipArtwork.Presentation.LOCAL_SPECIFIC);
    }

    /**
     * Creates a Ship details panel initialized in a clean empty state with an
     * explicit offline artwork presentation ({@code LOCAL_SPECIFIC} or {@code GENERIC}).
     *
     * @param artwork             application-owned Ship Artwork lifetime
     * @param artworkPresentation explicit offline presentation mode
     * @throws NullPointerException  if any argument is null
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    ShipDetailsView(ShipArtwork artwork, ShipArtwork.Presentation artworkPresentation) {
        super(12);
        FxThread.requireApplicationThread("construct ShipDetailsView");
        this.artwork = Objects.requireNonNull(artwork, "artwork");
        this.artworkPresentation = Objects.requireNonNull(artworkPresentation, "artworkPresentation");

        getStyleClass().addAll("aso-card-panel", "aso-details-panel");
        setMinWidth(240);
        setPrefWidth(290);

        this.artworkView = new ImageView();
        this.artworkView.setFitWidth(ARTWORK_SIZE);
        this.artworkView.setFitHeight(ARTWORK_SIZE);
        this.artworkView.setPreserveRatio(true);
        this.artworkView.setSmooth(true);

        StackPane artworkFrame = new StackPane(artworkView);
        artworkFrame.getStyleClass().add("aso-artwork-frame");
        artworkFrame.setMinSize(ARTWORK_FRAME_SIZE, ARTWORK_FRAME_SIZE);
        artworkFrame.setPrefSize(ARTWORK_FRAME_SIZE, ARTWORK_FRAME_SIZE);
        artworkFrame.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        this.shipNameLabel = new Label(Empty);
        this.shipNameLabel.getStyleClass().add("aso-pane-title");
        this.shipNameLabel.setWrapText(true);
        this.shipNameLabel.setMinHeight(Region.USE_PREF_SIZE);

        this.tierValueLabel = createValueLabel();
        this.rarityValueLabel = createValueLabel();

        VBox headerMeta = new VBox(
                4,
                shipNameLabel,
                createLabeledField(LabelTier, tierValueLabel),
                createLabeledField(LabelRarity, rarityValueLabel));
        headerMeta.setMinWidth(0);
        HBox.setHgrow(headerMeta, Priority.ALWAYS);

        HBox topRow = new HBox(12, artworkFrame, headerMeta);
        topRow.setAlignment(Pos.TOP_LEFT);

        this.engValueLabel = createValueLabel();
        this.tacValueLabel = createValueLabel();
        this.sciValueLabel = createValueLabel();

        HBox statsRow = new HBox(
                14,
                createStatBox("eng", engValueLabel),
                createStatBox("tac", tacValueLabel),
                createStatBox("sci", sciValueLabel));
        statsRow.setAlignment(Pos.CENTER_LEFT);
        VBox statsSection = new VBox(4, createHeadingLabel(LabelShipStats), statsRow);

        this.specialAbilityValueLabel = createValueLabel();
        VBox abilitySection = createLabeledField(LabelSpecialAbility, specialAbilityValueLabel);

        this.maintenanceValueLabel = createValueLabel();
        VBox maintenanceSection = createLabeledField(LabelMaintenance, maintenanceValueLabel);

        this.traitValueLabel = createValueLabel();
        this.traitSection = createLabeledField(LabelStarshipTrait, traitValueLabel);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        getChildren().addAll(
                topRow,
                statsSection,
                abilitySection,
                maintenanceSection,
                traitSection,
                spacer);

        clearFields();
    }

    /**
     * Displays one canonical Ship's reference facts with this panel's offline
     * Ship Artwork presentation, or clears the details when {@code ship} is {@code null}.
     *
     * @param ship canonical Ship to display, or {@code null} to clear
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    void setShip(Ship ship) {
        FxThread.requireApplicationThread("update ShipDetailsView");
        if (ship == null) {
            clearFields();
            return;
        }
        if (boundShip != ship) {
            artworkView.imageProperty().unbind();
            artworkView.imageProperty().bind(artwork.forShip(ship, artworkPresentation));
            boundShip = ship;
        }
        shipNameLabel.setText(ship.getName());
        tierValueLabel.setText(ship.getTier().toString());
        rarityValueLabel.setText(ship.getRarity().toString());
        engValueLabel.setText(String.valueOf(ship.getEng()));
        tacValueLabel.setText(String.valueOf(ship.getTac()));
        sciValueLabel.setText(String.valueOf(ship.getSci()));
        specialAbilityValueLabel.setText(ship.getSpecialAbility().toString());
        maintenanceValueLabel.setText(ship.getTier().getMaintenanceTime());

        if (ship.hasTrait()) {
            traitValueLabel.setText(ship.getTrait().name());
            traitSection.setVisible(true);
            traitSection.setManaged(true);
        } else {
            traitValueLabel.setText(Empty);
            traitSection.setVisible(false);
            traitSection.setManaged(false);
        }
    }

    /**
     * Releases the live artwork property binding held by this panel.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    void dispose() {
        FxThread.requireApplicationThread("dispose ShipDetailsView");
        clearFields();
    }

    private void clearFields() {
        artworkView.imageProperty().unbind();
        artworkView.setImage(null);
        boundShip = null;
        shipNameLabel.setText(Empty);
        tierValueLabel.setText(Empty);
        rarityValueLabel.setText(Empty);
        engValueLabel.setText("0");
        tacValueLabel.setText("0");
        sciValueLabel.setText("0");
        specialAbilityValueLabel.setText(Empty);
        maintenanceValueLabel.setText(Empty);
        traitValueLabel.setText(Empty);
        traitSection.setVisible(false);
        traitSection.setManaged(false);
    }

    private static Label createHeadingLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("aso-details-heading");
        return label;
    }

    private static Label createValueLabel() {
        Label label = new Label(Empty);
        label.getStyleClass().add("aso-details-value");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    private static VBox createLabeledField(String heading, Label valueLabel) {
        VBox section = new VBox(2, createHeadingLabel(heading), valueLabel);
        section.setMinWidth(0);
        return section;
    }

    private static HBox createStatBox(String statName, Label valueLabel) {
        HBox box = new HBox(4, UiImages.statIcon(statName, STAT_ICON_SIZE), valueLabel);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }
}
