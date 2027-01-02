/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies all five {@link ShipCardCells} pooled {@link ListCell} factories,
 * subtree reuse, {@link ShipArtworkBinding} bind/unbind discipline, and
 * {@link StarshipTraitTextFlow} rich-text rendering and rebuild skipping.
 */
@FxTest
class ShipCardCellsTest {

    @TempDir
    Path directory;

    @Test
    void allCellFactoriesRejectNullArtworkAndOffFxCellCreation() {
        assertAll(
                () -> assertThrows(NullPointerException.class, () -> ShipCardCells.ships(null)),
                () -> assertThrows(NullPointerException.class, () -> ShipCardCells.oneTimeShips(null)),
                () -> assertThrows(NullPointerException.class, () -> ShipCardCells.rosterCards(null)),
                () -> assertThrows(NullPointerException.class, () -> ShipCardCells.rosterStarshipTraits(null)),
                () -> assertThrows(NullPointerException.class, () -> ShipCardCells.gameDataStarshipTraits(null)),
                () -> assertThrows(NullPointerException.class, () -> ShipCardCells.shipUsage(null)));

        Ship probe = ship("Off-FX Probe", ShipFaction.Federation, Rarity.Common, StarshipTrait.none());
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, List.of(probe))) {
            assertAll(
                    () -> assertThrows(IllegalStateException.class, () -> ShipCardCells.ships(artwork).call(null)),
                    () -> assertThrows(IllegalStateException.class, () -> ShipCardCells.oneTimeShips(artwork).call(null)),
                    () -> assertThrows(IllegalStateException.class, () -> ShipCardCells.rosterCards(artwork).call(null)),
                    () -> assertThrows(IllegalStateException.class, () -> ShipCardCells.rosterStarshipTraits(artwork).call(null)),
                    () -> assertThrows(IllegalStateException.class, () -> ShipCardCells.gameDataStarshipTraits(artwork).call(null)),
                    () -> assertThrows(IllegalStateException.class, () -> ShipCardCells.shipUsage(artwork).call(null)));
        }
    }

    @Test
    void shipAndRosterCardCellsReuseSubtreeSelectArtworkByKindAndUnbindOnEmpty() {
        Ship alpha = ship("Alpha Cruiser", ShipFaction.Federation, Rarity.Epic, StarshipTrait.none());
        Ship beta = ship("Beta Warbird", ShipFaction.Romulan, Rarity.Rare, StarshipTrait.none());
        GameData data = GameData.builder().ships(List.of(alpha, beta)).build();
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(alpha), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(beta, 1);
        RosterCard reusableAlpha = admiral.getRoster().getReusableCards().getFirst();
        RosterCard oneTimeBeta = admiral.getRoster().getOneTimeCards().getFirst();

        List<String> requested = new ArrayList<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, data, (name, done) -> {
            requested.add(name);
            done.accept(null);
        })) {
            FxToolkitExtension.fxRunAndWait(() -> {
                // 1. GameData Ships factory stays offline and reuses one allocated graphic node.
                ListView<Ship> shipList = new ListView<>();
                shipList.setCellFactory(ShipCardCells.ships(artwork));
                shipList.getItems().setAll(alpha, beta);
                FxTestNodes.mountInScene(shipList, 420, 260);

                ListCell<Ship> shipCell = ShipCardCells.ships(artwork).call(shipList);
                shipCell.updateListView(shipList);
                shipCell.updateIndex(0);
                Node firstGraphic = shipCell.getGraphic();
                assertNotNull(firstGraphic);
                ImageView shipArt = FxTestNodes.shipArtworkView(firstGraphic);
                assertEquals(64.0, shipArt.getFitWidth());
                assertEquals(64.0, shipArt.getFitHeight());
                assertSame(artwork.forShip(alpha, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(), shipArt.getImage());
                assertEquals(List.of(), requested, "Ship cells must stay strictly offline");

                // Re-updating with the same Ship must not rebind or reallocate graphic.
                AtomicInteger shipArtChanges = new AtomicInteger();
                shipArt.imageProperty().addListener((obs, oldImg, newImg) -> shipArtChanges.incrementAndGet());
                shipCell.updateIndex(0);
                assertSame(firstGraphic, shipCell.getGraphic());
                assertEquals(0, shipArtChanges.get());

                // Updating to a different Ship reuses the exact same graphic & ImageView in place.
                shipCell.updateIndex(1);
                assertSame(firstGraphic, shipCell.getGraphic());
                assertSame(shipArt, FxTestNodes.shipArtworkView(shipCell.getGraphic()));
                assertSame(artwork.forShip(beta, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(), shipArt.getImage());

                // One-Time Ship selection factory stays strictly GENERIC offline.
                ListCell<Ship> oneTimeShipCell = ShipCardCells.oneTimeShips(artwork).call(shipList);
                oneTimeShipCell.updateListView(shipList);
                oneTimeShipCell.updateIndex(0);
                assertSame(artwork.forShip(alpha, ShipArtwork.Presentation.GENERIC).get(),
                        FxTestNodes.shipArtworkView(oneTimeShipCell.getGraphic()).getImage());
                assertEquals(List.of(), requested, "One-Time Ship cells must stay strictly offline");

                // Selection toggles .selected on the card without reallocating.
                shipCell.updateSelected(true);
                assertTrue(firstGraphic.getStyleClass().contains("selected"));
                shipCell.updateSelected(false);
                assertFalse(firstGraphic.getStyleClass().contains("selected"));

                // Empty index unbinds ImageView, clears image, and removes cell graphic.
                shipCell.updateIndex(99);
                assertNull(shipCell.getGraphic());
                assertFalse(shipArt.imageProperty().isBound());
                assertNull(shipArt.getImage());

                // 2. RosterCards factory uses GENERIC + "(1x) " for One-Time and SPECIFIC for reusable.
                ListView<RosterCard> rosterList = new ListView<>();
                rosterList.setCellFactory(ShipCardCells.rosterCards(artwork));
                rosterList.getItems().setAll(oneTimeBeta);
                FxTestNodes.mountInScene(rosterList, 420, 260);

                ListCell<RosterCard> rosterCell = ShipCardCells.rosterCards(artwork).call(rosterList);
                rosterCell.updateListView(rosterList);
                rosterCell.updateIndex(0);
                Node rosterGraphic = rosterCell.getGraphic();
                ImageView rosterArt = FxTestNodes.shipArtworkView(rosterGraphic);
                assertSame(artwork.forShip(beta, ShipArtwork.Presentation.GENERIC).get(), rosterArt.getImage());
                assertTrue(labelTexts(rosterGraphic).contains("(1x) Beta Warbird"));
                assertEquals(List.of(), requested, "One-Time RosterCard cells must stay offline");

                rosterList.getItems().add(reusableAlpha);
                rosterCell.updateIndex(1);
                assertSame(rosterGraphic, rosterCell.getGraphic());
                assertSame(artwork.forShip(alpha, ShipArtwork.Presentation.SPECIFIC).get(), rosterArt.getImage());
                assertTrue(labelTexts(rosterGraphic).contains("Alpha Cruiser"));
                assertEquals(List.of(alpha.getIconName()), requested);

                rosterCell.updateIndex(-1);
                assertNull(rosterCell.getGraphic());
                assertFalse(rosterArt.imageProperty().isBound());
                assertNull(rosterArt.getImage());
            });
        }
    }

    @Test
    void starshipTraitCellsRenderNestedBulletsOrderedListsCodeSpansAndSkipRebuildsOnSameTrait() {
        StarshipTrait richTrait = new StarshipTrait(
                "Delphic Phasing",
                "Passive",
                """
                ##Applies Phasing:
                Trigger **Partial Delphic Phasing** with *precision* and `Energy Res`:

                 * Outer bullet item
                 * Parent bullet:
                   * Nested child bullet

                1. First ordered step
                2. Second ordered step""");
        StarshipTrait secondTrait = new StarshipTrait(
                "Enhanced Power Condensers",
                "",
                "##Applies Enhanced Power Condensers:\n * Self: +5 Max Power");

        Ship shipOne = ship("Delphic Vessel", ShipFaction.Universal, Rarity.Epic, richTrait);
        Ship shipTwo = ship("Condenser Vessel", ShipFaction.Federation, Rarity.UltraRare, secondTrait);
        GameData data = GameData.builder().ships(List.of(shipOne, shipTwo)).build();
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(shipOne, shipTwo), RosterState.ACTIVE);
        RosterCard cardOne = admiral.getRoster().getReusableCards().stream()
                .filter(card -> card.getShip() == shipOne).findFirst().orElseThrow();
        RosterCard cardTwo = admiral.getRoster().getReusableCards().stream()
                .filter(card -> card.getShip() == shipTwo).findFirst().orElseThrow();

        List<String> requested = new ArrayList<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, data, (name, done) -> {
            requested.add(name);
            done.accept(null);
        })) {
            FxToolkitExtension.fxRunAndWait(() -> {
                // GameData Starship Traits -> LOCAL_SPECIFIC offline artwork
                ListView<Ship> gameDataList = new ListView<>();
                gameDataList.setCellFactory(ShipCardCells.gameDataStarshipTraits(artwork));
                gameDataList.getItems().setAll(shipOne, shipTwo);
                FxTestNodes.mountInScene(gameDataList, 620, 420);

                ListCell<Ship> gdCell = ShipCardCells.gameDataStarshipTraits(artwork).call(gameDataList);
                gdCell.updateListView(gameDataList);
                gdCell.updateIndex(0);
                Node gdGraphic = gdCell.getGraphic();
                assertNotNull(gdGraphic);
                ImageView gdArt = FxTestNodes.shipArtworkView(gdGraphic);
                assertSame(artwork.forShip(shipOne, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(), gdArt.getImage());
                assertEquals(List.of(), requested, "GameData Starship Traits must stay offline");

                String plain = FxTestNodes.textFlowsPlainText(gdGraphic);
                assertAll(
                        () -> assertTrue(plain.contains("Delphic Phasing")),
                        () -> assertTrue(plain.contains("(Passive)")),
                        () -> assertTrue(plain.contains("Applies Phasing:")),
                        () -> assertTrue(plain.contains("Partial Delphic Phasing")),
                        () -> assertTrue(plain.contains("Energy Res")),
                        () -> assertTrue(plain.contains("Outer bullet item")),
                        () -> assertTrue(plain.contains("Nested child bullet")),
                        () -> assertTrue(plain.contains("First ordered step")),
                        () -> assertTrue(plain.contains("Second ordered step")));

                // Verify inline style classes: heading, bold, italic, code
                List<Text> texts = FxTestNodes.descendants(gdGraphic, Text.class);
                assertAll(
                        () -> assertTrue(texts.stream().anyMatch(t ->
                                "Applies Phasing:".equals(t.getText())
                                        && t.getStyleClass().contains("trait-heading"))),
                        () -> assertTrue(texts.stream().anyMatch(t ->
                                "Partial Delphic Phasing".equals(t.getText())
                                        && t.getStyleClass().contains("trait-bold"))),
                        () -> assertTrue(texts.stream().anyMatch(t ->
                                "precision".equals(t.getText())
                                        && t.getStyleClass().contains("trait-italic"))),
                        () -> assertTrue(texts.stream().anyMatch(t ->
                                "Energy Res".equals(t.getText())
                                        && t.getStyleClass().contains("trait-code"))));

                // Verify 2-level nested bullet indentation and numbered ordered markers "1.", "2."
                List<HBox> bulletRows = FxTestNodes.descendants(gdGraphic, HBox.class).stream()
                        .filter(box -> box.getStyleClass().contains("trait-bullet-row"))
                        .toList();
                assertEquals(3, bulletRows.size());
                assertTrue(bulletRows.get(2).getPadding().getLeft() > bulletRows.get(0).getPadding().getLeft(),
                        "Depth-1 nested bullet must indent deeper than depth-0 outer bullet");

                List<String> markerLabels = FxTestNodes.descendants(gdGraphic, Label.class).stream()
                        .filter(label -> label.getStyleClass().contains("trait-bullet-dot"))
                        .map(Label::getText)
                        .toList();
                assertTrue(markerLabels.contains("1."), "Expected numbered ordered marker 1.");
                assertTrue(markerLabels.contains("2."), "Expected numbered ordered marker 2.");

                // Re-updating with the same trait must NOT rebuild TextFlow child blocks.
                List<TextFlow> initialFlows = FxTestNodes.descendants(gdGraphic, TextFlow.class);
                gdCell.updateIndex(0);
                List<TextFlow> sameTraitFlows = FxTestNodes.descendants(gdGraphic, TextFlow.class);
                assertEquals(initialFlows.size(), sameTraitFlows.size());
                for (int i = 0; i < initialFlows.size(); i++) {
                    assertSame(initialFlows.get(i), sameTraitFlows.get(i),
                            "StarshipTraitTextFlow must not rebuild blocks when trait is unchanged");
                }

                // Switching to a different trait rebuilds blocks in place while reusing cell graphic.
                gdCell.updateIndex(1);
                assertSame(gdGraphic, gdCell.getGraphic());
                String secondPlain = FxTestNodes.textFlowsPlainText(gdGraphic);
                assertTrue(secondPlain.contains("Enhanced Power Condensers"));
                assertTrue(secondPlain.contains("Applies Enhanced Power Condensers:"));
                assertFalse(secondPlain.contains("Delphic Phasing"));

                // Empty cell unbinds artwork and hides graphic.
                gdCell.updateSelected(true);
                assertTrue(gdGraphic.getStyleClass().contains("selected"));
                gdCell.updateSelected(false);
                assertFalse(gdGraphic.getStyleClass().contains("selected"));
                gdCell.updateIndex(99);
                assertNull(gdCell.getGraphic());
                assertFalse(gdArt.imageProperty().isBound());
                assertNull(gdArt.getImage());

                // Per-Admiral Roster Starship Traits -> SPECIFIC artwork
                ListView<RosterCard> rosterTraitList = new ListView<>();
                rosterTraitList.setCellFactory(ShipCardCells.rosterStarshipTraits(artwork));
                rosterTraitList.getItems().setAll(cardOne);
                FxTestNodes.mountInScene(rosterTraitList, 620, 420);

                ListCell<RosterCard> rosterTraitCell = ShipCardCells.rosterStarshipTraits(artwork).call(rosterTraitList);
                rosterTraitCell.updateListView(rosterTraitList);
                rosterTraitCell.updateIndex(0);
                ImageView rosterTraitArt = FxTestNodes.shipArtworkView(rosterTraitCell.getGraphic());
                assertSame(artwork.forShip(shipOne, ShipArtwork.Presentation.SPECIFIC).get(), rosterTraitArt.getImage());
                assertEquals(List.of(shipOne.getIconName()), requested);
            });
        }
    }

    @Test
    void shipUsageCellsFormatDeploymentCountsCaptionsAndSelectArtworkFromReusableOwnership() {
        Ship ship = ship("Usage Cruiser", ShipFaction.Klingon, Rarity.VeryRare, StarshipTrait.none());
        ShipUsageRow historical = new ShipUsageRow(ship, 1234, false, false);
        ShipUsageRow oneTimeOnly = new ShipUsageRow(ship, 7, true, false);
        ShipUsageRow owned = new ShipUsageRow(ship, 42, true, true);

        List<String> requested = new ArrayList<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(ship), (name, done) -> {
            requested.add(name);
            done.accept(null);
        })) {
            FxToolkitExtension.fxRunAndWait(() -> {
                ListView<ShipUsageRow> list = new ListView<>();
                list.setCellFactory(ShipCardCells.shipUsage(artwork));
                list.getItems().setAll(historical, oneTimeOnly);
                FxTestNodes.mountInScene(list, 480, 260);

                ListCell<ShipUsageRow> cell = ShipCardCells.shipUsage(artwork).call(list);
                cell.updateListView(list);

                // Historical row -> GENERIC offline + "1,234" + "historical"
                cell.updateIndex(0);
                Node graphic = cell.getGraphic();
                ImageView art = FxTestNodes.shipArtworkView(graphic);
                assertSame(artwork.forShip(ship, ShipArtwork.Presentation.GENERIC).get(), art.getImage());
                assertTrue(labelTexts(graphic).contains("1,234"));
                assertTrue(labelTexts(graphic).contains("historical"));
                assertEquals(List.of(), requested);

                // One-Time only row -> GENERIC offline + "7" + "historical"
                cell.updateIndex(1);
                assertSame(graphic, cell.getGraphic());
                assertSame(artwork.forShip(ship, ShipArtwork.Presentation.GENERIC).get(), art.getImage());
                assertTrue(labelTexts(graphic).contains("7"));
                assertTrue(labelTexts(graphic).contains("historical"));
                assertEquals(List.of(), requested);

                // Owned reusable row -> SPECIFIC + "42" + "owned"
                list.getItems().add(owned);
                cell.updateIndex(2);
                assertSame(graphic, cell.getGraphic());
                assertSame(artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC).get(), art.getImage());
                assertTrue(labelTexts(graphic).contains("42"));
                assertTrue(labelTexts(graphic).contains("owned"));
                assertEquals(List.of(ship.getIconName()), requested);

                // Empty cell unbinds & clears artwork
                cell.updateSelected(true);
                assertTrue(graphic.getStyleClass().contains("selected"));
                cell.updateSelected(false);
                assertFalse(graphic.getStyleClass().contains("selected"));
                cell.updateIndex(99);
                assertNull(cell.getGraphic());
                assertFalse(art.imageProperty().isBound());
                assertNull(art.getImage());
            });
        }
    }

    private static Ship ship(String name, ShipFaction faction, Rarity rarity, StarshipTrait trait) {
        return new Ship(
                faction,
                Tier.Tier6,
                rarity,
                Role.Eng,
                name,
                30,
                40,
                50,
                SpecialAbility.parse("+10 TAC per TacShip"),
                trait);
    }

    private static List<String> labelTexts(Node root) {
        return FxTestNodes.descendants(root, Label.class).stream()
                .map(Label::getText)
                .toList();
    }
}
