/*
 * Copyright (C) 2015, 2019, 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterChange;
import com.kor.admiralty.beans.RosterChangeListener;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipPriority;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.nio.file.Path;
import java.util.Objects;

import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;

/**
 * Sole public seam of {@code com.kor.admiralty.ui.workspace}. Subscribes
 * exclusively to one fixed {@link Admiral} via private listeners, snapshots
 * coherent immutable {@link AdmiralWorkspaceView} projections downward to its
 * four Fluent Pivot tabs, enforces FX Application Thread confinement and
 * {@code !disposed && !projecting} echo guards, and routes workspace keyboard
 * shortcuts without hijacking {@link TextInputControl} editing keys (ADR-0009, #117).
 */
public final class AdmiralWorkspace extends BorderPane {

    private static final int TAB_PRIMARY = 0;
    private static final int TAB_ONE_TIME = 1;
    private static final int TAB_ASSIGNMENTS = 2;
    private static final int TAB_STARSHIP_TRAITS = 3;
    private static final int TAB_COUNT = 4;
    private static final String DESC_DELETE_ADMIRAL = "Delete the current admiral";

    private final Admiral admiral;
    private final Runnable onDeleteRequested;
    private final PropertyChangeListener propertyChangeListener = this::handlePropertyChange;
    private final RosterChangeListener rosterChangeListener = this::handleRosterChange;

    private final TextField nameField;
    private final ComboBox<PlayerFaction> factionCombo;
    private final ComboBox<ShipPriority> priorityCombo;
    private final ToggleGroup pivotGroup = new ToggleGroup();
    private final ToggleButton[] pivotButtons = new ToggleButton[TAB_COUNT];
    private final Node[] tabViews = new Node[TAB_COUNT];
    private final StackPane tabContent = new StackPane();

    private final ShipRosterView shipRosterView;
    private final OneTimeShipView oneTimeShipView;
    private final AssignmentSelectionView assignmentSelectionView;
    private final StarshipTraitsView starshipTraitsView;

    private AdmiralWorkspaceView workspaceView;
    private int activeTabIndex;
    private boolean disposed;
    private boolean projecting;

