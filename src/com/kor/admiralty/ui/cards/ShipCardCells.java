/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FxThread;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Static persistent pooled {@link ListCell} factories for Always-Dark STO Ship
 * cards across GameData Ships, Roster cards, per-Admiral and GameData Starship
 * Traits, and Ship Usage rows (ADR-0004, ADR-0009).
 */
public final class ShipCardCells {

    private static final double TRAIT_CELL_MIN_WIDTH = 200.0;
    private static final double TRAIT_CELL_VIEWPORT_INSET = 28.0;

    private ShipCardCells() {
    }

    /**
     * Returns a pooled cell factory rendering canonical GameData {@link Ship}
     * entries with offline {@code LOCAL_SPECIFIC} Ship Artwork (showing locally
     * available icons without initiating network requests, falling back to generic).
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @return cell factory for reusable Ship selection lists
     * @throws NullPointerException if {@code artwork} is null
     */
    public static Callback<ListView<Ship>, ListCell<Ship>> ships(ShipArtwork artwork) {
        Objects.requireNonNull(artwork, "artwork");
        return listView -> new ShipCardListCell(artwork, ShipArtwork.Presentation.LOCAL_SPECIFIC);
    }

    /**
     * Returns a pooled cell factory rendering One-Time candidate {@link Ship}
     * entries with strictly offline {@code GENERIC} Ship Artwork.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @return cell factory for One-Time Ship selection lists
     * @throws NullPointerException if {@code artwork} is null
     */
    public static Callback<ListView<Ship>, ListCell<Ship>> oneTimeShips(ShipArtwork artwork) {
        Objects.requireNonNull(artwork, "artwork");
        return listView -> new ShipCardListCell(artwork, ShipArtwork.Presentation.GENERIC);
    }

    /**
     * Returns a pooled cell factory rendering {@link RosterCard} entries using
     * {@code SPECIFIC} artwork for reusable cards and offline {@code GENERIC}
     * artwork with {@code "(1x) "} name prefix for One-Time cards.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @return cell factory for Roster card lists
     * @throws NullPointerException if {@code artwork} is null
     */
    public static Callback<ListView<RosterCard>, ListCell<RosterCard>> rosterCards(ShipArtwork artwork) {
        Objects.requireNonNull(artwork, "artwork");
        return listView -> new RosterCardListCell(artwork);
    }

    /**
     * Returns a pooled cell factory rendering per-Admiral Starship Trait cards
     * with {@code SPECIFIC} Ship Artwork for reusable cards and cached CommonMark
     * {@link StarshipTraitTextFlow} rendering.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @return cell factory for per-Admiral Starship Trait lists
     * @throws NullPointerException if {@code artwork} is null
     */
    public static Callback<ListView<RosterCard>, ListCell<RosterCard>> rosterStarshipTraits(ShipArtwork artwork) {
        Objects.requireNonNull(artwork, "artwork");
        return listView -> new RosterTraitListCell(artwork, listView);
    }

    /**
     * Returns a pooled cell factory rendering GameData Starship Trait cards
     * with offline {@code LOCAL_SPECIFIC} Ship Artwork (showing locally available
     * icons without initiating network requests) and cached CommonMark
     * {@link StarshipTraitTextFlow} rendering.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @return cell factory for GameData Starship Trait lists
     * @throws NullPointerException if {@code artwork} is null
     */
    public static Callback<ListView<Ship>, ListCell<Ship>> gameDataStarshipTraits(ShipArtwork artwork) {
        Objects.requireNonNull(artwork, "artwork");
        return listView -> new GameDataTraitListCell(artwork, listView);
    }

