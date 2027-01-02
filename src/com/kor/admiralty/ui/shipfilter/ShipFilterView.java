/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MultipleSelectionModel;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Callback;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.kor.admiralty.ui.resources.Strings.ShipFilter.*;

/**
 * Reusable JavaFX presentation of entries governed by one immutable {@link ShipFilter}.
 * Exposes a uniform collapsible {@link TitledPane} Ship Filter (collapsed by default,
 * zero free-text search, 21 controls across 4 columns with per-column {@code All | None}
 * links and global {@code Select All}), filtered count tracking, distinct empty-source vs.
 * zero-filter-match placeholders, exact-identity selection reconciliation, and
 * {@code !cell.isEmpty()}-gated double-click activation (ADR-0004, ADR-0009).
 *
 * @param <E> entry type displayed without copying identities
 * @param <O> ordering type paired with the entry type
 */
public final class ShipFilterView<E, O> extends BorderPane {

    private static final int TOTAL_FILTER_CONTROLS = 21;
    private static final String NO_MATCH_MESSAGE = "No Ships match the current filter";

    private final ListView<E> entries = new ListView<>();
    private final Presentation presentation;
    private final Map<ShipFaction, CheckBox> factionControls = new EnumMap<>(ShipFaction.class);
    private final Map<Role, CheckBox> roleControls = new EnumMap<>(Role.class);
    private final Map<Tier, CheckBox> tierControls = new EnumMap<>(Tier.class);
    private final Map<Rarity, CheckBox> rarityControls = new EnumMap<>(Rarity.class);
    private final Label filterSummaryBadge = new Label(LabelAll);
    private final Label emptySourceLabel = new Label();
    private final VBox emptySourcePlaceholder;
    private final VBox noFilterMatchPlaceholder;
    private final ShipDetailsView details;

    private final ReadOnlyIntegerWrapper visibleCount = new ReadOnlyIntegerWrapper(0);
    private final ReadOnlyIntegerWrapper totalCount = new ReadOnlyIntegerWrapper(0);
    private final ReadOnlyIntegerWrapper selectedCount = new ReadOnlyIntegerWrapper(0);
    private final ReadOnlyBooleanWrapper filtered = new ReadOnlyBooleanWrapper(false);

    private ShipFilter<E, O> filter;
    private List<E> sourceEntries = List.of();
    private Consumer<? super E> activation;
    private boolean suppressingControlEvents;
    private boolean reconcilingSelection;

