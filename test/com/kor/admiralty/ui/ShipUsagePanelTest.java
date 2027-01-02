/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static com.kor.admiralty.ui.resources.Strings.ShipStatistics.*;

/** Consumer tests exercise the same controls installed in the usage window. */
class ShipUsagePanelTest {
    @TempDir
    Path tempDir;

    /** Verifies the initially selected Most Used control agrees with the first rows. */
    @Test
    void opensWithMostRelevantHistoryFirst() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    assertEquals(List.of("U.S.S. Enterprise", "Class F Shuttle"), names(panel));
                    assertEquals(63, rows(panel).getFirst().deploymentCount());
                    assertTrue(button(panel, "Most Used").isSelected());
                    assertEquals(1, children(panel, JList.class).size());
                    List<ShipFilterView> views = children(panel, ShipFilterView.class);
                    assertEquals(1, views.size());
                    assertInstanceOf(BorderLayout.class, views.getFirst().getLayout());
                    assertEquals(1, views.getFirst().getComponentCount());
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Every Admiral choice retains each selected ordering and publishes only final rows. */
    @Test
    void everyAdmiralSelectionRetainsEveryOrderingWithOnePublication() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    assertEquals(11, selector.getItemCount());
                    List<List<ShipUsageRow>> publications = observe(panel);
                    int[] expectedCounts = {63, 21, 42, 12, 48, 1, 2, 4, 8, 16, 32};
                    for (String order : List.of(LabelDefaultSort, LabelMostUsed, LabelLeastUsed)) {
                        publications.clear();
                        button(panel, order).doClick();
                        assertEquals(1, publications.size());
                        for (int index = 0; index < selector.getItemCount(); index++) {
                            publications.clear();
                            selector.setSelectedIndex(index);
                            assertEquals(1, publications.size(), "Admiral choice " + index + " in " + order);
                            List<ShipUsageRow> visible = rows(panel);
                            assertEquals(visible, publications.getFirst());
                            assertEquals(order.equals(LabelMostUsed)
                                            ? List.of("U.S.S. Enterprise", "Class F Shuttle")
                                            : List.of("Class F Shuttle", "U.S.S. Enterprise"),
                                    names(panel));
                            assertEquals(expectedCounts[index], deploymentCount(visible, "U.S.S. Enterprise"));
                            assertTrue(button(panel, order).isSelected());
                        }
                    }
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** A Ship Filter choice persists through Admiral replacement and window refresh. */
    @Test
    void selectedFilterAndOrderingSurviveReplacementAndRefresh() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    List<List<ShipUsageRow>> publications = observe(panel);
                    button(panel, LabelLeastUsed).doClick();
                    button(panel, "Small Craft").doClick();
                    assertEquals(2, publications.size());
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    for (int index = 0; index < selector.getItemCount(); index++) {
                        publications.clear();
                        selector.setSelectedIndex(index);
                        assertEquals(1, publications.size());
                        assertEquals(List.of("U.S.S. Enterprise"), names(panel));
                        assertFalse(button(panel, "Small Craft").isSelected());
                        assertTrue(button(panel, LabelLeastUsed).isSelected());
                    }

