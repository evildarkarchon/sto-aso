/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.Globals;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentSolution;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.Deployment;
import com.kor.admiralty.beans.DeploymentOutcome;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;

/**
 * Passive {@code Assignments} workspace view owning the top planning ribbon
 * ({@code Slots: 1/2/3}, {@code Plan}, {@code Clear}, status/pager badge,
 * {@code Prev}, {@code Best}, {@code Next}, {@code Deploy Ships}), silent
 * synchronous auto-solve on {@code Slots} switches, {@code Fresh}/{@code Deployed}/
 * {@code Stale} lifecycle, and 1-3 stacked {@link AssignmentEditor} cards
 * inside a {@link ScrollPane} (#117, ADR-0009).
 */
final class AssignmentSelectionView extends VBox {

    private static final String LABEL_DEPLOYED_BADGE = "Deployed";

    private enum SolutionStatus {
        NONE,
        FRESH,
        DEPLOYED,
        STALE
    }

    private final AdmiralWorkspaceDialogs dialogs;
    private final AdmiralWorkspaceActions actions;
    private final List<Consumer<Assignment>> assignmentIntents;
    private final ToggleGroup slotsGroup = new ToggleGroup();
    private final ToggleButton[] slotButtons = new ToggleButton[Globals.MAX_ASSIGNMENTS];
    private final AssignmentEditor[] editors = new AssignmentEditor[Globals.MAX_ASSIGNMENTS];
    private final Label statusBadge;
    private final Button prevButton;
    private final Button bestButton;
    private final Button nextButton;
    private final Button deployButton;

    private List<Assignment> assignments = List.of();
    private int projectedAssignmentCount = -1;
    private final List<CompositeSolution> solutions = new ArrayList<>();
    private int solutionIndex = -1;
    private SolutionStatus solutionStatus = SolutionStatus.NONE;
    private boolean syncingCountToggle;

    AssignmentSelectionView(
            GameData gameData,
            ShipArtwork shipArtwork,
            AdmiralWorkspaceDialogs dialogs,
            AdmiralWorkspaceActions actions) {
        super(10);
        FxThread.requireApplicationThread("construct AssignmentSelectionView");
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.dialogs = Objects.requireNonNull(dialogs, "dialogs");
        this.actions = Objects.requireNonNull(actions, "actions");

        List<Consumer<Assignment>> intents = new ArrayList<>(Globals.MAX_ASSIGNMENTS);
        for (int i = 0; i < Globals.MAX_ASSIGNMENTS; i++) {
            int slotIndex = i;
            intents.add(intended -> this.actions.updateAssignment(slotIndex, intended));
        }
        this.assignmentIntents = List.copyOf(intents);

        Label slotsLabel = new Label(LabelNumAssignments);
        slotsLabel.getStyleClass().add("aso-muted-label");
        slotsLabel.setMinWidth(Region.USE_PREF_SIZE);

        HBox segmentedSlots = new HBox(2);
        segmentedSlots.getStyleClass().add("aso-segmented");
        segmentedSlots.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < Globals.MAX_ASSIGNMENTS; i++) {
            int count = i + 1;
            ToggleButton toggle = new ToggleButton(String.valueOf(count));
            toggle.getStyleClass().add("aso-segmented-btn");
            toggle.setToggleGroup(slotsGroup);
            toggle.setMinWidth(Region.USE_PREF_SIZE);
            toggle.setTooltip(new Tooltip(DescNumAssignments));
            toggle.setOnAction(event -> {
                if (!toggle.isSelected()) {
                    // Prevent unselecting all slots in the segmented control.
                    toggle.setSelected(true);
                    return;
                }
                if (!syncingCountToggle) {
                    selectSlotCount(count);
                }
            });
            slotButtons[i] = toggle;
            segmentedSlots.getChildren().add(toggle);
        }
        slotButtons[0].setSelected(true);

        Button planButton = new Button(LabelPlanAssignments, FluentIcon.SPARKLE.node(15));
        planButton.getStyleClass().add("aso-accent-button");
        planButton.setMinWidth(Region.USE_PREF_SIZE);
        planButton.setTooltip(new Tooltip(DescPlanAssignments));
        planButton.setOnAction(event -> planAssignments());

