/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * VARIANT B: Top Command Shell + Horizontal Admiral Strip (Compact / Float-Friendly)
 * - Zero permanent left sidebar -> maximizes horizontal width beside STO game client
 * - Top-level SegmentedControl integrated directly into JavaFX 27 HeaderBar
 * - Horizontal Admiral pill strip + Popover Ship Filter bar
 * - Parallel side-by-side multi-column Assignment cards (no vertical scroll for 1-3!)
 * - Pane-local Roster toolbars (removes the center 4-arrow transfer rail)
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
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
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
 * Variant B: Horizontal top-nav shell with integrated titlebar section switcher,
 * Admiral tab pills, Popover Ship Filter, and parallel side-by-side Assignment columns.
 */
public final class VariantBView {

    private final PrototypeState state;
    private final Stage stage;
    private final BorderPane root = new BorderPane();
    private final HeaderBar headerBar = new HeaderBar();
    private final HeaderButtonGroup chromeButtons;
    private final StackPane contentHost = new StackPane();

    public VariantBView(PrototypeState state, Stage stage) {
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

        ToggleLabel navAdmirals = new ToggleLabel("Admirals");
        ToggleLabel navTraits = new ToggleLabel("Starship Traits");
        ToggleLabel navUsage = new ToggleLabel("Ship Usage");
        int initTopIdx = switch (state.getTopSection()) {
            case ADMIRALS -> 0;
            case STARSHIP_TRAITS -> 1;
            case SHIP_USAGE -> 2;
        };
        HBox topNav = PrototypeCards.segmentedControl(initTopIdx, idx -> {
            state.setTopSection(switch (idx) {
                case 1 -> PrototypeState.TopSection.STARSHIP_TRAITS;
                case 2 -> PrototypeState.TopSection.SHIP_USAGE;
                default -> PrototypeState.TopSection.ADMIRALS;
            });
            renderActiveSection();
        }, navAdmirals, navTraits, navUsage);

        Region leftSpacer = new Region();
        HBox.setHgrow(leftSpacer, Priority.ALWAYS);
        HeaderBar.setDragType(leftSpacer, HeaderDragType.DRAGGABLE);

        Region rightSpacer = new Region();
        HBox.setHgrow(rightSpacer, Priority.ALWAYS);
        HeaderBar.setDragType(rightSpacer, HeaderDragType.DRAGGABLE);

        HBox utilities = PrototypeCards.headerUtilityControls(state, stage);
        HBox centerRow = new HBox(10, brand, leftSpacer, topNav, rightSpacer, utilities);
        centerRow.setAlignment(Pos.CENTER_LEFT);
        centerRow.setPadding(new Insets(0, 6, 0, 4));
        headerBar.setCenter(centerRow);
    }

    private void renderActiveSection() {
        Node view = switch (state.getTopSection()) {
            case ADMIRALS -> createAdmiralsTopShell();
            case STARSHIP_TRAITS -> PrototypeReferenceViews.createGameDataStarshipTraitsView(
                    state, PrototypeFilterPane.Style.POPOVER_BAR);
            case SHIP_USAGE -> PrototypeReferenceViews.createShipUsageView(
                    state, stage, PrototypeFilterPane.Style.POPOVER_BAR);
        };
        contentHost.getChildren().setAll(view);
    }

