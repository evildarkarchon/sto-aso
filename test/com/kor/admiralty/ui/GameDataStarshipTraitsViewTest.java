/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TitledPane;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for {@link GameDataStarshipTraitsView}: works with zero
 * Admirals, renders offline {@code LOCAL_SPECIFIC} Ship Artwork (locally
 * available icons without network requests) + CommonMark
 * {@code StarshipTraitTextFlow}, provides collapsible Ship Filter with live
 * filtered count pill, enforces FX-thread confinement, and disposes cleanly
 * (#117, #127).
 */
@FxTest
class GameDataStarshipTraitsViewTest {

    @TempDir
    Path scratch;

    @Test
    void constructionAndDisposeRequireFxApplicationThread() {
        GameData data = sampleGameData();
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(scratch.resolve("fx-thread"), data, List.of())) {
            assertThrows(IllegalStateException.class, () -> new GameDataStarshipTraitsView(data, artwork));

            GameDataStarshipTraitsView view = FxToolkitExtension.fxCall(
                    () -> new GameDataStarshipTraitsView(data, artwork));
            try {
                assertThrows(IllegalStateException.class, view::dispose);
            } finally {
                FxToolkitExtension.fxRunAndWait(view::dispose);
            }
        }
    }

    @Test
    void rendersGameDataTraitsWithLocalSpecificArtworkRichTextAndLiveCollapsibleFilter() {
        GameData data = sampleGameData();
        Ship cruiser = data.ship("Cruiser");
        Ship warbird = data.ship("Dhelan Warbird");

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                scratch.resolve("artwork"), data, List.of(cruiser, warbird))) {
            FxToolkitExtension.fxRunAndWait(() -> {
                GameDataStarshipTraitsView view = new GameDataStarshipTraitsView(data, artwork);
                try {
                    FxTestNodes.mountInScene(view, 1000, 680);

                    // Only the 2 trait-bearing ships appear (the traitless escort is excluded)
                    @SuppressWarnings("unchecked")
                    ListView<Ship> listView = FxTestNodes.descendants(view, ListView.class).getFirst();
                    assertEquals(2, listView.getItems().size());

                    Label countBadge = FxTestNodes.descendants(view, Label.class).stream()
                            .filter(l -> l.getStyleClass().contains("aso-count-badge"))
                            .findFirst()
                            .orElseThrow();
                    assertEquals("2 traits", countBadge.getText());

                    Label subtitleLabel = FxTestNodes.descendants(view, Label.class).stream()
                            .filter(l -> l.getStyleClass().contains("aso-muted-label"))
                            .findFirst()
                            .orElseThrow();
                    assertAll(
                            () -> assertEquals(
                                    "Complete Star Trek Online Starship Trait reference from GameData",
                                    subtitleLabel.getText()),
                            () -> assertFalse(subtitleLabel.getText().toLowerCase(java.util.Locale.ROOT).contains("catalog"),
                                    "Subtitle must follow GLOSSARY.md and avoid synonym 'catalog'/'catalogue'"));

                    // Collapsible Ship Filter starts collapsed
                    TitledPane filterPane = FxTestNodes.descendants(view, TitledPane.class).getFirst();
                    assertFalse(filterPane.isExpanded());

                    // Every visible cell uses offline LOCAL_SPECIFIC artwork (showing bundled/local
                    // icons without network requests) and renders normalized ATX heading + trait text
                    Image cruiserLocalSpecific = artwork.forShip(cruiser, ShipArtwork.Presentation.LOCAL_SPECIFIC).get();
                    Image warbirdLocalSpecific = artwork.forShip(warbird, ShipArtwork.Presentation.LOCAL_SPECIFIC).get();
                    List<ListCell<?>> populatedCells = new java.util.ArrayList<>();
                    for (ListCell<?> cell : FxTestNodes.descendants(listView, ListCell.class)) {
                        if (!cell.isEmpty() && cell.getItem() != null) {
                            populatedCells.add(cell);
                        }
                    }
                    assertEquals(2, populatedCells.size());
                    for (ListCell<?> cell : populatedCells) {
                        Ship cellShip = (Ship) cell.getItem();
                        Image expectedArtwork = cellShip == cruiser ? cruiserLocalSpecific : warbirdLocalSpecific;
                        assertArrayEquals(
                                pixels(expectedArtwork),
                                pixels(FxTestNodes.shipArtworkView(cell).getImage()),
                                "GameData Starship Traits must use offline LOCAL_SPECIFIC artwork");
                    }

                    String renderedText = FxTestNodes.textFlowsPlainText(listView);
                    assertAll(
                            () -> assertTrue(renderedText.contains("Enhanced Power Condensers")),
                            () -> assertTrue(renderedText.contains("Applies Enhanced Power Condensers:")),
                            () -> assertTrue(renderedText.contains("Delphic Phasing")));

                    // Narrow filter to Federation only -> count pill updates to "1 of 2 traits"
                    CheckBox romulanBox = FxTestNodes.descendants(filterPane, CheckBox.class).stream()
                            .filter(cb -> "Romulan".equals(cb.getText()))
                            .findFirst()
                            .orElseThrow();
                    romulanBox.setSelected(false);

                    assertAll(
                            () -> assertEquals(1, listView.getItems().size()),
                            () -> assertSame(cruiser, listView.getItems().getFirst()),
                            () -> assertEquals("1 of 2 traits", countBadge.getText()));
                } finally {
                    view.dispose();
                    view.dispose();
                }
            });
        }
    }

    private static GameData sampleGameData() {
        Ship cruiser = new Ship(
                ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng,
                "Cruiser", 50, 40, 30, SpecialAbility.none(),
                StarshipTrait.named("Enhanced Power Condensers"));
        Ship warbird = new Ship(
                ShipFaction.Romulan, Tier.Tier6, Rarity.VeryRare, Role.Sci,
                "Dhelan Warbird", 30, 40, 50, SpecialAbility.none(),
                StarshipTrait.named("Delphic Phasing"));
        Ship escort = new Ship(
                ShipFaction.Klingon, Tier.Tier5, Rarity.Rare, Role.Tac,
                "Traitless Escort", 20, 60, 20, SpecialAbility.none(),
                StarshipTrait.none());
        return GameData.builder()
                .ships(List.of(cruiser, warbird, escort))
                .traits(List.of(
                        new StarshipTrait(
                                "Enhanced Power Condensers",
                                "Passive",
                                "##Applies Enhanced Power Condensers:\n* +10% Shield Capacity"),
                        new StarshipTrait(
                                "Delphic Phasing",
                                "Active",
                                "* Outer effect\n  * Nested effect")))
                .build();
    }

    private static int[] pixels(Image image) {
        assertNotNull(image);
        PixelReader reader = image.getPixelReader();
        int[] argb = new int[64 * 64];
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                argb[y * 64 + x] = reader.getArgb(x, y);
            }
        }
        return argb;
    }
}
