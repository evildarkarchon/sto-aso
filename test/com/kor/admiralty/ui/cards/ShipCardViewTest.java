/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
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
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies {@link ShipCardView}'s Always-Dark STO card presentation, logical
 * 64x64 artwork sizing, FX-thread confinement, and strict bind/unbind discipline.
 */
@FxTest
class ShipCardViewTest {

    @TempDir
    Path directory;

    @Test
    void constructionAndMutationEnforceFxThreadAndStartInCleanEmptySlotState() {
        Ship ship = sampleShip("U.S.S. Enterprise-F", ShipFaction.Federation, Rarity.Epic);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, List.of(ship))) {
            assertThrows(IllegalStateException.class, () -> new ShipCardView(artwork));

            ShipCardView card = FxToolkitExtension.fxCall(() -> {
                assertThrows(NullPointerException.class, () -> new ShipCardView(null));
                ShipCardView created = new ShipCardView(artwork);
                FxTestNodes.mountInScene(created, 360, 110);

                assertTrue(created.getStyleClass().contains("aso-ship-card"));
                assertTrue(created.getStyleClass().contains("empty-slot"));

                ImageView art = FxTestNodes.shipArtworkView(created);
                assertEquals(64.0, art.getFitWidth(), "ShipCardView must always use logical 64x64 art");
                assertEquals(64.0, art.getFitHeight(), "ShipCardView must always use logical 64x64 art");
                assertTrue(art.isPreserveRatio());
                assertTrue(art.isSmooth());
                assertFalse(art.imageProperty().isBound());
                assertNull(art.getImage());
                return created;
            });

            assertAll(
                    () -> assertThrows(IllegalStateException.class, () -> card.setShip(ship)),
                    () -> assertThrows(IllegalStateException.class, () -> card.setRosterCard(null)),
                    () -> assertThrows(IllegalStateException.class, card::clear),
                    () -> assertThrows(IllegalStateException.class, card::dispose));
        }
    }

    @Test
    void selectsPresentationAndDisplayNameFromShipAndRosterCardKinds() {
        Ship ship = sampleShip("Jem'Hadar Vanguard Dreadnought", ShipFaction.JemHadar, Rarity.UltraRare);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(ship), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(ship, 1);
        RosterCard reusable = admiral.getRoster().getReusableCards().getFirst();
        RosterCard oneTime = admiral.getRoster().getOneTimeCards().getFirst();

        List<String> requestedSources = new ArrayList<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, data, (name, done) -> {
            requestedSources.add(name);
            done.accept(null);
        })) {
            FxToolkitExtension.fxRunAndWait(() -> {
                ShipCardView card = new ShipCardView(artwork);
                FxTestNodes.mountInScene(card, 380, 110);
                ImageView art = FxTestNodes.shipArtworkView(card);

                // Plain Ship -> LOCAL_SPECIFIC offline
                card.setShip(ship);
                assertFalse(card.getStyleClass().contains("empty-slot"));
                assertSame(artwork.forShip(ship, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(), art.getImage());
                assertTrue(art.imageProperty().isBound());
                assertEquals(List.of(), requestedSources, "Plain Ship card must stay offline");
                List<String> shipTexts = labelTexts(card);
                assertTrue(shipTexts.contains("Jem'Hadar Vanguard Dreadnought"));
                assertTrue(shipTexts.contains("42"));
                assertTrue(shipTexts.contains("67"));
                assertTrue(shipTexts.contains("19"));
                assertTrue(shipTexts.contains("+10 ENG per EngShip"));
                assertTrue(shipTexts.stream().anyMatch(text -> text.contains("Jem'Hadar")),
                        "ShipFaction.JemHadar must display as Jem'Hadar");
                assertTrue(FxTestNodes.descendants(card, Label.class).stream()
                        .anyMatch(label -> label.getStyleClass().contains("rarity-ultrarare")));

                // One-Time RosterCard -> GENERIC offline + "(1x) " prefix
                card.setRosterCard(oneTime);
                assertSame(artwork.forShip(ship, ShipArtwork.Presentation.GENERIC).get(), art.getImage());
                assertEquals(List.of(), requestedSources, "One-Time RosterCard must stay offline");
                assertTrue(labelTexts(card).contains("(1x) Jem'Hadar Vanguard Dreadnought"));

                // Reusable RosterCard -> SPECIFIC + canonical name
                card.setRosterCard(reusable);
                assertSame(artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC).get(), art.getImage());
                assertEquals(List.of(ship.getIconName()), requestedSources);
                assertTrue(labelTexts(card).contains("Jem'Hadar Vanguard Dreadnought"));
                assertFalse(labelTexts(card).contains("(1x) Jem'Hadar Vanguard Dreadnought"));

                // Clearing and disposing unbind and null out the image cleanly
                card.clear();
                assertTrue(card.getStyleClass().contains("empty-slot"));
                assertFalse(art.imageProperty().isBound());
                assertNull(art.getImage());

                card.setRosterCard(reusable);
                assertTrue(art.imageProperty().isBound());
                card.dispose();
                assertFalse(art.imageProperty().isBound());
                assertNull(art.getImage());
                assertTrue(card.getStyleClass().contains("empty-slot"));
            });
        }
    }

    @Test
    void skipsRedundantRebindingAndReceivesLiveArtworkUpdatesInPlace() {
        Ship ship = sampleShip("Live Card Probe", ShipFaction.Federation, Rarity.Epic);
        GameData data = GameData.builder().ships(List.of(ship)).build();
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(ship), RosterState.ACTIVE);
        RosterCard reusable = admiral.getRoster().getReusableCards().getFirst();
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();

        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, data, (name, done) -> completion.set(done))) {
            AtomicReference<ImageView> artRef = new AtomicReference<>();
            AtomicInteger imageChanges = new AtomicInteger();

            FxToolkitExtension.fxRunAndWait(() -> {
                ShipCardView card = new ShipCardView(artwork);
                FxTestNodes.mountInScene(card, 380, 110);
                ImageView art = FxTestNodes.shipArtworkView(card);
                artRef.set(art);

                card.setRosterCard(reusable);
                ReadOnlyObjectProperty<Image> expected = artwork.forShip(ship, ShipArtwork.Presentation.SPECIFIC);
                assertSame(expected.get(), art.getImage());

                art.imageProperty().addListener((obs, oldImg, newImg) -> imageChanges.incrementAndGet());
                // Repeating the identical (Ship, Presentation) must not unbind/rebind or fire spurious changes.
                card.setRosterCard(reusable);
                assertEquals(0, imageChanges.get());
                assertTrue(art.imageProperty().isBound());
            });

            assertNotNull(completion.get());
            completion.get().accept(solid(Color.MAGENTA));
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                assertEquals(1, imageChanges.get());
                assertEquals(Color.MAGENTA.getRGB(), artRef.get().getImage().getPixelReader().getArgb(32, 32));
            });
        }
    }

    private static Ship sampleShip(String name, ShipFaction faction, Rarity rarity) {
        return new Ship(
                faction,
                Tier.Tier6,
                rarity,
                Role.Tac,
                name,
                42,
                67,
                19,
                SpecialAbility.parse("+10 ENG per EngShip"),
                StarshipTrait.none());
    }

    private static List<String> labelTexts(ShipCardView card) {
        return FxTestNodes.descendants(card, Label.class).stream()
                .map(Label::getText)
                .toList();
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