    private Node createAdmiralsTopShell() {
        BorderPane pane = new BorderPane();

        // Horizontal Admiral pill strip + workspace mode switcher on the right
        HBox admiralStrip = new HBox(6);
        admiralStrip.setAlignment(Pos.CENTER_LEFT);
        admiralStrip.getStyleClass().add("aso-admiral-strip");

        ToggleGroup admiralGroup = new ToggleGroup();
        for (Admiral admiral : state.observableAdmirals()) {
            ToggleButton pill = new ToggleButton(admiral.getName());
            pill.getStyleClass().add("aso-admiral-pill");
            pill.setToggleGroup(admiralGroup);
            pill.setSelected(admiral == state.getSelectedAdmiral());
            pill.setOnAction(_ -> {
                state.setSelectedAdmiral(admiral);
                renderActiveSection();
            });
            admiralStrip.getChildren().add(pill);
        }

        Button addAdm = new Button("", FluentIcon.PERSON_ADD.node(15));
        addAdm.getStyleClass().add("aso-header-chip");
        addAdm.setTooltip(new Tooltip("Add new Admiral"));
        addAdm.setOnAction(_ -> {
            state.createNewAdmiral();
            renderActiveSection();
        });

        Button delAdm = new Button("", FluentIcon.PERSON_DELETE.node(15));
        delAdm.getStyleClass().add("aso-header-chip");
        delAdm.setTooltip(new Tooltip("Delete current Admiral"));
        delAdm.setOnAction(_ -> {
            state.removeSelectedAdmiral();
            renderActiveSection();
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        ToggleLabel tabAssign = new ToggleLabel("Assignments");
        ToggleLabel tabPrimary = new ToggleLabel("Roster");
        ToggleLabel tabOneTime = new ToggleLabel("One-Time");
        ToggleLabel tabTraits = new ToggleLabel("Traits");

        StackPane bodyHost = new StackPane();
        bodyHost.setPadding(new Insets(12, 16, 62, 16));

        Admiral admiral = state.getSelectedAdmiral();
        Runnable showSubTab = () -> {
            Node body = switch (state.getAdmiralTab()) {
                case PRIMARY_SHIPS -> createPaneToolbarRoster(admiral);
                case ONE_TIME_SHIPS -> createOneTimePane(admiral);
                case STARSHIP_TRAITS -> createTraitsPane(admiral);
                case ASSIGNMENTS -> createParallelAssignmentsPane(admiral);
            };
            bodyHost.getChildren().setAll(body);
        };
        int initSubIdx = switch (state.getAdmiralTab()) {
            case ASSIGNMENTS -> 0;
            case PRIMARY_SHIPS -> 1;
            case ONE_TIME_SHIPS -> 2;
            case STARSHIP_TRAITS -> 3;
        };
        HBox subTabs = PrototypeCards.segmentedControl(initSubIdx, idx -> {
            state.setAdmiralTab(switch (idx) {
                case 1 -> PrototypeState.AdmiralTab.PRIMARY_SHIPS;
                case 2 -> PrototypeState.AdmiralTab.ONE_TIME_SHIPS;
                case 3 -> PrototypeState.AdmiralTab.STARSHIP_TRAITS;
                default -> PrototypeState.AdmiralTab.ASSIGNMENTS;
            });
            showSubTab.run();
        }, tabAssign, tabPrimary, tabOneTime, tabTraits);
        showSubTab.run();

        admiralStrip.getChildren().addAll(addAdm, delAdm, spacer, subTabs);

        // Ultra-slim Admiral metadata bar beneath strip
        HBox metaBar = new HBox(10);
        metaBar.setAlignment(Pos.CENTER_LEFT);
        metaBar.setPadding(new Insets(6, 16, 0, 16));
        TextField nameField = new TextField(admiral.getName());
        nameField.setPrefWidth(190);
        nameField.setOnAction(_ -> {
            if (!nameField.getText().isBlank()) {
                admiral.setName(nameField.getText());
                renderActiveSection();
            }
        });
        ComboBox<PlayerFaction> facBox = new ComboBox<>(FXCollections.observableArrayList(PlayerFaction.values()));
        facBox.setValue(admiral.getFaction());
        facBox.valueProperty().addListener((_, _, v) -> { if (v != null) admiral.setFaction(v); });
        ComboBox<ShipPriority> prioBox = new ComboBox<>(FXCollections.observableArrayList(ShipPriority.values()));
        prioBox.setValue(admiral.getPrioritizeActive() ? ShipPriority.Active : ShipPriority.OneTime);
        prioBox.valueProperty().addListener((_, _, v) -> { if (v != null) admiral.setPrioritizeActive(v == ShipPriority.Active); });
        Label metaHint = new Label("Compact shell: full horizontal canvas width for side-by-side planning");
        metaHint.getStyleClass().add("aso-muted-label");
        Region metaSpacer = new Region();
        HBox.setHgrow(metaSpacer, Priority.ALWAYS);
        metaBar.getChildren().addAll(
                new Label("Name:"), nameField,
                new Label("Faction:"), facBox,
                new Label("Prioritize:"), prioBox,
                metaSpacer, metaHint);

        pane.setTop(new VBox(admiralStrip, metaBar));
        pane.setCenter(bodyHost);
        return pane;
    }

    private Node createParallelAssignmentsPane(Admiral admiral) {
        ToggleLabel c1 = new ToggleLabel("1");
        ToggleLabel c2 = new ToggleLabel("2");
        ToggleLabel c3 = new ToggleLabel("3");

        Button planBtn = PrototypeCards.noTruncate(new Button("Plan Assignments", FluentIcon.SPARKLE.node(14)));
        planBtn.getStyleClass().add("aso-accent-button");
        Button clearBtn = PrototypeCards.noTruncate(new Button("Clear", FluentIcon.DISMISS.node(14)));
        clearBtn.getStyleClass().add("aso-subtle-button");

        Label solStatus = new Label();
        solStatus.getStyleClass().add("aso-count-badge");
        solStatus.setMinWidth(Region.USE_PREF_SIZE);
        Button prevBtn = PrototypeCards.noTruncate(new Button("", FluentIcon.CHEVRON_LEFT.node(14)));
        prevBtn.getStyleClass().add("aso-icon-button");
        Button bestBtn = PrototypeCards.noTruncate(new Button("Best", FluentIcon.STAR.node(14)));
        bestBtn.getStyleClass().add("aso-subtle-button");
        Button nextBtn = PrototypeCards.noTruncate(new Button("", FluentIcon.CHEVRON_RIGHT.node(14)));
        nextBtn.getStyleClass().add("aso-icon-button");
        Button deployBtn = PrototypeCards.noTruncate(new Button("Deploy Ships", FluentIcon.SEND.node(14)));
        deployBtn.getStyleClass().add("aso-accent-button");

        GridPane columns = new GridPane();
        columns.setHgap(12);
        columns.setVgap(12);
        VBox.setVgrow(columns, Priority.ALWAYS);

        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            List<CompositeSolution> sols = state.solutionsFor(admiral);
            int idx = state.solutionIndexFor(admiral);
            boolean hasSol = idx >= 0 && idx < sols.size();
            prevBtn.setDisable(!hasSol || idx <= 0);
            bestBtn.setDisable(!hasSol || idx == 0);
            nextBtn.setDisable(!hasSol || idx >= sols.size() - 1);
            deployBtn.setDisable(!hasSol);
            solStatus.setText(hasSol ? "Plan " + (idx + 1) + " / " + sols.size() : "Unsolved");

            columns.getChildren().clear();
            columns.getColumnConstraints().clear();
            int n = admiral.getAssignmentCount();
            CompositeSolution activeSol = hasSol ? sols.get(idx) : null;
            for (int i = 0; i < n; i++) {
                ColumnConstraints cc = new ColumnConstraints();
                cc.setPercentWidth(100.0 / n);
                cc.setHgrow(Priority.ALWAYS);
                columns.getColumnConstraints().add(cc);
                AssignmentSolution aSol = (activeSol != null && i < activeSol.size()) ? activeSol.getSolution(i) : null;
                Node colCard = createParallelColumnCard(admiral, i, aSol, n >= 3, rebuild[0]);
                columns.add(colCard, i, 0);
            }
        };

        HBox countCtrl = PrototypeCards.segmentedControl(
                admiral.getAssignmentCount() - 1,
                idx -> {
                    int n = idx + 1;
                    admiral.setAssignmentCount(n);
                    state.solveFor(admiral);
                    state.setLastActionStatus("Parallel Assignment columns -> " + n);
                    rebuild[0].run();
                },
                c1, c2, c3);

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox ribbon = new HBox(8, new Label("Slots:"), countCtrl, planBtn, clearBtn, sp,
                solStatus, prevBtn, bestBtn, nextBtn, deployBtn);
        ribbon.setAlignment(Pos.CENTER_LEFT);
        ribbon.getStyleClass().add("aso-card-panel");
        ribbon.setPadding(new Insets(8, 12, 8, 12));

        planBtn.setOnAction(_ -> {
            List<CompositeSolution> found = state.solveFor(admiral);
            state.setLastActionStatus("Solved " + admiral.getAssignmentCount() + " columns: " + found.size() + " plans");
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
                state.setLastActionStatus("Deployed (" + out.getClass().getSimpleName() + ")");
                rebuild[0].run();
            }
        });

        rebuild[0].run();

        ScrollPane scroll = new ScrollPane(columns);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        return new VBox(10, ribbon, scroll);
    }