    /**
     * Constructs the workspace for one fixed {@link Admiral} backed by native
     * JavaFX file choosers, alerts, and resizable Ship Filter modal dialogs.
     *
     * @param admiral           fixed Admiral owned by this workspace
     * @param gameData          read-only reference data for Ship, Assignment, and Event lookup
     * @param dataDirectory     initial directory for Export/Import file choosers
     * @param shipArtwork       shared application Ship Artwork lifetime
     * @param onDeleteRequested host-owned deletion callback invoked only while not disposed
     * @throws NullPointerException  if any dependency is {@code null}
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public AdmiralWorkspace(
            Admiral admiral,
            GameData gameData,
            Path dataDirectory,
            ShipArtwork shipArtwork,
            Runnable onDeleteRequested) {
        this(
                admiral,
                gameData,
                dataDirectory,
                shipArtwork,
                onDeleteRequested,
                AdmiralWorkspaceDialogs.javafx(Objects.requireNonNull(shipArtwork, "shipArtwork")));
    }

    /**
     * Package-private constructor injecting a deterministic modal dialog seam
     * for Headless Glass integration tests.
     */
    AdmiralWorkspace(
            Admiral admiral,
            GameData gameData,
            Path dataDirectory,
            ShipArtwork shipArtwork,
            Runnable onDeleteRequested,
            AdmiralWorkspaceDialogs dialogs) {
        FxThread.requireApplicationThread("construct an Admiral workspace");
        this.admiral = Objects.requireNonNull(admiral, "admiral");
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.onDeleteRequested = Objects.requireNonNull(onDeleteRequested, "onDeleteRequested");
        Objects.requireNonNull(dialogs, "dialogs");

        setPadding(new Insets(12, 16, 16, 16));

        Label nameLabel = new Label(LabelName);
        nameLabel.getStyleClass().add("aso-muted-label");
        this.nameField = new TextField();
        this.nameField.setPrefWidth(200);
        this.nameField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (acceptsUserIntent()) {
                this.admiral.setName(newVal == null ? "" : newVal);
            }
        });

        Label factionLabel = new Label(LabelFaction);
        factionLabel.getStyleClass().add("aso-muted-label");
        this.factionCombo = new ComboBox<>(FXCollections.observableArrayList(PlayerFaction.values()));
        this.factionCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && acceptsUserIntent()) {
                this.admiral.setFaction(newVal);
            }
        });

        Label priorityLabel = new Label(LabelShipPriority);
        priorityLabel.getStyleClass().add("aso-muted-label");
        this.priorityCombo = new ComboBox<>(FXCollections.observableArrayList(ShipPriority.values()));
        this.priorityCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && acceptsUserIntent()) {
                this.admiral.setPrioritizeActive(newVal == ShipPriority.Active);
            }
        });

        Region identitySpacer = new Region();
        HBox.setHgrow(identitySpacer, Priority.ALWAYS);

        Button deleteButton = new Button(LabelDelete, FluentIcon.PERSON_DELETE.node(14));
        deleteButton.getStyleClass().add("aso-subtle-button");
        deleteButton.setMinWidth(Region.USE_PREF_SIZE);
        deleteButton.setTooltip(new Tooltip(DESC_DELETE_ADMIRAL));
        deleteButton.setOnAction(event -> {
            FxThread.requireApplicationThread("request Admiral deletion");
            if (!disposed) {
                this.onDeleteRequested.run();
            }
        });

        HBox identityBar = new HBox(10,
                nameLabel,
                nameField,
                factionLabel,
                factionCombo,
                priorityLabel,
                priorityCombo,
                identitySpacer,
                deleteButton);
        identityBar.setAlignment(Pos.CENTER_LEFT);
        identityBar.getStyleClass().add("aso-card-panel");
        identityBar.setPadding(new Insets(8, 12, 8, 12));

        AdmiralWorkspaceActions actions = new AdmiralWorkspaceActions(
                this.admiral,
                this::acceptsUserIntent);

        this.shipRosterView = new ShipRosterView(gameData, dataDirectory, shipArtwork, dialogs, actions);
        this.oneTimeShipView = new OneTimeShipView(gameData, shipArtwork, dialogs, actions);
        this.assignmentSelectionView = new AssignmentSelectionView(gameData, shipArtwork, dialogs, actions);
        this.starshipTraitsView = new StarshipTraitsView(shipArtwork);

        tabViews[TAB_PRIMARY] = shipRosterView;
        tabViews[TAB_ONE_TIME] = oneTimeShipView;
        tabViews[TAB_ASSIGNMENTS] = assignmentSelectionView;
        tabViews[TAB_STARSHIP_TRAITS] = starshipTraitsView;

        HBox pivotBar = buildPivotBar();
        VBox topSection = new VBox(8, identityBar, pivotBar);
        setTop(topSection);
        BorderPane.setMargin(topSection, new Insets(0, 0, 10, 0));
        setCenter(tabContent);

        RosterView initialRoster = this.admiral.getRoster();
        int initialTab = (!initialRoster.getActiveCards().isEmpty()
                || !initialRoster.getOneTimeCards().isEmpty())
                ? TAB_ASSIGNMENTS
                : TAB_PRIMARY;
        selectPivotTab(initialTab);

        projectWorkspace(createWorkspaceView(initialRoster));
        this.admiral.addPropertyChangeListener(propertyChangeListener);
        this.admiral.addRosterChangeListener(rosterChangeListener);

        addEventFilter(KeyEvent.KEY_PRESSED, this::handleWorkspaceShortcut);
    }

    /**
     * Focuses the Admiral Name field and selects its full text (used when a
     * newly created Admiral opens its workspace).
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void focusNameField() {
        FxThread.requireApplicationThread("focus Admiral name field");
        if (disposed) {
            return;
        }
        nameField.requestFocus();
        nameField.selectAll();
        Platform.runLater(() -> {
            if (!disposed && nameField.isFocused()) {
                nameField.selectAll();
            }
        });
    }

    /**
     * Permanently detaches this workspace's sole Admiral listeners, disposes
     * child views and embedded Ship Artwork bindings, and disables all controls.
     * Duplicate calls are safe no-ops.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void dispose() {
        FxThread.requireApplicationThread("dispose an Admiral workspace");
        if (disposed) {
            return;
        }
        disposed = true;
        admiral.removePropertyChangeListener(propertyChangeListener);
        admiral.removeRosterChangeListener(rosterChangeListener);
        assignmentSelectionView.dispose();
        shipRosterView.dispose();
        oneTimeShipView.dispose();
        starshipTraitsView.dispose();
        setDisable(true);
    }

    private HBox buildPivotBar() {
        String[] labels = {TabPrimary, TabOneTime, TabAssignments, TabStarshipTraits};
        HBox bar = new HBox(2);
        bar.getStyleClass().add("aso-pivot-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < TAB_COUNT; i++) {
            int tabIndex = i;
            ToggleButton tab = new ToggleButton(labels[i]);
            tab.getStyleClass().add("aso-pivot-tab");
            tab.setToggleGroup(pivotGroup);
            tab.setMinWidth(Region.USE_PREF_SIZE);
            tab.setOnAction(event -> {
                if (!tab.isSelected()) {
                    tab.setSelected(true);
                    return;
                }
                selectPivotTab(tabIndex);
            });
            pivotButtons[i] = tab;
            bar.getChildren().add(tab);
        }
        return bar;
    }

    private void selectPivotTab(int index) {
        activeTabIndex = index;
        if (!pivotButtons[index].isSelected()) {
            pivotButtons[index].setSelected(true);
        }
        tabContent.getChildren().setAll(tabViews[index]);
    }

    private void handleWorkspaceShortcut(KeyEvent event) {
        if (disposed || event.isConsumed()) {
            return;
        }
        KeyCode code = event.getCode();

        // Never hijack standard text-editing shortcuts from focused TextInputControls.
        if (isFocusedTextEditingShortcut(event)) {
            return;
        }

        // Ctrl+Tab / Ctrl+Shift+Tab cycle Pivot tabs across all platforms.
        if (code == KeyCode.TAB && event.isControlDown() && !event.isAltDown() && !event.isMetaDown()) {
            int delta = event.isShiftDown() ? TAB_COUNT - 1 : 1;
            selectPivotTab((activeTabIndex + delta) % TAB_COUNT);
            event.consume();
            return;
        }

        // Shortcut+Shift+1..4 jump directly to Pivot tabs.
        if (event.isShortcutDown() && event.isShiftDown() && !event.isAltDown()) {
            int jumped = switch (code) {
                case DIGIT1 -> TAB_PRIMARY;
                case DIGIT2 -> TAB_ONE_TIME;
                case DIGIT3 -> TAB_ASSIGNMENTS;
                case DIGIT4 -> TAB_STARSHIP_TRAITS;
                default -> -1;
            };
            if (jumped >= 0) {
                selectPivotTab(jumped);
                event.consume();
                return;
            }
            if (activeTabIndex == TAB_ASSIGNMENTS && code == KeyCode.C) {
                assignmentSelectionView.clearAssignments();
                event.consume();
                return;
            }
        }

        // Assignments tab shortcuts (Shortcut without Shift/Alt).
        if (activeTabIndex == TAB_ASSIGNMENTS
                && event.isShortcutDown()
                && !event.isShiftDown()
                && !event.isAltDown()) {
            switch (code) {
                case DIGIT1 -> {
                    assignmentSelectionView.selectSlotCount(1);
                    event.consume();
                }
                case DIGIT2 -> {
                    assignmentSelectionView.selectSlotCount(2);
                    event.consume();
                }
                case DIGIT3 -> {
                    assignmentSelectionView.selectSlotCount(3);
                    event.consume();
                }
                case P -> {
                    assignmentSelectionView.planAssignments();
                    event.consume();
                }
                case D -> {
                    assignmentSelectionView.deploySelectedSolution();
                    event.consume();
                }
                case OPEN_BRACKET -> {
                    assignmentSelectionView.previousSolution();
                    event.consume();
                }
                case B -> {
                    assignmentSelectionView.bestSolution();
                    event.consume();
                }
                case CLOSE_BRACKET -> {
                    assignmentSelectionView.nextSolution();
                    event.consume();
                }
                default -> {
                    // Unrecognized shortcut passes through untouched.
                }
            }
        }
    }

    private static boolean isFocusedTextEditingShortcut(KeyEvent event) {
        if (!(event.getTarget() instanceof TextInputControl)) {
            return false;
        }
        if (!event.isShortcutDown() || event.isShiftDown() || event.isAltDown()) {
            return false;
        }
        return switch (event.getCode()) {
            case C, V, X, A, Z -> true;
            default -> false;
        };
    }

    private boolean acceptsUserIntent() {
        FxThread.requireApplicationThread("handle Admiral workspace interaction");
        return !disposed && !projecting;
    }

    private AdmiralWorkspaceView createWorkspaceView(RosterView roster) {
        return new AdmiralWorkspaceView(
                admiral.getName(),
                admiral.getFaction(),
                admiral.getPrioritizeActive(),
                admiral.getAssignmentCount(),
                admiral.getAssignments(),
                roster);
    }

    private void projectWorkspace(AdmiralWorkspaceView view) {
        workspaceView = Objects.requireNonNull(view, "view");
        projecting = true;
        try {
            if (!view.name().equals(nameField.getText())) {
                nameField.setText(view.name());
            }
            if (!Objects.equals(view.faction(), factionCombo.getValue())) {
                factionCombo.setValue(view.faction());
            }
            ShipPriority priority = view.prioritizeActive() ? ShipPriority.Active : ShipPriority.OneTime;
            if (!Objects.equals(priority, priorityCombo.getValue())) {
                priorityCombo.setValue(priority);
            }
        } finally {
            projecting = false;
        }
        shipRosterView.render(view);
        oneTimeShipView.render(view);
        assignmentSelectionView.render(view);
        starshipTraitsView.render(view);
    }

    private void handlePropertyChange(PropertyChangeEvent event) {
        FxThread.requireApplicationThread("project an Admiral property change");
        if (disposed) {
            return;
        }
        String property = event.getPropertyName();
        if (Admiral.PROP_USAGE.equals(property)) {
            return;
        }
        if (Admiral.PROP_ASSIGNMENTS.equals(property)) {
            assignmentSelectionView.clearSolutions();
        } else if (Admiral.PROP_PRIORITIZEACTIVE.equals(property)
                || Admiral.PROP_ASSIGNMENTCOUNT.equals(property)) {
            assignmentSelectionView.markSolutionsStale();
        }
        projectWorkspace(createWorkspaceView(workspaceView.roster()));
    }

    private void handleRosterChange(RosterChange change) {
        FxThread.requireApplicationThread("project a committed Roster change");
        if (disposed) {
            return;
        }
        assignmentSelectionView.markSolutionsStale();
        projectWorkspace(createWorkspaceView(change.getAfter()));
    }
}
