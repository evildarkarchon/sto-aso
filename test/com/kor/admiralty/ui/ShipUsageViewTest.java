/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.LabelUnnamedAdmiral;
import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;
import static com.kor.admiralty.ui.resources.Strings.ShipUsage.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for top-level {@link ShipUsageView}: live
 * {@code IdentityHashMap} sync across {@code Admirals} and per-Admiral name,
 * faction, Roster, and usage edits, sealed scope filtering, CSS segmented sort
 * toggles, filtered header deploy summary, zero-deployment {@code Clear Data}
 * disablement, Cancel-default destructive confirmation, FX-thread confinement,
 * and idempotent disposal (#117, #127, ADR-0009).
 */
@FxTest
class ShipUsageViewTest {

    @TempDir
    Path scratch;

    @Test
    void constructionAndDisposeRequireFxApplicationThread() {
        GameData data = sampleGameData();
        Admirals admirals = new Admirals(data);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(scratch.resolve("fx-thread"), data, List.of())) {
            assertThrows(IllegalStateException.class, () -> new ShipUsageView(admirals, artwork));

            ShipUsageView view = FxToolkitExtension.fxCall(
                    () -> new ShipUsageView(admirals, artwork, label -> false));
            try {
                assertThrows(IllegalStateException.class, view::dispose);
            } finally {
                FxToolkitExtension.fxRunAndWait(view::dispose);
            }
        }
    }

    @Test
    void synchronizesLiveScopesSortingFilteredHeaderSummaryAndZeroDeployClearDisablement() {
        GameData data = sampleGameData();
        Ship cruiser = data.ship("Cruiser");
        Ship warbird = data.ship("Dhelan Warbird");
        Ship bop = data.ship("Bird-of-Prey");

        Admiral fed = Admiral.restore(
                data, "Picard", PlayerFaction.Federation,
                List.of(cruiser), List.of(), List.of(),
                Map.of(cruiser, 1200, warbird, 5),
                true);
        Admiral kdf = Admiral.restore(
                data, "Martok", PlayerFaction.Klingon,
                List.of(bop), List.of(), List.of(),
                Map.of(bop, 25),
                true);
        Admirals admirals = Admirals.restore(data, List.of(fed, kdf));

        List<String> confirmedLabels = new ArrayList<>();
        AtomicBoolean approveClear = new AtomicBoolean(false);

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                scratch.resolve("live-sync"), data, List.of(cruiser, warbird, bop))) {
            FxToolkitExtension.fxRunAndWait(() -> {
                ShipUsageView view = new ShipUsageView(admirals, artwork, label -> {
                    confirmedLabels.add(label);
                    return approveClear.get();
                });
                try {
                    FxTestNodes.mountInScene(view, 1080, 720);

                    @SuppressWarnings("unchecked")
                    ListView<ShipUsageRow> listView = FxTestNodes.descendants(view.getCenter(), ListView.class).getFirst();
                    ComboBox<?> scopeCombo = FxTestNodes.descendants(view, ComboBox.class).getFirst();
                    Label summaryBadge = FxTestNodes.descendants(view, Label.class).stream()
                            .filter(l -> l.getStyleClass().contains("aso-count-badge"))
                            .findFirst()
                            .orElseThrow();
                    Button clearBtn = findButton(view, LabelClearUsageData);
                    ToggleButton segDefault = findToggle(view, LabelDefaultSort);
                    ToggleButton segMost = findToggle(view, LabelMostUsed);
                    ToggleButton segLeast = findToggle(view, LabelLeastUsed);

                    // Initial: All Admirals, Most Used sort, 3 ships, 1,230 deploys, Clear enabled
                    assertAll(
                            () -> assertEquals(7, scopeCombo.getItems().size(), "5 aggregate + 2 Admiral scopes"),
                            () -> assertTrue(segMost.isSelected()),
                            () -> assertEquals(List.of(cruiser, bop, warbird),
                                    listView.getItems().stream().map(ShipUsageRow::ship).toList()),
                            () -> assertEquals("3 ships \u00B7 1,230 deploys", summaryBadge.getText()),
                            () -> assertFalse(clearBtn.isDisabled()));

                    // Switch sort to Least Used
                    segLeast.fire();
                    assertEquals(List.of(warbird, bop, cruiser),
                            listView.getItems().stream().map(ShipUsageRow::ship).toList());

                    // Switch sort to Default (canonical Ship order)
                    segDefault.fire();
                    assertEquals(3, listView.getItems().size());

                    // Switch back to Most Used
                    segMost.fire();

                    // Narrow Ship Filter (uncheck Federation) -> summary shows "2 of 3 ships · 30 deploys"
                    TitledPane filterPane = FxTestNodes.descendants(view, TitledPane.class).getFirst();
                    CheckBox fedFilter = FxTestNodes.descendants(filterPane, CheckBox.class).stream()
                            .filter(cb -> "Federation".equals(cb.getText()))
                            .findFirst()
                            .orElseThrow();
                    fedFilter.setSelected(false);
                    assertEquals("2 of 3 ships \u00B7 30 deploys", summaryBadge.getText());
                    fedFilter.setSelected(true);
                    assertEquals("3 ships \u00B7 1,230 deploys", summaryBadge.getText());

                    // Rename Admiral to blank -> fallback "(Unnamed Admiral)" reflected in scope
                    fed.setName("   ");
                    assertEquals(LabelUnnamedAdmiral, scopeCombo.getItems().get(5).toString());
                    fed.setName("Jean-Luc");
                    assertEquals("Jean-Luc", scopeCombo.getItems().get(5).toString());

                    // Select Klingon Admirals scope (index 2) -> only Bird-of-Prey (25 deploys)
                    scopeCombo.getSelectionModel().select(2);
                    assertEquals(List.of(bop), listView.getItems().stream().map(ShipUsageRow::ship).toList());
                    assertEquals("1 ships \u00B7 25 deploys", summaryBadge.getText());

                    // Live faction change moves fed into Klingon group!
                    fed.setFaction(PlayerFaction.Klingon);
                    assertEquals(3, listView.getItems().size());
                    fed.setFaction(PlayerFaction.Federation);
                    assertEquals(1, listView.getItems().size());

                    // Live Roster addition on kdf updates rows immediately
                    kdf.addReusableShips(List.of(warbird), RosterState.ACTIVE);
                    assertEquals(2, listView.getItems().size());

                    // Declining Clear leaves usage untouched
                    approveClear.set(false);
                    clearBtn.fire();
                    assertEquals(List.of(LabelKlingonAdmirals), confirmedLabels);
                    assertEquals(25, kdf.getUsageCounts().get(bop.getName()));
                    assertFalse(clearBtn.isDisabled());

                    // Approving Clear zeroes Klingon scope and disables Clear Data button
                    approveClear.set(true);
                    clearBtn.fire();
                    assertEquals(0, kdf.getUsageCounts().getOrDefault(bop.getName(), 0));
                    assertEquals("2 ships \u00B7 0 deploys", summaryBadge.getText());
                    assertTrue(clearBtn.isDisabled(), "Clear Data must disable when selected scope has 0 deploys");

                    // Removing currently selected Admiral scope falls back to All Admirals
                    scopeCombo.getSelectionModel().select(6); // Martok
                    admirals.removeAdmiral(kdf);
                    assertAll(
                            () -> assertEquals(6, scopeCombo.getItems().size()),
                            () -> assertEquals(LabelAllAdmirals, scopeCombo.getValue().toString()),
                            () -> assertFalse(clearBtn.isDisabled(), "All Admirals still has Picard's 1,205 deploys"));

                    // Dispose detaches all listeners so further domain mutations do not update disposed view
                    view.dispose();
                    view.dispose();
                    fed.clearUsage();
                    admirals.addAdmiral();
                    assertEquals(6, scopeCombo.getItems().size(), "Disposed view must not react to Admirals changes");
                } finally {
                    view.dispose();
                }
            });
        }
    }

    @Test
    void clearUsageConfirmationDialogHasCancelAsDefaultAndCancelButtonWithDangerConfirm() {
        AtomicReference<Boolean> outcome = new AtomicReference<>();
        FxToolkitExtension.fxRunAndWait(() -> {
            Parent content = ShipUsageView.buildClearConfirmationContent(
                    LabelAllAdmirals,
                    outcome::set);
            FxTestNodes.mountInScene(content, 440, 200);

            Button cancelBtn = findButton(content, LabelCancel);
            Button dangerBtn = findButton(content, LabelClearUsageData);

            assertAll(
                    () -> assertTrue(cancelBtn.isDefaultButton(), "Cancel must be defaultButton"),
                    () -> assertTrue(cancelBtn.isCancelButton(), "Cancel must be cancelButton"),
                    () -> assertFalse(dangerBtn.isDefaultButton(), "Destructive Clear Data must NOT be defaultButton"),
                    () -> assertTrue(dangerBtn.getStyleClass().contains("aso-danger-button")));

            cancelBtn.fire();
            assertEquals(Boolean.FALSE, outcome.get());

            dangerBtn.fire();
            assertEquals(Boolean.TRUE, outcome.get());
        });
    }

    private static GameData sampleGameData() {
        Ship cruiser = new Ship(
                ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng,
                "Cruiser", 50, 40, 30, SpecialAbility.none(), StarshipTrait.none());
        Ship warbird = new Ship(
                ShipFaction.Romulan, Tier.Tier6, Rarity.VeryRare, Role.Sci,
                "Dhelan Warbird", 30, 40, 50, SpecialAbility.none(), StarshipTrait.none());
        Ship bop = new Ship(
                ShipFaction.Klingon, Tier.Tier5, Rarity.Rare, Role.Tac,
                "Bird-of-Prey", 20, 60, 20, SpecialAbility.none(), StarshipTrait.none());
        return GameData.builder().ships(List.of(cruiser, warbird, bop)).build();
    }

    private static Button findButton(Parent root, String label) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: " + label));
    }

    private static ToggleButton findToggle(Parent root, String label) {
        return FxTestNodes.descendants(root, ToggleButton.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing toggle: " + label));
    }
}
