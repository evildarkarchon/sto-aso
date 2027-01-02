/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.base.controls.Sidebar;
import atlantafx.base.controls.SidebarNav;
import atlantafx.base.controls.SidebarSection;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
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
import com.kor.admiralty.ui.workspace.AdmiralWorkspace;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;
import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless Glass tests for {@link AdmiralWorkspaceHost}: {@code IdentityHashMap}
 * live Sidebar name & Active/Maintenance pill sync without rebuilding items,
 * lazy construction & retention of {@link AdmiralWorkspace}s, {@code New Admiral}
 * creation, host-owned Cancel-default deletion sequence, zero-Admiral transition,
 * FX-thread confinement, and idempotent disposal (#117, #127, ADR-0009).
 */
@FxTest
class AdmiralWorkspaceHostTest {

    @TempDir
    Path scratch;

    @Test
    void constructionAndOperationsRequireFxApplicationThread() {
        GameData data = sampleGameData();
        Admirals admirals = new Admirals(data);
        Admiral initial = admirals.getAdmirals().getFirst();

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(scratch.resolve("fx-thread"), data, List.of())) {
            Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar = FxToolkitExtension.fxCall(Sidebar::new);
            SidebarNav<AdmiralWorkspaceHost.NavTarget> addNav = new SidebarNav<>(LabelNewAdmiral);
            addNav.setValue(new AdmiralWorkspaceHost.AddAdmiralTarget());

            assertThrows(IllegalStateException.class, () -> new AdmiralWorkspaceHost(
                    sidebar, addNav, admirals, data, scratch, artwork, a -> {}, () -> {}, a -> false));

            AdmiralWorkspaceHost host = FxToolkitExtension.fxCall(() -> {
                sidebar.getItems().setAll(List.of(new SidebarSection<>(LabelAdmirals), addNav));
                return new AdmiralWorkspaceHost(
                        sidebar, addNav, admirals, data, scratch, artwork, a -> {}, () -> {}, a -> false);
            });
            try {
                assertAll(
                        () -> assertThrows(IllegalStateException.class, () -> host.workspaceFor(initial)),
                        () -> assertThrows(IllegalStateException.class, host::createNewAdmiral),
                        () -> assertThrows(IllegalStateException.class, () -> host.deleteAdmiral(initial)),
                        () -> assertThrows(IllegalStateException.class, host::dispose));
            } finally {
                FxToolkitExtension.fxRunAndWait(host::dispose);
            }
        }
    }

    @Test
    void lazilyConstructsRetainsWorkspacesAndSyncsSidebarInPlaceWithoutRebuilding() {
        GameData data = sampleGameData();
        Ship cruiser = data.ship("Cruiser");
        Ship escort = data.ship("Escort");
        Admiral picard = Admiral.restore(
                data, "Picard", PlayerFaction.Federation,
                List.of(cruiser), List.of(escort), List.of(), Map.of(), true);
        Admiral martok = Admiral.restore(
                data, "Martok", PlayerFaction.Klingon,
                List.of(), List.of(), List.of(), Map.of(), true);
        Admirals admirals = Admirals.restore(data, List.of(picard, martok));

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                scratch.resolve("lazy-sync"), data, List.of(cruiser, escort))) {
            FxToolkitExtension.fxRunAndWait(() -> {
                Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar = new Sidebar<>();
                SidebarNav<AdmiralWorkspaceHost.NavTarget> addNav = new SidebarNav<>(LabelNewAdmiral);
                addNav.setValue(new AdmiralWorkspaceHost.AddAdmiralTarget());
                sidebar.getItems().setAll(List.of(new SidebarSection<>(LabelAdmirals), addNav));

                AdmiralWorkspaceHost host = new AdmiralWorkspaceHost(
                        sidebar, addNav, admirals, data, scratch, artwork, a -> {}, () -> {}, a -> false);
                SidebarNav<AdmiralWorkspaceHost.NavTarget> picardNav = null;
                try {
                    // Lazy: zero workspaces constructed upfront
                    assertAll(
                            () -> assertFalse(host.hasInstantiatedWorkspace(picard)),
                            () -> assertFalse(host.hasInstantiatedWorkspace(martok)),
                            () -> assertEquals(4, sidebar.getItems().size(), "Section + 2 Admirals + New Admiral"));

                    picardNav = host.navItemFor(picard);
                    SidebarNav<AdmiralWorkspaceHost.NavTarget> resolvedPicardNav = picardNav;
                    SidebarNav<AdmiralWorkspaceHost.NavTarget> martokNav = host.navItemFor(martok);
                    assertAll(
                            () -> assertEquals("Picard", resolvedPicardNav.getText()),
                            () -> assertEquals("1/1", ((Label) resolvedPicardNav.getAccessory()).getText()),
                            () -> assertEquals("Martok", martokNav.getText()),
                            () -> assertEquals("0/0", ((Label) martokNav.getAccessory()).getText()));

                    // Live rename updates SidebarNav IN PLACE (same SidebarNav instance, "(Unnamed Admiral)" on blank)
                    picard.setName("   ");
                    assertAll(
                            () -> assertSame(resolvedPicardNav, host.navItemFor(picard)),
                            () -> assertEquals(LabelUnnamedAdmiral, resolvedPicardNav.getText()));
                    picard.setName("Jean-Luc");
                    assertEquals("Jean-Luc", resolvedPicardNav.getText());

                    // Live Roster change updates Active/Maintenance pill IN PLACE without rebuilding
                    picard.moveReusableCards(List.of(picard.getRoster().getMaintenanceCards().getFirst()), RosterState.ACTIVE);
                    assertAll(
                            () -> assertSame(resolvedPicardNav, host.navItemFor(picard)),
                            () -> assertEquals("2/0", ((Label) resolvedPicardNav.getAccessory()).getText()));

                    // Lazy construction + retention across switches
                    AdmiralWorkspace firstWorkspace = host.workspaceFor(picard);
                    assertTrue(host.hasInstantiatedWorkspace(picard));
                    assertFalse(host.hasInstantiatedWorkspace(martok));
                    assertSame(firstWorkspace, host.workspaceFor(picard),
                            "Workspace must be retained across Sidebar switches");
                } finally {
                    host.dispose();
                    host.dispose();
                }

                // After dispose, domain mutations must no longer mutate Sidebar items
                picard.setName("Post-Dispose Name");
                assertEquals("Jean-Luc", picardNav.getText());
            });
        }
    }

    @Test
    void createAndDeleteAdmiralFollowHostOwnershipAndZeroAdmiralTransition() {
        GameData data = sampleGameData();
        Admirals admirals = new Admirals(data);
        Admiral first = admirals.getAdmirals().getFirst();
        first.setName("First");

        AtomicBoolean approveDelete = new AtomicBoolean(false);
        List<Admiral> selected = new ArrayList<>();
        AtomicInteger emptyCallbacks = new AtomicInteger();

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(scratch.resolve("lifecycle"), data, List.of())) {
            FxToolkitExtension.fxRunAndWait(() -> {
                Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar = new Sidebar<>();
                SidebarNav<AdmiralWorkspaceHost.NavTarget> addNav = new SidebarNav<>(LabelNewAdmiral);
                addNav.setValue(new AdmiralWorkspaceHost.AddAdmiralTarget());
                sidebar.getItems().setAll(List.of(new SidebarSection<>(LabelAdmirals), addNav));

                AdmiralWorkspaceHost host = new AdmiralWorkspaceHost(
                        sidebar,
                        addNav,
                        admirals,
                        data,
                        scratch,
                        artwork,
                        selected::add,
                        emptyCallbacks::incrementAndGet,
                        admiral -> approveDelete.get());
                try {
                    // Create New Admiral -> inserted before New Admiral, selected immediately
                    Admiral created = host.createNewAdmiral();
                    assertAll(
                            () -> assertEquals(2, admirals.getAdmirals().size()),
                            () -> assertEquals(LabelNewAdmiral, created.getName()),
                            () -> assertEquals(PlayerFaction.Federation, created.getFaction()),
                            () -> assertTrue(created.getPrioritizeActive()),
                            () -> assertSame(created, selected.getLast()),
                            () -> assertEquals(sidebar.getItems().indexOf(addNav) - 1,
                                    sidebar.getItems().indexOf(host.navItemFor(created))));

                    AdmiralWorkspace createdWorkspace = host.workspaceFor(created);
                    assertFalse(createdWorkspace.isDisabled());

                    // Declining delete keeps everything intact
                    approveDelete.set(false);
                    assertFalse(host.deleteAdmiral(created));
                    assertAll(
                            () -> assertEquals(2, admirals.getAdmirals().size()),
                            () -> assertFalse(createdWorkspace.isDisabled()),
                            () -> assertNotNull(host.navItemFor(created)));

                    // Confirming delete detaches listeners, disposes workspace, removes from Sidebar & Admirals
                    approveDelete.set(true);
                    assertTrue(host.deleteAdmiral(created));
                    assertAll(
                            () -> assertEquals(List.of(first), admirals.getAdmirals()),
                            () -> assertTrue(createdWorkspace.isDisabled(), "Deleted Admiral's workspace must be disposed"),
                            () -> assertNull(host.navItemFor(created)),
                            () -> assertSame(first, selected.getLast()),
                            () -> assertEquals(0, emptyCallbacks.get()));

                    // Deleting last Admiral invokes onNoAdmiralsRemaining
                    assertTrue(host.deleteAdmiral(first));
                    assertAll(
                            () -> assertTrue(admirals.getAdmirals().isEmpty()),
                            () -> assertEquals(1, emptyCallbacks.get()),
                            () -> assertEquals(2, sidebar.getItems().size(), "Only Section + New Admiral remain"));
                } finally {
                    host.dispose();
                }
            });
        }
    }

    @Test
    void deletionConfirmationDialogUsesUnnamedFallbackAndCancelDefaultDangerAction() {
        GameData data = sampleGameData();
        Admiral blankNamed = new Admiral(data);
        blankNamed.setName("   ");
        AtomicReference<Boolean> result = new AtomicReference<>();

        FxToolkitExtension.fxRunAndWait(() -> {
            Parent content = AdmiralWorkspaceHost.buildDeletionConfirmationContent(blankNamed, result::set);
            FxTestNodes.mountInScene(content, 440, 200);

            boolean containsUnnamedFallback = FxTestNodes.descendants(content, Label.class).stream()
                    .anyMatch(l -> l.getText() != null && l.getText().contains(LabelUnnamedAdmiral));
            Button cancelBtn = findButton(content, LabelCancel);
            Button deleteBtn = findButton(content, "Delete Admiral");

            assertAll(
                    () -> assertTrue(containsUnnamedFallback, "Blank-named Admiral must display (Unnamed Admiral)"),
                    () -> assertTrue(cancelBtn.isDefaultButton(), "Cancel must be defaultButton"),
                    () -> assertTrue(cancelBtn.isCancelButton(), "Cancel must be cancelButton"),
                    () -> assertFalse(deleteBtn.isDefaultButton(), "Delete Admiral must NOT be defaultButton"),
                    () -> assertTrue(deleteBtn.getStyleClass().contains("aso-danger-button")));

            cancelBtn.fire();
            assertEquals(Boolean.FALSE, result.get());

            deleteBtn.fire();
            assertEquals(Boolean.TRUE, result.get());
        });
    }

    private static GameData sampleGameData() {
        Ship cruiser = new Ship(
                ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng,
                "Cruiser", 50, 40, 30, SpecialAbility.none(), StarshipTrait.none());
        Ship escort = new Ship(
                ShipFaction.Federation, Tier.Tier5, Rarity.Rare, Role.Tac,
                "Escort", 20, 60, 20, SpecialAbility.none(), StarshipTrait.none());
        return GameData.builder().ships(List.of(cruiser, escort)).build();
    }

    private static Button findButton(Parent root, String label) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: " + label));
    }
}
