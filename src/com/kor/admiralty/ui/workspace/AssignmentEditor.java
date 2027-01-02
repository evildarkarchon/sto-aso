/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentSolution;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.cards.ShipCardView;
import com.kor.admiralty.ui.resources.FxThread;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static com.kor.admiralty.ui.resources.Strings.AssignmentEditor.*;

/**
 * Horizontal split Assignment editor card rendered inside {@link AssignmentSelectionView}.
 * Left column holds the title, prefix-autocompleting Assignment Template and Event
 * combo boxes, 5%-snapped Target Crit slider, semantic ENG/TAC/SCI/CRIT badges,
 * and collapsible 7-field signed-integer editor; right column displays 3 always-visible
 * Always-Dark 64x64 {@link ShipCardView} slots (ADR-0009, #117).
 */
final class AssignmentEditor extends HBox {

    private static final int MIN_CRIT_CHANCE = 0;
    private static final int MAX_CRIT_CHANCE = 80;
    private static final int CRIT_STEP = 5;
    private static final Pattern SIGNED_INTEGER_INPUT = Pattern.compile("[-+]?\\d*");
    private static final Consumer<Assignment> NO_ASSIGNMENT_INTENT = ignored -> {
        // Unbound editors discard control events emitted during unbinding or disposal.
    };
    private static final AssignmentOption NO_ASSIGNMENT_OPTION =
            new AssignmentOption(LabelNoTemplate, null);
    private static final EventOption NO_EVENT_OPTION =
            new EventOption(LabelNoEvent, null);

    private final ComboBox<AssignmentOption> templateCombo;
    private final ComboBox<EventOption> eventCombo;
    private final Label targetCritLabel;
    private final Slider targetCritSlider;
    private final StatBadge engBadge;
    private final StatBadge tacBadge;
    private final StatBadge sciBadge;
    private final StatBadge critBadge;
    private final TextFormatter<Integer> reqEngFormatter;
    private final TextFormatter<Integer> reqTacFormatter;
    private final TextFormatter<Integer> reqSciFormatter;
    private final TextFormatter<Integer> eventEngFormatter;
    private final TextFormatter<Integer> eventTacFormatter;
    private final TextFormatter<Integer> eventSciFormatter;
    private final TextFormatter<Integer> eventCritFormatter;
    private final ShipCardView shipSlot1;
    private final ShipCardView shipSlot2;
    private final ShipCardView shipSlot3;

    private Assignment assignment;
    private AssignmentSolution solution;
    private Consumer<Assignment> assignmentIntent = NO_ASSIGNMENT_INTENT;
    private boolean projectingAssignment;

