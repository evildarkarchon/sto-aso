/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Side-by-Side Ship Card Polarity & Semantic Token Comparison Lab:
 * compares Theme-Adaptive Light Ship cards vs Always-Dark STO Ship cards
 * across all 6 Rarities, SPECIFIC/GENERIC 64x64 artwork, One-Time (2x),
 * Starship Trait CommonMark TextFlow, Ship Usage, and ENG/TAC/SCI/CRIT badges.
 */
package com.kor.admiralty.ui.prototype;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Full-fidelity side-by-side comparison overlay answering Wayfinder #112's
 * Light-mode Ship card polarity question directly inside the live prototype.
 */
public final class CardPolarityComparisonOverlay {

    private CardPolarityComparisonOverlay() {
    }

    public static StackPane create(PrototypeState state) {
        StackPane backdrop = new StackPane();
        backdrop.getStyleClass().add("proto-overlay-backdrop");
        backdrop.setPadding(new Insets(26, 36, 76, 36));
        backdrop.visibleProperty().bind(state.compareCardsOpenProperty());
        backdrop.managedProperty().bind(state.compareCardsOpenProperty());

        VBox dialog = new VBox(12);
        dialog.getStyleClass().add("proto-compare-dialog");
        dialog.setMaxWidth(1220);
        dialog.setMaxHeight(780);

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        VBox titleBox = new VBox(2);
        Label title = new Label("Light-Mode Ship Card Polarity & Semantic Token Lab");
        title.getStyleClass().add("aso-section-title");
        Label subtitle = new Label(
                "Compare Theme-Adaptive Light cards vs. Always-Dark STO cards side-by-side on a Light Fluent #F3F3F3 surface.");
        subtitle.getStyleClass().add("aso-muted-label");
        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button useAdaptiveBtn = new Button("Apply Theme-Adaptive");
        useAdaptiveBtn.getStyleClass().add("aso-subtle-button");
        useAdaptiveBtn.setOnAction(_ -> {
            state.setCardPolarity(PrototypeState.CardPolarity.ADAPTIVE);
            state.setCompareCardsOpen(false);
        });

        Button useDarkBtn = new Button("Apply Always-Dark STO");
        useDarkBtn.getStyleClass().add("aso-accent-button");
        useDarkBtn.setOnAction(_ -> {
            state.setCardPolarity(PrototypeState.CardPolarity.ALWAYS_DARK);
            state.setCompareCardsOpen(false);
        });

        Button closeBtn = new Button("", FluentIcon.DISMISS.node(16));
        closeBtn.getStyleClass().add("aso-icon-button");
        closeBtn.setOnAction(_ -> state.setCompareCardsOpen(false));

        header.getChildren().addAll(titleBox, spacer, useAdaptiveBtn, useDarkBtn, closeBtn);

        HBox columns = new HBox(14);
        columns.setFillHeight(true);
        VBox adaptiveCol = buildComparisonColumn(
                state,
                "Option 1: Theme-Adaptive Light Cards",
                "Elevated #FFFFFF Fluent cards · Contrast-tuned deeper Light rarity text · Framed 64×64 artwork",
                "polarity-preview-adaptive");
        VBox darkCol = buildComparisonColumn(
                state,
                "Option 2: Always-Dark STO Cards",
                "Deep STO #0E1422 cards inside Light chrome · Classic vibrant STO rarity text",
                "polarity-preview-always-dark");
        HBox.setHgrow(adaptiveCol, Priority.ALWAYS);
        HBox.setHgrow(darkCol, Priority.ALWAYS);
        columns.getChildren().addAll(adaptiveCol, darkCol);

        ScrollPane scroll = new ScrollPane(columns);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        dialog.getChildren().addAll(header, scroll);
        backdrop.getChildren().add(dialog);

        backdrop.setOnMouseClicked(event -> {
            if (event.getTarget() == backdrop) {
                state.setCompareCardsOpen(false);
            }
        });
        return backdrop;
    }

    private static VBox buildComparisonColumn(
            PrototypeState state,
            String headingText,
            String subText,
            String polarityScopeClass) {
        VBox col = new VBox(8);
        col.getStyleClass().addAll("proto-compare-column-light", polarityScopeClass);

        Label heading = new Label(headingText);
        heading.getStyleClass().add("proto-compare-heading-light");
        Label sub = new Label(subText);
        sub.getStyleClass().add("proto-compare-sub-light");
        sub.setWrapText(true);
        col.getChildren().addAll(heading, sub);

        List<Ship> showcase = state.rarityShowcaseShips();
        for (int i = 0; i < showcase.size(); i++) {
            Ship ship = showcase.get(i);
            boolean selected = (i == 3); // Highlight Very Rare row to inspect selected border/fill contrast.
            String label = ship.getName() + " [" + ship.getRarity() + "]";
            col.getChildren().add(PrototypeCards.shipCard(
                    ship, label, state.artwork(), ShipArtwork.Presentation.SPECIFIC, selected, false));
        }

        if (!showcase.isEmpty()) {
            Ship sample = showcase.getLast();
            col.getChildren().add(PrototypeCards.shipCard(
                    sample,
                    "(2x) " + sample.getName() + " [One-Time · GENERIC]",
                    state.artwork(),
                    ShipArtwork.Presentation.GENERIC,
                    false,
                    false));
            col.getChildren().add(PrototypeCards.usageCard(
                    new ShipUsageRow(sample, 42, true, true),
                    state.artwork(),
                    false));
        }

        // Real Starship Trait card featuring legacy ##Applies... heading normalization.
        state.gameData().ships().stream()
                .filter(s -> s.hasTrait() && "Enhanced Power Condensers".equalsIgnoreCase(s.getTrait().name()))
                .findFirst()
                .ifPresent(s -> col.getChildren().add(
                        PrototypeCards.traitCard(s, state.artwork(), ShipArtwork.Presentation.SPECIFIC, false)));

        HBox badges = new HBox(8,
                PrototypeCards.statBadge("ENG", 85, 60),
                PrototypeCards.statBadge("TAC", 42, 70),
                PrototypeCards.statBadge("SCI", 55, 55),
                PrototypeCards.statBadge("CRIT", 35, 50));
        badges.setPadding(new Insets(4, 0, 0, 0));
        col.getChildren().add(badges);

        return col;
    }
}
