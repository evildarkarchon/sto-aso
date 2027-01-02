/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentSolution;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.EventReward;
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
import com.kor.admiralty.ui.cards.ShipCardView;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AssignmentEditor.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies {@link AssignmentEditor}'s horizontal split card layout, 7 signed-integer
 * inline fields inside a collapsible {@link TitledPane}, snapped Target Crit slider,
 * semantic stat badges, prefix-autocompleting Template/Event combos, 3 always-visible
 * 64x64 {@link ShipCardView} slots, and strict FX-thread / projection contracts.
 */
@FxTest
class AssignmentEditorTest {

    @TempDir
    Path directory;

    private final List<ShipArtwork> openedArtwork = new ArrayList<>();

    @AfterEach
    void closeArtwork() {
        openedArtwork.forEach(ShipArtwork::close);
        openedArtwork.clear();
    }

    private ShipArtwork offlineArtwork(GameData data) {
        ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, data, List.of());
        openedArtwork.add(artwork);
        return artwork;
    }

    private static GameData sampleGameData() {
        Ship alpha = new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng,
                "Cruiser", 80, 40, 20, SpecialAbility.none(), StarshipTrait.none());
        Ship beta = new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.VeryRare, Role.Tac,
                "Escort", 20, 80, 40, SpecialAbility.none(), StarshipTrait.none());
        AssignmentTemplate patrol = new AssignmentTemplate("Alpha Patrol", Rarity.Rare, 40, 30, 20, 1, 0);
        AssignmentTemplate patrolDup = new AssignmentTemplate("Alpha Patrol Clone", Rarity.Rare, 40, 30, 20, 1, 0);
        AssignmentTemplate rescue = new AssignmentTemplate("Beta Rescue", Rarity.Epic, 90, 50, 70, 2, 0);
        Event storm = new Event("Ion Storm", -15, 25, 10, 20, EventReward.None);
        Event stormDup = new Event("Ion Storm Clone", -15, 25, 10, 20, EventReward.None);
        Event bonus = new Event("Crit Surge", 5, 5, 5, 50, EventReward.None);
        return GameData.builder()
                .ships(List.of(alpha, beta))
                .assignmentTemplates(List.of(patrol, patrolDup, rescue))
                .events(List.of(storm, stormDup, bonus))
                .build();
    }

    @Test
    void enforcesFxThreadDependenciesLayoutDefaultsAndNoLegacyDebugScore() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);

        assertThrows(IllegalStateException.class, () -> new AssignmentEditor(1, data, artwork));

        AssignmentEditor editor = FxToolkitExtension.fxCall(() -> {
            assertThrows(IllegalArgumentException.class, () -> new AssignmentEditor(0, data, artwork));
            assertThrows(NullPointerException.class, () -> new AssignmentEditor(1, null, artwork));
            assertThrows(NullPointerException.class, () -> new AssignmentEditor(1, data, null));

            AssignmentEditor created = new AssignmentEditor(2, data, artwork);
            FxTestNodes.mountInScene(created, 920, 340);

            assertFalse(created.hasAssignment());
            assertThrows(IllegalStateException.class, () -> created.setAssignmentSolution(null));

            // Title + 2 combos + 1 slider + 1 collapsed TitledPane + 7 numeric TextFields + 3 ShipCardViews
            List<Label> labels = FxTestNodes.descendants(created, Label.class);
            assertTrue(labels.stream().anyMatch(l -> "Assignment 2".equals(l.getText())));
            assertFalse(labels.stream().anyMatch(l -> "Score".equals(l.getText())),
                    "Legacy Globals.DEBUG lblScore must remain retired");

            List<ComboBox> combos = FxTestNodes.descendants(created, ComboBox.class);
            assertEquals(2, combos.size());
            assertEquals(LabelNoTemplate, combos.get(0).getValue().toString());
            assertEquals(LabelNoEvent, combos.get(1).getValue().toString());

            Slider slider = FxTestNodes.descendants(created, Slider.class).getFirst();
            assertAll(
                    () -> assertEquals(0.0, slider.getMin()),
                    () -> assertEquals(80.0, slider.getMax()),
                    () -> assertEquals(0.0, slider.getValue()),
                    () -> assertEquals(10.0, slider.getMajorTickUnit()),
                    () -> assertEquals(1, slider.getMinorTickCount()),
                    () -> assertTrue(slider.isSnapToTicks()));

            TitledPane numbersPane = FxTestNodes.descendants(created, TitledPane.class).getFirst();
            assertEquals(LabelEditNumbers, numbersPane.getText());
            assertFalse(numbersPane.isExpanded(), "Numeric TitledPane must start collapsed");
            assertEquals(!Platform.getPreferences().isReducedMotion(), numbersPane.isAnimated());

            List<TextField> numericFields = numericTextFields(numbersPane);
            assertEquals(7, numericFields.size(), "Must expose all 7 signed-integer TextFields");
            for (TextField field : numericFields) {
                assertEquals("0", field.getText());
            }

            List<ShipCardView> slots = FxTestNodes.descendants(created, ShipCardView.class);
            assertEquals(3, slots.size(), "Must expose 3 always-visible ShipCardView slots");
            for (ShipCardView slot : slots) {
                assertTrue(slot.getStyleClass().contains("empty-slot"));
                ImageView art = FxTestNodes.shipArtworkView(slot);
                assertEquals(64.0, art.getFitWidth());
                assertEquals(64.0, art.getFitHeight());
            }
            return created;
        });

        assertAll(
                () -> assertThrows(IllegalStateException.class,
                        () -> editor.setAssignment(Assignment.empty(), ignored -> {})),
                () -> assertThrows(IllegalStateException.class, () -> editor.setAssignmentSolution(null)),
                () -> assertThrows(IllegalStateException.class, editor::dispose));
    }

    enum NumericFieldCase {
        REQ_ENG(0, -12, Assignment.empty().withRequiredEng(-12)),
        EVENT_ENG(1, -35, Assignment.empty().withEventEng(-35)),
        REQ_TAC(2, 75, Assignment.empty().withRequiredTac(75)),
        EVENT_TAC(3, 40, Assignment.empty().withEventTac(40)),
        REQ_SCI(4, 110, Assignment.empty().withRequiredSci(110)),
        EVENT_SCI(5, -20, Assignment.empty().withEventSci(-20)),
        EVENT_CRIT(6, 55, Assignment.empty().withEventCritRate(55));

        final int index;
        final int value;
        final Assignment expected;

        NumericFieldCase(int index, int value, Assignment expected) {
            this.index = index;
            this.value = value;
            this.expected = expected;
        }
    }

    @ParameterizedTest
    @EnumSource(NumericFieldCase.class)
    void allSevenSignedIntegerFieldsCommitCompleteAssignmentIntentInPlaceWithoutCollapsing(NumericFieldCase fieldCase) {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        FxToolkitExtension.fxRunAndWait(() -> {
            AssignmentEditor editor = new AssignmentEditor(1, data, artwork);
            FxTestNodes.mountInScene(editor, 920, 420);

            AtomicReference<Assignment> current = new AtomicReference<>(Assignment.empty());
            List<Assignment> intents = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    intents.add(intended);
                    current.set(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(current.get(), owner);

            TitledPane numbersPane = FxTestNodes.descendants(editor, TitledPane.class).getFirst();
            numbersPane.setExpanded(true);
            TextField field = numericTextFields(numbersPane).get(fieldCase.index);

            field.setText(String.valueOf(fieldCase.value));
            field.fireEvent(new ActionEvent());

            assertAll(
                    () -> assertEquals(List.of(fieldCase.expected), intents),
                    () -> assertEquals(String.valueOf(fieldCase.value), field.getText()),
                    () -> assertTrue(numbersPane.isExpanded(),
                            "Editing numeric fields must update in place without collapsing TitledPane"));
        });
    }

    @Test
    void numericFieldsSelectAllOnFocusCommitOnFocusLostAndRevertInvalidText() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        AtomicReference<TextField> reqEngRef = new AtomicReference<>();
        AtomicReference<TextField> focusTargetRef = new AtomicReference<>();
        List<Assignment> intents = new ArrayList<>();

        FxToolkitExtension.fxRunAndWait(() -> {
            AssignmentEditor editor = new AssignmentEditor(1, data, artwork);
            TextField focusTarget = new TextField("other");
            FxTestNodes.mountInStage(new VBox(editor, focusTarget), 920, 460);

            AtomicReference<Assignment> current = new AtomicReference<>(Assignment.empty().withRequiredEng(45));
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    intents.add(intended);
                    current.set(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(current.get(), owner);

            TitledPane numbersPane = FxTestNodes.descendants(editor, TitledPane.class).getFirst();
            numbersPane.setAnimated(false);
            numbersPane.setExpanded(true);
            editor.applyCss();
            editor.layout();
            TextField reqEng = numericTextFields(numbersPane).get(0);
            reqEngRef.set(reqEng);
            focusTargetRef.set(focusTarget);

            // Focus gained selects all text after focus transfer completes
            reqEng.requestFocus();
        });

        FxToolkitExtension.drainFxQueue();

        FxToolkitExtension.fxRunAndWait(() -> {
            TextField reqEng = reqEngRef.get();
            TextField focusTarget = focusTargetRef.get();
            assertTrue(reqEng.isFocused());
            assertEquals("45", reqEng.getSelectedText());

            // Invalid text ("-" or "" or overflow) reverts cleanly on commit without emitting intent
            reqEng.setText("-");
            reqEng.fireEvent(new ActionEvent());
            assertEquals("45", reqEng.getText());
            assertTrue(intents.isEmpty());

            reqEng.setText("99999999999999");
            reqEng.fireEvent(new ActionEvent());
            assertEquals("45", reqEng.getText());
            assertTrue(intents.isEmpty());

            // Focus lost commits valid signed integer
            reqEng.setText("-18");
            focusTarget.requestFocus();
            assertEquals(List.of(Assignment.empty().withRequiredEng(-18)), intents);
            assertEquals("-18", reqEng.getText());
        });
    }

    @Test
    void templateAndEventCombosReconcileManualDivergencePreserveDuplicatesAndRespectSlider() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        FxToolkitExtension.fxRunAndWait(() -> {
            AssignmentEditor editor = new AssignmentEditor(1, data, artwork);
            FxTestNodes.mountInScene(editor, 920, 420);

            AtomicReference<Assignment> current = new AtomicReference<>(Assignment.empty());
            List<Assignment> intents = new ArrayList<>();
            Consumer<Assignment> owner = new Consumer<>() {
                @Override
                public void accept(Assignment intended) {
                    intents.add(intended);
                    current.set(intended);
                    editor.setAssignment(intended, this);
                }
            };
            editor.setAssignment(current.get(), owner);

            List<ComboBox> combos = FxTestNodes.descendants(editor, ComboBox.class);
            @SuppressWarnings("unchecked")
            ComboBox<Object> templateCombo = combos.get(0);
            @SuppressWarnings("unchecked")
            ComboBox<Object> eventCombo = combos.get(1);
            Slider critSlider = FxTestNodes.descendants(editor, Slider.class).getFirst();
            TitledPane numbersPane = FxTestNodes.descendants(editor, TitledPane.class).getFirst();
            numbersPane.setExpanded(true);

            // Select duplicate-stat template ("Alpha Patrol Clone") and duplicate-stat event ("Ion Storm Clone")
            selectByLabel(templateCombo, "Alpha Patrol Clone");
            selectByLabel(eventCombo, "Ion Storm Clone");
            assertEquals(new Assignment(40, 30, 20, -15, 25, 10, 20, 0, 60), current.get());
            assertEquals("Alpha Patrol Clone", templateCombo.getValue().toString());
            assertEquals("Ion Storm Clone", eventCombo.getValue().toString());

            // Dragging Target Crit slider updates live label without committing until drag ends
            int intentsBeforeDrag = intents.size();
            critSlider.setValueChanging(true);
            critSlider.setValue(25);
            assertTrue(FxTestNodes.descendants(editor, Label.class).stream()
                    .anyMatch(l -> "Target Crit: 25%".equals(l.getText())));
            assertEquals(intentsBeforeDrag, intents.size(), "Dragging slider must not commit mid-drag");

            critSlider.setValueChanging(false);
            assertEquals(intentsBeforeDrag + 1, intents.size());
            assertEquals(25, current.get().targetCritChance());
            // Slider preserves both selected duplicate Template and duplicate Event!
            assertEquals("Alpha Patrol Clone", templateCombo.getValue().toString());
            assertEquals("Ion Storm Clone", eventCombo.getValue().toString());

            // Keyboard step / non-dragging slider change commits immediately
            critSlider.setValue(30);
            assertEquals(30, current.get().targetCritChance());

            // Manual edit to Required ENG resets ONLY Template combo to None; Event stays selected & pane stays open
            TextField reqEng = numericTextFields(numbersPane).get(0);
            reqEng.setText("41");
            reqEng.fireEvent(new ActionEvent());
            assertAll(
                    () -> assertEquals(LabelNoTemplate, templateCombo.getValue().toString()),
                    () -> assertEquals("Ion Storm Clone", eventCombo.getValue().toString()),
                    () -> assertTrue(numbersPane.isExpanded()));

            // Re-select Beta Rescue, then manually edit Event Crit Rating -> resets ONLY Event combo to None
            selectByLabel(templateCombo, "Beta Rescue");
            TextField eventCrit = numericTextFields(numbersPane).get(6);
            eventCrit.setText("21");
            eventCrit.fireEvent(new ActionEvent());
            assertAll(
                    () -> assertEquals("Beta Rescue", templateCombo.getValue().toString()),
                    () -> assertEquals(LabelNoEvent, eventCombo.getValue().toString()),
                    () -> assertTrue(numbersPane.isExpanded()));

            // Projecting Assignment.empty() silently resets both combos to None without emitting intents
            int intentsBeforeEmpty = intents.size();
            editor.setAssignment(Assignment.empty(), owner);
            assertAll(
                    () -> assertEquals(intentsBeforeEmpty, intents.size()),
                    () -> assertEquals(LabelNoTemplate, templateCombo.getValue().toString()),
                    () -> assertEquals(LabelNoEvent, eventCombo.getValue().toString()));

            // Prefix autocompletion typing in Template combo reports canonical intent; Escape restores None
            TextField templateEditor = FxTestNodes.comboBoxEditor(templateCombo);
            templateEditor.selectAll();
            templateEditor.replaceSelection("b");
            assertEquals("Beta Rescue", templateCombo.getValue().toString());
            assertEquals(new Assignment(90, 50, 70, 0, 0, 0, 0, 0, 120), current.get());
            FxTestNodes.fireKeyPressed(templateEditor, javafx.scene.input.KeyCode.ESCAPE);
            assertEquals(LabelNoTemplate, templateCombo.getValue().toString());
            assertEquals(Assignment.empty(), current.get());
        });
    }

    @Test
    void displaysSemanticStatBadgesAndSlottedShipCardsAndUnbindsCleanlyOnDisposal() {
        GameData data = sampleGameData();
        ShipArtwork artwork = offlineArtwork(data);
        Ship cruiser = data.ship("Cruiser");
        Ship escort = data.ship("Escort");
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(cruiser, escort), RosterState.ACTIVE);
        Assignment assignment = new Assignment(60, 60, 40, 0, 0, 0, 15, 20, 60);
        admiral.setAssignment(0, assignment);
        AssignmentSolution solution = admiral.solveAssignments().getFirst().getSolution(0);

        FxToolkitExtension.fxRunAndWait(() -> {
            AssignmentEditor editor = new AssignmentEditor(1, data, artwork);
            FxTestNodes.mountInScene(editor, 920, 360);

            // Unslotted CRIT badge is met when eventCritRate >= critRate, unmet when below
            Assignment critMet = new Assignment(10, 0, 0, 0, 0, 0, 50, 10, 0);
            editor.setAssignment(critMet, ignored -> {});
            assertTrue(statBadge(editor, LabelCRIT).getStyleClass().contains("stat-met"));
            assertTrue(statBadge(editor, LabelENG).getStyleClass().contains("stat-unmet"));

            // Bind solved assignment & project solution -> badges met, 2 ShipCardViews populated, slot 3 empty
            AtomicInteger postUnbindIntents = new AtomicInteger();
            Consumer<Assignment> owner = ignored -> postUnbindIntents.incrementAndGet();
            editor.setAssignment(assignment, owner);
            editor.setAssignmentSolution(solution);

            List<ShipCardView> slots = FxTestNodes.descendants(editor, ShipCardView.class);
            assertAll(
                    () -> assertTrue(statBadge(editor, LabelENG).getStyleClass().contains("stat-met")),
                    () -> assertTrue(statBadge(editor, LabelTAC).getStyleClass().contains("stat-met")),
                    () -> assertTrue(statBadge(editor, LabelSCI).getStyleClass().contains("stat-met")),
                    () -> assertFalse(slots.get(0).getStyleClass().contains("empty-slot")),
                    () -> assertFalse(slots.get(1).getStyleClass().contains("empty-slot")),
                    () -> assertTrue(slots.get(2).getStyleClass().contains("empty-slot")));

            // Null callback for non-null Assignment fails without replacing prior binding
            assertThrows(NullPointerException.class, () -> editor.setAssignment(Assignment.empty(), null));
            assertTrue(editor.hasAssignment());

            // Reversible unbinding freezes controls & emits no intents
            editor.setAssignment(null, null);
            assertFalse(editor.hasAssignment());
            FxTestNodes.descendants(editor, Slider.class).getFirst().setValue(50);
            assertEquals(0, postUnbindIntents.get());

            // Rebinding works, and dispose() unbinds all 3 ShipCardView artwork properties
            editor.setAssignment(assignment, owner);
            editor.setAssignmentSolution(solution);
            assertTrue(FxTestNodes.shipArtworkView(slots.get(0)).imageProperty().isBound());

            editor.dispose();
            assertFalse(editor.hasAssignment());
            for (ShipCardView slot : slots) {
                ImageView art = FxTestNodes.shipArtworkView(slot);
                assertFalse(art.imageProperty().isBound());
                assertNull(art.getImage());
            }
        });
    }

    private static List<TextField> numericTextFields(TitledPane numbersPane) {
        return FxTestNodes.descendants(numbersPane.getContent(), TextField.class);
    }

    private static void selectByLabel(ComboBox<Object> combo, String label) {
        Object match = combo.getItems().stream()
                .filter(item -> label.equals(item.toString()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing combo item: " + label));
        combo.setValue(match);
    }

    private static HBox statBadge(Node root, String statLabel) {
        return FxTestNodes.descendants(root, HBox.class).stream()
                .filter(box -> box.getStyleClass().contains("aso-stat-badge"))
                .filter(box -> FxTestNodes.descendants(box, Label.class).stream()
                        .anyMatch(l -> statLabel.equals(l.getText())))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing stat badge: " + statLabel));
    }
}