    /**
     * Constructs an unbound horizontal Assignment editor card for a 1-based slot number.
     *
     * @param slotNumber  1-based Assignment display slot number
     * @param gameData    read-only reference data supplying Assignment Templates and Events
     * @param shipArtwork shared artwork lifetime used by the 3 embedded Ship card slots
     * @throws IllegalArgumentException if {@code slotNumber < 1}
     * @throws NullPointerException     if {@code gameData} or {@code shipArtwork} is null
     * @throws IllegalStateException    if invoked outside the JavaFX Application Thread
     */
    AssignmentEditor(int slotNumber, GameData gameData, ShipArtwork shipArtwork) {
        super(14);
        FxThread.requireApplicationThread("create an Assignment editor");
        if (slotNumber < 1) {
            throw new IllegalArgumentException("Assignment slot number must be >= 1: " + slotNumber);
        }
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(shipArtwork, "shipArtwork");

        getStyleClass().add("aso-card-panel");

        Label titleLabel = new Label("Assignment " + slotNumber);
        titleLabel.getStyleClass().add("aso-pane-title");

        List<AssignmentOption> templateOptions = new ArrayList<>();
        templateOptions.add(NO_ASSIGNMENT_OPTION);
        for (AssignmentTemplate template : gameData.assignmentTemplates()) {
            templateOptions.add(new AssignmentOption(template.name(), template));
        }
        this.templateCombo = new ComboBox<>(FXCollections.observableArrayList(templateOptions));
        this.templateCombo.setValue(NO_ASSIGNMENT_OPTION);
        this.templateCombo.setMaxWidth(Double.MAX_VALUE);
        ComboBoxAutoCompletion.enable(templateCombo);
        this.templateCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!acceptsAssignmentIntent()) {
                return;
            }
            AssignmentTemplate selected = newVal != null ? newVal.template() : null;
            int eng = selected == null ? 0 : selected.eng();
            int tac = selected == null ? 0 : selected.tac();
            int sci = selected == null ? 0 : selected.sci();
            int duration = selected == null ? 0 : selected.duration();
            reportAssignmentIntent(assignment.withRequirements(eng, tac, sci, duration));
        });

        List<EventOption> eventOptions = new ArrayList<>();
        eventOptions.add(NO_EVENT_OPTION);
        for (Event event : gameData.events()) {
            eventOptions.add(new EventOption(event.name(), event));
        }
        this.eventCombo = new ComboBox<>(FXCollections.observableArrayList(eventOptions));
        this.eventCombo.setValue(NO_EVENT_OPTION);
        this.eventCombo.setMaxWidth(Double.MAX_VALUE);
        ComboBoxAutoCompletion.enable(eventCombo);
        this.eventCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!acceptsAssignmentIntent()) {
                return;
            }
            Event selected = newVal != null ? newVal.event() : null;
            int eng = selected == null ? 0 : selected.eng();
            int tac = selected == null ? 0 : selected.tac();
            int sci = selected == null ? 0 : selected.sci();
            int critRate = selected == null ? 0 : selected.critRate();
            reportAssignmentIntent(assignment.withEvent(eng, tac, sci, critRate));
        });

        this.targetCritLabel = new Label(formatTargetCritLabel(MIN_CRIT_CHANCE));
        this.targetCritLabel.getStyleClass().add("aso-muted-label");
        this.targetCritLabel.setMinWidth(Region.USE_PREF_SIZE);

        this.targetCritSlider = new Slider(MIN_CRIT_CHANCE, MAX_CRIT_CHANCE, MIN_CRIT_CHANCE);
        this.targetCritSlider.setMajorTickUnit(10);
        this.targetCritSlider.setMinorTickCount(1);
        this.targetCritSlider.setBlockIncrement(CRIT_STEP);
        this.targetCritSlider.setSnapToTicks(true);
        this.targetCritSlider.setShowTickMarks(true);
        this.targetCritSlider.setShowTickLabels(true);
        HBox.setHgrow(this.targetCritSlider, Priority.ALWAYS);
        this.targetCritSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            int snapped = snapCritChance(newVal.doubleValue());
            targetCritLabel.setText(formatTargetCritLabel(snapped));
            if (acceptsAssignmentIntent() && !targetCritSlider.isValueChanging()
                    && snapped != assignment.targetCritChance()) {
                reportAssignmentIntent(assignment.withTargetCritChance(snapped));
            }
        });
        this.targetCritSlider.valueChangingProperty().addListener((obs, wasChanging, nowChanging) -> {
            if (wasChanging && !nowChanging && acceptsAssignmentIntent()) {
                int snapped = snapCritChance(targetCritSlider.getValue());
                targetCritLabel.setText(formatTargetCritLabel(snapped));
                if (snapped != assignment.targetCritChance()) {
                    reportAssignmentIntent(assignment.withTargetCritChance(snapped));
                }
            }
        });

        HBox critRow = new HBox(10, targetCritLabel, targetCritSlider);
        critRow.setAlignment(Pos.CENTER_LEFT);

        this.engBadge = new StatBadge(LabelENG);
        this.tacBadge = new StatBadge(LabelTAC);
        this.sciBadge = new StatBadge(LabelSCI);
        this.critBadge = new StatBadge(LabelCRIT);
        HBox badgesRow = new HBox(8, engBadge, tacBadge, sciBadge, critBadge);
        badgesRow.setAlignment(Pos.CENTER_LEFT);

        GridPane numbersGrid = new GridPane();
        numbersGrid.setHgap(10);
        numbersGrid.setVgap(6);
        numbersGrid.add(columnHeader("Stat"), 0, 0);
        numbersGrid.add(columnHeader(LabelRequired), 1, 0);
        numbersGrid.add(columnHeader("Event"), 2, 0);

        // Add fields in logical left->right, top->bottom Tab traversal order.
        NumericField reqEngField = createNumericField(Assignment::withRequiredEng);
        NumericField eventEngField = createNumericField(Assignment::withEventEng);
        NumericField reqTacField = createNumericField(Assignment::withRequiredTac);
        NumericField eventTacField = createNumericField(Assignment::withEventTac);
        NumericField reqSciField = createNumericField(Assignment::withRequiredSci);
        NumericField eventSciField = createNumericField(Assignment::withEventSci);
        NumericField eventCritField = createNumericField(Assignment::withEventCritRate);

        this.reqEngFormatter = reqEngField.formatter();
        this.eventEngFormatter = eventEngField.formatter();
        this.reqTacFormatter = reqTacField.formatter();
        this.eventTacFormatter = eventTacField.formatter();
        this.reqSciFormatter = reqSciField.formatter();
        this.eventSciFormatter = eventSciField.formatter();
        this.eventCritFormatter = eventCritField.formatter();

        numbersGrid.addRow(1, rowLabel(LabelENG), reqEngField.field(), eventEngField.field());
        numbersGrid.addRow(2, rowLabel(LabelTAC), reqTacField.field(), eventTacField.field());
        numbersGrid.addRow(3, rowLabel(LabelSCI), reqSciField.field(), eventSciField.field());
        Label critRatingLabel = rowLabel("Crit Rating");
        numbersGrid.add(critRatingLabel, 0, 4, 2, 1);
        numbersGrid.add(eventCritField.field(), 2, 4);

        TitledPane editNumbersPane = new TitledPane(LabelEditNumbers, numbersGrid);
        editNumbersPane.getStyleClass().add("aso-filter-pane");
        editNumbersPane.setExpanded(false);
        editNumbersPane.setAnimated(!Platform.getPreferences().isReducedMotion());

        VBox leftColumn = new VBox(8, titleLabel, templateCombo, eventCombo, critRow, badgesRow, editNumbersPane);
        leftColumn.setPrefWidth(420);
        leftColumn.setMinWidth(320);

        this.shipSlot1 = new ShipCardView(shipArtwork);
        this.shipSlot2 = new ShipCardView(shipArtwork);
        this.shipSlot3 = new ShipCardView(shipArtwork);
        VBox rightColumn = new VBox(6, shipSlot1, shipSlot2, shipSlot3);
        rightColumn.setMinWidth(0);
        HBox.setHgrow(rightColumn, Priority.ALWAYS);

        getChildren().addAll(leftColumn, rightColumn);
        updateStatSummary(0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** Returns whether this editor currently renders a bound immutable {@link Assignment}. */
    boolean hasAssignment() {
        return assignment != null;
    }

    /**
     * Projects one immutable {@link Assignment} in place without collapsing the
     * numeric editor pane, or unbinds reversibly when {@code assignment} is {@code null}.
     *
     * @param assignment immutable Assignment state, or {@code null} to unbind
     * @param intent     owner callback receiving complete intended Assignment edits
     * @throws NullPointerException  if {@code assignment} is non-null and {@code intent} is null
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    void setAssignment(Assignment assignment, Consumer<Assignment> intent) {
        FxThread.requireApplicationThread("project an Assignment");
        if (assignment == null) {
            this.assignment = null;
            this.assignmentIntent = NO_ASSIGNMENT_INTENT;
            this.solution = null;
            return;
        }
        Consumer<Assignment> nonNullIntent = Objects.requireNonNull(intent, "intent");
        this.assignment = assignment;
        this.assignmentIntent = nonNullIntent;
        projectingAssignment = true;
        try {
            reconcileComboBoxes(assignment);
            reqEngFormatter.setValue(assignment.requiredEng());
            reqTacFormatter.setValue(assignment.requiredTac());
            reqSciFormatter.setValue(assignment.requiredSci());
            eventEngFormatter.setValue(assignment.eventEng());
            eventTacFormatter.setValue(assignment.eventTac());
            eventSciFormatter.setValue(assignment.eventSci());
            eventCritFormatter.setValue(assignment.eventCritRate());
            targetCritSlider.setValue(assignment.targetCritChance());
            targetCritLabel.setText(formatTargetCritLabel(assignment.targetCritChance()));
        } finally {
            projectingAssignment = false;
        }
        if (solution == null) {
            setAssignmentSolution(null);
        } else {
            updateStatSummary(
                    solution.getEng(), assignment.eng(),
                    solution.getTac(), assignment.tac(),
                    solution.getSci(), assignment.sci(),
                    solution.getCritRate(), assignment.critRate());
        }
    }

    /**
     * Presents one calculated {@link AssignmentSolution} across the stat badges
     * and 3 {@link ShipCardView} slots, or clears the slotted presentation when
     * {@code solution} is {@code null}.
     *
     * @param solution calculated solution, or {@code null} to clear slots
     * @throws IllegalStateException if unbound or invoked outside the JavaFX Application Thread
     */
    void setAssignmentSolution(AssignmentSolution solution) {
        FxThread.requireApplicationThread("project an Assignment Solution");
        if (assignment == null) {
            throw new IllegalStateException("Cannot project a Solution without an Assignment");
        }
        if (solution == null) {
            this.solution = null;
            updateStatSummary(
                    0, assignment.eng(),
                    0, assignment.tac(),
                    0, assignment.sci(),
                    assignment.eventCritRate(), assignment.critRate());
            shipSlot1.clear();
            shipSlot2.clear();
            shipSlot3.clear();
            return;
        }
        this.solution = solution;
        updateStatSummary(
                solution.getEng(), assignment.eng(),
                solution.getTac(), assignment.tac(),
                solution.getSci(), assignment.sci(),
                solution.getCritRate(), assignment.critRate());
        RosterCard[] cards = solution.getRosterCards();
        shipSlot1.setRosterCard(cards[0]);
        shipSlot2.setRosterCard(cards[1]);
        shipSlot3.setRosterCard(cards[2]);
    }

    /**
     * Unbinds this editor and disposes all 3 embedded {@link ShipCardView} slots
     * so live {@link ShipArtwork} property bindings are released cleanly.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    void dispose() {
        FxThread.requireApplicationThread("dispose AssignmentEditor");
        setAssignment(null, null);
        shipSlot1.dispose();
        shipSlot2.dispose();
        shipSlot3.dispose();
    }

    private boolean acceptsAssignmentIntent() {
        FxThread.requireApplicationThread("handle Assignment interaction");
        return assignment != null && !projectingAssignment;
    }

    private void reportAssignmentIntent(Assignment intendedAssignment) {
        FxThread.requireApplicationThread("report Assignment interaction");
        assignmentIntent.accept(Objects.requireNonNull(intendedAssignment, "intendedAssignment"));
    }

    private void reconcileComboBoxes(Assignment projected) {
        if (projected.equals(Assignment.empty())) {
            resetComboToPlaceholder(templateCombo, NO_ASSIGNMENT_OPTION);
            resetComboToPlaceholder(eventCombo, NO_EVENT_OPTION);
            return;
        }
        if (!matchesSelectedTemplate(projected)) {
            resetComboToPlaceholder(templateCombo, NO_ASSIGNMENT_OPTION);
        }
        if (!matchesSelectedEvent(projected)) {
            resetComboToPlaceholder(eventCombo, NO_EVENT_OPTION);
        }
    }

    private boolean matchesSelectedTemplate(Assignment projected) {
        AssignmentOption selected = templateCombo.getValue();
        return selected == NO_ASSIGNMENT_OPTION
                || (selected != null && selected.matches(projected));
    }

    private boolean matchesSelectedEvent(Assignment projected) {
        EventOption selected = eventCombo.getValue();
        return selected == NO_EVENT_OPTION
                || (selected != null && selected.matches(projected));
    }

    private static <T> void resetComboToPlaceholder(ComboBox<T> combo, T placeholder) {
        if (combo.getValue() != placeholder) {
            combo.setValue(placeholder);
        }
    }

    private void updateStatSummary(
            int slottedEng, int reqEng,
            int slottedTac, int reqTac,
            int slottedSci, int reqSci,
            int slottedCrit, int reqCrit) {
        engBadge.update(slottedEng, reqEng);
        tacBadge.update(slottedTac, reqTac);
        sciBadge.update(slottedSci, reqSci);
        critBadge.update(slottedCrit, reqCrit);
    }

    private NumericField createNumericField(AssignmentIntUpdater updater) {
        StringConverter<Integer> converter = new StringConverter<>() {
            @Override
            public String toString(Integer value) {
                return value == null ? "0" : Integer.toString(value);
            }

            @Override
            public Integer fromString(String text) {
                String trimmed = text == null ? "" : text.trim();
                if (trimmed.isEmpty()) {
                    throw new NumberFormatException("Blank integer input");
                }
                return Integer.parseInt(trimmed);
            }
        };
        TextFormatter<Integer> formatter = new TextFormatter<>(
                converter,
                0,
                change -> SIGNED_INTEGER_INPUT.matcher(change.getControlNewText()).matches() ? change : null);

        TextField field = new TextField();
        field.setTextFormatter(formatter);
        field.setPrefColumnCount(5);
        field.setPrefWidth(82);

        field.setOnAction(event -> field.commitValue());
        field.focusedProperty().addListener((obs, wasFocused, nowFocused) -> {
            if (nowFocused) {
                // Defer selectAll until TextFieldBehavior finishes focus transfer
                // so mouse clicks and programmatic focus retain full selection.
                Platform.runLater(() -> {
                    if (field.isFocused()) {
                        field.selectAll();
                    }
                });
            } else {
                field.commitValue();
            }
        });
        formatter.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && acceptsAssignmentIntent()) {
                reportAssignmentIntent(updater.apply(assignment, newVal));
            }
        });
        return new NumericField(field, formatter);
    }

    private static int snapCritChance(double rawValue) {
        int rounded = (int) (Math.round(rawValue / CRIT_STEP) * CRIT_STEP);
        return Math.clamp(rounded, MIN_CRIT_CHANCE, MAX_CRIT_CHANCE);
    }

    private static String formatTargetCritLabel(int percent) {
        return "Target Crit: " + String.format(Percent, percent);
    }

    private static Label columnHeader(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("aso-details-heading");
        return label;
    }

    private static Label rowLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("aso-pane-title");
        return label;
    }

    @FunctionalInterface
    private interface AssignmentIntUpdater {
        Assignment apply(Assignment current, int value);
    }

    private record NumericField(TextField field, TextFormatter<Integer> formatter) {
    }

    private record AssignmentOption(String label, AssignmentTemplate template) {

        private boolean matches(Assignment projected) {
            return template != null
                    && template.eng() == projected.requiredEng()
                    && template.tac() == projected.requiredTac()
                    && template.sci() == projected.requiredSci()
                    && template.duration() == projected.duration();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private record EventOption(String label, Event event) {

        private boolean matches(Assignment projected) {
            return event != null
                    && event.eng() == projected.eventEng()
                    && event.tac() == projected.eventTac()
                    && event.sci() == projected.eventSci()
                    && event.critRate() == projected.eventCritRate();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final class StatBadge extends HBox {

        private final Label valueLabel;
        private final Label requiredLabel;

        private StatBadge(String statName) {
            super(4);
            setAlignment(Pos.CENTER_LEFT);
            getStyleClass().addAll("aso-stat-badge", "stat-met");

            Label nameLabel = new Label(statName);
            nameLabel.getStyleClass().add("aso-stat-badge-label");

            this.valueLabel = new Label("0");
            this.valueLabel.getStyleClass().add("aso-stat-badge-value-met");

            this.requiredLabel = new Label("/ 0");
            this.requiredLabel.getStyleClass().add("aso-stat-badge-req");

            getChildren().addAll(nameLabel, valueLabel, requiredLabel);
        }

        private void update(int slotted, int required) {
            boolean met = slotted >= required;
            getStyleClass().removeAll("stat-met", "stat-unmet");
            getStyleClass().add(met ? "stat-met" : "stat-unmet");
            valueLabel.getStyleClass().removeAll("aso-stat-badge-value-met", "aso-stat-badge-value-unmet");
            valueLabel.getStyleClass().add(met ? "aso-stat-badge-value-met" : "aso-stat-badge-value-unmet");
            valueLabel.setText(String.valueOf(slotted));
            requiredLabel.setText("/ " + required);
        }
    }
}