        Button clearButton = new Button(LabelClearAssignments, FluentIcon.DISMISS.node(14));
        clearButton.getStyleClass().add("aso-subtle-button");
        clearButton.setMinWidth(Region.USE_PREF_SIZE);
        clearButton.setTooltip(new Tooltip(DescClearAssignments));
        clearButton.setOnAction(event -> clearAssignments());

        Region ribbonSpacer = new Region();
        HBox.setHgrow(ribbonSpacer, Priority.ALWAYS);

        this.statusBadge = new Label(LabelNoSolutionBadge);
        this.statusBadge.getStyleClass().add("aso-neutral-badge");
        this.statusBadge.setMinWidth(Region.USE_PREF_SIZE);

        this.prevButton = new Button("", FluentIcon.CHEVRON_LEFT.node(14));
        this.prevButton.getStyleClass().add("aso-icon-button");
        this.prevButton.setAccessibleText(LabelPrev);
        this.prevButton.setTooltip(new Tooltip(LabelPrev + " — " + DescPrev));
        this.prevButton.setDisable(true);
        this.prevButton.setOnAction(event -> previousSolution());

        this.bestButton = new Button(LabelBest, FluentIcon.STAR.node(14));
        this.bestButton.getStyleClass().add("aso-subtle-button");
        this.bestButton.setMinWidth(Region.USE_PREF_SIZE);
        this.bestButton.setTooltip(new Tooltip(DescBest));
        this.bestButton.setDisable(true);
        this.bestButton.setOnAction(event -> bestSolution());

        this.nextButton = new Button("", FluentIcon.CHEVRON_RIGHT.node(14));
        this.nextButton.getStyleClass().add("aso-icon-button");
        this.nextButton.setAccessibleText(LabelNext);
        this.nextButton.setTooltip(new Tooltip(LabelNext + " — " + DescNext));
        this.nextButton.setDisable(true);
        this.nextButton.setOnAction(event -> nextSolution());

        this.deployButton = new Button(LabelDeployShips, FluentIcon.SEND.node(15));
        this.deployButton.getStyleClass().add("aso-accent-button");
        this.deployButton.setMinWidth(Region.USE_PREF_SIZE);
        this.deployButton.setTooltip(new Tooltip(DescDeployShips));
        this.deployButton.setDisable(true);
        this.deployButton.setOnAction(event -> deploySelectedSolution());

        HBox commandRibbon = new HBox(8,
                slotsLabel,
                segmentedSlots,
                planButton,
                clearButton,
                ribbonSpacer,
                statusBadge,
                prevButton,
                bestButton,
                nextButton,
                deployButton);
        commandRibbon.setAlignment(Pos.CENTER_LEFT);
        commandRibbon.getStyleClass().add("aso-card-panel");
        commandRibbon.setPadding(new Insets(8, 12, 8, 12));

        VBox cardsStack = new VBox(12);
        for (int i = 0; i < Globals.MAX_ASSIGNMENTS; i++) {
            AssignmentEditor editor = new AssignmentEditor(i + 1, gameData, shipArtwork);
            boolean active = i < 1;
            editor.setVisible(active);
            editor.setManaged(active);
            editors[i] = editor;
            cardsStack.getChildren().add(editor);
        }

