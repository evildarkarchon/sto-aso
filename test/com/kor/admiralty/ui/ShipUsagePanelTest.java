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
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.Deployment;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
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

    /** A Ship Filter choice persists through Admiral replacement and live usage clearing. */
    @Test
    void selectedFilterAndOrderingSurviveReplacementAndLiveUsageClear() throws Exception {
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
                    publications.clear();
                    admirals.getAdmirals().getLast().clearUsage();
                    assertEquals(List.of(List.of()), publications);
                    assertEquals(32, previous.getFirst().deploymentCount());
                    assertFalse(button(panel, "Small Craft").isSelected());
                    assertTrue(button(panel, LabelLeastUsed).isSelected());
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
    void constructionDisposeAndLiveCallbacksRequireEventThread() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        Ship bortas = gameData.ship("I.K.S. Bortas");
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            assertThrows(IllegalStateException.class, () -> new ShipUsagePanel(admirals, artwork));
            assertThrows(IllegalStateException.class, () -> new ShipUsagePanel(admirals, artwork, label -> true));
            ShipUsagePanel[] panel = new ShipUsagePanel[1];
            SwingUtilities.invokeAndWait(() -> {
                assertThrows(NullPointerException.class, () -> new ShipUsagePanel(admirals, artwork, null));
                panel[0] = new ShipUsagePanel(admirals, artwork);
            });
            Admiral tracked = admirals.getAdmirals().getFirst();
            assertThrows(IllegalStateException.class,
                    () -> tracked.addReusableShips(List.of(bortas), RosterState.ACTIVE));
            assertThrows(IllegalStateException.class, tracked::clearUsage);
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
                    Admiral fedAdmiral = admirals.getAdmirals().getFirst();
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
                    Admiral selectedAdmiral = admirals.getAdmirals().getFirst();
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
                    Admiral fedAdmiral = admirals.getAdmirals().getFirst(); // count 1, Federation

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

    /** Live reusable Roster edits update rows and Ship Artwork, skipping Active/Maintenance moves. */
    @Test
    void liveReusableRosterEditsUpdateRowsAndArtworkWithoutPublishingMaintenanceMoves() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Ship bortas = gameData.ship("I.K.S. Bortas");
        Admiral admiral = Admiral.restore(gameData, "Picard", PlayerFaction.Federation,
                List.of(), List.of(), List.of(), Map.of(enterprise, 5), true);
        Admirals admirals = Admirals.restore(gameData, List.of(admiral));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-reusable"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    List<List<ShipUsageRow>> publications = observe(panel);
                    assertEquals(List.of(new ShipUsageRow(enterprise, 5, false, false)), rows(panel));
                    assertSame(artwork.forShip(enterprise, ShipArtwork.Presentation.GENERIC),
                            renderedArtworkIcon(panel, 0));

                    // Adding a reusable copy of a historical-only Ship upgrades its row and artwork in 1 publication.
                    publications.clear();
                    admiral.addReusableShips(List.of(enterprise), RosterState.ACTIVE);
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(enterprise, 5, true, true)), rows(panel));
                    assertSame(artwork.forShip(enterprise, ShipArtwork.Presentation.SPECIFIC),
                            renderedArtworkIcon(panel, 0));

                    // Adding a new reusable Ship to Maintenance inserts a zero-usage row with specific artwork.
                    publications.clear();
                    admiral.addReusableShips(List.of(bortas), RosterState.MAINTENANCE);
                    assertEquals(1, publications.size());
                    assertEquals(List.of(
                            new ShipUsageRow(enterprise, 5, true, true),
                            new ShipUsageRow(bortas, 0, true, true)), rows(panel));
                    assertSame(artwork.forShip(bortas, ShipArtwork.Presentation.SPECIFIC),
                            renderedArtworkIcon(panel, 1));

                    // Moving reusable Ships between Active and Maintenance emits zero publications.
                    RosterCard enterpriseCard = admiral.getRoster().getActiveCards().getFirst();
                    publications.clear();
                    admiral.moveReusableCards(List.of(enterpriseCard), RosterState.MAINTENANCE);
                    assertEquals(0, publications.size());
                    RosterCard enterpriseInMaintenance = admiral.getRoster().getMaintenanceCards().stream()
                            .filter(card -> card.getShip().equals(enterprise)).findFirst().orElseThrow();
                    admiral.moveReusableCards(List.of(enterpriseInMaintenance), RosterState.ACTIVE);
                    assertEquals(0, publications.size());

                    // Removing an unused reusable Ship removes its row in 1 publication.
                    RosterCard bortasCard = admiral.getRoster().getMaintenanceCards().getFirst();
                    publications.clear();
                    admiral.removeReusableCards(List.of(bortasCard));
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(enterprise, 5, true, true)), rows(panel));

                    // Removing a historically used reusable Ship retains its count and downgrades artwork to generic.
                    RosterCard activeEnterprise = admiral.getRoster().getActiveCards().getFirst();
                    publications.clear();
                    admiral.removeReusableCards(List.of(activeEnterprise));
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(enterprise, 5, false, false)), rows(panel));
                    assertSame(artwork.forShip(enterprise, ShipArtwork.Presentation.GENERIC),
                            renderedArtworkIcon(panel, 0));
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Live One-Time Ship adjustments publish only on 0 <-> 1 membership boundaries when rows change. */
    @Test
    void liveOneTimeRosterEditsPublishOnlyBoundaryMembershipTransitions() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Ship runabout = gameData.ship("Danube Runabout");
        Ship shuttle = gameData.ship("Class F Shuttle");
        Admiral admiral = Admiral.restore(gameData, "Janeway", PlayerFaction.Federation,
                List.of(shuttle), List.of(), List.of(), Map.of(enterprise, 3), true);
        Admirals admirals = Admirals.restore(gameData, List.of(admiral));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-onetime"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // 0 -> 1 adds an absent One-Time Ship with generic Ship Artwork in 1 publication.
                    publications.clear();
                    admiral.adjustOneTimeShipQuantity(runabout, 1);
                    assertEquals(1, publications.size());
                    ShipUsageRow runaboutRow = rowByName(panel, "Danube Runabout");
                    assertEquals(new ShipUsageRow(runabout, 0, true, false), runaboutRow);
                    assertSame(artwork.forShip(runabout, ShipArtwork.Presentation.GENERIC),
                            renderedArtworkIcon(panel, rows(panel).indexOf(runaboutRow)));

                    // 1 -> 2 and 2 -> 1 emit zero publications.
                    publications.clear();
                    admiral.adjustOneTimeShipQuantity(runabout, 1);
                    admiral.adjustOneTimeShipQuantity(runabout, -1);
                    assertEquals(0, publications.size());

                    // 1 -> 0 removes an unused One-Time Ship in 1 publication.
                    publications.clear();
                    admiral.adjustOneTimeShipQuantity(runabout, -1);
                    assertEquals(1, publications.size());
                    assertFalse(names(panel).contains("Danube Runabout"));

                    // Historical-only Ship gaining/losing a One-Time copy flips inCurrentRoster on 0 <-> 1 only.
                    publications.clear();
                    admiral.adjustOneTimeShipQuantity(enterprise, 1);
                    assertEquals(1, publications.size());
                    assertEquals(new ShipUsageRow(enterprise, 3, true, false), rowByName(panel, "U.S.S. Enterprise"));
                    assertSame(artwork.forShip(enterprise, ShipArtwork.Presentation.GENERIC),
                            renderedArtworkIcon(panel, 0));

                    publications.clear();
                    admiral.adjustOneTimeShipQuantity(enterprise, 1);
                    admiral.adjustOneTimeShipQuantity(enterprise, -1);
                    assertEquals(0, publications.size());

                    publications.clear();
                    admiral.adjustOneTimeShipQuantity(enterprise, -1);
                    assertEquals(1, publications.size());
                    assertEquals(new ShipUsageRow(enterprise, 3, false, false), rowByName(panel, "U.S.S. Enterprise"));

                    // One-Time adjustments on a Ship already in the reusable Roster leave its row unchanged -> 0 pubs.
                    publications.clear();
                    admiral.adjustOneTimeShipQuantity(shuttle, 1);
                    admiral.adjustOneTimeShipQuantity(shuttle, -1);
                    assertEquals(0, publications.size());
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Direct clearUsage updates in-scope rows live, preserves filter/sort, and skips empty history. */
    @Test
    void liveDirectClearUsageUpdatesInScopeRowsAndIgnoresEmptyHistory() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Ship shuttle = gameData.ship("Class F Shuttle");
        Ship bortas = gameData.ship("I.K.S. Bortas");
        Admiral activeAdmiral = Admiral.restore(gameData, "Sisko", PlayerFaction.Federation,
                List.of(shuttle), List.of(), List.of(),
                Map.of(enterprise, 9, shuttle, 4), true);
        Admiral restoredZeroHistorical = Admiral.restore(gameData, "Dax", PlayerFaction.Federation,
                List.of(shuttle), List.of(), List.of(),
                Map.of(bortas, 0, shuttle, 0), true);
        Admiral restoredZeroRosterOnly = Admiral.restore(gameData, "Odo", PlayerFaction.Klingon,
                List.of(shuttle), List.of(), List.of(),
                Map.of(shuttle, 0), true);
        Admirals admirals = Admirals.restore(gameData,
                List.of(activeAdmiral, restoredZeroHistorical, restoredZeroRosterOnly));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-clear-direct"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // Select Sisko, switch to Least Used and filter out Klingon ships.
                    button(panel, LabelLeastUsed).doClick();
                    button(panel, "Klingon").doClick();
                    selector.setSelectedIndex(5);
                    assertEquals(List.of(
                            new ShipUsageRow(shuttle, 4, true, true),
                            new ShipUsageRow(enterprise, 9, false, false)), rows(panel));

                    publications.clear();
                    activeAdmiral.clearUsage();
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(shuttle, 0, true, true)), rows(panel));
                    assertFalse(button(panel, "Klingon").isSelected());
                    assertTrue(button(panel, LabelLeastUsed).isSelected());

                    // Clearing already-empty usage is a silent no-op with zero publications.
                    publications.clear();
                    activeAdmiral.clearUsage();
                    assertEquals(0, publications.size());

                    // Re-enable Klingon filter and verify restored zero-count historical-only row drops on clear.
                    button(panel, "Klingon").doClick();
                    selector.setSelectedIndex(6);
                    assertEquals(List.of("Class F Shuttle", "I.K.S. Bortas"), names(panel));
                    publications.clear();
                    restoredZeroHistorical.clearUsage();
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(shuttle, 0, true, true)), rows(panel));

                    // Clearing restored zero-count usage for a Ship already in the Roster leaves rows identical -> 0 pubs.
                    selector.setSelectedIndex(7);
                    assertEquals(List.of(new ShipUsageRow(shuttle, 0, true, true)), rows(panel));
                    publications.clear();
                    restoredZeroRosterOnly.clearUsage();
                    assertEquals(0, publications.size());
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Deploying a Solution publishes updated counts and Roster state once despite both events firing. */
    @Test
    void liveDeploymentUpdatesCountsAndRosterInSinglePublication() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Ship runabout = gameData.ship("Danube Runabout");
        Admiral reusableAdmiral = Admiral.restore(gameData, "Archer", PlayerFaction.Federation,
                List.of(enterprise), List.of(), List.of(), Map.of(enterprise, 2), true);
        Admiral oneTimeAdmiral = Admiral.restore(gameData, "Pike", PlayerFaction.Federation,
                List.of(), List.of(), List.of(runabout, runabout), Map.of(), true);
        Admirals admirals = Admirals.restore(gameData, List.of(reusableAdmiral, oneTimeAdmiral));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-deploy"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                try {
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // Reusable deployment on Archer: strictly 1 publication, count 2 -> 3, filter & sort preserved.
                    button(panel, LabelLeastUsed).doClick();
                    button(panel, "Klingon").doClick();
                    selector.setSelectedIndex(5);
                    reusableAdmiral.setAssignment(0, Assignment.empty().withRequirements(10, 10, 10, 0));
                    CompositeSolution reusableSolution = reusableAdmiral.solveAssignments().getFirst();
                    publications.clear();
                    assertInstanceOf(Deployment.class, reusableAdmiral.deploySolution(reusableSolution));
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(enterprise, 3, true, true)), rows(panel));
                    assertSame(artwork.forShip(enterprise, ShipArtwork.Presentation.SPECIFIC),
                            renderedArtworkIcon(panel, 0));
                    assertFalse(button(panel, "Klingon").isSelected());
                    assertTrue(button(panel, LabelLeastUsed).isSelected());

                    // One-Time deployments on Pike: 2 -> 1 stays inCurrentRoster; 1 -> 0 becomes historical-only.
                    selector.setSelectedIndex(6);
                    oneTimeAdmiral.setAssignment(0, Assignment.empty().withRequirements(1, 1, 1, 0));
                    CompositeSolution firstOneTime = oneTimeAdmiral.solveAssignments().getFirst();
                    publications.clear();
                    assertInstanceOf(Deployment.class, oneTimeAdmiral.deploySolution(firstOneTime));
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(runabout, 1, true, false)), rows(panel));
                    assertSame(artwork.forShip(runabout, ShipArtwork.Presentation.GENERIC),
                            renderedArtworkIcon(panel, 0));

                    CompositeSolution lastOneTime = oneTimeAdmiral.solveAssignments().getFirst();
                    publications.clear();
                    assertInstanceOf(Deployment.class, oneTimeAdmiral.deploySolution(lastOneTime));
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(runabout, 2, false, false)), rows(panel));
                    assertSame(artwork.forShip(runabout, ShipArtwork.Presentation.GENERIC),
                            renderedArtworkIcon(panel, 0));
                } finally {
                    panel.dispose();
                }
            });
        }
    }

    /** Clear usage batches multi-Admiral clears locally, syncs other open panels live, and survives re-entrant dispose. */
    @Test
    void clearUsageBatchesLocalMultiAdmiralClearWhileSyncingSecondOpenPanelLive() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Ship shuttle = gameData.ship("Class F Shuttle");
        Admiral fed = Admiral.restore(gameData, "Fed", PlayerFaction.Federation,
                List.of(shuttle), List.of(), List.of(), Map.of(enterprise, 5), true);
        Admiral romFed = Admiral.restore(gameData, "RomFed", PlayerFaction.RomulanFed,
                List.of(shuttle), List.of(), List.of(), Map.of(enterprise, 7), true);
        Admiral kdf = Admiral.restore(gameData, "Kdf", PlayerFaction.Klingon,
                List.of(shuttle), List.of(), List.of(), Map.of(enterprise, 11), true);
        Admirals admirals = Admirals.restore(gameData, List.of(fed, romFed, kdf));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-batch"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                ShipUsagePanel primary = new ShipUsagePanel(admirals, artwork, label -> true);
                ShipUsagePanel secondary = new ShipUsagePanel(admirals, artwork, label -> true);
                try {
                    JComboBox<?> primarySelector = children(primary, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> primaryPublications = observe(primary);
                    List<List<ShipUsageRow>> secondaryPublications = observe(secondary);

                    // Primary clears Federation Admirals (fed + romFed): strictly 1 local publication;
                    // secondary (All Admirals) updates live to kdf's remaining count (11).
                    primarySelector.setSelectedIndex(1);
                    primaryPublications.clear();
                    secondaryPublications.clear();
                    button(primary, LabelClearUsageData).doClick();
                    assertEquals(1, primaryPublications.size());
                    assertEquals(List.of(new ShipUsageRow(shuttle, 0, true, true)), rows(primary));
                    assertEquals(List.of(new ShipUsageRow(shuttle, 0, true, true)), primaryPublications.getFirst());
                    assertEquals(11, deploymentCount(rows(secondary), "U.S.S. Enterprise"));
                    assertFalse(secondaryPublications.isEmpty());

                    // Re-entrant dispose during the clear loop stops cleanly without throwing or republishing.
                    primarySelector.setSelectedIndex(0);
                    primaryPublications.clear();
                    secondaryPublications.clear();
                    kdf.addPropertyChangeListener(event -> {
                        if (Admiral.PROP_USAGE.equals(event.getPropertyName())) {
                            primary.dispose();
                        }
                    });
                    assertDoesNotThrow(() -> button(primary, LabelClearUsageData).doClick());
                    assertEquals(0, primaryPublications.size());
                    assertEquals(List.of(new ShipUsageRow(shuttle, 0, true, true)), rows(secondary));
                    assertEquals(1, secondaryPublications.size());
                } finally {
                    primary.dispose();
                    secondary.dispose();
                }
            });
        }
    }

    /** Live Roster edits, deployments, and usage clears obey scope isolation and dynamic Admiral lifecycle. */
    @Test
    void liveRosterDeploymentAndUsageMutationsRespectActiveScopeAndDynamicAdmirals() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Ship enterprise = gameData.ship("U.S.S. Enterprise");
        Ship bortas = gameData.ship("I.K.S. Bortas");
        Ship runabout = gameData.ship("Danube Runabout");
        Admiral fedA = Admiral.restore(gameData, "FedA", PlayerFaction.Federation,
                List.of(enterprise), List.of(), List.of(), Map.of(enterprise, 2), true);
        Admiral fedB = Admiral.restore(gameData, "FedB", PlayerFaction.RomulanFed,
                List.of(enterprise), List.of(), List.of(), Map.of(enterprise, 3), true);
        Admiral kdf = Admiral.restore(gameData, "Kdf", PlayerFaction.Klingon,
                List.of(bortas), List.of(), List.of(), Map.of(bortas, 4), true);
        Admirals admirals = Admirals.restore(gameData, List.of(fedA, fedB, kdf));

        AtomicReference<ShipUsagePanel> panelRef = new AtomicReference<>();
        AtomicReference<Admiral> removedDynamicRef = new AtomicReference<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-scopes"), gameData)) {
            try {
                SwingUtilities.invokeAndWait(() -> {
                    ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork);
                    panelRef.set(panel);
                    JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                    List<List<ShipUsageRow>> publications = observe(panel);

                    // Select Federation Admirals: out-of-scope Klingon Roster, deploy, and clear emit 0 pubs.
                    selector.setSelectedIndex(1);
                    assertEquals(List.of(new ShipUsageRow(enterprise, 5, true, true)), rows(panel));

                    kdf.setAssignment(0, Assignment.empty().withRequirements(10, 10, 10, 0));
                    CompositeSolution kdfSolution = kdf.solveAssignments().getFirst();
                    publications.clear();
                    assertInstanceOf(Deployment.class, kdf.deploySolution(kdfSolution));
                    kdf.adjustOneTimeShipQuantity(runabout, 1);
                    kdf.clearUsage();
                    assertEquals(0, publications.size());

                    // Multi-Admiral reusable Roster membership in Federation group: removing from fedA keeps
                    // inReusableRoster=true (0 pubs); removing from fedB downgrades to generic artwork (1 pub).
                    publications.clear();
                    fedA.removeReusableCards(List.of(fedA.getRoster().getActiveCards().getFirst()));
                    assertEquals(0, publications.size());
                    assertTrue(rowByName(panel, "U.S.S. Enterprise").inReusableRoster());

                    fedB.removeReusableCards(List.of(fedB.getRoster().getActiveCards().getFirst()));
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(enterprise, 5, false, false)), rows(panel));
                    assertSame(artwork.forShip(enterprise, ShipArtwork.Presentation.GENERIC),
                            renderedArtworkIcon(panel, 0));

                    // Single Admiral scope (fedA): edits on fedB and kdf emit 0 pubs; edits on fedA publish live.
                    selector.setSelectedIndex(5);
                    publications.clear();
                    fedB.addReusableShips(List.of(enterprise), RosterState.ACTIVE);
                    fedB.clearUsage();
                    kdf.addReusableShips(List.of(runabout), RosterState.ACTIVE);
                    assertEquals(0, publications.size());

                    fedA.addReusableShips(List.of(enterprise), RosterState.ACTIVE);
                    assertEquals(1, publications.size());
                    assertEquals(List.of(new ShipUsageRow(enterprise, 2, true, true)), rows(panel));

                    // Dynamic Admiral added while panel is open gains full live Roster, deploy, and clear sync.
                    selector.setSelectedIndex(0); // All Admirals
                    Admiral dynamic = admirals.addAdmiral();
                    dynamic.setName("Dynamic");

                    publications.clear();
                    dynamic.addReusableShips(List.of(bortas), RosterState.ACTIVE);
                    assertEquals(0, publications.size()); // bortas already in kdf's reusable Roster with count 0
                    dynamic.addReusableShips(List.of(gameData.ship("R.R.W. Dhelan")), RosterState.ACTIVE);
                    assertEquals(1, publications.size());
                    assertEquals(new ShipUsageRow(gameData.ship("R.R.W. Dhelan"), 0, true, true),
                            rowByName(panel, "R.R.W. Dhelan"));

                    dynamic.setAssignment(0, Assignment.empty().withRequirements(10, 10, 10, 0));
                    CompositeSolution dynamicSolution = dynamic.solveAssignments().getFirst();
                    publications.clear();
                    assertInstanceOf(Deployment.class, dynamic.deploySolution(dynamicSolution));
                    assertEquals(1, publications.size());
                    assertTrue(deploymentCount(rows(panel), "R.R.W. Dhelan") == 1
                            || deploymentCount(rows(panel), "I.K.S. Bortas") == 1);

                    publications.clear();
                    dynamic.clearUsage();
                    assertEquals(1, publications.size());
                    assertEquals(0, deploymentCount(rows(panel), "R.R.W. Dhelan"));
                    assertEquals(0, deploymentCount(rows(panel), "I.K.S. Bortas"));

                    // Removing dynamic Admiral detaches both listeners; later mutations emit 0 pubs.
                    admirals.removeAdmiral(dynamic);
                    publications.clear();
                    dynamic.addReusableShips(List.of(gameData.ship("Jem'Hadar Vanguard Carrier")), RosterState.ACTIVE);
                    dynamic.adjustOneTimeShipQuantity(runabout, 1);
                    dynamic.setAssignment(0, Assignment.empty().withRequirements(10, 10, 10, 0));
                    CompositeSolution detachedSolution = dynamic.solveAssignments().getFirst();
                    assertInstanceOf(Deployment.class, dynamic.deploySolution(detachedSolution));
                    dynamic.clearUsage();
                    assertEquals(0, publications.size());
                    assertFalse(names(panel).contains("Jem'Hadar Vanguard Carrier"));

                    // Re-seed non-empty usage so off-EDT clearUsage() genuinely fires PROP_USAGE.
                    dynamic.adjustOneTimeShipQuantity(runabout, 1);
                    dynamic.setAssignment(0, Assignment.empty().withRequirements(1, 1, 1, 0));
                    assertInstanceOf(Deployment.class,
                            dynamic.deploySolution(dynamic.solveAssignments().getFirst()));
                    assertFalse(dynamic.getUsageCounts().isEmpty());
                    removedDynamicRef.set(dynamic);
                });

                // While the panel is still live (not disposed), off-EDT mutations on a still-tracked
                // Admiral throw IllegalStateException, whereas off-EDT Roster and usage mutations on
                // the dynamically removed Admiral succeed without throwing—proving both listeners detached.
                Ship shuttle = gameData.ship("Class F Shuttle");
                assertFalse(fedA.getUsageCounts().isEmpty());
                assertThrows(IllegalStateException.class,
                        () -> fedA.addReusableShips(List.of(shuttle), RosterState.ACTIVE));
                assertThrows(IllegalStateException.class, fedA::clearUsage);

                Admiral removedDynamic = removedDynamicRef.get();
                AtomicInteger detachedRosterEvents = new AtomicInteger();
                AtomicInteger detachedUsageEvents = new AtomicInteger();
                removedDynamic.addRosterChangeListener(change -> detachedRosterEvents.incrementAndGet());
                removedDynamic.addPropertyChangeListener(event -> {
                    if (Admiral.PROP_USAGE.equals(event.getPropertyName())) {
                        detachedUsageEvents.incrementAndGet();
                    }
                });
                assertDoesNotThrow(() -> removedDynamic.addReusableShips(List.of(shuttle), RosterState.ACTIVE));
                assertDoesNotThrow(removedDynamic::clearUsage);
                assertEquals(1, detachedRosterEvents.get());
                assertEquals(1, detachedUsageEvents.get());
                assertTrue(removedDynamic.getUsageCounts().isEmpty());
            } finally {
                ShipUsagePanel panel = panelRef.get();
                if (panel != null) {
                    SwingUtilities.invokeAndWait(panel::dispose);
                }
            }
        }
    }

    /** Dispose is idempotent, detaches all listeners (including added Admirals), and disables callbacks. */
    @Test
    void disposeDetachesAllListenersAndMakesSubsequentOperationsNoOps() throws Exception {
        GameData gameData = GameData.load(Path.of("test/resources/gamedata"));
        Admirals admirals = admirals(gameData);
        Ship bortas = gameData.ship("I.K.S. Bortas");
        Ship runabout = gameData.ship("Danube Runabout");
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("usage-artwork"), gameData)) {
            SwingUtilities.invokeAndWait(() -> {
                AtomicInteger confirmationCalls = new AtomicInteger();
                ShipUsagePanel panel = new ShipUsagePanel(admirals, artwork, label -> {
                    confirmationCalls.incrementAndGet();
                    return true;
                });
                JComboBox<?> selector = children(panel, JComboBox.class).getFirst();
                List<List<ShipUsageRow>> publications = observe(panel);

                // Add a dynamic Admiral after construction so dispose must detach both of its listeners too.
                Admiral initialAdmiral = admirals.getAdmirals().getFirst();
                Admiral dynamicAdmiral = admirals.addAdmiral();
                dynamicAdmiral.addReusableShips(List.of(bortas), RosterState.ACTIVE);
                int itemCountBeforeDispose = selector.getItemCount();

                panel.dispose();
                assertDoesNotThrow(panel::dispose);

                publications.clear();
                button(panel, LabelDefaultSort).doClick();
                button(panel, LabelMostUsed).doClick();
                button(panel, LabelLeastUsed).doClick();
                button(panel, LabelClearUsageData).doClick();
                assertEquals(0, confirmationCalls.get());
                assertFalse(initialAdmiral.getUsageCounts().isEmpty());

                // Post-dispose Roster edits, deployments, usage clears, and membership edits emit 0 publications.
                initialAdmiral.setName("Renamed After Dispose");
                initialAdmiral.setFaction(PlayerFaction.Klingon);
                initialAdmiral.addReusableShips(List.of(bortas), RosterState.ACTIVE);
                initialAdmiral.adjustOneTimeShipQuantity(runabout, 1);
                initialAdmiral.setAssignment(0, Assignment.empty().withRequirements(10, 10, 10, 0));
                assertInstanceOf(Deployment.class,
                        initialAdmiral.deploySolution(initialAdmiral.solveAssignments().getFirst()));
                initialAdmiral.clearUsage();

                dynamicAdmiral.setName("Dynamic Renamed After Dispose");
                dynamicAdmiral.setFaction(PlayerFaction.RomulanKDF);
                dynamicAdmiral.adjustOneTimeShipQuantity(runabout, 1);
                dynamicAdmiral.setAssignment(0, Assignment.empty().withRequirements(10, 10, 10, 0));
                assertInstanceOf(Deployment.class,
                        dynamicAdmiral.deploySolution(dynamicAdmiral.solveAssignments().getFirst()));
                dynamicAdmiral.clearUsage();

                admirals.addAdmiral();
                admirals.removeAdmiral(dynamicAdmiral);

                assertEquals(0, publications.size());
                assertEquals(itemCountBeforeDispose, selector.getItemCount());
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

    /** Returns the visible usage row for one named Ship. */
    private static ShipUsageRow rowByName(Container panel, String shipName) {
        return rows(panel).stream()
                .filter(row -> row.ship().getName().equals(shipName))
                .findFirst().orElseThrow();
    }

    /** Renders one usage row through the list's installed cell renderer and returns its artwork icon. */
    @SuppressWarnings("unchecked")
    private static Icon renderedArtworkIcon(Container panel, int rowIndex) {
        JList<ShipUsageRow> list = (JList<ShipUsageRow>) children(panel, JList.class).getFirst();
        ShipUsageRow row = list.getModel().getElementAt(rowIndex);
        Component rendered = list.getCellRenderer()
                .getListCellRendererComponent(list, row, rowIndex, false, false);
        assertInstanceOf(Container.class, rendered);
        return children((Container) rendered, JLabel.class).stream()
                .map(JLabel::getIcon)
                .filter(icon -> icon != null)
                .findFirst()
                .orElseThrow();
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