    /**
     * Creates one typed Ship Filter view and publishes its initial entries through
     * the supplied immutable filter.
     *
     * @param filter         complete immutable initial Ship Filter
     * @param initialEntries caller-owned entries to project
     * @param cellFactory    pooled {@link ListCell} factory selected by {@link ShipFilterViews}
     * @param presentation   module-owned layout and empty-state policy
     * @param artwork        application-owned artwork for Ship details, when shown
     */
    ShipFilterView(
            ShipFilter<E, O> filter,
            Collection<? extends E> initialEntries,
            Callback<ListView<E>, ListCell<E>> cellFactory,
            Presentation presentation,
            ShipArtwork artwork) {
        FxThread.requireApplicationThread("construct a Ship Filter view");
        this.filter = Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(initialEntries, "entries");
        Objects.requireNonNull(cellFactory, "cellFactory");
        this.presentation = Objects.requireNonNull(presentation, "presentation");
        Objects.requireNonNull(artwork, "artwork");

        this.entries.getStyleClass().add("aso-ship-list");
        this.entries.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        this.entries.setCellFactory(listView -> {
            ListCell<E> cell = cellFactory.call(listView);
            cell.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
                if (activation != null
                        && event.getButton() == MouseButton.PRIMARY
                        && event.getClickCount() == 2
                        && !cell.isEmpty()
                        && cell.getItem() != null) {
                    activation.accept(cell.getItem());
                }
            });
            return cell;
        });

        this.emptySourceLabel.setText(presentation.defaultEmptyMessage());
        this.emptySourceLabel.getStyleClass().add("aso-muted-label");
        this.emptySourceLabel.setWrapText(true);
        this.emptySourcePlaceholder = new VBox(8, emptySourceLabel);
        this.emptySourcePlaceholder.setAlignment(Pos.CENTER);
        this.emptySourcePlaceholder.getStyleClass().add("aso-empty-placeholder");

        Label noMatchLabel = new Label(NO_MATCH_MESSAGE);
        noMatchLabel.getStyleClass().add("aso-muted-label");
        noMatchLabel.setWrapText(true);
        Button resetFilterButton = new Button(LabelResetFilter);
        resetFilterButton.getStyleClass().add("aso-subtle-button");
        resetFilterButton.setOnAction(event -> resetFilter());
        this.noFilterMatchPlaceholder = new VBox(8, noMatchLabel, resetFilterButton);
        this.noFilterMatchPlaceholder.setAlignment(Pos.CENTER);
        this.noFilterMatchPlaceholder.getStyleClass().add("aso-empty-placeholder");

        this.details = presentation.detailsArtworkPresentation() != null
                ? new ShipDetailsView(artwork, presentation.detailsArtworkPresentation())
                : null;

        this.entries.getSelectionModel().getSelectedIndices().addListener((ListChangeListener<Integer>) change -> {
            if (!reconcilingSelection) {
                syncSelectionObservers();
            }
        });
        this.entries.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
            if (!reconcilingSelection) {
                syncSelectionObservers();
            }
        });

        TitledPane filterPane = createFilterPane();
        VBox entriesContainer = new VBox(6, filterPane, entries);
        entriesContainer.setMinWidth(0);
        VBox.setVgrow(entries, Priority.ALWAYS);
        setCenter(entriesContainer);

        if (details != null) {
            setRight(details);
            BorderPane.setMargin(details, new Insets(0, 0, 0, 12));
        }

        present(initialEntries);
    }

    /**
     * Replaces the caller-owned source entries atomically while retaining the
     * active Ship Filter, ordering, and exact visible selection identities.
     *
     * @param replacementEntries entries to project and display
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     * @throws NullPointerException  if the collection, an entry, or required Ship facts are null
     */
    public void present(Collection<? extends E> replacementEntries) {
        FxThread.requireApplicationThread("present Ship Filter entries");
        List<E> replacement = List.copyOf(Objects.requireNonNull(replacementEntries, "entries"));
        replaceState(filter, replacement);
    }

    /**
     * Replaces the current typed ordering atomically while retaining source
     * entries, filter dimensions, and exact visible selection identities.
     *
     * @param order supported ordering paired with this entry type
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     * @throws NullPointerException  if {@code order} is null
     */
    public void orderBy(O order) {
        FxThread.requireApplicationThread("order Ship Filter entries");
        ShipFilter<E, O> replacementFilter = filter.withOrder(order);
        replaceState(replacementFilter, sourceEntries);
    }

    /**
     * Binds the semantic double-click action triggered strictly on primary-button
     * double-clicks over non-empty cells.
     *
     * @param action action receiving the exact activated entry on the FX thread
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     * @throws NullPointerException  if {@code action} is null
     */
    public void onActivation(Consumer<? super E> action) {
        FxThread.requireApplicationThread("bind Ship Filter activation");
        this.activation = Objects.requireNonNull(action, "action");
    }

    /**
     * Invokes {@code action} with an immutable snapshot of exact selected entries
     * in ascending visible order; does nothing when selection is empty.
     *
     * @param action action receiving the non-empty selection on the FX thread
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     * @throws NullPointerException  if {@code action} is null
     */
    public void actOnSelection(Consumer<? super List<E>> action) {
        FxThread.requireApplicationThread("act on Ship Filter selection");
        Objects.requireNonNull(action, "action");
        List<E> selection = selectedEntries();
        if (!selection.isEmpty()) {
            action.accept(selection);
        }
    }

    /**
     * Returns an immutable snapshot of currently visible (projected) entries in
     * presentation order.
     *
     * @return immutable visible entries
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public List<E> visibleEntries() {
        FxThread.requireApplicationThread("read visible Ship Filter entries");
        return List.copyOf(entries.getItems());
    }

    /**
     * Returns an immutable snapshot of selected entries in ascending visible order.
     *
     * @return immutable selected entries
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public List<E> selectedEntries() {
        FxThread.requireApplicationThread("read Ship Filter selection");
        List<Integer> indices = entries.getSelectionModel().getSelectedIndices();
        if (indices.isEmpty()) {
            return List.of();
        }
        List<E> items = entries.getItems();
        List<E> selected = new ArrayList<>(indices.size());
        for (Integer index : indices) {
            if (index != null && index >= 0 && index < items.size()) {
                selected.add(items.get(index));
            }
        }
        return List.copyOf(selected);
    }

    /**
     * Selects all currently visible entries in the list.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void selectAllVisible() {
        FxThread.requireApplicationThread("select all visible Ship Filter entries");
        entries.getSelectionModel().selectAll();
    }

    /**
     * Checks all 21 Ship Filter controls and publishes one atomic projection.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void resetFilter() {
        FxThread.requireApplicationThread("reset Ship Filter");
        suppressingControlEvents = true;
        try {
            factionControls.values().forEach(cb -> cb.setSelected(true));
            roleControls.values().forEach(cb -> cb.setSelected(true));
            tierControls.values().forEach(cb -> cb.setSelected(true));
            rarityControls.values().forEach(cb -> cb.setSelected(true));
        } finally {
            suppressingControlEvents = false;
        }
        publishSelectedFilter();
    }

    /**
     * Updates the context-specific placeholder displayed when the data source
     * itself has zero eligible entries.
     *
     * @param message non-null plain-text empty-source message
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     * @throws NullPointerException  if {@code message} is null
     */
    public void setEmptySourceMessage(String message) {
        FxThread.requireApplicationThread("set Ship Filter empty-source message");
        emptySourceLabel.setText(Objects.requireNonNull(message, "message"));
    }

    /**
     * Formats the filtered count badge as {@code "N <unit>"} when unfiltered or
     * {@code "N of M <unit>"} when narrowed by the Ship Filter.
     *
     * @param unit plural display unit (e.g. {@code "ships"} or {@code "traits"})
     * @return formatted count string
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     * @throws NullPointerException  if {@code unit} is null
     */
    public String formatCount(String unit) {
        FxThread.requireApplicationThread("format Ship Filter count");
        Objects.requireNonNull(unit, "unit");
        int visible = visibleCount.get();
        int total = totalCount.get();
        if (visible < total) {
            return visible + " of " + total + " " + unit;
        }
        return visible + " " + unit;
    }

    /** Returns the number of currently visible entries. */
    public int visibleCount() {
        FxThread.requireApplicationThread("read Ship Filter visible count");
        return visibleCount.get();
    }

    /** Returns the read-only visible count property. */
    public ReadOnlyIntegerProperty visibleCountProperty() {
        return visibleCount.getReadOnlyProperty();
    }

    /** Returns the total eligible entry count prior to Ship Filter narrowing. */
    public int totalCount() {
        FxThread.requireApplicationThread("read Ship Filter total count");
        return totalCount.get();
    }

    /** Returns the read-only total eligible count property. */
    public ReadOnlyIntegerProperty totalCountProperty() {
        return totalCount.getReadOnlyProperty();
    }

    /** Returns the number of currently selected visible entries. */
    public int selectedCount() {
        FxThread.requireApplicationThread("read Ship Filter selected count");
        return selectedCount.get();
    }

    /** Returns the read-only selected count property. */
    public ReadOnlyIntegerProperty selectedCountProperty() {
        return selectedCount.getReadOnlyProperty();
    }

    /** Reports whether the Ship Filter currently hides at least one eligible entry. */
    public boolean isFiltered() {
        FxThread.requireApplicationThread("read Ship Filter narrowed state");
        return filtered.get();
    }

    /** Returns the read-only narrowed-filter state property. */
    public ReadOnlyBooleanProperty filteredProperty() {
        return filtered.getReadOnlyProperty();
    }

    /**
     * Releases live artwork bindings held by rendered cells and optional details view.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    public void dispose() {
        FxThread.requireApplicationThread("dispose Ship Filter view");
        reconcilingSelection = true;
        try {
            entries.getSelectionModel().clearSelection();
            entries.getItems().clear();
        } finally {
            reconcilingSelection = false;
        }
        if (details != null) {
            details.dispose();
        }
        visibleCount.set(0);
        selectedCount.set(0);
    }

    private TitledPane createFilterPane() {
        buildControls();
        FlowPane columns = new FlowPane(18, 10);
        columns.setPrefWrapLength(540);
        columns.getChildren().addAll(
                buildColumn(LabelFaction, factionControls),
                buildColumn(LabelRole, roleControls),
                buildColumn(LabelTier, tierControls),
                buildColumn(LabelRarity, rarityControls));

        Button selectAllButton = new Button(LabelSelectAll);
        selectAllButton.getStyleClass().add("aso-subtle-button");
        selectAllButton.setMinWidth(Region.USE_PREF_SIZE);
        selectAllButton.setOnAction(event -> resetFilter());
        HBox resetRow = new HBox(8, selectAllButton);
        resetRow.setAlignment(Pos.CENTER_RIGHT);

        VBox content = new VBox(8, columns, resetRow);

        HBox titleGraphic = new HBox(8);
        titleGraphic.setAlignment(Pos.CENTER_LEFT);
        Label titleLabel = new Label(TitleFilter);
        titleLabel.getStyleClass().add("aso-pane-title");
        filterSummaryBadge.getStyleClass().add("aso-neutral-badge");
        titleGraphic.getChildren().addAll(FluentIcon.FILTER.node(14), titleLabel, filterSummaryBadge);

        TitledPane pane = new TitledPane();
        pane.getStyleClass().add("aso-filter-pane");
        pane.setGraphic(titleGraphic);
        pane.setContent(content);
        pane.setExpanded(false);
        pane.setAnimated(!Platform.getPreferences().isReducedMotion());
        refreshSummaryBadge();
        return pane;
    }

    private void buildControls() {
        addCheckBox(factionControls, ShipFaction.Federation, ShipFaction.Federation.toString());
        addCheckBox(factionControls, ShipFaction.Klingon, ShipFaction.Klingon.toString());
        addCheckBox(factionControls, ShipFaction.Romulan, ShipFaction.Romulan.toString());
        addCheckBox(factionControls, ShipFaction.JemHadar, "Jem'Hadar");
        addCheckBox(factionControls, ShipFaction.Universal, ShipFaction.Universal.toString());

        addCheckBox(roleControls, Role.Eng, LabelEngineering);
        addCheckBox(roleControls, Role.Tac, LabelTactical);
        addCheckBox(roleControls, Role.Sci, LabelScience);

        addCheckBox(tierControls, Tier.SmallCraft, Tier.SmallCraft.toString());
        addCheckBox(tierControls, Tier.Tier1, Tier.Tier1.toString());
        addCheckBox(tierControls, Tier.Tier2, Tier.Tier2.toString());
        addCheckBox(tierControls, Tier.Tier3, Tier.Tier3.toString());
        addCheckBox(tierControls, Tier.Tier4, Tier.Tier4.toString());
        addCheckBox(tierControls, Tier.Tier5, Tier.Tier5.toString());
        addCheckBox(tierControls, Tier.Tier6, Tier.Tier6.toString());

        addCheckBox(rarityControls, Rarity.Common, Rarity.Common.toString());
        addCheckBox(rarityControls, Rarity.Uncommon, Rarity.Uncommon.toString());
        addCheckBox(rarityControls, Rarity.Rare, Rarity.Rare.toString());
        addCheckBox(rarityControls, Rarity.VeryRare, Rarity.VeryRare.toString());
        addCheckBox(rarityControls, Rarity.UltraRare, Rarity.UltraRare.toString());
        addCheckBox(rarityControls, Rarity.Epic, Rarity.Epic.toString());
    }

    private <T> void addCheckBox(Map<T, CheckBox> controls, T value, String label) {
        CheckBox checkBox = new CheckBox(label);
        checkBox.setMinWidth(Region.USE_PREF_SIZE);
        checkBox.setSelected(initiallyAllows(value));
        checkBox.selectedProperty().addListener((obs, oldVal, newVal) -> {
            if (!suppressingControlEvents) {
                publishSelectedFilter();
            }
        });
        controls.put(value, checkBox);
    }

    private <T> VBox buildColumn(String heading, Map<T, CheckBox> controls) {
        Label headingLabel = new Label(heading);
        headingLabel.getStyleClass().add("aso-pane-title");
        headingLabel.setMinWidth(Region.USE_PREF_SIZE);

        Hyperlink allLink = createColumnLink(LabelAll, "Select all " + heading, () -> setColumnSelected(controls, true));
        Label separator = new Label("|");
        separator.getStyleClass().add("aso-muted-label");
        separator.setMinWidth(Region.USE_PREF_SIZE);
        Hyperlink noneLink = createColumnLink(LabelNone, "Clear all " + heading, () -> setColumnSelected(controls, false));

        HBox header = new HBox(4, headingLabel, allLink, separator, noneLink);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setMinWidth(Region.USE_PREF_SIZE);

        VBox column = new VBox(5);
        column.setMinWidth(Region.USE_PREF_SIZE);
        column.getChildren().add(header);
        column.getChildren().addAll(controls.values());
        return column;
    }

    private static Hyperlink createColumnLink(String text, String tooltip, Runnable action) {
        Hyperlink link = new Hyperlink(text);
        link.getStyleClass().add("aso-filter-link");
        link.setMinWidth(Region.USE_PREF_SIZE);
        link.setTooltip(new Tooltip(tooltip));
        link.setOnAction(event -> {
            link.setVisited(false);
            action.run();
        });
        return link;
    }

    private <T> void setColumnSelected(Map<T, CheckBox> controls, boolean selected) {
        suppressingControlEvents = true;
        try {
            controls.values().forEach(cb -> cb.setSelected(selected));
        } finally {
            suppressingControlEvents = false;
        }
        publishSelectedFilter();
    }

    private boolean initiallyAllows(Object value) {
        if (value instanceof ShipFaction faction) {
            return filter.allowedFactions().contains(faction);
        }
        if (value instanceof Role role) {
            return filter.allowedRoles().contains(role);
        }
        if (value instanceof Tier tier) {
            return filter.allowedTiers().contains(tier);
        }
        if (value instanceof Rarity rarity) {
            return filter.allowedRarities().contains(rarity);
        }
        throw new IllegalArgumentException("Unsupported Ship Filter control value: " + value);
    }

    private void publishSelectedFilter() {
        FxThread.requireApplicationThread("change a Ship Filter");
        ShipFilter<E, O> replacementFilter = filter
                .allowingFactions(selectedValues(factionControls))
                .allowingRoles(selectedValues(roleControls))
                .allowingTiers(selectedValues(tierControls))
                .allowingRarities(selectedValues(rarityControls));
        refreshSummaryBadge();
        replaceState(replacementFilter, sourceEntries);
    }

    private void replaceState(ShipFilter<E, O> replacementFilter, List<E> replacementSource) {
        List<E> selectedIdentities = selectedEntries();
        List<E> projection = replacementFilter.project(replacementSource);
        if (presentation.isTraits()) {
            projection = projection.stream()
                    .filter(entry -> replacementFilter.ship(entry).hasTrait())
                    .toList();
        }
        int nextTotal = computeTotalCount(replacementFilter, replacementSource, projection);

        this.filter = replacementFilter;
        this.sourceEntries = replacementSource;
        publishProjection(projection, nextTotal, selectedIdentities);
    }

    private void publishProjection(List<E> projection, int nextTotal, List<E> selectedIdentities) {
        reconcilingSelection = true;
        try {
            MultipleSelectionModel<E> selectionModel = entries.getSelectionModel();
            selectionModel.clearSelection();
            entries.getItems().setAll(projection);

            List<Integer> matchedIndices = new ArrayList<>();
            for (int index = 0; index < projection.size(); index++) {
                if (containsIdentity(selectedIdentities, projection.get(index))) {
                    matchedIndices.add(index);
                }
            }
            if (matchedIndices.size() == 1) {
                selectionModel.select(matchedIndices.getFirst().intValue());
            } else if (matchedIndices.size() > 1) {
                int first = matchedIndices.getFirst();
                int[] rest = new int[matchedIndices.size() - 1];
                for (int i = 1; i < matchedIndices.size(); i++) {
                    rest[i - 1] = matchedIndices.get(i);
                }
                selectionModel.selectIndices(first, rest);
            }
        } finally {
            reconcilingSelection = false;
        }

        visibleCount.set(projection.size());
        totalCount.set(nextTotal);
        filtered.set(projection.size() < nextTotal);
        entries.setPlaceholder(projection.isEmpty() && nextTotal > 0
                ? noFilterMatchPlaceholder
                : emptySourcePlaceholder);
        syncSelectionObservers();
    }

    private void syncSelectionObservers() {
        selectedCount.set(entries.getSelectionModel().getSelectedIndices().size());
        if (details != null) {
            E selectedEntry = entries.getSelectionModel().getSelectedItem();
            details.setShip(selectedEntry == null ? null : filter.ship(selectedEntry));
        }
    }

    private int computeTotalCount(ShipFilter<E, O> currentFilter, List<E> source, List<E> currentProjection) {
        if (activeFilterCount() == TOTAL_FILTER_CONTROLS) {
            return currentProjection.size();
        }
        if (presentation.isShipSelection()) {
            return currentFilter.allowAllClassified().project(source).size();
        }
        if (presentation.isTraits()) {
            int count = 0;
            for (E entry : source) {
                if (currentFilter.ship(entry).hasTrait()) {
                    count++;
                }
            }
            return count;
        }
        return source.size();
    }

    private void refreshSummaryBadge() {
        int active = activeFilterCount();
        filterSummaryBadge.setText(active == TOTAL_FILTER_CONTROLS
                ? LabelAll
                : active + " / " + TOTAL_FILTER_CONTROLS);
    }

    private int activeFilterCount() {
        return countSelected(factionControls)
                + countSelected(roleControls)
                + countSelected(tierControls)
                + countSelected(rarityControls);
    }

    private static <T> int countSelected(Map<T, CheckBox> controls) {
        int count = 0;
        for (CheckBox checkBox : controls.values()) {
            if (checkBox.isSelected()) {
                count++;
            }
        }
        return count;
    }

    private static <T> Set<T> selectedValues(Map<T, CheckBox> controls) {
        return controls.entrySet().stream()
                .filter(entry -> entry.getValue().isSelected())
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static boolean containsIdentity(List<?> identities, Object candidate) {
        for (Object identity : identities) {
            if (identity == candidate) {
                return true;
            }
        }
        return false;
    }

    /** Module-owned layout and empty-state policies selected via {@link ShipFilterViews}. */
    enum Presentation {
        REUSABLE_SHIP_SELECTION("No Ships available", ShipArtwork.Presentation.LOCAL_SPECIFIC),
        ONE_TIME_SHIP_SELECTION("No Ships available", ShipArtwork.Presentation.GENERIC),
        CARD_SELECTION("No Roster cards available", null),
        SHIP_USAGE("No Ship Usage recorded for this scope", null),
        REUSABLE_ROSTER("No Ships", null),
        ONE_TIME_ROSTER("No One-Time Ships — click Add One-Time Ship", null),
        ROSTER_TRAITS("No unlockable Starship Traits in this Roster", null),
        GAME_DATA_TRAITS("No Starship Traits available", null);

        private final String defaultEmptyMessage;
        private final ShipArtwork.Presentation detailsArtworkPresentation;

        Presentation(String defaultEmptyMessage, ShipArtwork.Presentation detailsArtworkPresentation) {
            this.defaultEmptyMessage = defaultEmptyMessage;
            this.detailsArtworkPresentation = detailsArtworkPresentation;
        }

        String defaultEmptyMessage() {
            return defaultEmptyMessage;
        }

        ShipArtwork.Presentation detailsArtworkPresentation() {
            return detailsArtworkPresentation;
        }

        boolean isShipSelection() {
            return this == REUSABLE_SHIP_SELECTION || this == ONE_TIME_SHIP_SELECTION;
        }

        boolean isTraits() {
            return this == ROSTER_TRAITS || this == GAME_DATA_TRAITS;
        }
    }
}
