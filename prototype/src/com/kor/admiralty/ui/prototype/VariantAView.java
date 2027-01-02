/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * VARIANT A: Fluent Sidebar NavigationView (WinUI 3 Master-Detail Shell)
 * - Collapsible AtlantaFX 3.0.0 Sidebar listing Admirals + Reference views
 * - Horizontal command bars (no cramped vertical right button rail)
 * - Stacked horizontal split Assignment cards (controls left, 3 Ships right)
 * - Collapsible TitledPane Ship Filter
 */
package com.kor.admiralty.ui.prototype;

import atlantafx.base.controls.SegmentedControl;
import atlantafx.base.controls.Sidebar;
import atlantafx.base.controls.SidebarNav;
import atlantafx.base.controls.SidebarSection;
import atlantafx.base.controls.Tab;
import atlantafx.base.controls.TabLine;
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
import com.kor.admiralty.beans.Ship;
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
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Variant A: Classic Windows 11 WinUI 3 NavigationView using AtlantaFX 3.0.0's
 * collapsible {@link Sidebar} for Admirals + Reference/Analytics top-level nav.
 */
public final class VariantAView {

    private sealed interface NavTarget permits AdmiralTarget, TraitsTarget, UsageTarget, AddAdmiralTarget {
    }

    private record AdmiralTarget(Admiral admiral) implements NavTarget {
    }

    private record TraitsTarget() implements NavTarget {
    }

    private record UsageTarget() implements NavTarget {
    }

    private record AddAdmiralTarget() implements NavTarget {
    }

    private final PrototypeState state;
    private final Stage stage;
    private final BorderPane root = new BorderPane();
    private final HeaderBar headerBar = new HeaderBar();
    private final HeaderButtonGroup chromeButtons;
    private final Sidebar<NavTarget> sidebar = new Sidebar<>();
    private final StackPane contentHost = new StackPane();
    private boolean sidebarCollapsed;
    private boolean syncingSidebar;

    public VariantAView(PrototypeState state, Stage stage) {
        this.state = state;
        this.stage = stage;
        root.getStyleClass().add("aso-shell-root");

        buildHeaderBar();
        this.chromeButtons = PrototypeCards.attachHeaderChrome(headerBar, stage, state);
        buildSidebar();

        contentHost.getStyleClass().add("aso-content-surface");
        root.setTop(headerBar);
        root.setLeft(sidebar);
        root.setCenter(contentHost);

        renderActiveContent();
    }

    public Node root() {
        return root;
    }

    public void dispose() {
        chromeButtons.uninstall(headerBar, stage);
    }

    private void buildHeaderBar() {
        headerBar.getStyleClass().add("aso-header-bar");

        Button navToggle = new Button("", FluentIcon.NAVIGATION.node(16));
        navToggle.getStyleClass().add("aso-header-chip");
        navToggle.setTooltip(new Tooltip("Toggle Navigation Sidebar"));
        navToggle.setOnAction(_ -> {
            sidebarCollapsed = !sidebarCollapsed;
            sidebar.setCollapsed(sidebarCollapsed);
            state.setLastActionStatus(sidebarCollapsed ? "Sidebar collapsed to icon rail" : "Sidebar expanded");
        });

        Node brand = PrototypeCards.appBrandBadge(true);
        HeaderBar.setDragType(brand, HeaderDragType.DRAGGABLE_SUBTREE);

        Region dragSpacer = new Region();
        HBox.setHgrow(dragSpacer, Priority.ALWAYS);
        HeaderBar.setDragType(dragSpacer, HeaderDragType.DRAGGABLE);

        HBox utilities = PrototypeCards.headerUtilityControls(state, stage);
        HBox centerRow = new HBox(8, navToggle, brand, dragSpacer, utilities);
        centerRow.setAlignment(Pos.CENTER_LEFT);
        centerRow.setPadding(new Insets(0, 6, 0, 2));
        headerBar.setCenter(centerRow);
    }

    private void buildSidebar() {
        sidebar.getStyleClass().add("aso-sidebar");
        sidebar.setPrefWidth(242);
        rebuildSidebarItems();

        sidebar.getSelectionModel().selectedItemProperty().addListener((_, _, item) -> {
            if (syncingSidebar || item == null || item.getValue() == null) {
                return;
            }
            switch (item.getValue()) {
                case AdmiralTarget t -> {
                    state.setSelectedAdmiral(t.admiral());
                    state.setTopSection(PrototypeState.TopSection.ADMIRALS);
                    renderActiveContent();
                }
                case TraitsTarget _ -> {
                    state.setTopSection(PrototypeState.TopSection.STARSHIP_TRAITS);
                    renderActiveContent();
                }
                case UsageTarget _ -> {
                    state.setTopSection(PrototypeState.TopSection.SHIP_USAGE);
                    renderActiveContent();
                }
                case AddAdmiralTarget _ -> {
                    state.createNewAdmiral();
                    rebuildSidebarItems();
                    renderActiveContent();
                }
            }
        });
    }