        ScrollPane scrollPane = new ScrollPane(cardsStack);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(commandRibbon, scrollPane);
        refreshSolutionChrome();
    }

    /**
     * Projects immutable Assignment slots and visible slot count with O(1)
     * reference-identity skips for unchanged slots.
     */
    void render(AdmiralWorkspaceView view) {
        FxThread.requireApplicationThread("project Assignment workspace state");
        Objects.requireNonNull(view, "view");
        List<Assignment> previousAssignments = assignments;
        List<Assignment> nextAssignments = view.assignments();
        if (!allEditorsBound() || nextAssignments != previousAssignments) {
            assignments = nextAssignments;
            for (int i = 0; i < Globals.MAX_ASSIGNMENTS; i++) {
                Assignment nextAssignment = nextAssignments.get(i);
                if (!editors[i].hasAssignment()
                        || previousAssignments.size() != Globals.MAX_ASSIGNMENTS
                        || !nextAssignment.equals(previousAssignments.get(i))) {
                    editors[i].setAssignment(nextAssignment, assignmentIntents.get(i));
                }
            }
        }
        int assignmentCount = view.assignmentCount();
        if (assignmentCount != projectedAssignmentCount) {
            projectedAssignmentCount = assignmentCount;
            for (int i = 0; i < Globals.MAX_ASSIGNMENTS; i++) {
                boolean active = i < assignmentCount;
                editors[i].setVisible(active);
                editors[i].setManaged(active);
            }
            ToggleButton activeToggle = slotButtons[assignmentCount - 1];
            if (!activeToggle.isSelected()) {
                syncingCountToggle = true;
                try {
                    activeToggle.setSelected(true);
                } finally {
                    syncingCountToggle = false;
                }
            }
        }
    }

    /**
     * Updates active Assignment slot count and auto-solves silently when at
     * least one visible Assignment is non-empty, or clears stale cards without
     * solving when all visible Assignments are empty (#117).
     */
    void selectSlotCount(int count) {
        FxThread.requireApplicationThread("select Assignment slot count");
        if (count < 1 || count > Globals.MAX_ASSIGNMENTS) {
            throw new IllegalArgumentException("Invalid Assignment slot count: " + count);
        }
        if (count == projectedAssignmentCount) {
            return;
        }
        actions.setAssignmentCount(count);
        if (hasNonEmptyVisibleAssignment(count)) {
            solve(false);
        } else {
            clearSolutions();
        }
    }

    /** Runs synchronous Solver with brief {@link Cursor#WAIT} feedback and shows modal alert on 0 solutions. */
    void planAssignments() {
        FxThread.requireApplicationThread("plan Assignments");
        solve(true);
    }

    /** Resets all active Assignment slots and clears any retained Solutions. */
    void clearAssignments() {
        FxThread.requireApplicationThread("clear Assignments");
        actions.clearAssignments();
        clearSolutions();
    }

    /** Navigates to the previous Solution when valid. */
    void previousSolution() {
        FxThread.requireApplicationThread("select previous Solution");
        if (hasSolution() && solutionIndex > 0) {
            navigateSolution(solutionIndex - 1);
        }
    }

    /** Navigates to the best (index 0) Solution when valid. */
    void bestSolution() {
        FxThread.requireApplicationThread("select best Solution");
        if (hasSolution() && solutionIndex != 0) {
            navigateSolution(0);
        }
    }

    /** Navigates to the next Solution when valid. */
    void nextSolution() {
        FxThread.requireApplicationThread("select next Solution");
        if (hasSolution() && solutionIndex < solutions.size() - 1) {
            navigateSolution(solutionIndex + 1);
        }
    }

    /**
     * Deploys the currently displayed Solution through one atomic Admiral
     * transaction, keeps assigned cards visible, transitions badge to
     * {@code "Deployed"} on success, and shows the plain-text bulleted outcome.
     */
    void deploySelectedSolution() {
        FxThread.requireApplicationThread("deploy Ships");
        if (!hasSolution()) {
            return;
        }
        CompositeSolution selected = solutions.get(solutionIndex);
        DeploymentOutcome outcome = actions.deploySolution(selected);
        if (outcome instanceof Deployment) {
            // Admiral synchronously fired RosterChangeListener during commit (which
            // marked solutions stale); restore Deployed badge for this committed plan.
            solutionStatus = SolutionStatus.DEPLOYED;
            refreshSolutionChrome();
        } else {
            markSolutionsStale();
        }
        dialogs.showMessage(ownerWindow(), LabelDeployShips, DeploymentMessageFormatter.format(outcome));
    }

    /**
     * Transitions any currently displayed Solution to amber {@code "Stale — Plan again"}
     * while keeping assigned Ship cards visible across Roster and Prioritize edits (#117).
     */
    void markSolutionsStale() {
        FxThread.requireApplicationThread("mark Solutions stale");
        if (!hasSolution()) {
            return;
        }
        solutionStatus = SolutionStatus.STALE;
        refreshSolutionChrome();
    }

    /** Clears all retained Solutions and resets all editor Ship slots immediately. */
    void clearSolutions() {
        FxThread.requireApplicationThread("clear Solutions");
        if (solutions.isEmpty() && solutionIndex == -1 && solutionStatus == SolutionStatus.NONE) {
            return;
        }
        solutions.clear();
        solutionIndex = -1;
        solutionStatus = SolutionStatus.NONE;
        for (AssignmentEditor editor : editors) {
            if (editor.hasAssignment()) {
                editor.setAssignmentSolution(null);
            }
        }
        refreshSolutionChrome();
    }

    void dispose() {
        FxThread.requireApplicationThread("dispose AssignmentSelectionView");
        clearSolutions();
        for (AssignmentEditor editor : editors) {
            editor.dispose();
        }
        assignments = List.of();
        projectedAssignmentCount = -1;
    }

    private void solve(boolean showNoSolutionDialog) {
        Scene scene = getScene();
        Cursor previousCursor = scene == null ? null : scene.getCursor();
        if (scene != null) {
            scene.setCursor(Cursor.WAIT);
        }
        List<CompositeSolution> found;
        try {
            found = actions.solveAssignments();
        } finally {
            if (scene != null) {
                scene.setCursor(previousCursor);
            }
        }
        if (found.isEmpty()) {
            clearSolutions();
            if (showNoSolutionDialog) {
                dialogs.showMessage(ownerWindow(), TitleNoSolution, MsgUnableToFindSolution);
            }
            return;
        }
        solutions.clear();
        solutions.addAll(found);
        solutionStatus = SolutionStatus.FRESH;
        applySolutionIndex(0);
    }

    private void navigateSolution(int index) {
        if (solutionStatus == SolutionStatus.DEPLOYED) {
            solutionStatus = SolutionStatus.STALE;
        }
        applySolutionIndex(index);
    }

    private void applySolutionIndex(int index) {
        solutionIndex = index;
        if (hasSolution()) {
            CompositeSolution composite = solutions.get(solutionIndex);
            for (int i = 0; i < Globals.MAX_ASSIGNMENTS; i++) {
                if (editors[i].hasAssignment()) {
                    AssignmentSolution slotSolution = i < composite.size() ? composite.getSolution(i) : null;
                    editors[i].setAssignmentSolution(slotSolution);
                }
            }
        } else {
            for (AssignmentEditor editor : editors) {
                if (editor.hasAssignment()) {
                    editor.setAssignmentSolution(null);
                }
            }
        }
        refreshSolutionChrome();
    }

    private void refreshSolutionChrome() {
        boolean hasSol = hasSolution();
        prevButton.setDisable(!hasSol || solutionIndex <= 0);
        bestButton.setDisable(!hasSol || solutionIndex == 0);
        nextButton.setDisable(!hasSol || solutionIndex >= solutions.size() - 1);
        deployButton.setDisable(!hasSol);

        statusBadge.getStyleClass().removeAll("aso-neutral-badge", "aso-count-badge", "aso-stale-badge");
        switch (solutionStatus) {
            case NONE -> {
                statusBadge.setText(LabelNoSolutionBadge);
                statusBadge.getStyleClass().add("aso-neutral-badge");
            }
            case FRESH -> {
                statusBadge.setText("Plan " + (solutionIndex + 1) + " / " + solutions.size());
                statusBadge.getStyleClass().add("aso-count-badge");
            }
            case DEPLOYED -> {
                statusBadge.setText(LABEL_DEPLOYED_BADGE);
                statusBadge.getStyleClass().add("aso-count-badge");
            }
            case STALE -> {
                statusBadge.setText(LabelStaleSolutionBadge);
                statusBadge.getStyleClass().add("aso-stale-badge");
            }
        }
    }

    private boolean hasSolution() {
        return solutionIndex >= 0 && solutionIndex < solutions.size();
    }

    private boolean allEditorsBound() {
        for (AssignmentEditor editor : editors) {
            if (!editor.hasAssignment()) {
                return false;
            }
        }
        return true;
    }

    private boolean hasNonEmptyVisibleAssignment(int visibleCount) {
        int limit = Math.min(visibleCount, assignments.size());
        for (int i = 0; i < limit; i++) {
            if (!assignments.get(i).equals(Assignment.empty())) {
                return true;
            }
        }
        return false;
    }

    private Window ownerWindow() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
