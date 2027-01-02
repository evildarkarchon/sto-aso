/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterChangeListener;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.EventReward;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.ShipPriority;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.cards.ShipCardView;
import com.kor.admiralty.ui.workspace.AdmiralWorkspaceDialogs.RosterFileOutcome;
import javafx.application.ColorScheme;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies {@link AdmiralWorkspace} and its package-private projection, actions,
 * dialogs, Pivot tabs, Roster transfers, Assignment lifecycle, and keyboard shortcuts.
 */
@FxTest
class AdmiralWorkspaceTest {

    @TempDir
    Path tempDir;

    private final List<ShipArtwork> openedArtwork = new ArrayList<>();
    private final List<AdmiralWorkspace> openedWorkspaces = new ArrayList<>();

    @AfterEach
    void closeArtwork() {
        if (!openedWorkspaces.isEmpty()) {
            FxToolkitExtension.fxRunAndWait(() -> {
                openedWorkspaces.forEach(AdmiralWorkspace::dispose);
                openedWorkspaces.clear();
            });
        }
        openedArtwork.forEach(ShipArtwork::close);
        openedArtwork.clear();
    }

    private ShipArtwork offlineArtwork(GameData data) {
        ShipArtwork artwork = ShipArtworkTestFixture.offline(tempDir.resolve("art-" + openedArtwork.size()), data, List.of());
        openedArtwork.add(artwork);
        return artwork;
    }