    private void rebuildSidebarItems() {
        syncingSidebar = true;
        try {
            sidebar.getItems().clear();
            sidebar.getItems().add(new SidebarSection<>("ADMIRALS"));

            SidebarNav<NavTarget> toSelect = null;
            for (Admiral admiral : state.observableAdmirals()) {
                RosterView roster = admiral.getRoster();
                Label countPill = new Label(roster.getActiveCards().size() + "/" + roster.getMaintenanceCards().size());
                countPill.getStyleClass().add("aso-neutral-badge");
                SidebarNav<NavTarget> nav = new SidebarNav<>(
                        admiral.getName(),
                        FluentIcon.PERSON.node(16),
                        countPill);
                nav.setValue(new AdmiralTarget(admiral));
                sidebar.getItems().add(nav);
                if (state.getTopSection() == PrototypeState.TopSection.ADMIRALS
                        && admiral == state.getSelectedAdmiral()) {
                    toSelect = nav;
                }
            }

            SidebarNav<NavTarget> addNav = new SidebarNav<>("New Admiral", FluentIcon.PERSON_ADD.node(16));
            addNav.setValue(new AddAdmiralTarget());
            sidebar.getItems().add(addNav);

            sidebar.getItems().add(new SidebarSection<>("REFERENCE & ANALYTICS"));

            SidebarNav<NavTarget> traitsNav = new SidebarNav<>("Starship Traits", FluentIcon.BOOK_STAR.node(16));
            traitsNav.setValue(new TraitsTarget());
            sidebar.getItems().add(traitsNav);

            SidebarNav<NavTarget> usageNav = new SidebarNav<>("Ship Usage", FluentIcon.CHART.node(16));
            usageNav.setValue(new UsageTarget());
            sidebar.getItems().add(usageNav);

            if (state.getTopSection() == PrototypeState.TopSection.STARSHIP_TRAITS) {
                toSelect = traitsNav;
            } else if (state.getTopSection() == PrototypeState.TopSection.SHIP_USAGE) {
                toSelect = usageNav;
            }
            if (toSelect != null) {
                sidebar.getSelectionModel().select(toSelect);
            }
        } finally {
            syncingSidebar = false;
        }
    }

    private void renderActiveContent() {
        Node view = switch (state.getTopSection()) {
            case ADMIRALS -> createAdmiralWorkspace(state.getSelectedAdmiral());
            case STARSHIP_TRAITS -> PrototypeReferenceViews.createGameDataStarshipTraitsView(
                    state, PrototypeFilterPane.Style.COLLAPSIBLE_TOP);
            case SHIP_USAGE -> PrototypeReferenceViews.createShipUsageView(
                    state, stage, PrototypeFilterPane.Style.COLLAPSIBLE_TOP);
        };
        contentHost.getChildren().setAll(view);
    }

