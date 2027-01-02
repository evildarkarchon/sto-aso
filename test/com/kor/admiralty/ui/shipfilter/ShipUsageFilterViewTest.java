/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.ShipUsageSortOrder;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;

import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelAll;
import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelEngineering;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises {@link ShipFilterViews#shipUsage} through its public JavaFX surface
 * (renamed from {@code ui.shipfilter.ShipUsageViewTest} so it never collides
 * with Phase 2E's top-level {@code ui.ShipUsageViewTest}).
 */
@FxTest
class ShipUsageFilterViewTest {

    @TempDir
    Path directory;

    private final List<ShipArtwork> openedArtwork = new ArrayList<>();

    @AfterEach
    void closeArtwork() {
        openedArtwork.forEach(ShipArtwork::close);
        openedArtwork.clear();
    }

    private ShipFilterViews viewsForRows(List<ShipUsageRow> rows) {
        ShipArtwork artwork = ShipArtworkTestFixture.offline(
                directory,
                rows.stream().map(ShipUsageRow::ship).toList());
        openedArtwork.add(artwork);
        return new ShipFilterViews(artwork);
    }

    @Test
    void allUsageOrdersPreserveCanonicalTieBreakersAndExactRowIdentities() {
        FxToolkitExtension.fxRunAndWait(() -> {
            ShipUsageRow tier = row("Tier", Tier.Tier1, Rarity.Epic, Role.Tac, 5);
            ShipUsageRow rarity = row("Rarity", Tier.Tier6, Rarity.Common, Role.Tac, 5);
            ShipUsageRow eng = row("Eng", Tier.Tier6, Rarity.Epic, Role.Eng, 5);
            ShipUsageRow equalEng = new ShipUsageRow(eng.ship(), 5, false, false);
            ShipUsageRow sci = row("Sci", Tier.Tier6, Rarity.Epic, Role.Sci, 5);
            ShipUsageRow alpha = row("Alpha", Tier.Tier6, Rarity.Epic, Role.Tac, 5);
            ShipUsageRow beta = row("Beta", Tier.Tier6, Rarity.Epic, Role.Tac, 5);
            ShipUsageRow highest = row("Highest", Tier.Tier6, Rarity.Epic, Role.Tac, 9);
            ShipUsageRow zero = row("Zero", Tier.Tier6, Rarity.Epic, Role.Tac, 0);
            List<ShipUsageRow> source = List.of(highest, zero, beta, equalEng, sci, eng, alpha, rarity, tier);

            ShipFilterView<ShipUsageRow, ShipUsageSortOrder> view = viewsForRows(source).shipUsage(source);
            assertEquals(List.of(highest, tier, rarity, equalEng, eng, sci, alpha, beta, zero), view.visibleEntries());
            assertSame(equalEng, view.visibleEntries().get(3));
            assertSame(eng, view.visibleEntries().get(4));

            view.orderBy(ShipUsageSortOrder.Default);
            assertEquals(List.of(tier, rarity, equalEng, eng, sci, alpha, beta, highest, zero), view.visibleEntries());

            view.orderBy(ShipUsageSortOrder.LeastUsed);
            assertEquals(List.of(zero, tier, rarity, equalEng, eng, sci, alpha, beta, highest), view.visibleEntries());

            view.orderBy(ShipUsageSortOrder.MostUsed);
            assertEquals(List.of(highest, tier, rarity, equalEng, eng, sci, alpha, beta, zero), view.visibleEntries());
        });
    }

    @Test
    void controlsAndReplacementRetainFilterOrderAndExactRowSelection() {
        FxToolkitExtension.fxRunAndWait(() -> {
            ShipUsageRow retained = row("Retained", Tier.Tier6, Rarity.Epic, Role.Eng, 3);
            ShipUsageRow replaced = row("Replaced", Tier.Tier6, Rarity.Epic, Role.Eng, 9);
            ShipUsageRow replacement = row("Replacement", Tier.Tier6, Rarity.Epic, Role.Eng, 1);

            ShipFilterView<ShipUsageRow, ShipUsageSortOrder> view = viewsForRows(
                    List.of(retained, replaced, replacement)).shipUsage(List.of(retained, replaced));
            ListView<ShipUsageRow> list = listView(view);
            AtomicInteger changes = new AtomicInteger();
            list.getItems().addListener((ListChangeListener<ShipUsageRow>) change -> changes.incrementAndGet());

            for (String dimension : List.of(
                    ShipFaction.Federation.toString(),
                    LabelEngineering,
                    Tier.Tier6.toString(),
                    Rarity.Epic.toString())) {
                checkBox(view, dimension).fire();
                assertEquals(List.of(), view.visibleEntries());
                assertEquals("0 of 2 ships", view.formatCount("ships"));
                checkBox(view, dimension).fire();
                assertEquals(List.of(replaced, retained), view.visibleEntries());
                assertEquals("2 ships", view.formatCount("ships"));
            }
            assertEquals(8, changes.get());

            list.getSelectionModel().select(1);
            assertSame(retained, view.selectedEntries().getFirst());

            view.orderBy(ShipUsageSortOrder.LeastUsed);
            assertEquals(List.of(retained, replaced), view.visibleEntries());
            assertSame(retained, view.selectedEntries().getFirst());

            List<ShipUsageRow> mutableSource = new ArrayList<>(List.of(retained, replacement));
            view.present(mutableSource);
            mutableSource.clear();
            assertEquals(List.of(replacement, retained), view.visibleEntries());
            assertSame(retained, view.selectedEntries().getFirst());

            checkBox(view, Rarity.Epic.toString()).fire();
            view.present(List.of(replacement));
            assertEquals(List.of(), view.visibleEntries());
            assertTrue(view.selectedEntries().isEmpty());

            int changesBeforeInvalid = changes.get();
            assertThrows(NullPointerException.class, () -> view.present(Arrays.asList(replacement, null)));
            assertEquals(changesBeforeInvalid, changes.get());

            checkBox(view, Rarity.Epic.toString()).fire();
            assertEquals(List.of(replacement), view.visibleEntries());
        });
    }

    @Test
    void usagePresentationRendersCollapsedControlsCountsCaptionsAndOwnershipArtwork() {
        FxToolkitExtension.fxRunAndWait(() -> {
            AtomicInteger acquisitionRequests = new AtomicInteger();
            ShipUsageRow owned = row("Historical", Tier.Tier6, Rarity.Epic, Role.Eng, 1234);
            ShipArtwork artwork = ShipArtworkTestFixture.scripted(
                    directory,
                    List.of(owned.ship()),
                    (name, completed) -> {
                        acquisitionRequests.incrementAndGet();
                        completed.accept(null);
                    });
            openedArtwork.add(artwork);
            ShipFilterViews views = new ShipFilterViews(artwork);
            ShipUsageRow historical = new ShipUsageRow(owned.ship(), 1234, false, false);
            ShipUsageRow oneTime = new ShipUsageRow(owned.ship(), 12, true, false);

            ShipFilterView<ShipUsageRow, ShipUsageSortOrder> view = views.shipUsage(List.of(historical, oneTime));
            FxTestNodes.mountInScene(view, 560, 420);

            TitledPane filterPane = FxTestNodes.descendants(view, TitledPane.class).getFirst();
            List<CheckBox> boxes = FxTestNodes.descendants(view, CheckBox.class);
            assertAll(
                    () -> assertEquals(21, boxes.size()),
                    () -> assertTrue(boxes.stream().allMatch(CheckBox::isSelected)),
                    () -> assertFalse(filterPane.isExpanded()),
                    () -> assertTrue(FxTestNodes.descendants(view, TextField.class).isEmpty()),
                    () -> assertNull(view.getRight()),
                    () -> assertTrue(FxTestNodes.descendants(view, ShipDetailsView.class).isEmpty()),
                    () -> assertTrue(FxTestNodes.descendants(filterPane.getGraphic(), Label.class).stream()
                            .anyMatch(label -> LabelAll.equals(label.getText()))));

            ListView<ShipUsageRow> list = listView(view);
            ListCell<ShipUsageRow> historicalCell = populatedCell(list, historical);
            ImageView historicalArt = FxTestNodes.shipArtworkView(historicalCell);
            assertSame(artwork.forShip(owned.ship(), ShipArtwork.Presentation.GENERIC).get(), historicalArt.getImage());
            assertTrue(labelTexts(historicalCell).contains("1,234"));
            assertTrue(labelTexts(historicalCell).contains("historical"));

            ListCell<ShipUsageRow> oneTimeCell = populatedCell(list, oneTime);
            ImageView oneTimeArt = FxTestNodes.shipArtworkView(oneTimeCell);
            assertSame(artwork.forShip(owned.ship(), ShipArtwork.Presentation.GENERIC).get(), oneTimeArt.getImage());
            assertTrue(labelTexts(oneTimeCell).contains("12"));
            assertTrue(labelTexts(oneTimeCell).contains("historical"));
            assertEquals(0, acquisitionRequests.get(), "Historical and One-Time usage rows must stay offline");

            // Now present an owned reusable row -> SPECIFIC artwork + "owned" caption
            view.present(List.of(owned));
            view.applyCss();
            view.layout();
            ListCell<ShipUsageRow> ownedCell = populatedCell(list, owned);
            ImageView ownedArt = FxTestNodes.shipArtworkView(ownedCell);
            assertSame(artwork.forShip(owned.ship(), ShipArtwork.Presentation.SPECIFIC).get(), ownedArt.getImage());
            assertTrue(labelTexts(ownedCell).contains("owned"));
            assertEquals(1, acquisitionRequests.get(), "Reusable usage row must request one specific source");
        });
    }

    private static ShipUsageRow row(String name, Tier tier, Rarity rarity, Role role, int count) {
        Ship ship = new Ship(
                ShipFaction.Federation,
                tier,
                rarity,
                role,
                name,
                10,
                20,
                30,
                SpecialAbility.none(),
                StarshipTrait.none());
        return new ShipUsageRow(ship, count, true, true);
    }

    @SuppressWarnings("unchecked")
    private static ListView<ShipUsageRow> listView(Node root) {
        return (ListView<ShipUsageRow>) FxTestNodes.descendants(root, ListView.class).getFirst();
    }

    @SuppressWarnings("unchecked")
    private static ListCell<ShipUsageRow> populatedCell(ListView<ShipUsageRow> list, ShipUsageRow expected) {
        return FxTestNodes.descendants(list, ListCell.class).stream()
                .map(cell -> (ListCell<ShipUsageRow>) cell)
                .filter(cell -> !cell.isEmpty() && cell.getItem() == expected)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing rendered ListCell for " + expected));
    }

    private static CheckBox checkBox(Node root, String label) {
        return FxTestNodes.descendants(root, CheckBox.class).stream()
                .filter(cb -> label.equals(cb.getText()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("CheckBox: " + label));
    }

    private static List<String> labelTexts(Node root) {
        return FxTestNodes.selfAndDescendants(root, Label.class).stream()
                .map(Label::getText)
                .toList();
    }
}
