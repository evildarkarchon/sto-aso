/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * VARIANT C: Split Command Deck (Power-User Dual-Pane Cockpit)
 * - Admiral Quick-Switcher ComboBox directly inside JavaFX 27 HeaderBar
 * - Persistent left Roster Dock (Active / Maint / 1-Time / Traits) ALWAYS visible
 *   beside the live Assignments & Solutions Stage on the right (zero tab-hopping!)
 * - Dense 3-up horizontal Ship slot strips inside each Assignment card
 * - Wide always-open Filter Sidebar on GameData Starship Traits & Ship Usage views
 */
package com.kor.admiralty.ui.prototype;

import atlantafx.base.controls.SegmentedControl;
import atlantafx.base.controls.ToggleLabel;
import atlantafx.decorations.HeaderButtonGroup;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentSolution;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.DeploymentOutcome;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipPriority;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.shipfilter.ShipFilters;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Slider;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.util.List;

/**
 * Variant C: Split Command Deck placing the Admiral's live Roster drawer
 * continuously alongside the Assignments planning & deployment stage.
 */
public final class VariantCView {

    private final PrototypeState state;
    private final Stage stage;
    private final BorderPane root = new BorderPane();
    private final HeaderBar headerBar = new HeaderBar();
    private final HeaderButtonGroup chromeButtons;
    private final StackPane contentHost = new StackPane();
    private ComboBox<Admiral> admiralPicker;
    private ToggleButton deckBtn;
    private ToggleButton traitsBtn;
    private ToggleButton usageBtn;

    public VariantCView(PrototypeState state, Stage stage) {
        this.state = state;
        this.stage = stage;
        root.getStyleClass().add("aso-shell-root");

        buildHeaderBar();
        this.chromeButtons = PrototypeCards.attachHeaderChrome(headerBar, stage, state);

        root.setTop(headerBar);
        root.setCenter(contentHost);
        renderActiveSection();
    }

    public Node root() {
        return root;
    }

    public void dispose() {
        chromeButtons.uninstall(headerBar, stage);
    }