    private Node createAdmiralWorkspace(Admiral admiral) {
        if (admiral == null) {
            return new Label("No Admiral selected");
        }
        BorderPane workspace = new BorderPane();
        workspace.setPadding(new Insets(12, 16, 62, 16));

        // 1. Compact Fluent Admiral identity bar
        HBox identityBar = new HBox(10);
        identityBar.setAlignment(Pos.CENTER_LEFT);
        identityBar.getStyleClass().add("aso-card-panel");
        identityBar.setPadding(new Insets(8, 12, 8, 12));

        Label nameLbl = new Label("Admiral");
        nameLbl.getStyleClass().add("aso-muted-label");
        TextField nameField = new TextField(admiral.getName());
        nameField.setPrefWidth(200);
        nameField.textProperty().addListener((_, _, val) -> {
            if (val != null && !val.isBlank()) {
                admiral.setName(val);
                rebuildSidebarItems();
            }
        });

        Label facLbl = new Label("Faction");
        facLbl.getStyleClass().add("aso-muted-label");
        ComboBox<PlayerFaction> factionBox = new ComboBox<>(FXCollections.observableArrayList(PlayerFaction.values()));
        factionBox.setValue(admiral.getFaction());
        factionBox.valueProperty().addListener((_, _, v) -> {
            if (v != null) {
                admiral.setFaction(v);
            }
        });

        Label prioLbl = new Label("Prioritize");
        prioLbl.getStyleClass().add("aso-muted-label");
        ComboBox<ShipPriority> prioBox = new ComboBox<>(FXCollections.observableArrayList(ShipPriority.values()));
        prioBox.setValue(admiral.getPrioritizeActive() ? ShipPriority.Active : ShipPriority.OneTime);
        prioBox.valueProperty().addListener((_, _, v) -> {
            if (v != null) {
                admiral.setPrioritizeActive(v == ShipPriority.Active);
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button deleteBtn = new Button("Delete", FluentIcon.PERSON_DELETE.node(14));
        deleteBtn.getStyleClass().add("aso-subtle-button");
        deleteBtn.setOnAction(_ -> {
            state.removeSelectedAdmiral();
            rebuildSidebarItems();
            renderActiveContent();
        });

        identityBar.getChildren().addAll(nameLbl, nameField, facLbl, factionBox, prioLbl, prioBox, spacer, deleteBtn);

        // 2. Fluent underline Pivot tab bar for the 4 Admiral sub-views
        StackPane tabContent = new StackPane();
        Runnable showSelectedTab = () -> {
            Node body = switch (state.getAdmiralTab()) {
                case PRIMARY_SHIPS -> createPrimaryShipsTab(admiral);
                case ONE_TIME_SHIPS -> createOneTimeTab(admiral);
                case ASSIGNMENTS -> createAssignmentsTab(admiral);
                case STARSHIP_TRAITS -> createAdmiralTraitsTab(admiral);
            };
            tabContent.getChildren().setAll(body);
        };
        int initTabIdx = switch (state.getAdmiralTab()) {
            case PRIMARY_SHIPS -> 0;
            case ONE_TIME_SHIPS -> 1;
            case ASSIGNMENTS -> 2;
            case STARSHIP_TRAITS -> 3;
        };
        HBox pivotBar = PrototypeCards.pivotTabBar(initTabIdx, idx -> {
            PrototypeState.AdmiralTab next = switch (idx) {
                case 0 -> PrototypeState.AdmiralTab.PRIMARY_SHIPS;
                case 1 -> PrototypeState.AdmiralTab.ONE_TIME_SHIPS;
                case 3 -> PrototypeState.AdmiralTab.STARSHIP_TRAITS;
                default -> PrototypeState.AdmiralTab.ASSIGNMENTS;
            };
            state.setAdmiralTab(next);
            showSelectedTab.run();
        }, "Primary Ships", "One-Time Ships", "Assignments", "Starship Traits");
        showSelectedTab.run();

        VBox topBox = new VBox(8, identityBar, pivotBar);
        workspace.setTop(topBox);
        BorderPane.setMargin(topBox, new Insets(0, 0, 10, 0));
        workspace.setCenter(tabContent);
        return workspace;
    }

    private Node createPrimaryShipsTab(Admiral admiral) {
        // Horizontal Fluent Command Bar replacing Swing's cramped right vertical column
        HBox cmdBar = new HBox(8);
        cmdBar.setAlignment(Pos.CENTER_LEFT);
        Button addShip = new Button("Add Ship", FluentIcon.ADD.node(14));
        addShip.getStyleClass().add("aso-accent-button");
        addShip.setOnAction(_ -> state.setLastActionStatus("Add Ship dialog (prototype stub)"));
        Button removeShip = new Button("Remove Ship", FluentIcon.DELETE.node(14));
        removeShip.getStyleClass().add("aso-subtle-button");
        removeShip.setOnAction(_ -> state.setLastActionStatus("Remove Ship dialog (prototype stub)"));
        Button exportBtn = new Button("Export", FluentIcon.EXPORT.node(14));
        exportBtn.getStyleClass().add("aso-subtle-button");
        exportBtn.setOnAction(_ -> state.setLastActionStatus("Export Roster to .txt (prototype stub)"));
        Button importBtn = new Button("Import", FluentIcon.IMPORT.node(14));
        importBtn.getStyleClass().add("aso-subtle-button");
        importBtn.setOnAction(_ -> state.setLastActionStatus("Import Roster from .txt (prototype stub)"));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label tip = new Label("Double-click any Ship card to toggle Active ↔ Maintenance");
        tip.getStyleClass().add("aso-muted-label");
        cmdBar.getChildren().addAll(addShip, removeShip, exportBtn, importBtn, spacer, tip);

        Label activeTitle = new Label();
        activeTitle.getStyleClass().add("aso-pane-title");
        Label activeCount = new Label();
        activeCount.getStyleClass().add("aso-count-badge");
        HBox activeHeader = new HBox(8, activeTitle, activeCount);
        activeHeader.setAlignment(Pos.CENTER_LEFT);

        Label maintTitle = new Label();
        maintTitle.getStyleClass().add("aso-pane-title");
        Label maintCount = new Label();
        maintCount.getStyleClass().add("aso-neutral-badge");
        HBox maintHeader = new HBox(8, maintTitle, maintCount);
        maintHeader.setAlignment(Pos.CENTER_LEFT);

        ListView<RosterCard> activeList = createRosterListView(card -> {
            admiral.moveReusableCards(List.of(card), RosterState.MAINTENANCE);
            state.setLastActionStatus("Moved " + card.getShip().getName() + " → Maintenance");
        });
        ListView<RosterCard> maintList = createRosterListView(card -> {
            admiral.moveReusableCards(List.of(card), RosterState.ACTIVE);
            state.setLastActionStatus("Moved " + card.getShip().getName() + " → Active");
        });

        Runnable[] refreshLists = new Runnable[1];
        PrototypeFilterPane<RosterCard, ShipSortOrder> activeFilter = new PrototypeFilterPane<>(
                ShipFilters.rosterCards(), _ -> { if (refreshLists[0] != null) refreshLists[0].run(); });
        PrototypeFilterPane<RosterCard, ShipSortOrder> maintFilter = new PrototypeFilterPane<>(
                ShipFilters.rosterCards(), _ -> { if (refreshLists[0] != null) refreshLists[0].run(); });

        refreshLists[0] = () -> {
            RosterView rv = admiral.getRoster();
            List<RosterCard> act = activeFilter.currentFilter().project(rv.getActiveCards());
            List<RosterCard> mnt = maintFilter.currentFilter().project(rv.getMaintenanceCards());
            activeList.setItems(FXCollections.observableArrayList(act));
            maintList.setItems(FXCollections.observableArrayList(mnt));
            activeTitle.setText("Active Ships");
            activeCount.setText(rv.getActiveCards().size() + " ships");
            maintTitle.setText("Maintenance Ships");
            maintCount.setText(rv.getMaintenanceCards().size() + " ships");
            rebuildSidebarItems();
        };

        // Re-wire double click to also refresh lists immediately
        activeList.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                RosterCard c = activeList.getSelectionModel().getSelectedItem();
                if (c != null) {
                    admiral.moveReusableCards(List.of(c), RosterState.MAINTENANCE);
                    state.setLastActionStatus("Moved " + c.getShip().getName() + " → Maintenance");
                    refreshLists[0].run();
                }
            }
        });
        maintList.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                RosterCard c = maintList.getSelectionModel().getSelectedItem();
                if (c != null) {
                    admiral.moveReusableCards(List.of(c), RosterState.ACTIVE);
                    state.setLastActionStatus("Moved " + c.getShip().getName() + " → Active");
                    refreshLists[0].run();
                }
            }
        });

        Button allToActive = iconMoveButton(FluentIcon.CHEVRON_DOUBLE_LEFT, "Move all Maintenance → Active", () -> {
            List<RosterCard> m = admiral.getRoster().getMaintenanceCards();
            if (!m.isEmpty()) {
                admiral.moveReusableCards(m, RosterState.ACTIVE);
                state.setLastActionStatus("Moved all " + m.size() + " Maintenance ships → Active");
                refreshLists[0].run();
            }
        });
        Button selToActive = iconMoveButton(FluentIcon.CHEVRON_LEFT, "Move selected Maintenance → Active", () -> {
            List<RosterCard> sel = List.copyOf(maintList.getSelectionModel().getSelectedItems());
            if (!sel.isEmpty()) {
                admiral.moveReusableCards(sel, RosterState.ACTIVE);
                state.setLastActionStatus("Moved " + sel.size() + " selected ship(s) → Active");
                refreshLists[0].run();
            }
        });
        Button selToMaint = iconMoveButton(FluentIcon.CHEVRON_RIGHT, "Move selected Active → Maintenance", () -> {
            List<RosterCard> sel = List.copyOf(activeList.getSelectionModel().getSelectedItems());
            if (!sel.isEmpty()) {
                admiral.moveReusableCards(sel, RosterState.MAINTENANCE);
                state.setLastActionStatus("Moved " + sel.size() + " selected ship(s) → Maintenance");
                refreshLists[0].run();
            }
        });
        Button allToMaint = iconMoveButton(FluentIcon.CHEVRON_DOUBLE_RIGHT, "Move all Active → Maintenance", () -> {
            List<RosterCard> a = admiral.getRoster().getActiveCards();
            if (!a.isEmpty()) {
                admiral.moveReusableCards(a, RosterState.MAINTENANCE);
                state.setLastActionStatus("Moved all " + a.size() + " Active ships → Maintenance");
                refreshLists[0].run();
            }
        });

        VBox centerRail = new VBox(8, allToActive, selToActive, selToMaint, allToMaint);
        centerRail.setAlignment(Pos.CENTER);
        centerRail.setPadding(new Insets(0, 4, 0, 4));

        VBox activePane = new VBox(8, activeHeader, activeFilter.createView(PrototypeFilterPane.Style.COLLAPSIBLE_TOP), activeList);
        activePane.getStyleClass().add("aso-card-panel");
        VBox.setVgrow(activeList, Priority.ALWAYS);
        HBox.setHgrow(activePane, Priority.ALWAYS);

        VBox maintPane = new VBox(8, maintHeader, maintFilter.createView(PrototypeFilterPane.Style.COLLAPSIBLE_TOP), maintList);
        maintPane.getStyleClass().add("aso-card-panel");
        VBox.setVgrow(maintList, Priority.ALWAYS);
        HBox.setHgrow(maintPane, Priority.ALWAYS);

        HBox splitArea = new HBox(8, activePane, centerRail, maintPane);
        VBox.setVgrow(splitArea, Priority.ALWAYS);

        refreshLists[0].run();

        VBox container = new VBox(10, cmdBar, splitArea);
        return container;
    }

    private Node createOneTimeTab(Admiral admiral) {
        HBox cmdBar = new HBox(8);
        cmdBar.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label("One-Time Ships");
        title.getStyleClass().add("aso-pane-title");
        Label badge = new Label(admiral.getRoster().getOneTimeCards().size() + " cards");
        badge.getStyleClass().add("aso-count-badge");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button addBtn = new Button("Add One-Time Ship", FluentIcon.ADD.node(14));
        addBtn.getStyleClass().add("aso-accent-button");
        addBtn.setOnAction(_ -> state.setLastActionStatus("Add One-Time Ship dialog (prototype stub)"));
        Button remBtn = new Button("Remove One-Time Ship", FluentIcon.DELETE.node(14));
        remBtn.getStyleClass().add("aso-subtle-button");
        remBtn.setOnAction(_ -> state.setLastActionStatus("Remove One-Time Ship dialog (prototype stub)"));
        cmdBar.getChildren().addAll(title, badge, spacer, addBtn, remBtn);

        ListView<RosterCard> listView = createRosterListView(_ -> {});
        listView.setItems(FXCollections.observableArrayList(
                ShipFilters.rosterCards().project(admiral.getRoster().getOneTimeCards())));

        VBox card = new VBox(10, cmdBar, listView);
        card.getStyleClass().add("aso-card-panel");
        VBox.setVgrow(listView, Priority.ALWAYS);
        return card;
    }

    private Node createAdmiralTraitsTab(Admiral admiral) {
        List<RosterCard> traitCards = admiral.getRoster().getReusableCards().stream()
                .filter(c -> c.getShip().hasTrait())
                .toList();

        Label badge = new Label();
        badge.getStyleClass().add("aso-count-badge");

        ListView<RosterCard> listView = new ListView<>();
        listView.getStyleClass().add("aso-ship-list");
        listView.setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(RosterCard card, boolean empty) {
                super.updateItem(card, empty);
                if (empty || card == null) {
                    setGraphic(null);
                } else {
                    HBox view = PrototypeCards.traitCard(
                            card.getShip(), state.artwork(), ShipArtwork.Presentation.SPECIFIC, isSelected());
                    view.prefWidthProperty().bind(listView.widthProperty().subtract(28));
                    view.maxWidthProperty().bind(listView.widthProperty().subtract(28));
                    setGraphic(view);
                }
            }
        });

        PrototypeFilterPane<RosterCard, ShipSortOrder> filter = new PrototypeFilterPane<>(
                ShipFilters.rosterCards(),
                f -> {
                    List<RosterCard> projected = f.project(traitCards);
                    listView.setItems(FXCollections.observableArrayList(projected));
                    badge.setText(projected.size() + " owned traits");
                });
        List<RosterCard> initial = filter.currentFilter().project(traitCards);
        listView.setItems(FXCollections.observableArrayList(initial));
        badge.setText(initial.size() + " owned traits");

        HBox head = new HBox(8, new Label("Unlockable Starship Traits"), badge);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getChildren().getFirst().getStyleClass().add("aso-pane-title");

        VBox box = new VBox(8, head, filter.createView(PrototypeFilterPane.Style.COLLAPSIBLE_TOP), listView);
        VBox.setVgrow(listView, Priority.ALWAYS);
        return box;
    }

    private Node createAssignmentsTab(Admiral admiral) {
        ToggleLabel cnt1 = new ToggleLabel("1");
        ToggleLabel cnt2 = new ToggleLabel("2");
        ToggleLabel cnt3 = new ToggleLabel("3");

        Button planBtn = PrototypeCards.noTruncate(new Button("Plan", FluentIcon.SPARKLE.node(15)));
        planBtn.getStyleClass().add("aso-accent-button");
        planBtn.setTooltip(new Tooltip("Plan Assignments (find best Ships)"));
        Button clearBtn = PrototypeCards.noTruncate(new Button("Clear", FluentIcon.DISMISS.node(14)));
        clearBtn.getStyleClass().add("aso-subtle-button");

        Label planCounter = new Label();
        planCounter.getStyleClass().add("aso-count-badge");
        planCounter.setMinWidth(Region.USE_PREF_SIZE);
        Button prevBtn = PrototypeCards.noTruncate(new Button("", FluentIcon.CHEVRON_LEFT.node(14)));
        prevBtn.getStyleClass().add("aso-icon-button");
        prevBtn.setTooltip(new Tooltip("Previous Solution"));
        Button bestBtn = PrototypeCards.noTruncate(new Button("Best", FluentIcon.STAR.node(14)));
        bestBtn.getStyleClass().add("aso-subtle-button");
        Button nextBtn = PrototypeCards.noTruncate(new Button("", FluentIcon.CHEVRON_RIGHT.node(14)));
        nextBtn.getStyleClass().add("aso-icon-button");
        nextBtn.setTooltip(new Tooltip("Next Solution"));

        Button deployBtn = PrototypeCards.noTruncate(new Button("Deploy Ships", FluentIcon.SEND.node(15)));
        deployBtn.getStyleClass().add("aso-accent-button");

        VBox cardsStack = new VBox(12);
        ScrollPane scroll = new ScrollPane(cardsStack);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        Runnable[] rebuildCards = new Runnable[1];
        rebuildCards[0] = () -> {
            List<CompositeSolution> solutions = state.solutionsFor(admiral);
            int idx = state.solutionIndexFor(admiral);
            boolean hasSol = idx >= 0 && idx < solutions.size();
            prevBtn.setDisable(!hasSol || idx <= 0);
            bestBtn.setDisable(!hasSol || idx == 0);
            nextBtn.setDisable(!hasSol || idx >= solutions.size() - 1);
            deployBtn.setDisable(!hasSol);
            planCounter.setText(hasSol ? "Plan " + (idx + 1) + " / " + solutions.size() : "No solution");

            cardsStack.getChildren().clear();
            CompositeSolution activeSol = hasSol ? solutions.get(idx) : null;
            for (int i = 0; i < admiral.getAssignmentCount(); i++) {
                AssignmentSolution aSol = (activeSol != null && i < activeSol.size()) ? activeSol.getSolution(i) : null;
                cardsStack.getChildren().add(createHorizontalAssignmentCard(admiral, i, aSol, rebuildCards[0]));
            }
        };

        HBox countControl = PrototypeCards.segmentedControl(
                admiral.getAssignmentCount() - 1,
                selectedIdx -> {
                    int n = selectedIdx + 1;
                    admiral.setAssignmentCount(n);
                    state.solveFor(admiral);
                    state.setLastActionStatus("Assignment count -> " + n);
                    rebuildCards[0].run();
                },
                cnt1, cnt2, cnt3);

        Label slotsLbl = new Label("Slots:");
        slotsLbl.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer1 = new Region();
        HBox.setHgrow(spacer1, Priority.ALWAYS);
        HBox cmdBar = new HBox(8,
                slotsLbl, countControl, planBtn, clearBtn,
                spacer1, planCounter, prevBtn, bestBtn, nextBtn, deployBtn);
        cmdBar.setAlignment(Pos.CENTER_LEFT);
        cmdBar.getStyleClass().add("aso-card-panel");
        cmdBar.setPadding(new Insets(8, 12, 8, 12));

        planBtn.setOnAction(_ -> {
            List<CompositeSolution> found = state.solveFor(admiral);
            state.setLastActionStatus("Solved " + admiral.getAssignmentCount() + " Assignment(s): " + found.size() + " plan(s) found");
            rebuildCards[0].run();
        });
        clearBtn.setOnAction(_ -> {
            admiral.clearActiveAssignments();
            state.clearSolutionsFor(admiral);
            state.setLastActionStatus("Cleared active Assignments");
            rebuildCards[0].run();
        });
        prevBtn.setOnAction(_ -> {
            state.setSolutionIndex(admiral, state.solutionIndexFor(admiral) - 1);
            rebuildCards[0].run();
        });
        bestBtn.setOnAction(_ -> {
            state.setSolutionIndex(admiral, 0);
            rebuildCards[0].run();
        });
        nextBtn.setOnAction(_ -> {
            state.setSolutionIndex(admiral, state.solutionIndexFor(admiral) + 1);
            rebuildCards[0].run();
        });
        deployBtn.setOnAction(_ -> {
            int idx = state.solutionIndexFor(admiral);
            List<CompositeSolution> sols = state.solutionsFor(admiral);
            if (idx >= 0 && idx < sols.size()) {
                DeploymentOutcome outcome = admiral.deploySolution(sols.get(idx));
                state.clearSolutionsFor(admiral);
                state.setLastActionStatus("Deployed Solution (" + outcome.getClass().getSimpleName() + ") — Roster & Ship Usage updated in-memory");
                rebuildSidebarItems();
                rebuildCards[0].run();
            }
        });

        rebuildCards[0].run();
        return new VBox(10, cmdBar, scroll);
    }

    private Node createHorizontalAssignmentCard(
            Admiral admiral,
            int slotIndex,
            AssignmentSolution solution,
            Runnable onChanged) {
        Assignment a = admiral.getAssignment(slotIndex);
        int sEng = solution == null ? 0 : solution.getEng();
        int sTac = solution == null ? 0 : solution.getTac();
        int sSci = solution == null ? 0 : solution.getSci();
        int sCrit = solution == null ? a.eventCritRate() : solution.getCritRate();

        // Left side: Template, Event, Crit slider, Stat badges, collapsible numeric editor
        Label slotTitle = new Label("Assignment " + (slotIndex + 1));
        slotTitle.getStyleClass().add("aso-pane-title");

        ComboBox<AssignmentTemplate> templateBox = new ComboBox<>(
                FXCollections.observableArrayList(state.gameData().assignmentTemplates()));
        templateBox.setPromptText("Select Assignment Template...");
        templateBox.setMaxWidth(Double.MAX_VALUE);
        templateBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(AssignmentTemplate t) {
                return t == null ? "" : t.name() + " (" + t.eng() + "/" + t.tac() + "/" + t.sci() + ")";
            }

            @Override
            public AssignmentTemplate fromString(String s) {
                return null;
            }
        });
        templateBox.valueProperty().addListener((_, _, t) -> {
            if (t != null) {
                admiral.setAssignment(slotIndex, a.withRequirements(t.eng(), t.tac(), t.sci(), t.duration()));
                state.clearSolutionsFor(admiral);
                onChanged.run();
            }
        });

        ComboBox<Event> eventBox = new ComboBox<>(FXCollections.observableArrayList(state.gameData().events()));
        eventBox.setPromptText("Optional Event modifier...");
        eventBox.setMaxWidth(Double.MAX_VALUE);
        eventBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Event e) {
                return e == null ? "" : e.name();
            }

            @Override
            public Event fromString(String s) {
                return null;
            }
        });
        eventBox.valueProperty().addListener((_, _, ev) -> {
            if (ev != null) {
                admiral.setAssignment(slotIndex, a.withEvent(ev.eng(), ev.tac(), ev.sci(), ev.critRate()));
                state.clearSolutionsFor(admiral);
                onChanged.run();
            }
        });

        Label critLbl = new Label("Target Crit: " + a.targetCritChance() + "%");
        critLbl.getStyleClass().add("aso-muted-label");
        Slider critSlider = new Slider(0, 80, a.targetCritChance());
        critSlider.setMajorTickUnit(20);
        critSlider.setMinorTickCount(3);
        critSlider.setSnapToTicks(true);
        critSlider.setShowTickMarks(true);
        critSlider.setShowTickLabels(true);
        critSlider.valueChangingProperty().addListener((_, was, is) -> {
            if (was && !is) {
                int v = (int) Math.round(critSlider.getValue() / 5.0) * 5;
                admiral.setAssignment(slotIndex, a.withTargetCritChance(v));
                state.clearSolutionsFor(admiral);
                onChanged.run();
            }
        });
        HBox critRow = new HBox(10, critLbl, critSlider);
        critRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(critSlider, Priority.ALWAYS);

        HBox statBadges = new HBox(8,
                PrototypeCards.statBadge("ENG", sEng, a.eng()),
                PrototypeCards.statBadge("TAC", sTac, a.tac()),
                PrototypeCards.statBadge("SCI", sSci, a.sci()),
                PrototypeCards.statBadge("CRIT", sCrit, a.critRate()));

        TitledPane editStats = new TitledPane("Edit Required / Event Numbers", buildNumericGrid(admiral, slotIndex, a, onChanged));
        editStats.setExpanded(false);
        editStats.getStyleClass().add("aso-filter-pane");

        VBox leftCol = new VBox(8, slotTitle, templateBox, eventBox, critRow, statBadges, editStats);
        leftCol.setPrefWidth(420);
        leftCol.setMinWidth(340);

        // Right side: All 3 Assigned Ship cards visible at once (no nested sub-tab!)
        VBox shipsCol = new VBox(6);
        HBox.setHgrow(shipsCol, Priority.ALWAYS);
        RosterCard[] cards = solution == null ? new RosterCard[3] : solution.getRosterCards();
        for (int s = 0; s < 3; s++) {
            shipsCol.getChildren().add(PrototypeCards.rosterCard(cards[s], state.artwork(), false, false));
        }

        HBox card = new HBox(14, leftCol, shipsCol);
        card.getStyleClass().add("aso-card-panel");
        return card;
    }

    private GridPane buildNumericGrid(Admiral admiral, int slotIndex, Assignment a, Runnable onChanged) {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(6);
        grid.add(new Label("Stat"), 0, 0);
        grid.add(new Label("Required"), 1, 0);
        grid.add(new Label("Event"), 2, 0);

        Spinner<Integer> reqEng = numSpinner(a.requiredEng(), 0, 500, v -> {
            admiral.setAssignment(slotIndex, a.withRequiredEng(v));
            state.clearSolutionsFor(admiral);
            onChanged.run();
        });
        Spinner<Integer> reqTac = numSpinner(a.requiredTac(), 0, 500, v -> {
            admiral.setAssignment(slotIndex, a.withRequiredTac(v));
            state.clearSolutionsFor(admiral);
            onChanged.run();
        });
        Spinner<Integer> reqSci = numSpinner(a.requiredSci(), 0, 500, v -> {
            admiral.setAssignment(slotIndex, a.withRequiredSci(v));
            state.clearSolutionsFor(admiral);
            onChanged.run();
        });
        Spinner<Integer> evEng = numSpinner(a.eventEng(), -200, 200, v -> {
            admiral.setAssignment(slotIndex, a.withEventEng(v));
            state.clearSolutionsFor(admiral);
            onChanged.run();
        });
        Spinner<Integer> evTac = numSpinner(a.eventTac(), -200, 200, v -> {
            admiral.setAssignment(slotIndex, a.withEventTac(v));
            state.clearSolutionsFor(admiral);
            onChanged.run();
        });
        Spinner<Integer> evSci = numSpinner(a.eventSci(), -200, 200, v -> {
            admiral.setAssignment(slotIndex, a.withEventSci(v));
            state.clearSolutionsFor(admiral);
            onChanged.run();
        });

        grid.addRow(1, new Label("ENG"), reqEng, evEng);
        grid.addRow(2, new Label("TAC"), reqTac, evTac);
        grid.addRow(3, new Label("SCI"), reqSci, evSci);
        return grid;
    }

    private static Spinner<Integer> numSpinner(int initial, int min, int max, java.util.function.IntConsumer onCommit) {
        Spinner<Integer> sp = new Spinner<>(min, max, initial, 5);
        sp.setEditable(true);
        sp.setPrefWidth(82);
        sp.valueProperty().addListener((_, _, val) -> {
            if (val != null) {
                onCommit.accept(val);
            }
        });
        return sp;
    }

    private ListView<RosterCard> createRosterListView(java.util.function.Consumer<RosterCard> onActivate) {
        ListView<RosterCard> listView = new ListView<>();
        listView.getStyleClass().add("aso-ship-list");
        listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        listView.setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(RosterCard card, boolean empty) {
                super.updateItem(card, empty);
                if (empty || card == null) {
                    setGraphic(null);
                } else {
                    HBox view = PrototypeCards.rosterCard(card, state.artwork(), isSelected(), false);
                    view.prefWidthProperty().bind(listView.widthProperty().subtract(24));
                    view.maxWidthProperty().bind(listView.widthProperty().subtract(24));
                    setGraphic(view);
                }
            }
        });
        return listView;
    }

    private static Button iconMoveButton(FluentIcon icon, String tooltip, Runnable action) {
        Button btn = new Button("", icon.node(16));
        btn.getStyleClass().add("aso-icon-button");
        btn.setTooltip(new Tooltip(tooltip));
        btn.setOnAction(_ -> action.run());
        return btn;
    }
}
