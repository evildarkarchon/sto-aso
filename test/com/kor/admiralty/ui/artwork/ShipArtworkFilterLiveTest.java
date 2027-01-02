/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies asynchronous live {@link ShipArtwork} updates flow directly into
 * bound {@link ShipFilterView} cells without disturbing filter criteria,
 * projection items, exact-identity selection, or offline generic details artwork.
 */
@FxTest
class ShipArtworkFilterLiveTest {

    @TempDir
    Path directory;

    @Test
    void completionUpdatesBoundFilterCellLiveLeavingProjectionSelectionAndDetailsUntouched() {
        Ship alpha = ship("Alpha", Role.Tac);
        Ship beta = ship("Beta", Role.Eng);
        Ship gamma = ship("Gamma", Role.Eng);
        GameData gameData = GameData.builder().ships(List.of(alpha, beta, gamma)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(alpha, beta, gamma), RosterState.ACTIVE);
        List<RosterCard> cards = admiral.getRoster().getReusableCards();
        RosterCard betaCard = cards.stream().filter(card -> card.getShip() == beta).findFirst().orElseThrow();
        RosterCard gammaCard = cards.stream().filter(card -> card.getShip() == gamma).findFirst().orElseThrow();

        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, gameData, (name, done) -> {
            if (name.equals(beta.getIconName())) {
                completion.set(done);
            } else {
                done.accept(null);
            }
        })) {
            AtomicReference<ReadOnlyObjectProperty<Image>> specificProperty = new AtomicReference<>();
            AtomicReference<ShipFilterView<RosterCard, ShipSortOrder>> rosterView = new AtomicReference<>();
            AtomicReference<ShipFilterView<Ship, ShipSortOrder>> detailsView = new AtomicReference<>();
            AtomicReference<ShipFilterView<Ship, ShipSortOrder>> oneTimeDetailsView = new AtomicReference<>();
            AtomicReference<ListView<RosterCard>> rosterList = new AtomicReference<>();
            AtomicReference<ListView<Ship>> detailList = new AtomicReference<>();
            AtomicReference<Node> detailsNode = new AtomicReference<>();
            AtomicReference<ImageView> betaCellArt = new AtomicReference<>();
            AtomicReference<ImageView> detailsArt = new AtomicReference<>();
            AtomicReference<ImageView> oneTimeDetailsArt = new AtomicReference<>();
            AtomicReference<List<CheckBox>> rosterControls = new AtomicReference<>();
            AtomicReference<List<Boolean>> initialCriteria = new AtomicReference<>();
            AtomicInteger rosterListEvents = new AtomicInteger();
            AtomicInteger detailListEvents = new AtomicInteger();
            AtomicInteger fallbackCenterPixel = new AtomicInteger();

            FxToolkitExtension.fxRunAndWait(() -> {
                specificProperty.set(artwork.forShip(beta, ShipArtwork.Presentation.SPECIFIC));
                fallbackCenterPixel.set(specificProperty.get().get().getPixelReader().getArgb(32, 32));

                ShipFilterViews views = new ShipFilterViews(artwork);
                rosterView.set(views.rosterCardSelection(cards));
                detailsView.set(views.reusableShipSelection(
                        PlayerFaction.Federation, List.of(gamma, alpha, beta)));
                oneTimeDetailsView.set(views.oneTimeShipSelection(
                        PlayerFaction.Federation, List.of(gamma, alpha, beta)));

                FxTestNodes.mountInScene(rosterView.get(), 480, 360);
                FxTestNodes.mountInScene(detailsView.get(), 880, 620);
                FxTestNodes.mountInScene(oneTimeDetailsView.get(), 880, 620);

                rosterList.set(listView(rosterView.get()));
                detailList.set(listView(detailsView.get()));
                ListView<Ship> oneTimeList = listView(oneTimeDetailsView.get());
                detailsNode.set(detailsView.get().getRight());
                assertNotNull(detailsNode.get(), "reusableShipSelection must mount ShipDetailsView on right");

                rosterControls.set(FxTestNodes.descendants(rosterView.get(), CheckBox.class));
                rosterControls.get().stream()
                        .filter(cb -> "Tactical".equals(cb.getText()))
                        .findFirst()
                        .orElseThrow()
                        .fire();
                initialCriteria.set(rosterControls.get().stream().map(CheckBox::isSelected).toList());

                rosterList.get().getSelectionModel().select(betaCard);
                detailList.get().getSelectionModel().select(beta);
                oneTimeList.getSelectionModel().select(beta);
                rosterView.get().applyCss();
                rosterView.get().layout();
                detailsView.get().applyCss();
                detailsView.get().layout();
                oneTimeDetailsView.get().applyCss();
                oneTimeDetailsView.get().layout();

                assertEquals(List.of(betaCard, gammaCard), rosterView.get().visibleEntries());
                assertSame(betaCard, rosterView.get().selectedEntries().getFirst());
                assertSame(beta, detailsView.get().selectedEntries().getFirst());

                betaCellArt.set(FxTestNodes.shipArtworkView(populatedCell(rosterList.get(), betaCard)));
                detailsArt.set(FxTestNodes.shipArtworkView(detailsNode.get()));
                oneTimeDetailsArt.set(FxTestNodes.shipArtworkView(oneTimeDetailsView.get().getRight()));
                assertSame(specificProperty.get().get(), betaCellArt.get().getImage());
                assertSame(artwork.forShip(beta, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(),
                        detailsArt.get().getImage());
                assertSame(artwork.forShip(beta, ShipArtwork.Presentation.GENERIC).get(),
                        oneTimeDetailsArt.get().getImage());

                rosterList.get().getItems().addListener(
                        (ListChangeListener<RosterCard>) change -> rosterListEvents.incrementAndGet());
                detailList.get().getItems().addListener(
                        (ListChangeListener<Ship>) change -> detailListEvents.incrementAndGet());
            });

            assertNotNull(completion.get(), "Expected scripted acquisition callback for beta");
            completion.get().accept(solid(Color.MAGENTA));
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                int expectedRgb = Color.MAGENTA.getRGB();
                assertEquals(expectedRgb, specificProperty.get().get().getPixelReader().getArgb(32, 32));
                assertEquals(expectedRgb, betaCellArt.get().getImage().getPixelReader().getArgb(32, 32),
                        "Bound ShipFilterView ListCell ImageView must update live in place");
                assertSame(specificProperty.get(), artwork.forShip(beta, ShipArtwork.Presentation.SPECIFIC));

                // Reusable selection LOCAL_SPECIFIC details updates once cached, while One-Time GENERIC stays generic
                assertEquals(expectedRgb, detailsArt.get().getImage().getPixelReader().getArgb(32, 32));
                assertEquals(fallbackCenterPixel.get(),
                        oneTimeDetailsArt.get().getImage().getPixelReader().getArgb(32, 32));

                // Zero projection churn; selection, filter criteria, and layout stay intact
                assertEquals(0, rosterListEvents.get());
                assertEquals(0, detailListEvents.get());
                assertEquals(List.of(betaCard, gammaCard), rosterView.get().visibleEntries());
                assertSame(betaCard, rosterView.get().selectedEntries().getFirst());
                assertSame(beta, detailsView.get().selectedEntries().getFirst());
                assertEquals(rosterControls.get(), FxTestNodes.descendants(rosterView.get(), CheckBox.class));
                assertEquals(initialCriteria.get(), rosterControls.get().stream().map(CheckBox::isSelected).toList());
                assertSame(detailsNode.get(), detailsView.get().getRight());
            });
        }
    }

    private static Ship ship(String name, Role role) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier1,
                Rarity.Common,
                role,
                name,
                0,
                0,
                0,
                SpecialAbility.none(),
                StarshipTrait.none());
    }

    @SuppressWarnings("unchecked")
    private static <E> ListView<E> listView(Node root) {
        return (ListView<E>) FxTestNodes.descendants(root, ListView.class).getFirst();
    }

    @SuppressWarnings("unchecked")
    private static <E> ListCell<E> populatedCell(ListView<E> list, E target) {
        return FxTestNodes.descendants(list, ListCell.class).stream()
                .map(cell -> (ListCell<E>) cell)
                .filter(cell -> !cell.isEmpty() && cell.getItem() == target)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing rendered cell for " + target));
    }

    private static BufferedImage solid(Color color) {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, 64, 64);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
