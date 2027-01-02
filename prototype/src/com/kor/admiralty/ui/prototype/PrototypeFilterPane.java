/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Three Ship Filter control presentations (Collapsible TitledPane, Popover bar,
 * and Always-Open Sidebar) backed by ASO's real immutable ShipFilter.
 */
package com.kor.admiralty.ui.prototype;

import atlantafx.base.controls.Popover;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.ui.shipfilter.ShipFilter;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Interactive Ship Filter controls over real {@link ShipFilter} dimensions
 * (Faction / Role / Tier / Rarity; no free-text search per #107).
 */
public final class PrototypeFilterPane<E, O> {

    public enum Style {
        COLLAPSIBLE_TOP,
        POPOVER_BAR,
        LEFT_SIDEBAR
    }

    private static final int TOTAL_BOXES = 21;

    private final Map<ShipFaction, CheckBox> factionBoxes = new EnumMap<>(ShipFaction.class);
    private final Map<Role, CheckBox> roleBoxes = new EnumMap<>(Role.class);
    private final Map<Tier, CheckBox> tierBoxes = new EnumMap<>(Tier.class);
    private final Map<Rarity, CheckBox> rarityBoxes = new EnumMap<>(Rarity.class);
    private final Consumer<ShipFilter<E, O>> onFilterChanged;
    private ShipFilter<E, O> currentFilter;
    private boolean suppressing;
    private final Label summaryBadge = new Label("All");

    public PrototypeFilterPane(ShipFilter<E, O> initialFilter, Consumer<ShipFilter<E, O>> onFilterChanged) {
        this.currentFilter = initialFilter;
        this.onFilterChanged = onFilterChanged;
        buildCheckBoxes();
    }

    public ShipFilter<E, O> currentFilter() {
        return currentFilter;
    }

    public void updateOrder(O order) {
        currentFilter = currentFilter.withOrder(order);
        onFilterChanged.accept(currentFilter);
    }

    public Node createView(Style style) {
        return switch (style) {
            case COLLAPSIBLE_TOP -> createCollapsiblePane();
            case POPOVER_BAR -> createPopoverBar();
            case LEFT_SIDEBAR -> createSidebarPanel();
        };
    }

    private Node createCollapsiblePane() {
        VBox content = new VBox(8, createFourColumnGrid(), createResetRow());
        TitledPane pane = new TitledPane();
        pane.getStyleClass().add("aso-filter-pane");
        pane.setExpanded(false);
        pane.setAnimated(!Platform.getPreferences().isReducedMotion());

        HBox titleGraphic = new HBox(8);
        titleGraphic.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label("Filter Ships");
        title.getStyleClass().add("aso-pane-title");
        summaryBadge.getStyleClass().add("aso-neutral-badge");
        titleGraphic.getChildren().addAll(FluentIcon.FILTER.node(14), title, summaryBadge);
        pane.setGraphic(titleGraphic);
        pane.setContent(content);
        refreshBadge();
        return pane;
    }

    private Node createPopoverBar() {
        HBox bar = new HBox(8);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(2, 0, 4, 0));

        Button filterBtn = new Button("Filter Ships", FluentIcon.FILTER.node(14));
        filterBtn.getStyleClass().add("aso-subtle-button");

        summaryBadge.getStyleClass().add("aso-count-badge");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button resetBtn = new Button("Reset");
        resetBtn.getStyleClass().add("aso-header-chip");
        resetBtn.setOnAction(_ -> resetAll());

        VBox popContent = new VBox(10, createFourColumnGrid(), createResetRow());
        popContent.setPadding(new Insets(12));
        Popover popover = new Popover(popContent);
        popover.setTitle("Filter Ships");
        popover.setArrowLocation(Popover.ArrowLocation.TOP_LEFT);
        popover.setDetachable(false);

        filterBtn.setOnAction(_ -> {
            if (popover.isShowing()) {
                popover.hide();
            } else {
                popover.show(filterBtn);
            }
        });

        refreshBadge();
        bar.getChildren().addAll(filterBtn, summaryBadge, spacer, resetBtn);
        return bar;
    }

    private Node createSidebarPanel() {
        VBox panel = new VBox(10);
        panel.getStyleClass().add("aso-card-panel");
        panel.setMinWidth(210);
        panel.setPrefWidth(225);
        panel.setMaxWidth(240);

        HBox head = new HBox(6);
        head.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label("Ship Filter");
        title.getStyleClass().add("aso-pane-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        summaryBadge.getStyleClass().add("aso-count-badge");
        head.getChildren().addAll(FluentIcon.FILTER.node(14), title, spacer, summaryBadge);

        VBox groups = new VBox(10,
                verticalGroup("Faction", factionBoxes),
                verticalGroup("Role", roleBoxes),
                verticalGroup("Tier", tierBoxes),
                verticalGroup("Rarity", rarityBoxes),
                createResetRow());

        refreshBadge();
        panel.getChildren().addAll(head, groups);
        return panel;
    }

    private GridPane createFourColumnGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(5);

        addColumn(grid, 0, "Faction", factionBoxes);
        addColumn(grid, 1, "Role", roleBoxes);
        addColumn(grid, 2, "Tier", tierBoxes);
        addColumn(grid, 3, "Rarity", rarityBoxes);
        return grid;
    }

    private <T> void addColumn(GridPane grid, int col, String heading, Map<T, CheckBox> map) {
        Label h = new Label(heading);
        h.getStyleClass().add("aso-pane-title");
        grid.add(h, col, 0);
        int row = 1;
        for (CheckBox cb : map.values()) {
            grid.add(cb, col, row++);
        }
    }

    private <T> VBox verticalGroup(String heading, Map<T, CheckBox> map) {
        VBox box = new VBox(4);
        Label h = new Label(heading);
        h.getStyleClass().add("aso-muted-label");
        h.setStyle("-fx-font-weight: 600;");
        box.getChildren().add(h);
        box.getChildren().addAll(map.values());
        return box;
    }

    private HBox createResetRow() {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_RIGHT);
        Button selectAll = new Button("Select All");
        selectAll.getStyleClass().add("aso-subtle-button");
        selectAll.setOnAction(_ -> resetAll());
        row.getChildren().add(selectAll);
        return row;
    }

    private void buildCheckBoxes() {
        for (ShipFaction f : new ShipFaction[]{
                ShipFaction.Federation, ShipFaction.Klingon, ShipFaction.Romulan,
                ShipFaction.JemHadar, ShipFaction.Universal}) {
            factionBoxes.put(f, makeBox(f.toString(), true));
        }
        roleBoxes.put(Role.Eng, makeBox("Engineering", true));
        roleBoxes.put(Role.Tac, makeBox("Tactical", true));
        roleBoxes.put(Role.Sci, makeBox("Science", true));
        for (Tier t : new Tier[]{
                Tier.SmallCraft, Tier.Tier1, Tier.Tier2, Tier.Tier3, Tier.Tier4, Tier.Tier5, Tier.Tier6}) {
            tierBoxes.put(t, makeBox(t.toString(), true));
        }
        for (Rarity r : new Rarity[]{
                Rarity.Common, Rarity.Uncommon, Rarity.Rare, Rarity.VeryRare, Rarity.UltraRare, Rarity.Epic}) {
            rarityBoxes.put(r, makeBox(r.toString(), true));
        }
    }

    private CheckBox makeBox(String label, boolean selected) {
        CheckBox cb = new CheckBox(label);
        cb.setSelected(selected);
        cb.selectedProperty().addListener((_, _, _) -> {
            if (!suppressing) {
                emitFilter();
            }
        });
        return cb;
    }

    private void resetAll() {
        suppressing = true;
        try {
            factionBoxes.values().forEach(cb -> cb.setSelected(true));
            roleBoxes.values().forEach(cb -> cb.setSelected(true));
            tierBoxes.values().forEach(cb -> cb.setSelected(true));
            rarityBoxes.values().forEach(cb -> cb.setSelected(true));
        } finally {
            suppressing = false;
        }
        emitFilter();
    }

    private void emitFilter() {
        currentFilter = currentFilter
                .allowingFactions(selectedSet(factionBoxes))
                .allowingRoles(selectedSet(roleBoxes))
                .allowingTiers(selectedSet(tierBoxes))
                .allowingRarities(selectedSet(rarityBoxes));
        refreshBadge();
        onFilterChanged.accept(currentFilter);
    }

    private void refreshBadge() {
        int active = countSelected(factionBoxes) + countSelected(roleBoxes)
                + countSelected(tierBoxes) + countSelected(rarityBoxes);
        if (active == TOTAL_BOXES) {
            summaryBadge.setText("All");
        } else {
            summaryBadge.setText(active + " / " + TOTAL_BOXES);
        }
    }

    private static <T> int countSelected(Map<T, CheckBox> map) {
        return (int) map.values().stream().filter(CheckBox::isSelected).count();
    }

    private static <T> Set<T> selectedSet(Map<T, CheckBox> map) {
        return map.entrySet().stream()
                .filter(e -> e.getValue().isSelected())
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }
}