    private Node createParallelColumnCard(
            Admiral admiral,
            int index,
            AssignmentSolution solution,
            boolean compactShips,
            Runnable onChanged) {
        Assignment a = admiral.getAssignment(index);
        int sEng = solution == null ? 0 : solution.getEng();
        int sTac = solution == null ? 0 : solution.getTac();
        int sSci = solution == null ? 0 : solution.getSci();
        int sCrit = solution == null ? a.eventCritRate() : solution.getCritRate();

        Label headerTitle = new Label("Assignment #" + (index + 1));
        headerTitle.getStyleClass().add("aso-pane-title");
        ToggleButton modeFlip = new ToggleButton("Edit Numbers");
        modeFlip.getStyleClass().add("aso-header-chip");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox cardHead = new HBox(8, headerTitle, sp, modeFlip);
        cardHead.setAlignment(Pos.CENTER_LEFT);

        ComboBox<AssignmentTemplate> tmpl = new ComboBox<>(FXCollections.observableArrayList(state.gameData().assignmentTemplates()));
        tmpl.setPromptText("Assignment Template...");
        tmpl.setMaxWidth(Double.MAX_VALUE);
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
        evBox.setMaxWidth(Double.MAX_VALUE);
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
        crit.setMajorTickUnit(20);
        crit.setSnapToTicks(true);
        Label critVal = new Label("Crit " + a.targetCritChance() + "%");
        critVal.getStyleClass().add("aso-muted-label");
        HBox critRow = new HBox(8, critVal, crit);
        critRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(crit, Priority.ALWAYS);

        GridPane badgesGrid = new GridPane();
        badgesGrid.setHgap(6);
        badgesGrid.setVgap(6);
        badgesGrid.add(PrototypeCards.statBadge("ENG", sEng, a.eng()), 0, 0);
        badgesGrid.add(PrototypeCards.statBadge("TAC", sTac, a.tac()), 1, 0);
        badgesGrid.add(PrototypeCards.statBadge("SCI", sSci, a.sci()), 0, 1);
        badgesGrid.add(PrototypeCards.statBadge("CRIT", sCrit, a.critRate()), 1, 1);

        VBox shipsView = new VBox(6);
        RosterCard[] cards = solution == null ? new RosterCard[3] : solution.getRosterCards();
        for (int s = 0; s < 3; s++) {
            shipsView.getChildren().add(PrototypeCards.rosterCard(cards[s], state.artwork(), false, compactShips));
        }

        VBox statsEdit = new VBox(6,
                new Label("Required ENG / TAC / SCI: " + a.requiredEng() + " / " + a.requiredTac() + " / " + a.requiredSci()),
                new Label("Event ENG / TAC / SCI / CRIT: " + a.eventEng() + " / " + a.eventTac() + " / " + a.eventSci() + " / " + a.eventCritRate()),
                new Label("Duration: " + a.duration() + " min"));
        statsEdit.getStyleClass().add("aso-muted-label");
        statsEdit.setPadding(new Insets(8));

        StackPane cardBody = new StackPane(shipsView);
        modeFlip.selectedProperty().addListener((_, _, edit) ->
                cardBody.getChildren().setAll(edit ? statsEdit : shipsView));

        VBox card = new VBox(8, cardHead, tmpl, evBox, critRow, badgesGrid, cardBody);
        card.getStyleClass().add("aso-card-panel");
        return card;
    }