    private static GameData sampleGameData() {
        Ship fedCruiser = new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng,
                "U.S.S. Enterprise-F", 80, 50, 30, SpecialAbility.none(),
                new StarshipTrait("Command Frequency", "Passive", "Reduces fleet support cooldown."));
        Ship kdfRaider = new Ship(ShipFaction.Klingon, Tier.Tier6, Rarity.VeryRare, Role.Tac,
                "I.K.S. Kor Bird-of-Prey", 30, 90, 20, SpecialAbility.none(),
                new StarshipTrait("Withering Barrage", "Passive", "Extends Cannon: Scatter Volley."));
        Ship romWarbird = new Ship(ShipFaction.Romulan, Tier.Tier5, Rarity.Rare, Role.Sci,
                "Dhelan Warbird", 20, 30, 80, SpecialAbility.none(), StarshipTrait.none());
        Ship shuttle = new Ship(ShipFaction.Universal, Tier.SmallCraft, Rarity.Common, Role.Smc,
                "Danube Runabout", 10, 10, 10, SpecialAbility.none(), StarshipTrait.none());
        AssignmentTemplate patrol = new AssignmentTemplate("Sector Patrol", Rarity.Rare, 40, 30, 20, 1, 0);
        AssignmentTemplate assault = new AssignmentTemplate("Deep Space Assault", Rarity.Epic, 120, 120, 120, 4, 0);
        Event ionStorm = new Event("Ion Storm", -10, 20, 10, 15, EventReward.None);
        return GameData.builder()
                .ships(List.of(fedCruiser, kdfRaider, romWarbird, shuttle))
                .renamedShips(Map.of("Old Enterprise", "U.S.S. Enterprise-F"))
                .assignmentTemplates(List.of(patrol, assault))
                .events(List.of(ionStorm))
                .build();
    }

    @Test
    void workspaceViewValidatesInputsBoundsAndSlotCount() {
        GameData data = sampleGameData();
        Admiral admiral = new Admiral(data);
        List<Assignment> validSlots = admiral.getAssignments();

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new AdmiralWorkspaceView(null, PlayerFaction.Federation, true, 1, validSlots, admiral.getRoster())),
                () -> assertThrows(NullPointerException.class,
                        () -> new AdmiralWorkspaceView("Picard", null, true, 1, validSlots, admiral.getRoster())),
                () -> assertThrows(NullPointerException.class,
                        () -> new AdmiralWorkspaceView("Picard", PlayerFaction.Federation, true, 1, null, admiral.getRoster())),
                () -> assertThrows(NullPointerException.class,
                        () -> new AdmiralWorkspaceView("Picard", PlayerFaction.Federation, true, 1, validSlots, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> new AdmiralWorkspaceView("Picard", PlayerFaction.Federation, true, 1,
                                Arrays.asList(Assignment.empty(), null, Assignment.empty()), admiral.getRoster())),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AdmiralWorkspaceView("Picard", PlayerFaction.Federation, true, 0, validSlots, admiral.getRoster())),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AdmiralWorkspaceView("Picard", PlayerFaction.Federation, true, 4, validSlots, admiral.getRoster())),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AdmiralWorkspaceView("Picard", PlayerFaction.Federation, true, 1,
                                List.of(Assignment.empty()), admiral.getRoster())));

        AdmiralWorkspaceView view = new AdmiralWorkspaceView(
                "Picard", PlayerFaction.Federation, true, 2, validSlots, admiral.getRoster());
        assertEquals("Picard", view.name());
        assertEquals(2, view.assignmentCount());
        assertThrows(UnsupportedOperationException.class, () -> view.assignments().clear());
    }

    @Test
    void workspaceActionsEnforceFxThreadAndGateOperationsWhenRejected() {
        GameData data = sampleGameData();
        Admiral admiral = new Admiral(data);
        Ship cruiser = data.ship("U.S.S. Enterprise-F");
        admiral.addReusableShips(List.of(cruiser), RosterState.ACTIVE);
        admiral.setAssignment(0, Assignment.empty().withRequirements(20, 0, 0, 0));
        RosterCard activeCard = admiral.getRoster().getActiveCards().getFirst();
        CompositeSolution solution = admiral.solveAssignments().getFirst();

        assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceActions(null, () -> true));
        assertThrows(NullPointerException.class, () -> new AdmiralWorkspaceActions(admiral, null));

        AtomicBoolean accepted = new AtomicBoolean(false);
        AdmiralWorkspaceActions actions = new AdmiralWorkspaceActions(admiral, accepted::get);

        // Off-FX-thread calls must reject every operation with IllegalStateException
        assertAll(
                () -> assertThrows(IllegalStateException.class,
                        () -> actions.moveReusableCards(List.of(activeCard), RosterState.MAINTENANCE)),
                () -> assertThrows(IllegalStateException.class,
                        () -> actions.addReusableShips(List.of(cruiser), RosterState.ACTIVE)),
                () -> assertThrows(IllegalStateException.class,
                        () -> actions.removeReusableCards(List.of(activeCard))),
                () -> assertThrows(IllegalStateException.class,
                        () -> actions.adjustOneTimeShipQuantities(List.of(cruiser), 1)),
                () -> assertThrows(IllegalStateException.class,
                        () -> actions.updateAssignment(0, Assignment.empty())),
                () -> assertThrows(IllegalStateException.class,
                        () -> actions.setAssignmentCount(2)),
                () -> assertThrows(IllegalStateException.class, actions::solveAssignments),
                () -> assertThrows(IllegalStateException.class, actions::clearAssignments),
                () -> assertThrows(IllegalStateException.class, () -> actions.deploySolution(solution)));

        // On FX thread with rejected gate: void intents no-op, solve returns empty, deploy throws ISE
        long revisionBefore = admiral.getPlanningRevision();
        FxToolkitExtension.fxRunAndWait(() -> {
            actions.moveReusableCards(List.of(activeCard), RosterState.MAINTENANCE);
            actions.addReusableShips(List.of(data.ship("Dhelan Warbird")), RosterState.ACTIVE);
            actions.removeReusableCards(List.of(activeCard));
            actions.adjustOneTimeShipQuantities(List.of(cruiser), 1);
            actions.updateAssignment(0, Assignment.empty());
            actions.setAssignmentCount(3);
            actions.clearAssignments();

            assertEquals(List.of(), actions.solveAssignments());
            assertThrows(IllegalStateException.class, () -> actions.deploySolution(solution));
            assertEquals(revisionBefore, admiral.getPlanningRevision());
            assertEquals(1, admiral.getAssignmentCount());
        });
    }

    @Test
    void workspaceDialogsValidatesOutcomesAndSanitizesExportFileNames() {
        assertAll(
                () -> assertThrows(NullPointerException.class, () -> AdmiralWorkspaceDialogs.javafx(null)),
                () -> assertThrows(NullPointerException.class, () -> new RosterFileOutcome(null, "m", "t")),
                () -> assertThrows(NullPointerException.class, () -> new RosterFileOutcome(RosterFileOutcome.Type.SUCCESS, null, "t")),
                () -> assertThrows(NullPointerException.class, () -> new RosterFileOutcome(RosterFileOutcome.Type.SUCCESS, "m", null)),
                () -> assertEquals(Alert.AlertType.INFORMATION, RosterFileOutcome.Type.SUCCESS.alertType()),
                () -> assertEquals(Alert.AlertType.INFORMATION, RosterFileOutcome.Type.NO_OP.alertType()),
                () -> assertEquals(Alert.AlertType.ERROR, RosterFileOutcome.Type.FAILURE.alertType()),
                () -> assertEquals("Picard.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("Picard")),
                () -> assertEquals("Jean-Luc Picard.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("  Jean-Luc Picard  ")),
                () -> assertEquals("Kirk_NCC_1701.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("Kirk/NCC:1701")),
                () -> assertEquals("admiral-ships.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("")),
                () -> assertEquals("admiral-ships.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("   ")),
                () -> assertEquals("admiral-ships.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("///:***?")),
                () -> assertEquals("admiral-ships.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("...")),
                () -> assertEquals("admiral-ships.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName("CON")),
                () -> assertEquals("admiral-ships.txt", AdmiralWorkspaceDialogs.sanitizeExportFileName(null)));
    }

    @Test
    void plainTextAlertUsesWindowModalDecoratedStageAndPropagatesLightAndDarkTheme() {
        assertThrows(IllegalStateException.class, () -> AdmiralWorkspaceDialogs.createPlainTextAlert(
                null, Alert.AlertType.INFORMATION, "Title", "Message"));

        FxToolkitExtension.fxRunAndWait(() -> {
            // 1. Light-themed owner propagates WINDOW_MODAL, DECORATED, stylesheets, theme-light, and ColorScheme.LIGHT
            StackPane lightRoot = new StackPane();
            lightRoot.getStyleClass().add("theme-light");
            Stage lightOwner = FxToolkitExtension.trackStage(new Stage());
            Scene lightOwnerScene = new Scene(lightRoot, 400, 300);
            String overridesCss = com.kor.admiralty.ui.resources.Strings.class
                    .getResource("fluent-overrides.css").toExternalForm();
            lightOwnerScene.getStylesheets().add(overridesCss);
            lightOwnerScene.getPreferences().setColorScheme(ColorScheme.LIGHT);
            lightOwner.setScene(lightOwnerScene);

            Alert lightAlert = AdmiralWorkspaceDialogs.createPlainTextAlert(
                    lightOwner, Alert.AlertType.INFORMATION, TitleExportShips, "Ships exported.");
            DialogPane lightPane = lightAlert.getDialogPane();
            Stage lightAlertStage = assertInstanceOf(Stage.class, lightPane.getScene().getWindow());
            Button okBtn = assertInstanceOf(Button.class, lightPane.lookupButton(ButtonType.OK));
            assertAll(
                    () -> assertEquals(Modality.WINDOW_MODAL, lightAlert.getModality()),
                    () -> assertEquals(StageStyle.DECORATED, lightAlertStage.getStyle()),
                    () -> assertSame(lightOwner, lightAlert.getOwner()),
                    () -> assertEquals(TitleExportShips, lightAlert.getTitle()),
                    () -> assertNull(lightAlert.getHeaderText()),
                    () -> assertEquals("Ships exported.", lightAlert.getContentText()),
                    () -> assertTrue(okBtn.isDefaultButton()),
                    () -> assertTrue(okBtn.isCancelButton()),
                    () -> assertTrue(lightPane.getScene().getStylesheets().contains(overridesCss)),
                    () -> assertTrue(lightPane.getStyleClass().contains("theme-light"),
                            "Light owner must propagate theme-light to operational Alert"),
                    () -> assertFalse(lightPane.getStyleClass().contains("theme-dark")),
                    () -> assertEquals(ColorScheme.LIGHT, lightPane.getScene().getPreferences().getColorScheme()));

            // 2. Dark-themed owner propagates theme-dark and ColorScheme.DARK
            StackPane darkRoot = new StackPane();
            darkRoot.getStyleClass().add("theme-dark");
            Stage darkOwner = FxToolkitExtension.trackStage(new Stage());
            Scene darkOwnerScene = new Scene(darkRoot, 400, 300);
            darkOwnerScene.getStylesheets().add(overridesCss);
            darkOwnerScene.getPreferences().setColorScheme(ColorScheme.DARK);
            darkOwner.setScene(darkOwnerScene);

            Alert darkAlert = AdmiralWorkspaceDialogs.createPlainTextAlert(
                    darkOwner, Alert.AlertType.ERROR, TitleImportShips, "Import failed.");
            DialogPane darkPane = darkAlert.getDialogPane();
            assertAll(
                    () -> assertEquals(Modality.WINDOW_MODAL, darkAlert.getModality()),
                    () -> assertSame(darkOwner, darkAlert.getOwner()),
                    () -> assertTrue(darkPane.getStyleClass().contains("theme-dark")),
                    () -> assertFalse(darkPane.getStyleClass().contains("theme-light")),
                    () -> assertEquals(ColorScheme.DARK, darkPane.getScene().getPreferences().getColorScheme()));

            // 3. Unowned alert still uses WINDOW_MODAL and loads default fluent-overrides.css
            Alert unownedAlert = AdmiralWorkspaceDialogs.createPlainTextAlert(
                    null, Alert.AlertType.INFORMATION, TitleNoSolution, MsgUnableToFindSolution);
            assertAll(
                    () -> assertEquals(Modality.WINDOW_MODAL, unownedAlert.getModality()),
                    () -> assertNull(unownedAlert.getOwner()),
                    () -> assertTrue(unownedAlert.getDialogPane().getScene().getStylesheets().contains(overridesCss)));
        });
    }

    @Test
    void identityBarDefaultTabFocusAndIdempotentDisposalEnforceSoleListenerOwnership() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        TrackingAdmiral emptyAdmiral = new TrackingAdmiral(data);
        emptyAdmiral.setName("Sisko");

        Admiral populatedAdmiral = new Admiral(data);
        populatedAdmiral.setName("Janeway");
        populatedAdmiral.addReusableShips(List.of(data.ship("U.S.S. Enterprise-F")), RosterState.ACTIVE);

        Admiral maintenanceOnlyAdmiral = new Admiral(data);
        maintenanceOnlyAdmiral.addReusableShips(List.of(data.ship("U.S.S. Enterprise-F")), RosterState.MAINTENANCE);

        // Off-FX construction rejected
        assertThrows(IllegalStateException.class,
                () -> new AdmiralWorkspace(emptyAdmiral, data, tempDir, artwork, () -> {}));

        AtomicInteger deleteClicks = new AtomicInteger();
        AtomicReference<AdmiralWorkspace> emptyWorkspaceRef = new AtomicReference<>();

        FxToolkitExtension.fxRunAndWait(() -> {
            AdmiralWorkspace emptyWs = new AdmiralWorkspace(
                    emptyAdmiral, data, tempDir, artwork, deleteClicks::incrementAndGet, new StubDialogs());
            emptyWorkspaceRef.set(emptyWs);
            FxTestNodes.mountInStage(emptyWs, 1000, 720);

            assertEquals(1, emptyAdmiral.propertyListenersAdded);
            assertEquals(1, emptyAdmiral.rosterListenersAdded);
            assertEquals(TabPrimary, selectedPivotTabText(emptyWs),
                    "Empty Roster Admiral must default to Primary Ships");

            // Public 5-arg constructor wires production JavaFX dialogs cleanly
            AdmiralWorkspace publicWs = track(new AdmiralWorkspace(
                    populatedAdmiral, data, tempDir, artwork, () -> {}));
            assertEquals(TabAssignments, selectedPivotTabText(publicWs),
                    "Existing Admiral with >= 1 Active or One-Time Ship must default to Assignments");
            publicWs.dispose();

            AdmiralWorkspace maintOnlyWs = track(new AdmiralWorkspace(
                    maintenanceOnlyAdmiral, data, tempDir, artwork, () -> {}, new StubDialogs()));
            assertEquals(TabPrimary, selectedPivotTabText(maintOnlyWs),
                    "Admiral with only Maintenance Ships (0 Active/One-Time) must default to Primary Ships");
            maintOnlyWs.dispose();

            Admiral oneTimeOnlyAdmiral = new Admiral(data);
            oneTimeOnlyAdmiral.adjustOneTimeShipQuantity(data.ship("U.S.S. Enterprise-F"), 1);
            AdmiralWorkspace oneTimeOnlyWs = track(new AdmiralWorkspace(
                    oneTimeOnlyAdmiral, data, tempDir, artwork, () -> {}, new StubDialogs()));
            assertEquals(TabAssignments, selectedPivotTabText(oneTimeOnlyWs),
                    "Existing Admiral with >= 1 One-Time Ship (even 0 Active) must default to Assignments");
            oneTimeOnlyWs.dispose();

            // Identity controls update fixed Admiral live, including blank names
            TextField nameField = identityNameField(emptyWs);
            ComboBox<PlayerFaction> factionCombo = identityFactionCombo(emptyWs);
            ComboBox<ShipPriority> priorityCombo = identityPriorityCombo(emptyWs);

            nameField.setText("   ");
            assertEquals("   ", emptyAdmiral.getName(), "Blank/whitespace names remain valid in Admiral");
            nameField.setText("Benjamin Sisko");
            assertEquals("Benjamin Sisko", emptyAdmiral.getName());

            factionCombo.setValue(PlayerFaction.Klingon);
            assertEquals(PlayerFaction.Klingon, emptyAdmiral.getFaction());

            priorityCombo.setValue(ShipPriority.OneTime);
            assertFalse(emptyAdmiral.getPrioritizeActive());

            // External Admiral changes project cleanly back into identity bar without echo loops
            emptyAdmiral.setName("Captain Sisko");
            emptyAdmiral.setFaction(PlayerFaction.RomulanFed);
            emptyAdmiral.setPrioritizeActive(true);
            assertAll(
                    () -> assertEquals("Captain Sisko", nameField.getText()),
                    () -> assertEquals(PlayerFaction.RomulanFed, factionCombo.getValue()),
                    () -> assertEquals(ShipPriority.Active, priorityCombo.getValue()));

            // focusNameField focuses and selects all text
            emptyWs.focusNameField();
            assertEquals("Captain Sisko", nameField.getSelectedText());

            // Delete button invokes onDeleteRequested while active; raw Delete key never does
            Button deleteButton = button(emptyWs, LabelDelete);
            assertEquals(DescDeleteAdmiral, deleteButton.getTooltip().getText());
            FxTestNodes.fireKeyPressed(emptyWs, KeyCode.DELETE);
            assertEquals(0, deleteClicks.get());
            deleteButton.fire();
            assertEquals(1, deleteClicks.get());

            // Disposal detaches listeners once (idempotent) and blocks further callbacks/edits
            emptyWs.dispose();
            emptyWs.dispose();
            assertAll(
                    () -> assertEquals(1, emptyAdmiral.propertyListenersRemoved),
                    () -> assertEquals(1, emptyAdmiral.rosterListenersRemoved),
                    () -> assertTrue(emptyWs.isDisabled()));

            deleteButton.fire();
            nameField.setText("Ignored After Dispose");
            assertEquals(1, deleteClicks.get(), "onDeleteRequested must be gated on !disposed");
            assertEquals("Captain Sisko", emptyAdmiral.getName());
        });

        // Off-FX dispose and focusNameField rejected
        AdmiralWorkspace ws = emptyWorkspaceRef.get();
        assertAll(
                () -> assertThrows(IllegalStateException.class, ws::dispose),
                () -> assertThrows(IllegalStateException.class, ws::focusNameField));
    }

    @Test
    void primaryShipsTransfersAreFilterAwareWithDynamicTooltipsDoubleClickEnterAndShortcutA() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        Ship fedCruiser = data.ship("U.S.S. Enterprise-F");
        Ship kdfRaider = data.ship("I.K.S. Kor Bird-of-Prey");
        Ship romWarbird = data.ship("Dhelan Warbird");
        Admiral admiral = new Admiral(data);

        RecordingDialogs dialogs = new RecordingDialogs();
        dialogs.nextReusableAdd = List.of(fedCruiser, kdfRaider, romWarbird);

        FxToolkitExtension.fxRunAndWait(() -> {
            AdmiralWorkspace ws = new AdmiralWorkspace(admiral, data, tempDir, artwork, () -> {}, dialogs);
            FxTestNodes.mountInStage(ws, 1100, 760);

            // Initially empty: Remove Ship, Export, and all 4 arrow transfer buttons disabled
            Button addBtn = button(ws, LabelAddShip);
            Button removeBtn = button(ws, LabelRemoveShip);
            Button exportBtn = button(ws, LabelExportShips);
            Button allToActive = buttonByAccessibleText(ws, "Move all visible Maintenance Ships to Active");
            Button selToActive = buttonByAccessibleText(ws, "Move selected Maintenance Ships to Active");
            Button selToMaint = buttonByAccessibleText(ws, "Move selected Active Ships to Maintenance");
            Button allToMaint = buttonByAccessibleText(ws, "Move all visible Active Ships to Maintenance");

            assertAll(
                    () -> assertTrue(removeBtn.isDisabled()),
                    () -> assertTrue(exportBtn.isDisabled()),
                    () -> assertTrue(allToActive.isDisabled()),
                    () -> assertTrue(selToActive.isDisabled()),
                    () -> assertTrue(selToMaint.isDisabled()),
                    () -> assertTrue(allToMaint.isDisabled()));

            // Add 3 reusable ships via Add Ship dialog
            addBtn.fire();
            assertEquals(3, admiral.getRoster().getActiveCards().size());
            assertFalse(removeBtn.isDisabled());
            assertFalse(exportBtn.isDisabled());
            assertFalse(allToMaint.isDisabled());
            assertEquals("Move all Active Ships to Maintenance", allToMaint.getTooltip().getText());

            List<ListView> lists = FxTestNodes.descendants(ws.getCenter(), ListView.class);
            @SuppressWarnings("unchecked")
            ListView<RosterCard> activeList = lists.get(0);
            @SuppressWarnings("unchecked")
            ListView<RosterCard> maintList = lists.get(1);

            // Filter Active list to hide Klingon and Romulan -> only 1 visible Active Ship (Fed Cruiser)
            List<CheckBox> activeCheckBoxes = FxTestNodes.descendants(activeList.getParent(), CheckBox.class);
            activeCheckBoxes.stream().filter(cb -> "Klingon".equals(cb.getText())).findFirst().orElseThrow().fire();
            activeCheckBoxes.stream().filter(cb -> "Romulan".equals(cb.getText())).findFirst().orElseThrow().fire();

            assertTrue(FxTestNodes.descendants(ws.getCenter(), Label.class).stream()
                    .anyMatch(l -> "1 of 3 ships".equals(l.getText())),
                    "Active count pill must display narrowed N of M count");
            assertEquals("Move all 1 visible Active Ships to Maintenance", allToMaint.getTooltip().getText());

            // Clicking >> moves ONLY the 1 visible filtered Active Ship (Fed Cruiser), leaving KDF & Romulan Active!
            allToMaint.fire();
            assertEquals(List.of(fedCruiser),
                    admiral.getRoster().getMaintenanceCards().stream().map(RosterCard::getShip).toList());
            assertEquals(2, admiral.getRoster().getActiveCards().size());
            assertTrue(allToMaint.isDisabled(), ">> must disable when 0 Active Ships are currently visible");

            // Reset Active filter (re-check Klingon & Romulan), then Shortcut+A + Enter moves both remaining to Maintenance
            activeCheckBoxes.stream().filter(cb -> "Klingon".equals(cb.getText())).findFirst().orElseThrow().fire();
            activeCheckBoxes.stream().filter(cb -> "Romulan".equals(cb.getText())).findFirst().orElseThrow().fire();
            assertEquals(2, activeList.getItems().size());

            FxTestNodes.fireKeyPressed(activeList, KeyCode.A, true, false);
            assertEquals(2, activeList.getSelectionModel().getSelectedItems().size());
            assertFalse(selToMaint.isDisabled());
            FxTestNodes.fireKeyPressed(activeList, KeyCode.ENTER);
            assertEquals(0, admiral.getRoster().getActiveCards().size());
            assertEquals(3, admiral.getRoster().getMaintenanceCards().size());

            // Filter Maintenance list to hide Federation -> 2 visible (KDF + Romulan), << moves ONLY those 2!
            List<CheckBox> maintCheckBoxes = FxTestNodes.descendants(maintList.getParent(), CheckBox.class);
            maintCheckBoxes.stream().filter(cb -> "Federation".equals(cb.getText())).findFirst().orElseThrow().fire();
            assertEquals("Move all 2 visible Maintenance Ships to Active", allToActive.getTooltip().getText());
            allToActive.fire();
            assertEquals(List.of(fedCruiser),
                    admiral.getRoster().getMaintenanceCards().stream().map(RosterCard::getShip).toList());
            assertEquals(2, admiral.getRoster().getActiveCards().size());

            // Double-click on a populated Active cell moves strictly that clicked card
            ws.applyCss();
            ws.layout();
            RosterCard kdfCard = activeList.getItems().stream()
                    .filter(c -> c.getShip() == kdfRaider).findFirst().orElseThrow();
            ListCell<?> kdfCell = FxTestNodes.descendants(activeList, ListCell.class).stream()
                    .map(c -> (ListCell<?>) c)
                    .filter(c -> !c.isEmpty() && c.getItem() == kdfCard)
                    .findFirst()
                    .orElseThrow();
            fireDoubleClick(kdfCell);
            assertEquals(List.of(romWarbird),
                    admiral.getRoster().getActiveCards().stream().map(RosterCard::getShip).toList());
            assertEquals(2, admiral.getRoster().getMaintenanceCards().size());

            // Remove Ship uses TitleRemoveShips and removes selected exact cards
            dialogs.nextRemoveCards = List.of(admiral.getRoster().getActiveCards().getFirst());
            removeBtn.fire();
            assertEquals(TitleRemoveShips, dialogs.lastRemoveTitle);
            assertEquals(0, admiral.getRoster().getActiveCards().size());
            assertEquals(2, admiral.getRoster().getReusableCards().size());

            ws.dispose();
        });
    }

    @Test
    void primaryShipsExportAndImportRememberLastDirectoryUseSanitizedFilenameAndReportOutcomes() throws IOException {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        Ship fedCruiser = data.ship("U.S.S. Enterprise-F");
        Ship romWarbird = data.ship("Dhelan Warbird");
        Admiral admiral = new Admiral(data);
        admiral.setName("Kirk/NCC:1701");
        admiral.addReusableShips(List.of(fedCruiser, romWarbird), RosterState.ACTIVE);

        Path customDir = Files.createDirectories(tempDir.resolve("exports"));
        Path exportFile = customDir.resolve("saved-ships.txt");
        Path bomImportFile = customDir.resolve("import-bom.txt");
        Files.writeString(bomImportFile, "\uFEFFold enterprise\nI.K.S. Kor Bird-of-Prey\nUnknown Vessel\n",
                StandardCharsets.UTF_8);
        Path noMatchFile = customDir.resolve("empty-import.txt");
        Files.writeString(noMatchFile, "Completely Unknown Ship\n\n", StandardCharsets.UTF_8);
        Path missingFile = customDir.resolve("does-not-exist.txt");

        RecordingDialogs dialogs = new RecordingDialogs();
        FxToolkitExtension.fxRunAndWait(() -> {
            AdmiralWorkspace ws = new AdmiralWorkspace(admiral, data, tempDir, artwork, () -> {}, dialogs);
            FxTestNodes.mountInScene(ws, 1080, 720);
            selectPivotTab(ws, TabPrimary);

            // 1. Export: starts in dataDirectory, suggests sanitized name, remembers customDir
            dialogs.nextExportPath = Optional.of(exportFile);
            button(ws, LabelExportShips).fire();
            assertAll(
                    () -> assertEquals(tempDir, dialogs.lastExportInitialDir),
                    () -> assertEquals("Kirk_NCC_1701.txt", dialogs.lastExportSuggestedName),
                    () -> assertEquals(RosterFileOutcome.Type.SUCCESS, dialogs.fileOutcomes.getLast().type()));

            // 2. Import: starts in remembered customDir, resolves BOM + case-insensitive + Renamed Ship
            dialogs.nextImportPath = Optional.of(bomImportFile);
            button(ws, LabelImportShips).fire();
            assertAll(
                    () -> assertEquals(customDir, dialogs.lastImportInitialDir),
                    () -> assertEquals(RosterFileOutcome.Type.SUCCESS, dialogs.fileOutcomes.getLast().type()),
                    () -> assertTrue(dialogs.fileOutcomes.getLast().message().contains("2")),
                    () -> assertEquals(3, admiral.getRoster().getActiveCards().size()));

            // 3. Import with zero matching ships reports NO_OP
            dialogs.nextImportPath = Optional.of(noMatchFile);
            button(ws, LabelImportShips).fire();
            assertEquals(RosterFileOutcome.Type.NO_OP, dialogs.fileOutcomes.getLast().type());

            // 4. Import missing file reports FAILURE without throwing
            dialogs.nextImportPath = Optional.of(missingFile);
            button(ws, LabelImportShips).fire();
            assertEquals(RosterFileOutcome.Type.FAILURE, dialogs.fileOutcomes.getLast().type());

            // 5. Export to directory path triggers IOException -> FAILURE outcome without throwing
            dialogs.nextExportPath = Optional.of(customDir);
            button(ws, LabelExportShips).fire();
            assertEquals(RosterFileOutcome.Type.FAILURE, dialogs.fileOutcomes.getLast().type());

            // 6. Blank Admiral name falls back to admiral-ships.txt
            admiral.setName("   ");
            dialogs.nextExportPath = Optional.empty();
            button(ws, LabelExportShips).fire();
            assertEquals("admiral-ships.txt", dialogs.lastExportSuggestedName);

            ws.dispose();
        });

        List<String> exportedLines = Files.readAllLines(exportFile, StandardCharsets.UTF_8);
        assertEquals(List.of("Dhelan Warbird", "U.S.S. Enterprise-F"), exportedLines);
    }

    @Test
    void oneTimeShipsAndStarshipTraitsPreserveCopiesFilteredCountsAndSkipRedundantReprojection() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        Ship fedCruiser = data.ship("U.S.S. Enterprise-F");
        Ship kdfRaider = data.ship("I.K.S. Kor Bird-of-Prey");
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(fedCruiser, kdfRaider), RosterState.ACTIVE);

        RecordingDialogs dialogs = new RecordingDialogs();
        FxToolkitExtension.fxRunAndWait(() -> {
            AdmiralWorkspace ws = new AdmiralWorkspace(admiral, data, tempDir, artwork, () -> {}, dialogs);
            FxTestNodes.mountInScene(ws, 1080, 720);

            // Check Starship Traits tab first and spy on its ListView items list for One-Time-only mutations
            selectPivotTab(ws, TabStarshipTraits);
            @SuppressWarnings("unchecked")
            ListView<RosterCard> traitsList = FxTestNodes.descendants(ws.getCenter(), ListView.class).getFirst();
            assertEquals(2, traitsList.getItems().size());
            assertTrue(FxTestNodes.descendants(ws.getCenter(), Label.class).stream()
                    .anyMatch(l -> "2 traits".equals(l.getText())));
            AtomicInteger traitListEvents = new AtomicInteger();
            traitsList.getItems().addListener((ListChangeListener<RosterCard>) c -> traitListEvents.incrementAndGet());

            // Switch to One-Time Ships tab: Remove disabled at 0
            selectPivotTab(ws, TabOneTime);
            Button addOneTime = button(ws, LabelAddOneTimeShip);
            Button removeOneTime = button(ws, LabelRemoveOneTimeShip);
            assertTrue(removeOneTime.isDisabled());

            // Add +1 twice -> 2 rows, Remove enabled, Starship Traits list saw ZERO churn
            dialogs.nextOneTimeAdd = List.of(fedCruiser, fedCruiser);
            addOneTime.fire();
            assertAll(
                    () -> assertEquals(2, admiral.getRoster().getOneTimeCards().size()),
                    () -> assertFalse(removeOneTime.isDisabled()),
                    () -> assertEquals(0, traitListEvents.get(),
                            "One-Time-only Roster change must not reproject Starship Traits"),
                    () -> assertTrue(FxTestNodes.descendants(ws.getCenter(), Label.class).stream()
                            .anyMatch(l -> "2 ships".equals(l.getText()))));

            // Remove -1 receives 1 representative card per Ship type with canonical TitleRemoveOneTimeShips
            dialogs.nextRemoveCards = List.of(admiral.getRoster().getOneTimeCards().getFirst());
            removeOneTime.fire();
            assertAll(
                    () -> assertEquals(TitleRemoveOneTimeShips, dialogs.lastRemoveTitle),
                    () -> assertEquals(1, dialogs.lastRemoveCandidates.size(),
                            "One-Time removal dialog receives one representative card per distinct Ship type"),
                    () -> assertEquals(1, admiral.getRoster().getOneTimeCards().size()));

            // Removing the last copy disables Remove One-Time Ship again
            dialogs.nextRemoveCards = List.of(admiral.getRoster().getOneTimeCards().getFirst());
            removeOneTime.fire();
            assertTrue(removeOneTime.isDisabled());

            ws.dispose();
        });
    }

    @Test
    void assignmentsTabCoversSilentSlotsAutoSolveExplicitPlanFreshDeployedStaleAndClear() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        Ship fedCruiser = data.ship("U.S.S. Enterprise-F");
        Ship kdfRaider = data.ship("I.K.S. Kor Bird-of-Prey");
        Ship romWarbird = data.ship("Dhelan Warbird");
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(fedCruiser, kdfRaider, romWarbird), RosterState.ACTIVE);
        Assignment slot1 = Assignment.empty().withRequirements(30, 20, 10, 60);
        Assignment slot2 = Assignment.empty().withRequirements(20, 40, 10, 60);
        Assignment slot3 = Assignment.empty().withRequirements(10, 10, 40, 60);
        admiral.setAssignment(0, slot1);
        admiral.setAssignment(1, slot2);
        admiral.setAssignment(2, slot3);

        RecordingDialogs dialogs = new RecordingDialogs();
        FxToolkitExtension.fxRunAndWait(() -> {
            AdmiralWorkspace ws = new AdmiralWorkspace(admiral, data, tempDir, artwork, () -> {}, dialogs);
            FxTestNodes.mountInScene(ws, 1120, 760);

            assertEquals(TabAssignments, selectedPivotTabText(ws));

            Button planBtn = button(ws, LabelPlanAssignments);
            Button clearBtn = button(ws, LabelClearAssignments);
            Button prevBtn = buttonByAccessibleText(ws, LabelPrev);
            Button bestBtn = button(ws, LabelBest);
            Button nextBtn = buttonByAccessibleText(ws, LabelNext);
            Button deployBtn = button(ws, LabelDeployShips);

            // Initially no solution: Prev/Best/Next/Deploy disabled, badge shows "No solution"
            assertAll(
                    () -> assertTrue(prevBtn.isDisabled()),
                    () -> assertTrue(bestBtn.isDisabled()),
                    () -> assertTrue(nextBtn.isDisabled()),
                    () -> assertTrue(deployBtn.isDisabled()),
                    () -> assertEquals(LabelNoSolutionBadge, solutionBadge(ws).getText()));

            // Explicit Plan finds solutions -> Fresh badge "Plan 1 / N", Next & Deploy enabled
            planBtn.fire();
            assertAll(
                    () -> assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / ")),
                    () -> assertTrue(solutionBadge(ws).getStyleClass().contains("aso-count-badge")),
                    () -> assertTrue(prevBtn.isDisabled()),
                    () -> assertTrue(bestBtn.isDisabled()),
                    () -> assertFalse(nextBtn.isDisabled()),
                    () -> assertFalse(deployBtn.isDisabled()),
                    () -> assertTrue(dialogs.messages.isEmpty()));

            // Navigate Next -> "Plan 2 / N", Prev & Best enabled; Best -> "Plan 1 / N"
            nextBtn.fire();
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 2 / "));
            assertFalse(prevBtn.isDisabled());
            assertFalse(bestBtn.isDisabled());
            bestBtn.fire();
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / "));

            // Deploy Ships -> plain-text bulleted alert, cards stay visible, badge transitions to "Deployed"
            deployBtn.fire();
            assertAll(
                    () -> assertEquals(1, dialogs.messages.size()),
                    () -> assertTrue(dialogs.messages.getFirst().contains("\u2022 ")),
                    () -> assertFalse(dialogs.messages.getFirst().contains("<html")),
                    () -> assertEquals("Deployed", solutionBadge(ws).getText()),
                    () -> assertFalse(deployBtn.isDisabled()),
                    () -> assertTrue(visiblePopulatedCardSlots(ws) >= 1,
                            "Assigned Ship cards must stay visible after Deploy Ships"));

            // PROP_USAGE (clearUsage) must not alter badge or clear cards
            admiral.clearUsage();
            assertEquals("Deployed", solutionBadge(ws).getText());

            // Prioritize edit -> cards stay visible, badge transitions to amber "Stale — Plan again"
            admiral.setPrioritizeActive(false);
            assertAll(
                    () -> assertEquals(LabelStaleSolutionBadge, solutionBadge(ws).getText()),
                    () -> assertTrue(solutionBadge(ws).getStyleClass().contains("aso-stale-badge")),
                    () -> assertTrue(visiblePopulatedCardSlots(ws) >= 1,
                            "Assigned Ship cards must stay visible on Stale transition"));

            // Clicking Deploy Ships while Stale delegates safely to Admiral and shows StaleSolution message
            deployBtn.fire();
            assertTrue(dialogs.messages.getLast().contains("Please plan again."));

            // Silent synchronous auto-solve on Slots switch (1 -> 2): solves without modal Alert!
            int messagesBeforeSwitch = dialogs.messages.size();
            segmentedSlotButton(ws, "2").fire();
            assertAll(
                    () -> assertEquals(2, admiral.getAssignmentCount()),
                    () -> assertEquals(messagesBeforeSwitch, dialogs.messages.size(),
                            "Slots switch must never show modal alert"),
                    () -> assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / ")));

            // Move all remaining Active ships to Maintenance so 3-slot solve yields 0 solutions
            admiral.moveReusableCards(admiral.getRoster().getActiveCards(), RosterState.MAINTENANCE);
            assertEquals(LabelStaleSolutionBadge, solutionBadge(ws).getText());

            // Slots switch (2 -> 3) with 0 solutions clears stale cards and sets "No solution" SILENTLY
            segmentedSlotButton(ws, "3").fire();
            assertAll(
                    () -> assertEquals(3, admiral.getAssignmentCount()),
                    () -> assertEquals(messagesBeforeSwitch, dialogs.messages.size(),
                            "0-solution Slots auto-solve must stay silent (no modal Alert)"),
                    () -> assertEquals(LabelNoSolutionBadge, solutionBadge(ws).getText()),
                    () -> assertEquals(0, visiblePopulatedCardSlots(ws)));

            // Explicit Plan with 0 solutions shows modal "No Solution" Alert
            planBtn.fire();
            assertEquals(messagesBeforeSwitch + 1, dialogs.messages.size());
            assertEquals(TitleNoSolution, dialogs.messageTitles.getLast());
            assertEquals(MsgUnableToFindSolution, dialogs.messages.getLast());

            // Restore Active ships, switch to 2 slots (auto-solves!), then Clear -> resets active slots 1 & 2, keeps slot 3!
            admiral.moveReusableCards(admiral.getRoster().getMaintenanceCards(), RosterState.ACTIVE);
            segmentedSlotButton(ws, "2").fire();
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / "));

            clearBtn.fire();
            assertAll(
                    () -> assertEquals(Assignment.empty(), admiral.getAssignment(0)),
                    () -> assertEquals(Assignment.empty(), admiral.getAssignment(1)),
                    () -> assertEquals(slot3, admiral.getAssignment(2),
                            "Clear must preserve inactive slot 3"),
                    () -> assertEquals(LabelNoSolutionBadge, solutionBadge(ws).getText()),
                    () -> assertEquals(0, visiblePopulatedCardSlots(ws)));

            // Switching Slots when all visible Assignments are empty clears without solving or showing alerts
            segmentedSlotButton(ws, "1").fire();
            assertEquals(1, admiral.getAssignmentCount());
            assertEquals(LabelNoSolutionBadge, solutionBadge(ws).getText());
            assertEquals(messagesBeforeSwitch + 1, dialogs.messages.size());

            // Editing an Assignment immediately clears a displayed Solution
            admiral.setAssignment(0, slot1);
            planBtn.fire();
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / "));
            admiral.setAssignment(0, slot1.withRequiredEng(35));
            assertEquals(LabelNoSolutionBadge, solutionBadge(ws).getText());
            assertEquals(0, visiblePopulatedCardSlots(ws));

            ws.dispose();
        });
    }

    @Test
    void workspaceKeyboardShortcutsNavigateTabsAndAssignmentsWithoutHijackingTextEditingKeys() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        Ship fedCruiser = data.ship("U.S.S. Enterprise-F");
        Ship kdfRaider = data.ship("I.K.S. Kor Bird-of-Prey");
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(fedCruiser, kdfRaider), RosterState.ACTIVE);
        Assignment slot1 = Assignment.empty().withRequirements(20, 20, 10, 60);
        admiral.setAssignment(0, slot1);

        RecordingDialogs dialogs = new RecordingDialogs();
        FxToolkitExtension.fxRunAndWait(() -> {
            AdmiralWorkspace ws = new AdmiralWorkspace(admiral, data, tempDir, artwork, () -> {}, dialogs);
            FxTestNodes.mountInStage(ws, 1120, 760);

            assertEquals(TabAssignments, selectedPivotTabText(ws));

            // Ctrl+Tab cycles forward; Ctrl+Shift+Tab cycles backward
            fireCtrlTab(ws, false);
            assertEquals(TabStarshipTraits, selectedPivotTabText(ws));
            fireCtrlTab(ws, false);
            assertEquals(TabPrimary, selectedPivotTabText(ws));
            fireCtrlTab(ws, true);
            assertEquals(TabStarshipTraits, selectedPivotTabText(ws));

            // Shortcut+Shift+1..4 jump directly to Pivot tabs
            FxTestNodes.fireKeyPressed(ws, KeyCode.DIGIT1, true, true);
            assertEquals(TabPrimary, selectedPivotTabText(ws));
            FxTestNodes.fireKeyPressed(ws, KeyCode.DIGIT2, true, true);
            assertEquals(TabOneTime, selectedPivotTabText(ws));
            FxTestNodes.fireKeyPressed(ws, KeyCode.DIGIT4, true, true);
            assertEquals(TabStarshipTraits, selectedPivotTabText(ws));
            FxTestNodes.fireKeyPressed(ws, KeyCode.DIGIT3, true, true);
            assertEquals(TabAssignments, selectedPivotTabText(ws));

            // Assignments shortcuts: Shortcut+2 (slots), Shortcut+P (Plan), Shortcut+] (Next),
            // Shortcut+[ (Prev), Shortcut+B (Best), Shortcut+D (Deploy), Shortcut+Shift+C (Clear)
            FxTestNodes.fireKeyPressed(ws, KeyCode.DIGIT2, true, false);
            assertEquals(2, admiral.getAssignmentCount());
            FxTestNodes.fireKeyPressed(ws, KeyCode.DIGIT1, true, false);
            assertEquals(1, admiral.getAssignmentCount());

            FxTestNodes.fireKeyPressed(ws, KeyCode.P, true, false);
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / "));
            FxTestNodes.fireKeyPressed(ws, KeyCode.CLOSE_BRACKET, true, false);
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 2 / "));
            FxTestNodes.fireKeyPressed(ws, KeyCode.OPEN_BRACKET, true, false);
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / "));
            FxTestNodes.fireKeyPressed(ws, KeyCode.CLOSE_BRACKET, true, false);
            FxTestNodes.fireKeyPressed(ws, KeyCode.B, true, false);
            assertTrue(solutionBadge(ws).getText().startsWith("Plan 1 / "));

            // Guardrail: Shortcut+C inside focused Name TextField must NOT trigger Clear or be consumed!
            TextField nameField = identityNameField(ws);
            nameField.requestFocus();
            boolean mac = System.getProperty("os.name", "").toLowerCase().contains("mac");
            for (KeyCode editKey : List.of(KeyCode.C, KeyCode.V, KeyCode.X, KeyCode.A, KeyCode.Z)) {
                KeyEvent editEvent = new KeyEvent(
                        KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, "", editKey,
                        false, !mac, false, mac);
                javafx.event.Event.fireEvent(nameField, editEvent);
                assertEquals(slot1, admiral.getAssignment(0),
                        "Editing key Shortcut+" + editKey + " must not mutate Assignments");
            }

            // Shortcut+D deploys; Shortcut+Shift+C clears active Assignments
            FxTestNodes.fireKeyPressed(ws, KeyCode.D, true, false);
            assertEquals("Deployed", solutionBadge(ws).getText());
            FxTestNodes.fireKeyPressed(ws, KeyCode.C, true, true);
            assertEquals(Assignment.empty(), admiral.getAssignment(0));
            assertEquals(LabelNoSolutionBadge, solutionBadge(ws).getText());

            ws.dispose();
        });
    }

    private static void selectPivotTab(Node root, String tabText) {
        FxTestNodes.descendants(root, ToggleButton.class).stream()
                .filter(tb -> tb.getStyleClass().contains("aso-pivot-tab") && tabText.equals(tb.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing Pivot tab: " + tabText))
                .fire();
    }

    private static ToggleButton segmentedSlotButton(Node root, String label) {
        return FxTestNodes.descendants(root, ToggleButton.class).stream()
                .filter(tb -> tb.getStyleClass().contains("aso-segmented-btn") && label.equals(tb.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing slot button: " + label));
    }

    private static Label solutionBadge(Node root) {
        return FxTestNodes.descendants(root, Label.class).stream()
                .filter(l -> l.getStyleClass().contains("aso-neutral-badge")
                        || l.getStyleClass().contains("aso-count-badge")
                        || l.getStyleClass().contains("aso-stale-badge"))
                .filter(l -> {
                    String t = l.getText();
                    return t != null && (t.equals(LabelNoSolutionBadge)
                            || t.startsWith("Plan ")
                            || t.equals("Deployed")
                            || t.equals(LabelStaleSolutionBadge));
                })
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing solution status badge"));
    }

    private static long visiblePopulatedCardSlots(AdmiralWorkspace ws) {
        return FxTestNodes.descendants(ws.getCenter(), ShipCardView.class).stream()
                .filter(card -> card.isVisible() && card.getParent().getParent().isVisible())
                .filter(card -> !card.getStyleClass().contains("empty-slot"))
                .count();
    }

    private static Button buttonByAccessibleText(Node root, String accessibleText) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(btn -> accessibleText.equals(btn.getAccessibleText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button with accessibleText: " + accessibleText));
    }

    private static void fireDoubleClick(Node target) {
        MouseEvent event = new MouseEvent(
                MouseEvent.MOUSE_CLICKED, 10, 10, 10, 10, MouseButton.PRIMARY, 2,
                false, false, false, false, true, false, false, false, false, true,
                new PickResult(target, 10, 10));
        javafx.event.Event.fireEvent(target, event);
    }

    private static void fireCtrlTab(Node target, boolean shiftDown) {
        KeyEvent event = new KeyEvent(
                KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, "", KeyCode.TAB,
                shiftDown, true, false, false);
        javafx.event.Event.fireEvent(target, event);
    }

    private static final class RecordingDialogs extends StubDialogs {
        Optional<Path> nextExportPath = Optional.empty();
        Optional<Path> nextImportPath = Optional.empty();
        List<Ship> nextReusableAdd = List.of();
        List<Ship> nextOneTimeAdd = List.of();
        List<RosterCard> nextRemoveCards = List.of();

        Path lastExportInitialDir;
        String lastExportSuggestedName;
        Path lastImportInitialDir;
        String lastRemoveTitle;
        List<RosterCard> lastRemoveCandidates = List.of();
        final List<RosterFileOutcome> fileOutcomes = new ArrayList<>();
        final List<String> messageTitles = new ArrayList<>();
        final List<String> messages = new ArrayList<>();

        @Override
        public Optional<Path> chooseExportFile(Window owner, Path initialDirectory, String suggestedFileName) {
            lastExportInitialDir = initialDirectory;
            lastExportSuggestedName = suggestedFileName;
            return nextExportPath;
        }

        @Override
        public Optional<Path> chooseImportFile(Window owner, Path initialDirectory) {
            lastImportInitialDir = initialDirectory;
            return nextImportPath;
        }

        @Override
        public void showRosterFileOutcome(Window owner, RosterFileOutcome outcome) {
            fileOutcomes.add(outcome);
        }

        @Override
        public void showMessage(Window owner, String title, String message) {
            messageTitles.add(title);
            messages.add(message);
        }

        @Override
        public List<Ship> chooseReusableShips(Window owner, PlayerFaction faction, Collection<Ship> candidates) {
            return nextReusableAdd;
        }

        @Override
        public List<Ship> chooseOneTimeShips(Window owner, PlayerFaction faction, Collection<Ship> candidates) {
            return nextOneTimeAdd;
        }

        @Override
        public List<RosterCard> chooseRosterCards(Window owner, List<RosterCard> candidates, String title) {
            lastRemoveCandidates = List.copyOf(candidates);
            lastRemoveTitle = title;
            return nextRemoveCards;
        }
    }

    private AdmiralWorkspace track(AdmiralWorkspace workspace) {
        openedWorkspaces.add(workspace);
        return workspace;
    }

    private static String selectedPivotTabText(Node root) {
        return FxTestNodes.descendants(root, ToggleButton.class).stream()
                .filter(tb -> tb.getStyleClass().contains("aso-pivot-tab") && tb.isSelected())
                .map(ToggleButton::getText)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No selected Pivot tab"));
    }

    private static TextField identityNameField(AdmiralWorkspace workspace) {
        return FxTestNodes.descendants(workspace.getTop(), TextField.class).getFirst();
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<PlayerFaction> identityFactionCombo(AdmiralWorkspace workspace) {
        return (ComboBox<PlayerFaction>) FxTestNodes.descendants(workspace.getTop(), ComboBox.class).get(0);
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<ShipPriority> identityPriorityCombo(AdmiralWorkspace workspace) {
        return (ComboBox<ShipPriority>) FxTestNodes.descendants(workspace.getTop(), ComboBox.class).get(1);
    }

    private static Button button(Node root, String text) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(btn -> text.equals(btn.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: " + text));
    }

    private static final class TrackingAdmiral extends Admiral {
        int propertyListenersAdded;
        int propertyListenersRemoved;
        int rosterListenersAdded;
        int rosterListenersRemoved;

        TrackingAdmiral(GameData gameData) {
            super(gameData);
        }

        @Override
        public void addPropertyChangeListener(PropertyChangeListener listener) {
            propertyListenersAdded++;
            super.addPropertyChangeListener(listener);
        }

        @Override
        public void removePropertyChangeListener(PropertyChangeListener listener) {
            propertyListenersRemoved++;
            super.removePropertyChangeListener(listener);
        }

        @Override
        public void addRosterChangeListener(RosterChangeListener listener) {
            rosterListenersAdded++;
            super.addRosterChangeListener(listener);
        }

        @Override
        public void removeRosterChangeListener(RosterChangeListener listener) {
            rosterListenersRemoved++;
            super.removeRosterChangeListener(listener);
        }
    }

    private static class StubDialogs implements AdmiralWorkspaceDialogs {
        @Override
        public Optional<Path> chooseExportFile(Window owner, Path initialDirectory, String suggestedFileName) {
            return Optional.empty();
        }

        @Override
        public Optional<Path> chooseImportFile(Window owner, Path initialDirectory) {
            return Optional.empty();
        }

        @Override
        public void showRosterFileOutcome(Window owner, RosterFileOutcome outcome) {
        }

        @Override
        public void showMessage(Window owner, String title, String message) {
        }

        @Override
        public List<Ship> chooseReusableShips(Window owner, PlayerFaction faction, Collection<Ship> candidates) {
            return List.of();
        }

        @Override
        public List<Ship> chooseOneTimeShips(Window owner, PlayerFaction faction, Collection<Ship> candidates) {
            return List.of();
        }

        @Override
        public List<RosterCard> chooseRosterCards(Window owner, List<RosterCard> candidates, String title) {
            return List.of();
        }
    }
}
