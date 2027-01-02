/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.resources.Strings.ShipDetails.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies {@link ShipDetailsView}'s FX-thread confinement, clean empty initial
 * state, offline 64x64 {@code GENERIC} Ship Artwork binding, canonical Ship
 * reference facts, conditional Starship Trait display, and clean clearing.
 */
@FxTest
class ShipDetailsViewTest {

    @TempDir
    Path directory;

    @Test
    void constructionEnforcesGuardsAndStartsInCleanEmptyState() {
        Ship sample = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "U.S.S. Enterprise-F",
                40,
                35,
                30,
                SpecialAbility.none(),
                StarshipTrait.none());
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, List.of(sample))) {
            assertThrows(IllegalStateException.class, () -> new ShipDetailsView(artwork));

            AtomicReference<ShipDetailsView> viewRef = new AtomicReference<>();
            FxToolkitExtension.fxRunAndWait(() -> {
                assertThrows(NullPointerException.class, () -> new ShipDetailsView(null));

                ShipDetailsView view = new ShipDetailsView(artwork);
                FxTestNodes.mountInScene(view, 320, 480);
                viewRef.set(view);

                List<String> visibleTexts = visibleLabelTexts(view);
                assertAll(
                        () -> assertFalse(visibleTexts.contains("Cruiser")),
                        () -> assertFalse(visibleTexts.contains("Ability")),
                        () -> assertFalse(visibleTexts.contains(Tier.Tier1.toString())),
                        () -> assertFalse(visibleTexts.contains(Rarity.Common.toString())),
                        () -> assertFalse(visibleTexts.contains(Tier.Tier1.getMaintenanceTime())),
                        () -> assertTrue(visibleTexts.contains(LabelTier)),
                        () -> assertTrue(visibleTexts.contains(LabelRarity)),
                        () -> assertTrue(visibleTexts.contains(LabelShipStats)),
                        () -> assertTrue(visibleTexts.contains(LabelSpecialAbility)),
                        () -> assertTrue(visibleTexts.contains(LabelMaintenance)),
                        () -> assertFalse(visibleTexts.contains(LabelStarshipTrait),
                                "Starship Trait section must stay hidden when no Ship is selected"));

                ImageView art = FxTestNodes.shipArtworkView(view);
                assertEquals(64.0, art.getFitWidth());
                assertEquals(64.0, art.getFitHeight());
                assertTrue(art.isPreserveRatio());
                assertTrue(art.isSmooth());
                assertFalse(art.imageProperty().isBound());
                assertNull(art.getImage());

                assertEquals("0", statValue(view, UiImages.engImage()));
                assertEquals("0", statValue(view, UiImages.tacImage()));
                assertEquals("0", statValue(view, UiImages.sciImage()));
            });

            assertAll(
                    () -> assertThrows(IllegalStateException.class, () -> viewRef.get().setShip(sample)),
                    () -> assertThrows(IllegalStateException.class, () -> viewRef.get().setShip(null)),
                    () -> assertThrows(IllegalStateException.class, () -> viewRef.get().dispose()));
        }
    }

    @Test
    void setShipDisplaysCanonicalFactsConditionalStarshipTraitAndOfflineArtworkModes() {
        Ship withoutTrait = new Ship(
                ShipFaction.Romulan,
                Tier.Tier6,
                Rarity.UltraRare,
                Role.Tac,
                "Dhelan Warbird",
                42,
                67,
                19,
                SpecialAbility.parse("+10 ENG per EngShip"),
                StarshipTrait.none());
        Ship withTrait = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Sci,
                "U.S.S. Trailblazer",
                35,
                40,
                61,
                SpecialAbility.parse("+20 SCI per SciShip"),
                new StarshipTrait("Improved Photonic Officer", "Passive", "Boosts cooldowns."));

        AtomicInteger acquisitionRequests = new AtomicInteger();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(
                directory,
                List.of(withoutTrait, withTrait),
                (name, completed) -> {
                    acquisitionRequests.incrementAndGet();
                    completed.accept(null);
                })) {
            FxToolkitExtension.fxRunAndWait(() -> {
                ShipDetailsView view = new ShipDetailsView(artwork);
                FxTestNodes.mountInScene(view, 320, 520);
                ImageView art = FxTestNodes.shipArtworkView(view);

                // Ship without Starship Trait (default LOCAL_SPECIFIC offline)
                view.setShip(withoutTrait);
                List<String> textsNoTrait = visibleLabelTexts(view);
                assertAll(
                        () -> assertTrue(textsNoTrait.contains("Dhelan Warbird")),
                        () -> assertTrue(textsNoTrait.contains("Tier 6")),
                        () -> assertTrue(textsNoTrait.contains("Ultra Rare")),
                        () -> assertTrue(textsNoTrait.contains("+10 ENG per EngShip")),
                        () -> assertTrue(textsNoTrait.contains("18h")),
                        () -> assertFalse(textsNoTrait.contains(LabelStarshipTrait)),
                        () -> assertEquals("42", statValue(view, UiImages.engImage())),
                        () -> assertEquals("67", statValue(view, UiImages.tacImage())),
                        () -> assertEquals("19", statValue(view, UiImages.sciImage())),
                        () -> assertSame(artwork.forShip(withoutTrait, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(),
                                art.getImage()),
                        () -> assertTrue(art.imageProperty().isBound()),
                        () -> assertEquals(0, acquisitionRequests.get(), "ShipDetailsView must stay offline"));

                // Ship with Starship Trait shows the trait heading and trait name
                view.setShip(withTrait);
                List<String> textsWithTrait = visibleLabelTexts(view);
                assertAll(
                        () -> assertTrue(textsWithTrait.contains("U.S.S. Trailblazer")),
                        () -> assertTrue(textsWithTrait.contains(LabelStarshipTrait)),
                        () -> assertTrue(textsWithTrait.contains("Improved Photonic Officer")),
                        () -> assertEquals("35", statValue(view, UiImages.engImage())),
                        () -> assertEquals("40", statValue(view, UiImages.tacImage())),
                        () -> assertEquals("61", statValue(view, UiImages.sciImage())),
                        () -> assertSame(artwork.forShip(withTrait, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(),
                                art.getImage()),
                        () -> assertEquals(0, acquisitionRequests.get()));

                // Explicit GENERIC presentation stays generic even for a bundled Ship
                ShipDetailsView genericView = new ShipDetailsView(artwork, ShipArtwork.Presentation.GENERIC);
                FxTestNodes.mountInScene(genericView, 320, 520);
                genericView.setShip(withoutTrait);
                assertSame(artwork.forShip(withoutTrait, ShipArtwork.Presentation.GENERIC).get(),
                        FxTestNodes.shipArtworkView(genericView).getImage());
                assertEquals(0, acquisitionRequests.get());
                genericView.dispose();

                // Clearing unbinds artwork, nulls image, hides Starship Trait, and resets stats
                view.setShip(null);
                List<String> clearedTexts = visibleLabelTexts(view);
                assertAll(
                        () -> assertFalse(clearedTexts.contains("U.S.S. Trailblazer")),
                        () -> assertFalse(clearedTexts.contains("Improved Photonic Officer")),
                        () -> assertFalse(clearedTexts.contains(LabelStarshipTrait)),
                        () -> assertFalse(clearedTexts.contains("18h")),
                        () -> assertEquals("0", statValue(view, UiImages.engImage())),
                        () -> assertEquals("0", statValue(view, UiImages.tacImage())),
                        () -> assertEquals("0", statValue(view, UiImages.sciImage())),
                        () -> assertFalse(art.imageProperty().isBound()),
                        () -> assertNull(art.getImage()),
                        () -> assertEquals(0, acquisitionRequests.get()));

                // Dispose also unbinds and nulls artwork cleanly
                view.setShip(withTrait);
                assertTrue(art.imageProperty().isBound());
                view.dispose();
                assertFalse(art.imageProperty().isBound());
                assertNull(art.getImage());
            });
        }
    }

    private static List<String> visibleLabelTexts(Node root) {
        return FxTestNodes.descendants(root, Label.class).stream()
                .filter(ShipDetailsViewTest::isEffectivelyVisible)
                .map(Label::getText)
                .filter(Objects::nonNull)
                .filter(text -> !text.isEmpty())
                .toList();
    }

    private static boolean isEffectivelyVisible(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
        }
        return true;
    }

    private static String statValue(Node root, Image statImage) {
        for (HBox box : FxTestNodes.descendants(root, HBox.class)) {
            boolean hasStatIcon = box.getChildren().stream()
                    .filter(ImageView.class::isInstance)
                    .map(ImageView.class::cast)
                    .anyMatch(view -> view.getImage() == statImage);
            if (hasStatIcon) {
                return box.getChildren().stream()
                        .filter(Label.class::isInstance)
                        .map(Label.class::cast)
                        .map(Label::getText)
                        .findFirst()
                        .orElseThrow();
            }
        }
        throw new AssertionError("Missing stat container for icon");
    }
}