                    List<ShipUsageRow> previous = rows(panel);
                    admirals.getAdmirals().getLast().clearUsage();
                    publications.clear();
                    panel.refresh();
                    assertEquals(List.of(List.of()), publications);
                    assertEquals(32, previous.getFirst().deploymentCount());
                    button(panel, "Small Craft").doClick();
                    assertEquals(List.of("Class F Shuttle"), names(panel));
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Native-free usage content obeys the named presentation's EDT and non-null contracts. */
    @Test
    void constructionRefreshAndDisposeRequireEventThread() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            assertThrows(IllegalStateException.class, () -> new ShipUsagePanel(admirals, artwork));
            assertThrows(IllegalStateException.class, () -> new ShipUsagePanel(admirals, artwork, label -> true));
            ShipUsagePanel[] panel = new ShipUsagePanel[1];
            SwingUtilities.invokeAndWait(() -> {
                assertThrows(NullPointerException.class, () -> new ShipUsagePanel(admirals, artwork, null));
                panel[0] = new ShipUsagePanel(admirals, artwork);
            });
            assertThrows(IllegalStateException.class, panel[0]::refresh);
            assertThrows(IllegalStateException.class, panel[0]::dispose);
            SwingUtilities.invokeAndWait(panel[0]::dispose);
        }
    }

    /** Live Admiral addition syncs the selector and publishes once only for matching scopes. */
    @Test
    void liveAdmiralAdditionUpdatesSelectorAndPublishesOnlyForMatchingScopes() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // Selected: All Admirals -> adding a default Federation Admiral publishes once.
                    publications.clear();
                    Admiral addedForAll = admirals.addAdmiral();
                    assertEquals(12, selector.getItemCount());
                    assertEquals(addedForAll.getName(), renderedText(selector, 11));
                    assertEquals(1, publications.size());

                    // Selected: Federation Admirals -> adding a default Federation Admiral publishes once.
                    selector.setSelectedIndex(1);
                    publications.clear();
                    Admiral addedForFed = admirals.addAdmiral();
                    assertEquals(13, selector.getItemCount());
                    assertEquals(addedForFed.getName(), renderedText(selector, 12));
                    assertEquals(1, publications.size());

                    // Selected: Klingon Admirals -> adding a default Federation Admiral publishes zero times.
                    selector.setSelectedIndex(2);
                    publications.clear();
                    Admiral addedWhileKdfSelected = admirals.addAdmiral();
                    assertEquals(14, selector.getItemCount());
                    assertEquals(addedWhileKdfSelected.getName(), renderedText(selector, 13));
                    assertEquals(0, publications.size());

                    // Selected: individual Admiral -> adding another Admiral publishes zero times.
                    selector.setSelectedIndex(5);
                    Object selectedBefore = selector.getSelectedItem();
                    publications.clear();
                    admirals.addAdmiral();
                    assertEquals(15, selector.getItemCount());
                    assertSame(selectedBefore, selector.getSelectedItem());
                    assertEquals(0, publications.size());
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Live Admiral deletion falls back to All when selected and skips publishing for unrelated scopes. */
    @Test
    void liveAdmiralDeletionSyncsSelectorAndRespectsActiveScope() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // Activate non-default filter and sort order, select Federation individual (index 5, count 1).
                    button(panel, LabelLeastUsed).doClick();
                    button(panel, "Small Craft").doClick();
                    selector.setSelectedIndex(5);
                    Admiral fedAdmiral = admirals.getAdmirals().get(0);
                    publications.clear();

                    admirals.removeAdmiral(fedAdmiral);
                    assertEquals(1, publications.size());
                    assertEquals(0, selector.getSelectedIndex());
                    assertEquals(LabelAllAdmirals, renderedText(selector, -1));
                    assertEquals(10, selector.getItemCount());
                    assertEquals(List.of("U.S.S. Enterprise"), names(panel));
                    assertEquals(62, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                    assertFalse(button(panel, "Small Craft").isSelected());
                    assertTrue(button(panel, LabelLeastUsed).isSelected());

                    // Non-selected Admiral removed while matching faction group (Federation) is selected -> publishes once.
                    selector.setSelectedIndex(1); // Federation Admirals (RomulanFed 4 + JemHadarFed 16 = 20)
                    assertEquals(20, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                    Admiral romFed = admirals.getAdmirals().stream()
                            .filter(a -> a.getFaction() == PlayerFaction.RomulanFed).findFirst().orElseThrow();
                    publications.clear();
                    admirals.removeAdmiral(romFed);
                    assertEquals(1, publications.size());
                    assertEquals(1, selector.getSelectedIndex());
                    assertEquals(16, deploymentCount(rows(panel), "U.S.S. Enterprise"));

                    // Non-matching Admiral removed while Federation Admirals is selected -> zero publications.
                    Admiral kdfAdmiral = admirals.getAdmirals().stream()
                            .filter(a -> a.getFaction() == PlayerFaction.Klingon).findFirst().orElseThrow();
                    publications.clear();
                    admirals.removeAdmiral(kdfAdmiral);
                    assertEquals(0, publications.size());
                    assertEquals(8, selector.getItemCount());

                    // Unrelated Admiral removed while a single Admiral is selected -> zero publications.
                    selector.setSelectedIndex(5);
                    Object selectedBefore = selector.getSelectedItem();
                    Admiral lastAdmiral = admirals.getAdmirals().getLast();
                    publications.clear();
                    admirals.removeAdmiral(lastAdmiral);
                    assertEquals(0, publications.size());
                    assertSame(selectedBefore, selector.getSelectedItem());
                    assertEquals(7, selector.getItemCount());
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Live Admiral rename updates selector text in place without changing selection or publishing rows. */
    @Test
    void liveAdmiralRenameUpdatesLabelWithoutRepublishingRows() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> publications = observe(panel);
                    button(panel, LabelLeastUsed).doClick();
                    button(panel, "Small Craft").doClick();
                    selector.setSelectedIndex(5);
                    Object selectedScope = selector.getSelectedItem();
                    Admiral selectedAdmiral = admirals.getAdmirals().get(0);
                    Admiral otherAdmiral = admirals.getAdmirals().get(1);

                    publications.clear();
                    selectedAdmiral.setName("Admiral Picard");
                    assertEquals(0, publications.size());
                    assertSame(selectedScope, selector.getSelectedItem());
                    assertEquals("Admiral Picard", renderedText(selector, -1));
                    assertEquals("Admiral Picard", renderedText(selector, 5));
                    assertEquals(List.of("U.S.S. Enterprise"), names(panel));
                    assertFalse(button(panel, "Small Craft").isSelected());
                    assertTrue(button(panel, LabelLeastUsed).isSelected());

                    // Renaming a non-selected Admiral also updates display with zero publications.
                    otherAdmiral.setName("General Martok");
                    assertEquals(0, publications.size());
                    assertSame(selectedScope, selector.getSelectedItem());
                    assertEquals("General Martok", renderedText(selector, 6));
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Live faction changes publish once only for faction-group scopes, never for All or single Admiral. */
    @Test
    void liveAdmiralFactionChangePublishesOnlyForFactionGroupScopes() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> publications = observe(panel);
                    Admiral fedAdmiral = admirals.getAdmirals().get(0); // count 1, Federation

                    // Selected: All Admirals -> zero publications on faction change.
                    publications.clear();
                    fedAdmiral.setFaction(PlayerFaction.Klingon);
                    assertEquals(0, publications.size());

                    // Selected: that individual Admiral -> zero publications on faction change.
                    selector.setSelectedIndex(5);
                    publications.clear();
                    fedAdmiral.setFaction(PlayerFaction.Federation);
                    assertEquals(0, publications.size());

                    // Selected: Federation Admirals -> publishes once with updated aggregate count.
                    selector.setSelectedIndex(1);
                    assertEquals(21, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                    publications.clear();
                    fedAdmiral.setFaction(PlayerFaction.Klingon);
                    assertEquals(1, publications.size());
                    assertEquals(20, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Duplicate names and group-label name collisions resolve and clear strictly by Admiral identity. */
    @Test
    void collidingAdmiralNamesResolveAndClearStrictlyByIdentity() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Admiral picardOne = Admiral.restore(gameData, "Picard", PlayerFaction.Federation,
                List.of(), List.of(), List.of(), Map.of(enterprise, 5), true);
        Admiral picardTwo = Admiral.restore(gameData, "Picard", PlayerFaction.Klingon,
                List.of(), List.of(), List.of(), Map.of(enterprise, 11), true);
        Admiral namedAll = Admiral.restore(gameData, LabelAllAdmirals, PlayerFaction.RomulanFed,
                List.of(), List.of(), List.of(), Map.of(enterprise, 13), true);
        Admiral namedFed = Admiral.restore(gameData, LabelFederationAdmirals, PlayerFaction.Klingon,
                List.of(), List.of(), List.of(), Map.of(enterprise, 17), true);
        Admirals admirals = Admirals.restore(gameData, List.of(picardOne, picardTwo, namedAll, namedFed));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                List<String> confirmedLabels = new ArrayList<>();
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork, label -> {
                    confirmedLabels.add(label);
                    return true;
                });
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    assertEquals(9, selector.getItemCount());

                    // Verify distinct resolution for every colliding entry.
                    assertEquals(46, deploymentCount(rows(panel), "U.S.S. Enterprise")); // index 0: All group
                    selector.setSelectedIndex(1); // Federation group: picardOne(5) + namedAll(13) = 18
                    assertEquals(18, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                    selector.setSelectedIndex(5); // picardOne
                    assertEquals(5, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                    selector.setSelectedIndex(6); // picardTwo
                    assertEquals(11, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                    selector.setSelectedIndex(7); // Admiral literally named "All Admirals"
                    assertEquals(13, deploymentCount(rows(panel), "U.S.S. Enterprise"));
                    selector.setSelectedIndex(8); // Admiral literally named "Federation Admirals"
                    assertEquals(17, deploymentCount(rows(panel), "U.S.S. Enterprise"));

                    // Clear only first "Picard".
                    selector.setSelectedIndex(5);
                    button(panel, LabelClearUsageData).doClick();
                    assertTrue(picardOne.getUsageCounts().isEmpty());
                    assertEquals(Map.of("U.S.S. Enterprise", 11), picardTwo.getUsageCounts());
                    assertEquals(Map.of("U.S.S. Enterprise", 13), namedAll.getUsageCounts());
                    assertEquals(Map.of("U.S.S. Enterprise", 17), namedFed.getUsageCounts());

                    // Clear only the Admiral literally named "All Admirals".
                    selector.setSelectedIndex(7);
                    button(panel, LabelClearUsageData).doClick();
                    assertTrue(namedAll.getUsageCounts().isEmpty());
                    assertEquals(Map.of("U.S.S. Enterprise", 11), picardTwo.getUsageCounts());
                    assertEquals(Map.of("U.S.S. Enterprise", 17), namedFed.getUsageCounts());

                    // Clear only the Admiral literally named "Federation Admirals".
                    selector.setSelectedIndex(8);
                    button(panel, LabelClearUsageData).doClick();
                    assertTrue(namedFed.getUsageCounts().isEmpty());
                    assertEquals(Map.of("U.S.S. Enterprise", 11), picardTwo.getUsageCounts());

                    assertEquals(List.of("Picard", LabelAllAdmirals, LabelFederationAdmirals), confirmedLabels);
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Clear usage honors confirmation refusal, scope boundaries, and empty faction groups. */
    @Test
    void clearUsageConfirmationDeclineAndScopedClearingBehaveCorrectly() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Admiral fed = Admiral.restore(gameData, "Fed", PlayerFaction.Federation,
                List.of(), List.of(), List.of(), Map.of(enterprise, 1), true);
        Admiral kdf = Admiral.restore(gameData, "Kdf", PlayerFaction.Klingon,
                List.of(), List.of(), List.of(), Map.of(enterprise, 2), true);
        Admiral romFed = Admiral.restore(gameData, "RomFed", PlayerFaction.RomulanFed,
                List.of(), List.of(), List.of(), Map.of(enterprise, 4), true);
        Admiral romKdf = Admiral.restore(gameData, "RomKdf", PlayerFaction.RomulanKDF,
                List.of(), List.of(), List.of(), Map.of(enterprise, 8), true);
        Admirals admirals = Admirals.restore(gameData, List.of(fed, kdf, romFed, romKdf));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                boolean[] accept = {false};
                List<String> promptedLabels = new ArrayList<>();
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork, label -> {
                    promptedLabels.add(label);
                    return accept[0];
                });
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    AbstractButton clearButton = button(panel, LabelClearUsageData);
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // Declining performs zero mutations and zero publications.
                    publications.clear();
                    clearButton.doClick();
                    assertEquals(List.of(LabelAllAdmirals), promptedLabels);
                    assertEquals(0, publications.size());
                    assertEquals(15, deploymentCount(rows(panel), "U.S.S. Enterprise"));

                    // Empty faction scope (Jem'Hadar Admirals): Clear Data stays enabled and safely no-ops.
                    selector.setSelectedIndex(4);
                    assertTrue(clearButton.isEnabled());
                    accept[0] = true;
                    publications.clear();
                    clearButton.doClick();
                    assertEquals(LabelJemHadarAdmirals, promptedLabels.getLast());
                    assertEquals(1, publications.size());
                    assertEquals(List.of(), rows(panel));
                    assertEquals(1, fed.getUsageCounts().get("U.S.S. Enterprise"));
                    assertEquals(2, kdf.getUsageCounts().get("U.S.S. Enterprise"));
                    assertEquals(4, romFed.getUsageCounts().get("U.S.S. Enterprise"));
                    assertEquals(8, romKdf.getUsageCounts().get("U.S.S. Enterprise"));

                    // Confirming a faction group clears only its members and publishes once.
                    selector.setSelectedIndex(1); // Federation Admirals (fed + romFed)
                    publications.clear();
                    clearButton.doClick();
                    assertEquals(LabelFederationAdmirals, promptedLabels.getLast());
                    assertEquals(1, publications.size());
                    assertTrue(fed.getUsageCounts().isEmpty());
                    assertTrue(romFed.getUsageCounts().isEmpty());
                    assertEquals(2, kdf.getUsageCounts().get("U.S.S. Enterprise"));
                    assertEquals(8, romKdf.getUsageCounts().get("U.S.S. Enterprise"));

                    // Confirming a single Admiral clears only that Admiral and publishes once.
                    selector.setSelectedIndex(6); // kdf
                    publications.clear();
                    clearButton.doClick();
                    assertEquals("Kdf", promptedLabels.getLast());
                    assertEquals(1, publications.size());
                    assertTrue(kdf.getUsageCounts().isEmpty());
                    assertEquals(8, romKdf.getUsageCounts().get("U.S.S. Enterprise"));

                    // Confirming All Admirals clears remaining history and publishes once.
                    selector.setSelectedIndex(0);
                    publications.clear();
                    clearButton.doClick();
                    assertEquals(LabelAllAdmirals, promptedLabels.getLast());
                    assertEquals(1, publications.size());
                    assertTrue(romKdf.getUsageCounts().isEmpty());
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Mid-prompt deletion skips clearing the removed Admiral; mid-prompt rename still clears by identity. */
    @Test
    void clearUsageHandlesMidPromptDeletionAndRenameSafely() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Admiral doomed = Admiral.restore(gameData, "Doomed", PlayerFaction.Federation,
                List.of(), List.of(), List.of(), Map.of(enterprise, 7), true);
        Admiral renamed = Admiral.restore(gameData, "Original", PlayerFaction.Klingon,
                List.of(), List.of(), List.of(), Map.of(enterprise, 9), true);
        Admiral bystander = Admiral.restore(gameData, "Bystander", PlayerFaction.RomulanKDF,
                List.of(), List.of(), List.of(), Map.of(enterprise, 3), true);
        Admirals admirals = Admirals.restore(gameData, List.of(doomed, renamed, bystander));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                List<String> promptedLabels = new ArrayList<>();
                AtomicReference<Runnable> midPromptAction = new AtomicReference<>(() -> {});
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork, label -> {
                    promptedLabels.add(label);
                    midPromptAction.get().run();
                    return true;
                });
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    AbstractButton clearButton = button(panel, LabelClearUsageData);
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // Mid-prompt deletion of the selected Admiral.
                    selector.setSelectedIndex(5); // doomed
                    midPromptAction.set(() -> {
                        admirals.removeAdmiral(doomed);
                        publications.clear();
                    });
                    assertDoesNotThrow(() -> clearButton.doClick());
                    assertEquals("Doomed", promptedLabels.getLast());
                    assertEquals(Map.of("U.S.S. Enterprise", 7), doomed.getUsageCounts());
                    assertEquals(Map.of("U.S.S. Enterprise", 9), renamed.getUsageCounts());
                    assertEquals(Map.of("U.S.S. Enterprise", 3), bystander.getUsageCounts());
                    assertEquals(0, selector.getSelectedIndex());
                    assertEquals(1, publications.size());
                    assertEquals(12, deploymentCount(rows(panel), "U.S.S. Enterprise"));

                    // Mid-prompt rename of the selected Admiral still clears that exact Admiral.
                    selector.setSelectedIndex(5); // renamed
                    Object renamedScope = selector.getSelectedItem();
                    midPromptAction.set(() -> renamed.setName("Renamed Mid-Prompt"));
                    publications.clear();
                    clearButton.doClick();
                    assertEquals("Original", promptedLabels.getLast());
                    assertTrue(renamed.getUsageCounts().isEmpty());
                    assertEquals(Map.of("U.S.S. Enterprise", 3), bystander.getUsageCounts());
                    assertSame(renamedScope, selector.getSelectedItem());
                    assertEquals("Renamed Mid-Prompt", renderedText(selector, -1));
                    assertEquals(1, publications.size());
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Dispose is idempotent, detaches all listeners (including added Admirals), and disables callbacks. */
    @Test
    void disposeDetachesAllListenersAndMakesSubsequentOperationsNoOps() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                AtomicInteger confirmationCalls = new AtomicInteger();
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork, label -> {
                    confirmationCalls.incrementAndGet();
                    return true;
                });
                JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                List<List<ShipUsageRow>> publications = observe(panel);

                // Add a dynamic Admiral after construction so dispose must detach it too.
                Admiral initialAdmiral = admirals.getAdmirals().getFirst();
                Admiral dynamicAdmiral = admirals.addAdmiral();
                int itemCountBeforeDispose = selector.getItemCount();

                panel.dispose();
                assertDoesNotThrow(panel::dispose);

                publications.clear();
                admirals.addAdmiral();
                admirals.removeAdmiral(dynamicAdmiral);
                initialAdmiral.setName("Renamed After Dispose");
                initialAdmiral.setFaction(PlayerFaction.Klingon);
                dynamicAdmiral.setName("Dynamic Renamed After Dispose");
                dynamicAdmiral.setFaction(PlayerFaction.RomulanKDF);

                panel.refresh();
                button(panel, LabelDefaultSort).doClick();
                button(panel, LabelMostUsed).doClick();
                button(panel, LabelLeastUsed).doClick();
                button(panel, LabelClearUsageData).doClick();

                assertEquals(0, publications.size());
                assertEquals(0, confirmationCalls.get());
                assertEquals(itemCountBeforeDispose, selector.getItemCount());
                assertFalse(initialAdmiral.getUsageCounts().isEmpty());
            });
        }
    }

    /** Records complete public model observations at each publication. */
    private static List<List<ShipUsageRow>> observe(Container panel) {
        List<List<ShipUsageRow>> publications = new ArrayList<>();
        children(panel, JList.class).getFirst().getModel().addListDataListener(new ListDataListener() {
            /** Records an insertion notification if the model emits one. */
            @Override
            public void intervalAdded(ListDataEvent event) {
                publications.add(rows(panel));
            }

            /** Records a removal notification if the model emits one. */
            @Override
            public void intervalRemoved(ListDataEvent event) {
                publications.add(rows(panel));
            }

            /** Records the final replacement visible to Swing observers. */
            @Override
            public void contentsChanged(ListDataEvent event) {
                publications.add(rows(panel));
            }
        });
        return publications;
    }

    /**
     * Restores all six player factions with distinct counts and an unused Roster card.
     *
     * @param data canonical reference data shared with the test artwork lifetime
     * @return Admirals containing the fixed usage scenario
     */
    private static Admirals admirals(GameData data) throws Exception {
        List<Admiral> admirals = new ArrayList<>();
        int count = 1;
        for (PlayerFaction faction : PlayerFaction.values()) {
            admirals.add(Admiral.restore(data, faction.name(), faction,
                    List.of(data.ship("Class F Shuttle")), List.of(), List.of(),
                    Map.of(data.ship("U.S.S. Enterprise"), count), true));
            count *= 2;
        }
        return Admirals.restore(data, admirals);
    }

    /** Returns immutable row observations through the public Swing model contract. */
    private static List<ShipUsageRow> rows(Container panel) {
        ListModel<?> model = children(panel, JList.class).getFirst().getModel();
        List<ShipUsageRow> rows = new ArrayList<>();
        for (int index = 0; index < model.getSize(); index++) {
            rows.add((ShipUsageRow) model.getElementAt(index));
        }
        return List.copyOf(rows);
    }

    /** Returns the deployment count for one named Ship in the visible snapshot. */
    private static int deploymentCount(List<ShipUsageRow> rows, String shipName) {
        return rows.stream()
                .filter(row -> row.ship().getName().equals(shipName))
                .findFirst().orElseThrow().deploymentCount();
    }

    /** Renders one combo-box item (-1 for the current selection) through its installed renderer. */
    @SuppressWarnings("unchecked")
    private static String renderedText(JComboBox<?> comboBox, int index) {
        JComboBox<Object> typed = (JComboBox<Object>) comboBox;
        Object value = index < 0 ? typed.getSelectedItem() : typed.getItemAt(index);
        Component component = typed.getRenderer().getListCellRendererComponent(
                new JList<Object>(), value, index, false, false);
        return component instanceof JLabel label ? label.getText() : String.valueOf(value);
    }

    /** Returns the names displayed to the player in list order. */
    private static List<String> names(Container panel) {
        return rows(panel).stream().map(row -> row.ship().getName()).toList();
    }

    /** Finds one visible control by its player-facing label. */
    private static AbstractButton button(Container panel, String label) {
        return children(panel, AbstractButton.class).stream()
                .filter(button -> label.equals(button.getText())).findFirst().orElseThrow();
    }

    /** Traverses public Swing components without accessing private presentation state. */
    private static <T extends Component> List<T> children(Container root, Class<T> type) {
        List<T> matches = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                matches.add(type.cast(child));
            }
            if (child instanceof Container container) {
                matches.addAll(children(container, type));
            }
        }
        return matches;
    }
}