    /**
     * Returns a pooled cell factory rendering {@link ShipUsageRow} entries with
     * {@code SPECIFIC} artwork for reusable Roster Ships, offline {@code GENERIC}
     * artwork otherwise, and right-aligned deployment count and ownership caption.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @return cell factory for Ship Usage lists
     * @throws NullPointerException if {@code artwork} is null
     */
    public static Callback<ListView<ShipUsageRow>, ListCell<ShipUsageRow>> shipUsage(ShipArtwork artwork) {
        Objects.requireNonNull(artwork, "artwork");
        return listView -> new ShipUsageListCell(artwork);
    }

    private abstract static class AbstractShipCardCell<T, C extends Node> extends ListCell<T> {

        protected final C card;

        private AbstractShipCardCell(String fxAction, Supplier<C> cardFactory) {
            FxThread.requireApplicationThread(fxAction);
            this.card = cardFactory.get();
        }

        @Override
        protected final void updateItem(T item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            if (empty || item == null) {
                clearCard();
                setGraphic(null);
                return;
            }
            populateCard(item);
            applyCardSelected(isSelected());
            setGraphic(card);
        }

        @Override
        public final void updateSelected(boolean selected) {
            super.updateSelected(selected);
            if (!isEmpty() && getItem() != null) {
                applyCardSelected(selected);
            }
        }

        protected abstract void populateCard(T item);

        protected abstract void clearCard();

        protected abstract void applyCardSelected(boolean selected);
    }

    private abstract static class AbstractStandardCardCell<T> extends AbstractShipCardCell<T, ShipCardView> {

        private AbstractStandardCardCell(String fxAction, ShipArtwork artwork) {
            super(fxAction, () -> new ShipCardView(artwork));
        }

        @Override
        protected final void clearCard() {
            card.clear();
        }

        @Override
        protected final void applyCardSelected(boolean selected) {
            card.setCardSelected(selected);
        }
    }

    private abstract static class AbstractTraitCardCell<T> extends AbstractShipCardCell<T, TraitCardContainer> {

        private AbstractTraitCardCell(String fxAction, ShipArtwork artwork, ListView<T> listView) {
            super(fxAction, () -> new TraitCardContainer(artwork, listView));
        }

        @Override
        protected final void clearCard() {
            card.clear();
        }

        @Override
        protected final void applyCardSelected(boolean selected) {
            card.setCardSelected(selected);
        }
    }

    private static final class ShipCardListCell extends AbstractStandardCardCell<Ship> {

        private final ShipArtwork.Presentation presentation;

        private ShipCardListCell(ShipArtwork artwork, ShipArtwork.Presentation presentation) {
            super("create Ship ListCell", artwork);
            this.presentation = Objects.requireNonNull(presentation, "presentation");
        }

        @Override
        protected void populateCard(Ship item) {
            card.display(item, item.getName(), presentation);
        }
    }

    private static final class RosterCardListCell extends AbstractStandardCardCell<RosterCard> {

        private RosterCardListCell(ShipArtwork artwork) {
            super("create RosterCard ListCell", artwork);
        }

        @Override
        protected void populateCard(RosterCard item) {
            card.display(
                    item.getShip(),
                    RosterCardPresentation.displayName(item),
                    RosterCardPresentation.artworkPresentation(item));
        }
    }

    private static final class ShipUsageListCell extends AbstractStandardCardCell<ShipUsageRow> {

        private final Label countLabel;
        private final Label captionLabel;

        private ShipUsageListCell(ShipArtwork artwork) {
            super("create ShipUsageRow ListCell", artwork);

            this.countLabel = new Label("0");
            this.countLabel.getStyleClass().add("aso-usage-count");
            this.captionLabel = new Label("historical");
            this.captionLabel.getStyleClass().add("aso-usage-caption");

            VBox countBox = new VBox(1, countLabel, captionLabel);
            countBox.setAlignment(Pos.CENTER_RIGHT);
            countBox.setMinWidth(74);
            countBox.setPadding(new Insets(0, 4, 0, 8));
            this.card.addTrailingNode(countBox);
        }