    private Node createPaneToolbarRoster(Admiral admiral) {
        // No center transfer gutter! Each pane has its own inline action bar.
        ListView<RosterCard> activeList = createRosterList();
        ListView<RosterCard> maintList = createRosterList();

        Label activeBadge = new Label();
        activeBadge.getStyleClass().add("aso-count-badge");
        Label maintBadge = new Label();
        maintBadge.getStyleClass().add("aso-neutral-badge");

        Runnable[] refresh = new Runnable[1];
        PrototypeFilterPane<RosterCard, ShipSortOrder> activeFilter = new PrototypeFilterPane<>(
                ShipFilters.rosterCards(), _ -> { if (refresh[0] != null) refresh[0].run(); });
        PrototypeFilterPane<RosterCard, ShipSortOrder> maintFilter = new PrototypeFilterPane<>(
                ShipFilters.rosterCards(), _ -> { if (refresh[0] != null) refresh[0].run(); });

        refresh[0] = () -> {
            RosterView rv = admiral.getRoster();
            activeList.setItems(FXCollections.observableArrayList(activeFilter.currentFilter().project(rv.getActiveCards())));
            maintList.setItems(FXCollections.observableArrayList(maintFilter.currentFilter().project(rv.getMaintenanceCards())));
            activeBadge.setText(String.valueOf(rv.getActiveCards().size()));
            maintBadge.setText(String.valueOf(rv.getMaintenanceCards().size()));
        };

        Button addBtn = new Button("Add", FluentIcon.ADD.node(14));
        addBtn.getStyleClass().add("aso-accent-button");
        addBtn.setOnAction(_ -> state.setLastActionStatus("Add Ship (prototype stub)"));

        Button toMaint = new Button("To Maint", FluentIcon.CHEVRON_RIGHT.node(14));
        toMaint.getStyleClass().add("aso-subtle-button");
        toMaint.setOnAction(_ -> {
            List<RosterCard> sel = List.copyOf(activeList.getSelectionModel().getSelectedItems());
            if (!sel.isEmpty()) {
                admiral.moveReusableCards(sel, RosterState.MAINTENANCE);
                refresh[0].run();
            }
        });

        Button allMaint = new Button("All →");
        allMaint.getStyleClass().add("aso-subtle-button");
        allMaint.setOnAction(_ -> {
            List<RosterCard> all = admiral.getRoster().getActiveCards();
            if (!all.isEmpty()) {
                admiral.moveReusableCards(all, RosterState.MAINTENANCE);
                refresh[0].run();
            }
        });

        Region sp1 = new Region();
        HBox.setHgrow(sp1, Priority.ALWAYS);
        HBox activeHead = new HBox(6, new Label("Active Ships"), activeBadge, sp1, addBtn, toMaint, allMaint);
        activeHead.setAlignment(Pos.CENTER_LEFT);
        activeHead.getChildren().getFirst().getStyleClass().add("aso-pane-title");

        Button toActive = new Button("To Active", FluentIcon.CHEVRON_LEFT.node(14));
        toActive.getStyleClass().add("aso-subtle-button");
        toActive.setOnAction(_ -> {
            List<RosterCard> sel = List.copyOf(maintList.getSelectionModel().getSelectedItems());
            if (!sel.isEmpty()) {
                admiral.moveReusableCards(sel, RosterState.ACTIVE);
                refresh[0].run();
            }
        });
        Button allActive = new Button("← All");
        allActive.getStyleClass().add("aso-subtle-button");
        allActive.setOnAction(_ -> {
            List<RosterCard> all = admiral.getRoster().getMaintenanceCards();
            if (!all.isEmpty()) {
                admiral.moveReusableCards(all, RosterState.ACTIVE);
                refresh[0].run();
            }
        });
        Button ioBtn = new Button("Export/Import", FluentIcon.EXPORT.node(14));
        ioBtn.getStyleClass().add("aso-subtle-button");
        ioBtn.setOnAction(_ -> state.setLastActionStatus("Roster Export/Import (prototype stub)"));

        Region sp2 = new Region();
        HBox.setHgrow(sp2, Priority.ALWAYS);
        HBox maintHead = new HBox(6, new Label("Maintenance"), maintBadge, sp2, toActive, allActive, ioBtn);
        maintHead.setAlignment(Pos.CENTER_LEFT);
        maintHead.getChildren().getFirst().getStyleClass().add("aso-pane-title");

        activeList.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                RosterCard c = activeList.getSelectionModel().getSelectedItem();
                if (c != null) {
                    admiral.moveReusableCards(List.of(c), RosterState.MAINTENANCE);
                    refresh[0].run();
                }
            }
        });
        maintList.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                RosterCard c = maintList.getSelectionModel().getSelectedItem();
                if (c != null) {
                    admiral.moveReusableCards(List.of(c), RosterState.ACTIVE);
                    refresh[0].run();
                }
            }
        });

        VBox leftPane = new VBox(8, activeHead, activeFilter.createView(PrototypeFilterPane.Style.POPOVER_BAR), activeList);
        leftPane.getStyleClass().add("aso-card-panel");
        VBox.setVgrow(activeList, Priority.ALWAYS);
        HBox.setHgrow(leftPane, Priority.ALWAYS);

        VBox rightPane = new VBox(8, maintHead, maintFilter.createView(PrototypeFilterPane.Style.POPOVER_BAR), maintList);
        rightPane.getStyleClass().add("aso-card-panel");
        VBox.setVgrow(maintList, Priority.ALWAYS);
        HBox.setHgrow(rightPane, Priority.ALWAYS);

        refresh[0].run();
        return new HBox(12, leftPane, rightPane);
    }

    private Node createOneTimePane(Admiral admiral) {
        ListView<RosterCard> list = createRosterList();
        list.setItems(FXCollections.observableArrayList(
                ShipFilters.rosterCards().project(admiral.getRoster().getOneTimeCards())));
        VBox box = new VBox(8, new Label("One-Time Ships (" + admiral.getRoster().getOneTimeCards().size() + ")"), list);
        box.getStyleClass().add("aso-card-panel");
        box.getChildren().getFirst().getStyleClass().add("aso-pane-title");
        VBox.setVgrow(list, Priority.ALWAYS);
        return box;
    }

    private Node createTraitsPane(Admiral admiral) {
        List<RosterCard> cards = admiral.getRoster().getReusableCards().stream()
                .filter(c -> c.getShip().hasTrait())
                .toList();
        ListView<RosterCard> list = new ListView<>();
        list.getStyleClass().add("aso-ship-list");
        list.setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(RosterCard card, boolean empty) {
                super.updateItem(card, empty);
                if (empty || card == null) {
                    setGraphic(null);
                } else {
                    HBox view = PrototypeCards.traitCard(card.getShip(), state.artwork(), ShipArtwork.Presentation.SPECIFIC, isSelected());
                    view.prefWidthProperty().bind(list.widthProperty().subtract(28));
                    view.maxWidthProperty().bind(list.widthProperty().subtract(28));
                    setGraphic(view);
                }
            }
        });
        PrototypeFilterPane<RosterCard, ShipSortOrder> filter = new PrototypeFilterPane<>(
                ShipFilters.rosterCards(), f -> list.setItems(FXCollections.observableArrayList(f.project(cards))));
        list.setItems(FXCollections.observableArrayList(filter.currentFilter().project(cards)));
        VBox box = new VBox(8, filter.createView(PrototypeFilterPane.Style.POPOVER_BAR), list);
        VBox.setVgrow(list, Priority.ALWAYS);
        return box;
    }

    private ListView<RosterCard> createRosterList() {
        ListView<RosterCard> list = new ListView<>();
        list.getStyleClass().add("aso-ship-list");
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        list.setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(RosterCard card, boolean empty) {
                super.updateItem(card, empty);
                if (empty || card == null) {
                    setGraphic(null);
                } else {
                    HBox view = PrototypeCards.rosterCard(card, state.artwork(), isSelected(), false);
                    view.prefWidthProperty().bind(list.widthProperty().subtract(24));
                    view.maxWidthProperty().bind(list.widthProperty().subtract(24));
                    setGraphic(view);
                }
            }
        });
        return list;
    }
}