    private void buildHeaderBar() {
        headerBar.getStyleClass().add("aso-header-bar");

        Node brand = PrototypeCards.appBrandBadge(false);
        HeaderBar.setDragType(brand, HeaderDragType.DRAGGABLE_SUBTREE);

        admiralPicker = new ComboBox<>(state.observableAdmirals());
        admiralPicker.setPrefWidth(190);
        admiralPicker.setValue(state.getSelectedAdmiral());
        admiralPicker.setConverter(new StringConverter<>() {
            @Override
            public String toString(Admiral a) {
                return a == null ? "" : a.getName() + " (" + a.getFaction() + ")";
            }

            @Override
            public Admiral fromString(String s) {
                return null;
            }
        });
        admiralPicker.valueProperty().addListener((_, _, a) -> {
            if (a != null) {
                state.setSelectedAdmiral(a);
                state.setTopSection(PrototypeState.TopSection.ADMIRALS);
                syncModeButtons();
                renderActiveSection();
            }
        });

        Button addAdm = new Button("", FluentIcon.PERSON_ADD.node(15));
        addAdm.getStyleClass().add("aso-header-chip");
        addAdm.setTooltip(new Tooltip("New Admiral"));
        addAdm.setOnAction(_ -> {
            Admiral created = state.createNewAdmiral();
            admiralPicker.setValue(created);
            renderActiveSection();
        });

        deckBtn = new ToggleButton("Command Deck", FluentIcon.PANEL_LEFT.node(14));
        deckBtn.getStyleClass().add("aso-header-chip");
        traitsBtn = new ToggleButton("Starship Traits", FluentIcon.BOOK_STAR.node(14));
        traitsBtn.getStyleClass().add("aso-header-chip");
        usageBtn = new ToggleButton("Ship Usage", FluentIcon.CHART.node(14));
        usageBtn.getStyleClass().add("aso-header-chip");

        deckBtn.setOnAction(_ -> { state.setTopSection(PrototypeState.TopSection.ADMIRALS); syncModeButtons(); renderActiveSection(); });
        traitsBtn.setOnAction(_ -> { state.setTopSection(PrototypeState.TopSection.STARSHIP_TRAITS); syncModeButtons(); renderActiveSection(); });
        usageBtn.setOnAction(_ -> { state.setTopSection(PrototypeState.TopSection.SHIP_USAGE); syncModeButtons(); renderActiveSection(); });
        syncModeButtons();

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HeaderBar.setDragType(spacer, HeaderDragType.DRAGGABLE);

        HBox utilities = PrototypeCards.headerUtilityControls(state, stage);
        HBox row = new HBox(6, brand, admiralPicker, addAdm, deckBtn, traitsBtn, usageBtn, spacer, utilities);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(0, 6, 0, 4));
        headerBar.setCenter(row);
    }

    private void syncModeButtons() {
        deckBtn.setSelected(state.getTopSection() == PrototypeState.TopSection.ADMIRALS);
        traitsBtn.setSelected(state.getTopSection() == PrototypeState.TopSection.STARSHIP_TRAITS);
        usageBtn.setSelected(state.getTopSection() == PrototypeState.TopSection.SHIP_USAGE);
    }

    private void renderActiveSection() {
        Node view = switch (state.getTopSection()) {
            case ADMIRALS -> createSplitCommandDeck(state.getSelectedAdmiral());
            case STARSHIP_TRAITS -> PrototypeReferenceViews.createGameDataStarshipTraitsView(
                    state, PrototypeFilterPane.Style.LEFT_SIDEBAR);
            case SHIP_USAGE -> PrototypeReferenceViews.createShipUsageView(
                    state, stage, PrototypeFilterPane.Style.LEFT_SIDEBAR);
        };
        contentHost.getChildren().setAll(view);
    }

    private Node createSplitCommandDeck(Admiral admiral) {
        // Left persistent Roster Dock + Right live Assignments & Solutions Stage
        Runnable[] refreshRosterRef = new Runnable[1];

        VBox leftDock = createRosterDock(admiral, refreshRosterRef);
        VBox rightStage = createAssignmentsStage(admiral, () -> {
            if (refreshRosterRef[0] != null) {
                refreshRosterRef[0].run();
            }
        });

        SplitPane split = new SplitPane(leftDock, rightStage);
        split.setDividerPositions(0.37);
        split.setPadding(new Insets(10, 14, 62, 14));
        split.setStyle("-fx-background-color: transparent;");
        return split;
    }

    private VBox createRosterDock(Admiral admiral, Runnable[] refreshOut) {
        ComboBox<PlayerFaction> facBox = new ComboBox<>(FXCollections.observableArrayList(PlayerFaction.values()));
        facBox.setValue(admiral.getFaction());
        facBox.valueProperty().addListener((_, _, v) -> { if (v != null) admiral.setFaction(v); });
        ComboBox<ShipPriority> prioBox = new ComboBox<>(FXCollections.observableArrayList(ShipPriority.values()));
        prioBox.setValue(admiral.getPrioritizeActive() ? ShipPriority.Active : ShipPriority.OneTime);
        prioBox.valueProperty().addListener((_, _, v) -> { if (v != null) admiral.setPrioritizeActive(v == ShipPriority.Active); });
        HBox admQuickMeta = new HBox(6, facBox, prioBox);
        admQuickMeta.setAlignment(Pos.CENTER_LEFT);

        ToggleLabel segActive = new ToggleLabel();
        ToggleLabel segMaint = new ToggleLabel();
        ToggleLabel segOneTime = new ToggleLabel();
        ToggleLabel segTraits = new ToggleLabel();
        int[] selectedDockIndex = {0};

        ListView<RosterCard> listView = new ListView<>();
        listView.getStyleClass().add("aso-ship-list");
        listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        Button quickMoveBtn = new Button("Move Selected → Maint");
        quickMoveBtn.getStyleClass().add("aso-subtle-button");
        Button addBtn = new Button("", FluentIcon.ADD.node(14));
        addBtn.getStyleClass().add("aso-icon-button");
        addBtn.setTooltip(new Tooltip("Add Ship (stub)"));
        Button ioBtn = new Button("", FluentIcon.EXPORT.node(14));
        ioBtn.getStyleClass().add("aso-icon-button");
        ioBtn.setTooltip(new Tooltip("Export / Import Roster (stub)"));
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox dockToolbar = new HBox(6, quickMoveBtn, sp, addBtn, ioBtn);
        dockToolbar.setAlignment(Pos.CENTER_LEFT);

        PrototypeFilterPane<RosterCard, ShipSortOrder> filter = new PrototypeFilterPane<>(
                ShipFilters.rosterCards(), _ -> { if (refreshOut[0] != null) refreshOut[0].run(); });

        refreshOut[0] = () -> {
            RosterView rv = admiral.getRoster();
            segActive.setText("Active (" + rv.getActiveCards().size() + ")");
            segMaint.setText("Maint (" + rv.getMaintenanceCards().size() + ")");
            segOneTime.setText("1-Time (" + rv.getOneTimeCards().size() + ")");
            segTraits.setText("Traits");

            int selIdx = selectedDockIndex[0];
            boolean traitMode = selIdx == 3;
            listView.setCellFactory(_ -> new ListCell<>() {
                @Override
                protected void updateItem(RosterCard card, boolean empty) {
                    super.updateItem(card, empty);
                    if (empty || card == null) {
                        setGraphic(null);
                    } else {
                        HBox view = traitMode
                                ? PrototypeCards.traitCard(card.getShip(), state.artwork(), ShipArtwork.Presentation.SPECIFIC, isSelected())
                                : PrototypeCards.rosterCard(card, state.artwork(), isSelected(), true);
                        view.prefWidthProperty().bind(listView.widthProperty().subtract(24));
                        view.maxWidthProperty().bind(listView.widthProperty().subtract(24));
                        setGraphic(view);
                    }
                }
            });

            List<RosterCard> source;
            if (selIdx == 1) {
                source = rv.getMaintenanceCards();
                quickMoveBtn.setText("Move Selected → Active");
                quickMoveBtn.setDisable(false);
            } else if (selIdx == 2) {
                source = rv.getOneTimeCards();
                quickMoveBtn.setText("One-Time (Auto-consumed)");
                quickMoveBtn.setDisable(true);
            } else if (selIdx == 3) {
                source = rv.getReusableCards().stream().filter(c -> c.getShip().hasTrait()).toList();
                quickMoveBtn.setText("Owned Starship Traits");
                quickMoveBtn.setDisable(true);
            } else {
                source = rv.getActiveCards();
                quickMoveBtn.setText("Move Selected → Maint");
                quickMoveBtn.setDisable(false);
            }
            listView.setItems(FXCollections.observableArrayList(filter.currentFilter().project(source)));
        };

        HBox dockTabs = PrototypeCards.segmentedControl(0, idx -> {
            selectedDockIndex[0] = idx;
            refreshOut[0].run();
        }, segActive, segMaint, segOneTime, segTraits);

        Runnable toggleSelectedState = () -> {
            List<RosterCard> selected = List.copyOf(listView.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) {
                return;
            }
            if (selectedDockIndex[0] == 0) {
                admiral.moveReusableCards(selected, RosterState.MAINTENANCE);
                state.setLastActionStatus("Moved " + selected.size() + " ship(s) → Maintenance");
                refreshOut[0].run();
            } else if (selectedDockIndex[0] == 1) {
                admiral.moveReusableCards(selected, RosterState.ACTIVE);
                state.setLastActionStatus("Moved " + selected.size() + " ship(s) → Active");
                refreshOut[0].run();
            }
        };
        quickMoveBtn.setOnAction(_ -> toggleSelectedState.run());
        listView.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                toggleSelectedState.run();
            }
        });

        refreshOut[0].run();

        VBox dock = new VBox(8, admQuickMeta, dockTabs, dockToolbar,
                filter.createView(PrototypeFilterPane.Style.POPOVER_BAR), listView);
        dock.getStyleClass().add("aso-card-panel");
        VBox.setVgrow(listView, Priority.ALWAYS);
        return dock;
    }

    private VBox createAssignmentsStage(Admiral admiral, Runnable onRosterMutated) {
        ToggleLabel c1 = new ToggleLabel("1");
        ToggleLabel c2 = new ToggleLabel("2");
        ToggleLabel c3 = new ToggleLabel("3");

        Button planBtn = PrototypeCards.noTruncate(new Button("Plan", FluentIcon.SPARKLE.node(14)));
        planBtn.getStyleClass().add("aso-accent-button");
        Button clearBtn = PrototypeCards.noTruncate(new Button("Clear", FluentIcon.DISMISS.node(14)));
        clearBtn.getStyleClass().add("aso-subtle-button");

        Label solBadge = new Label();
        solBadge.getStyleClass().add("aso-count-badge");
        solBadge.setMinWidth(Region.USE_PREF_SIZE);
        Button prevBtn = PrototypeCards.noTruncate(new Button("", FluentIcon.CHEVRON_LEFT.node(14)));
        prevBtn.getStyleClass().add("aso-icon-button");
        Button bestBtn = PrototypeCards.noTruncate(new Button("Best", FluentIcon.STAR.node(14)));
        bestBtn.getStyleClass().add("aso-subtle-button");
        Button nextBtn = PrototypeCards.noTruncate(new Button("", FluentIcon.CHEVRON_RIGHT.node(14)));
        nextBtn.getStyleClass().add("aso-icon-button");
        Button deployBtn = PrototypeCards.noTruncate(new Button("Deploy Ships", FluentIcon.SEND.node(14)));
        deployBtn.getStyleClass().add("aso-accent-button");

        VBox deckCards = new VBox(10);
        ScrollPane scroll = new ScrollPane(deckCards);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            List<CompositeSolution> sols = state.solutionsFor(admiral);
            int idx = state.solutionIndexFor(admiral);
            boolean hasSol = idx >= 0 && idx < sols.size();
            prevBtn.setDisable(!hasSol || idx <= 0);
            bestBtn.setDisable(!hasSol || idx == 0);
            nextBtn.setDisable(!hasSol || idx >= sols.size() - 1);
            deployBtn.setDisable(!hasSol);
            solBadge.setText(hasSol ? (idx + 1) + " / " + sols.size() : "No Plan");

            deckCards.getChildren().clear();
            CompositeSolution activeSol = hasSol ? sols.get(idx) : null;
            for (int i = 0; i < admiral.getAssignmentCount(); i++) {
                AssignmentSolution aSol = (activeSol != null && i < activeSol.size()) ? activeSol.getSolution(i) : null;
                deckCards.getChildren().add(createCockpitAssignmentCard(admiral, i, aSol, rebuild[0]));
            }
        };

        HBox countCtrl = PrototypeCards.segmentedControl(
                admiral.getAssignmentCount() - 1,
                idx -> {
                    admiral.setAssignmentCount(idx + 1);
                    state.solveFor(admiral);
                    rebuild[0].run();
                },
                c1, c2, c3);

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox actionRibbon = new HBox(6, countCtrl, planBtn, clearBtn, sp, solBadge, prevBtn, bestBtn, nextBtn, deployBtn);
        actionRibbon.setAlignment(Pos.CENTER_LEFT);
        actionRibbon.getStyleClass().add("aso-card-panel");
        actionRibbon.setPadding(new Insets(8, 10, 8, 10));

        planBtn.setOnAction(_ -> {
            List<CompositeSolution> found = state.solveFor(admiral);
            state.setLastActionStatus("Command Deck solved: " + found.size() + " composite solutions");
            rebuild[0].run();
        });
        clearBtn.setOnAction(_ -> {
            admiral.clearActiveAssignments();
            state.clearSolutionsFor(admiral);
            rebuild[0].run();
        });
        prevBtn.setOnAction(_ -> { state.setSolutionIndex(admiral, state.solutionIndexFor(admiral) - 1); rebuild[0].run(); });
        bestBtn.setOnAction(_ -> { state.setSolutionIndex(admiral, 0); rebuild[0].run(); });
        nextBtn.setOnAction(_ -> { state.setSolutionIndex(admiral, state.solutionIndexFor(admiral) + 1); rebuild[0].run(); });
        deployBtn.setOnAction(_ -> {
            int idx = state.solutionIndexFor(admiral);
            List<CompositeSolution> sols = state.solutionsFor(admiral);
            if (idx >= 0 && idx < sols.size()) {
                DeploymentOutcome out = admiral.deploySolution(sols.get(idx));
                state.clearSolutionsFor(admiral);
                state.setLastActionStatus("Deployed (" + out.getClass().getSimpleName() + ") — left Roster dock updated live!");
                onRosterMutated.run();
                rebuild[0].run();
            }
        });

        rebuild[0].run();
        VBox stageBox = new VBox(8, actionRibbon, scroll);
        return stageBox;
    }

    private Node createCockpitAssignmentCard(
            Admiral admiral,
            int index,
            AssignmentSolution solution,
            Runnable onChanged) {
        Assignment a = admiral.getAssignment(index);
        int sEng = solution == null ? 0 : solution.getEng();
        int sTac = solution == null ? 0 : solution.getTac();
        int sSci = solution == null ? 0 : solution.getSci();
        int sCrit = solution == null ? a.eventCritRate() : solution.getCritRate();

        Label badge = new Label("#" + (index + 1));
        badge.getStyleClass().add("aso-count-badge");

        ComboBox<AssignmentTemplate> tmpl = new ComboBox<>(FXCollections.observableArrayList(state.gameData().assignmentTemplates()));
        tmpl.setPromptText("Template...");
        tmpl.setPrefWidth(210);
        tmpl.setConverter(new StringConverter<>() {
            @Override public String toString(AssignmentTemplate t) { return t == null ? "" : t.name(); }
            @Override public AssignmentTemplate fromString(String s) { return null; }
        });
        tmpl.valueProperty().addListener((_, _, t) -> {
            if (t != null) {
                admiral.setAssignment(index, a.withRequirements(t.eng(), t.tac(), t.sci(), t.duration()));
                state.clearSolutionsFor(admiral);
                onChanged.run();
            }
        });

        ComboBox<Event> evBox = new ComboBox<>(FXCollections.observableArrayList(state.gameData().events()));
        evBox.setPromptText("Event...");
        evBox.setPrefWidth(160);
        evBox.setConverter(new StringConverter<>() {
            @Override public String toString(Event e) { return e == null ? "" : e.name(); }
            @Override public Event fromString(String s) { return null; }
        });
        evBox.valueProperty().addListener((_, _, ev) -> {
            if (ev != null) {
                admiral.setAssignment(index, a.withEvent(ev.eng(), ev.tac(), ev.sci(), ev.critRate()));
                state.clearSolutionsFor(admiral);
                onChanged.run();
            }
        });

        Slider crit = new Slider(0, 80, a.targetCritChance());
        crit.setPrefWidth(110);
        crit.setSnapToTicks(true);
        crit.setMajorTickUnit(20);
        Label critLbl = new Label(a.targetCritChance() + "%");
        critLbl.getStyleClass().add("aso-muted-label");

        HBox topControls = new HBox(8, badge, tmpl, evBox, crit, critLbl);
        topControls.setAlignment(Pos.CENTER_LEFT);

        HBox statBar = new HBox(8,
                PrototypeCards.statBadge("ENG", sEng, a.eng()),
                PrototypeCards.statBadge("TAC", sTac, a.tac()),
                PrototypeCards.statBadge("SCI", sSci, a.sci()),
                PrototypeCards.statBadge("CRIT", sCrit, a.critRate()));

        // 3-up horizontal Ship strip
        GridPane shipStrip = new GridPane();
        shipStrip.setHgap(8);
        RosterCard[] cards = solution == null ? new RosterCard[3] : solution.getRosterCards();
        for (int s = 0; s < 3; s++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(33.333);
            cc.setHgrow(Priority.ALWAYS);
            shipStrip.getColumnConstraints().add(cc);
            shipStrip.add(PrototypeCards.rosterCard(cards[s], state.artwork(), false, true), s, 0);
        }

        VBox card = new VBox(8, topControls, statBar, shipStrip);
        card.getStyleClass().add("aso-card-panel");
        return card;
    }
}