        @Override
        protected void populateCard(ShipUsageRow item) {
            Ship ship = item.ship();
            ShipArtwork.Presentation presentation = item.inReusableRoster()
                    ? ShipArtwork.Presentation.SPECIFIC
                    : ShipArtwork.Presentation.GENERIC;
            card.display(ship, ship.getName(), presentation);
            countLabel.setText(String.format(Locale.US, "%,d", item.deploymentCount()));
            captionLabel.setText(item.inReusableRoster() ? "owned" : "historical");
        }
    }

    private static final class TraitCardContainer extends HBox {

        private final ShipArtworkBinding artworkBinding;
        private final Label shipNameLabel;
        private final Label metaLabel;
        private final StarshipTraitTextFlow traitFlow;

        private TraitCardContainer(ShipArtwork artwork, ListView<?> listView) {
            super(12);
            setAlignment(Pos.TOP_LEFT);
            getStyleClass().add("aso-ship-card");

            this.artworkBinding = new ShipArtworkBinding(artwork);
            this.shipNameLabel = new Label();
            this.shipNameLabel.getStyleClass().add("aso-ship-name");
            this.shipNameLabel.setWrapText(false);

            this.metaLabel = new Label();
            this.metaLabel.getStyleClass().add("aso-ship-meta-tag");

            HBox header = new HBox(8, shipNameLabel, metaLabel);
            header.setAlignment(Pos.CENTER_LEFT);

            this.traitFlow = new StarshipTraitTextFlow();

            VBox content = new VBox(5, header, traitFlow);
            content.setMinWidth(0);
            HBox.setHgrow(content, Priority.ALWAYS);

            getChildren().addAll(artworkBinding.frame(), content);

            if (listView != null) {
                var targetWidth = Bindings.max(
                        TRAIT_CELL_MIN_WIDTH,
                        listView.widthProperty().subtract(TRAIT_CELL_VIEWPORT_INSET));
                prefWidthProperty().bind(targetWidth);
                maxWidthProperty().bind(targetWidth);
            }
        }

        private void display(Ship ship, String displayName, ShipArtwork.Presentation presentation) {
            artworkBinding.bind(ship, presentation);
            shipNameLabel.setText(displayName);
            applyRarityStyle(ship.getRarity());
            metaLabel.setText(ship.getTier() + " · "
                    + RosterCardPresentation.factionLabel(ship.getFaction()) + " · "
                    + ship.getRarity());
            traitFlow.setTrait(ship.getTrait());
        }

        private void clear() {
            artworkBinding.clear();
            setCardSelected(false);
        }

        private void setCardSelected(boolean selected) {
            if (selected) {
                if (!getStyleClass().contains("selected")) {
                    getStyleClass().add("selected");
                }
            } else {
                getStyleClass().remove("selected");
            }
        }

        private void applyRarityStyle(Rarity rarity) {
            shipNameLabel.getStyleClass().removeAll(RosterCardPresentation.ALL_RARITY_STYLE_CLASSES);
            shipNameLabel.getStyleClass().add(RosterCardPresentation.rarityStyleClass(rarity));
        }
    }

    private static final class RosterTraitListCell extends AbstractTraitCardCell<RosterCard> {

        private RosterTraitListCell(ShipArtwork artwork, ListView<RosterCard> listView) {
            super("create Roster Starship Trait ListCell", artwork, listView);
        }

        @Override
        protected void populateCard(RosterCard item) {
            card.display(
                    item.getShip(),
                    RosterCardPresentation.displayName(item),
                    RosterCardPresentation.artworkPresentation(item));
        }
    }

    private static final class GameDataTraitListCell extends AbstractTraitCardCell<Ship> {

        private GameDataTraitListCell(ShipArtwork artwork, ListView<Ship> listView) {
            super("create GameData Starship Trait ListCell", artwork, listView);
        }

        @Override
        protected void populateCard(Ship item) {
            card.display(item, item.getName(), ShipArtwork.Presentation.LOCAL_SPECIFIC);
        }
    }
}
