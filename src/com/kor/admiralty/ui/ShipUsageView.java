/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.RosterChangeListener;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipUsageSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.UiImages;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.LabelUnnamedAdmiral;
import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;
import static com.kor.admiralty.ui.resources.Strings.ShipUsage.*;

/**
 * Lazy-retained top-level {@code Ship Usage} analytics view synchronized live
 * with {@link Admirals} and every tracked {@link Admiral}'s name, faction,
 * Roster, and usage changes via private listeners and {@link IdentityHashMap}
 * ownership (ADR-0009, #117, #127).
 */
final class ShipUsageView extends BorderPane {

    private final Admirals admirals;
    private final ClearUsageConfirmation clearUsageConfirmation;
    private final ShipFilterView<ShipUsageRow, ShipUsageSortOrder> usageFilterView;
    private final ObservableList<UsageScope> scopeItems = FXCollections.observableArrayList();
    private final ComboBox<UsageScope> scopeCombo = new ComboBox<>(scopeItems);
    private final Label summaryBadge = new Label();
    private final Button clearDataButton;

    private final Map<Admiral, TrackedAdmiral> trackedAdmirals = new IdentityHashMap<>();
    private final PropertyChangeListener admiralsListener = this::handleAdmiralsChange;
    private final PropertyChangeListener admiralListener = this::handleAdmiralChange;

    private List<ShipUsageRow> lastPresentedRows = List.of();
    private boolean suppressingSelectionEvents;
    private boolean clearingUsage;
    private boolean disposed;

    /**
     * Constructs the top-level Ship Usage view backed by the production
     * Cancel-default destructive confirmation dialog.
     *
     * @param admirals    Admirals whose current Rosters and usage history are represented
     * @param shipArtwork application-owned Ship Artwork lifetime
     * @throws NullPointerException  if any dependency is {@code null}
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    ShipUsageView(Admirals admirals, ShipArtwork shipArtwork) {
        FxClearUsageConfirmation defaultConfirmation = new FxClearUsageConfirmation();
        this(admirals, shipArtwork, defaultConfirmation);
        defaultConfirmation.ownerView = this;
    }

    /**
     * Package-private constructor injecting a deterministic confirmation boundary
     * for Headless Glass tests.
     */
    ShipUsageView(
            Admirals admirals,
            ShipArtwork shipArtwork,
            ClearUsageConfirmation clearUsageConfirmation) {
        FxThread.requireApplicationThread("construct ShipUsageView");
        this.admirals = Objects.requireNonNull(admirals, "admirals");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.clearUsageConfirmation = Objects.requireNonNull(clearUsageConfirmation, "clearUsageConfirmation");

        setPadding(new Insets(14, 16, 16, 16));

        Label titleLabel = new Label(Title);
        titleLabel.getStyleClass().add("aso-section-title");

        summaryBadge.getStyleClass().add("aso-count-badge");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        this.clearDataButton = new Button(LabelClearUsageData, FluentIcon.DELETE.node(14));
        this.clearDataButton.getStyleClass().add("aso-subtle-button");
        this.clearDataButton.setMinWidth(Region.USE_PREF_SIZE);
        this.clearDataButton.setTooltip(new Tooltip(DescClearUsageData));
        this.clearDataButton.setOnAction(event -> handleClearUsageData());

        HBox header = new HBox(10,
                FluentIcon.CHART.node(18),
                titleLabel,
                summaryBadge,
                headerSpacer,
                clearDataButton);
        header.setAlignment(Pos.CENTER_LEFT);

        scopeCombo.setPrefWidth(240);
        scopeCombo.setCellFactory(listView -> createScopeCell());
        scopeCombo.setButtonCell(createScopeCell());

        Label scopeLabel = new Label(LabelAdmirals + ":");
        scopeLabel.getStyleClass().add("aso-muted-label");

        Label sortLabel = new Label(LabelSortBy + ":");
        sortLabel.getStyleClass().add("aso-muted-label");

        HBox sortControl = buildSortSegmentedControl();

        Region barSpacer = new Region();
        HBox.setHgrow(barSpacer, Priority.ALWAYS);

        HBox controlsBar = new HBox(10, scopeLabel, scopeCombo, barSpacer, sortLabel, sortControl);
        controlsBar.setAlignment(Pos.CENTER_LEFT);
        controlsBar.getStyleClass().add("aso-card-panel");
        controlsBar.setPadding(new Insets(8, 12, 8, 12));

        VBox topArea = new VBox(8, header, controlsBar);
        setTop(topArea);
        BorderPane.setMargin(topArea, new Insets(0, 0, 10, 0));

        List<ShipUsageRow> initialRows = admirals.getShipUsageRows(admirals.getAdmirals());
        this.lastPresentedRows = initialRows;
        this.usageFilterView = new ShipFilterViews(shipArtwork).shipUsage(initialRows);
        this.usageFilterView.visibleCountProperty().addListener((obs, oldVal, newVal) -> refreshHeaderState());
        this.usageFilterView.totalCountProperty().addListener((obs, oldVal, newVal) -> refreshHeaderState());
        setCenter(usageFilterView);

        reconcileScopes(GroupScope.ALL);
        refreshHeaderState();

        scopeCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (disposed || suppressingSelectionEvents || newVal == null) {
                return;
            }
            presentScope(newVal);
        });
        admirals.addPropertyChangeListener(admiralsListener);
    }

    /**
     * Releases all domain listeners and embedded Ship Filter artwork bindings
     * idempotently on the FX Application Thread.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    void dispose() {
        FxThread.requireApplicationThread("dispose ShipUsageView");
        if (disposed) {
            return;
        }
        disposed = true;
        admirals.removePropertyChangeListener(admiralsListener);
        for (Admiral admiral : List.copyOf(trackedAdmirals.keySet())) {
            TrackedAdmiral tracked = trackedAdmirals.get(admiral);
            admiral.removePropertyChangeListener(admiralListener);
            admiral.removeRosterChangeListener(tracked.rosterListener());
        }
        trackedAdmirals.clear();
        usageFilterView.dispose();
        setDisable(true);
    }

    /**
     * Builds the Cancel-default destructive confirmation content pane for
     * {@code Clear Ship Usage Data?} (#117).
     */
    static Parent buildClearConfirmationContent(String scopeLabel, Consumer<Boolean> onResult) {
        FxThread.requireApplicationThread("build Clear Ship Usage confirmation content");
        Objects.requireNonNull(scopeLabel, "scopeLabel");
        Objects.requireNonNull(onResult, "onResult");

        Label title = new Label(TitleClearUsageData);
        title.getStyleClass().add("aso-section-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label message = new Label(String.format(MsgClearUsageData, scopeLabel));
        message.getStyleClass().add("aso-details-value");
        message.setWrapText(true);
        message.setMaxWidth(Double.MAX_VALUE);
        message.setMinHeight(Region.USE_PREF_SIZE);

        VBox body = new VBox(10, title, message);
        body.setPadding(new Insets(18, 20, 16, 20));
        body.setPrefWidth(430.0);

        Button cancelButton = new Button(LabelCancel);
        cancelButton.getStyleClass().add("aso-subtle-button");
        cancelButton.setMinWidth(Region.USE_PREF_SIZE);
        cancelButton.setDefaultButton(true);
        cancelButton.setCancelButton(true);
        cancelButton.setOnAction(event -> onResult.accept(false));

        Button confirmButton = new Button(LabelClearUsageData);
        confirmButton.getStyleClass().add("aso-danger-button");
        confirmButton.setMinWidth(Region.USE_PREF_SIZE);
        confirmButton.setDefaultButton(false);
        confirmButton.setOnAction(event -> onResult.accept(true));

        HBox footer = new HBox(8, cancelButton, confirmButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("aso-dialog-footer");

        VBox root = new VBox(body, footer);
        root.getStyleClass().add("aso-shell-root");
        return root;
    }

    private HBox buildSortSegmentedControl() {
        ToggleGroup sortGroup = new ToggleGroup();
        ToggleButton defaultBtn = createSortToggle(
                LabelDefaultSort, DescDefaultSort, ShipUsageSortOrder.Default, sortGroup, false);
        ToggleButton mostBtn = createSortToggle(
                LabelMostUsed, DescMostUsed, ShipUsageSortOrder.MostUsed, sortGroup, true);
        ToggleButton leastBtn = createSortToggle(
                LabelLeastUsed, DescLeastUsed, ShipUsageSortOrder.LeastUsed, sortGroup, false);

        HBox segmented = new HBox(2, defaultBtn, mostBtn, leastBtn);
        segmented.setAlignment(Pos.CENTER_LEFT);
        segmented.getStyleClass().add("aso-segmented");
        return segmented;
    }

    private ToggleButton createSortToggle(
            String text,
            String tooltipText,
            ShipUsageSortOrder order,
            ToggleGroup group,
            boolean initiallySelected) {
        ToggleButton button = new ToggleButton(text);
        button.getStyleClass().add("aso-segmented-btn");
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setTooltip(new Tooltip(tooltipText));
        button.setToggleGroup(group);
        button.setSelected(initiallySelected);
        button.setOnAction(event -> {
            if (!button.isSelected()) {
                button.setSelected(true);
                return;
            }
            if (!disposed) {
                usageFilterView.orderBy(order);
            }
        });
        return button;
    }

    private static ListCell<UsageScope> createScopeCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(UsageScope item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.label());
            }
        };
    }

    private void handleClearUsageData() {
        FxThread.requireApplicationThread("clear Ship Usage data");
        if (disposed || clearDataButton.isDisabled()) {
            return;
        }
        UsageScope targetedScope = selectedScope();
        if (!clearUsageConfirmation.confirm(targetedScope.label()) || disposed) {
            return;
        }
        clearingUsage = true;
        try {
            for (Admiral admiral : targetedScope.resolve(admirals)) {
                admiral.clearUsage();
            }
        } finally {
            clearingUsage = false;
        }
        if (disposed) {
            return;
        }
        UsageScope activeScope = reconcileScopes(selectedScope());
        presentScope(activeScope);
    }

    private void handleAdmiralsChange(PropertyChangeEvent event) {
        if (disposed || !Admirals.PROP_ADMIRALS.equals(event.getPropertyName())) {
            return;
        }
        FxThread.requireApplicationThread("synchronize Ship Usage Admirals");
        UsageScope previousSelection = selectedScope();
        UsageScope nextSelection = reconcileScopes(previousSelection);
        Admiral affected = event.getNewValue() instanceof Admiral added
                ? added
                : (event.getOldValue() instanceof Admiral removed ? removed : null);
        boolean shouldPublish = nextSelection != previousSelection
                || affected == null
                || previousSelection.includes(affected);
        if (shouldPublish) {
            presentScope(nextSelection);
        }
    }

    private void handleAdmiralChange(PropertyChangeEvent event) {
        if (disposed || !(event.getSource() instanceof Admiral admiral)) {
            return;
        }
        FxThread.requireApplicationThread("synchronize Ship Usage Admiral");
        TrackedAdmiral tracked = trackedAdmirals.get(admiral);
        if (tracked == null) {
            return;
        }
        String property = event.getPropertyName();
        if (Admiral.PROP_NAME.equals(property)) {
            refreshRenamedScope(tracked.scope());
        } else if (Admiral.PROP_FACTION.equals(property)
                && selectedScope() instanceof GroupScope group
                && group.isFactionGroup()) {
            presentScope(group);
        } else if (Admiral.PROP_USAGE.equals(property) && !clearingUsage) {
            presentActiveScopeIfChanged(admiral);
        }
    }

    private void handleRosterChange(Admiral admiral) {
        if (disposed) {
            return;
        }
        FxThread.requireApplicationThread("synchronize Ship Usage Roster");
        if (!trackedAdmirals.containsKey(admiral)) {
            return;
        }
        presentActiveScopeIfChanged(admiral);
    }

    private void refreshRenamedScope(AdmiralScope renamedScope) {
        int index = scopeItems.indexOf(renamedScope);
        if (index < 0) {
            return;
        }
        UsageScope selected = selectedScope();
        suppressingSelectionEvents = true;
        try {
            scopeItems.set(index, renamedScope);
            if (selected == renamedScope) {
                scopeCombo.setValue(renamedScope);
                if (scopeCombo.getButtonCell() != null) {
                    scopeCombo.getButtonCell().setText(renamedScope.label());
                }
            }
        } finally {
            suppressingSelectionEvents = false;
        }
    }

    private UsageScope selectedScope() {
        UsageScope selected = scopeCombo.getValue();
        return selected != null ? selected : GroupScope.ALL;
    }

    private UsageScope reconcileScopes(UsageScope desiredSelection) {
        List<Admiral> liveAdmirals = admirals.getAdmirals();
        Map<Admiral, Boolean> liveSet = new IdentityHashMap<>(liveAdmirals.size());
        for (Admiral admiral : liveAdmirals) {
            liveSet.put(admiral, Boolean.TRUE);
        }

        List<Admiral> removedAdmirals = new ArrayList<>();
        for (Admiral tracked : trackedAdmirals.keySet()) {
            if (!liveSet.containsKey(tracked)) {
                removedAdmirals.add(tracked);
            }
        }
        for (Admiral removed : removedAdmirals) {
            TrackedAdmiral removedEntry = trackedAdmirals.remove(removed);
            removed.removePropertyChangeListener(admiralListener);
            removed.removeRosterChangeListener(removedEntry.rosterListener());
        }

        for (Admiral live : liveAdmirals) {
            if (!trackedAdmirals.containsKey(live)) {
                RosterChangeListener rosterListener = change -> handleRosterChange(live);
                trackedAdmirals.put(live, new TrackedAdmiral(new AdmiralScope(live), rosterListener));
                live.addPropertyChangeListener(admiralListener);
                live.addRosterChangeListener(rosterListener);
            }
        }

        UsageScope nextSelection;
        if (desiredSelection instanceof AdmiralScope admiralScope) {
            TrackedAdmiral surviving = trackedAdmirals.get(admiralScope.admiral());
            nextSelection = surviving != null ? surviving.scope() : GroupScope.ALL;
        } else if (desiredSelection != null) {
            nextSelection = desiredSelection;
        } else {
            nextSelection = GroupScope.ALL;
        }

        List<UsageScope> replacementItems = new ArrayList<>(GroupScope.values().length + liveAdmirals.size());
        Collections.addAll(replacementItems, GroupScope.values());
        for (Admiral live : liveAdmirals) {
            replacementItems.add(trackedAdmirals.get(live).scope());
        }

        suppressingSelectionEvents = true;
        try {
            if (!matchesIdentities(scopeItems, replacementItems)) {
                scopeItems.setAll(replacementItems);
            }
            if (scopeCombo.getValue() != nextSelection) {
                scopeCombo.setValue(nextSelection);
            }
        } finally {
            suppressingSelectionEvents = false;
        }
        return nextSelection;
    }

    private void presentScope(UsageScope scope) {
        List<ShipUsageRow> rows = admirals.getShipUsageRows(scope.resolve(admirals));
        lastPresentedRows = rows;
        usageFilterView.present(rows);
        refreshHeaderState();
    }

    private void presentActiveScopeIfChanged(Admiral admiral) {
        UsageScope activeScope = selectedScope();
        if (!activeScope.includes(admiral)) {
            return;
        }
        List<ShipUsageRow> rows = admirals.getShipUsageRows(activeScope.resolve(admirals));
        if (rows.equals(lastPresentedRows)) {
            return;
        }
        lastPresentedRows = rows;
        usageFilterView.present(rows);
        refreshHeaderState();
    }

    private void refreshHeaderState() {
        int visible = usageFilterView.visibleCount();
        int total = usageFilterView.totalCount();
        long visibleDeploys = 0L;
        for (ShipUsageRow row : usageFilterView.visibleEntries()) {
            visibleDeploys += row.deploymentCount();
        }
        String shipsPart = visible < total
                ? visible + " of " + total + " ships"
                : visible + " ships";
        summaryBadge.setText(String.format(Locale.US, "%s \u00B7 %,d deploys", shipsPart, visibleDeploys));

        long totalScopeDeploys = 0L;
        for (ShipUsageRow row : lastPresentedRows) {
            totalScopeDeploys += row.deploymentCount();
        }
        clearDataButton.setDisable(totalScopeDeploys == 0L);
    }

    private static boolean matchesIdentities(List<UsageScope> current, List<UsageScope> replacement) {
        if (current.size() != replacement.size()) {
            return false;
        }
        for (int i = 0; i < current.size(); i++) {
            if (current.get(i) != replacement.get(i)) {
                return false;
            }
        }
        return true;
    }

    private record TrackedAdmiral(AdmiralScope scope, RosterChangeListener rosterListener) {
    }

    /** Confirms whether Ship Usage history for {@code scopeLabel} may be cleared. */
    @FunctionalInterface
    interface ClearUsageConfirmation {
        boolean confirm(String scopeLabel);
    }

    private static final class FxClearUsageConfirmation implements ClearUsageConfirmation {

        private ShipUsageView ownerView;

        @Override
        public boolean confirm(String scopeLabel) {
            Window owner = ownerView != null && ownerView.getScene() != null
                    ? ownerView.getScene().getWindow()
                    : null;
            Stage dialog = new Stage(StageStyle.DECORATED);
            dialog.initModality(Modality.WINDOW_MODAL);
            if (owner != null && owner.isShowing()) {
                dialog.initOwner(owner);
            }
            dialog.setTitle(TitleClearUsageData);
            dialog.setResizable(false);
            dialog.getIcons().setAll(UiImages.appImage());

            AtomicBoolean confirmed = new AtomicBoolean(false);
            Parent content = buildClearConfirmationContent(scopeLabel, accepted -> {
                confirmed.set(Boolean.TRUE.equals(accepted));
                dialog.close();
            });
            Scene scene = new Scene(content);
            FluentThemeController.propagateTheme(owner, scene);
            dialog.setScene(scene);
            dialog.sizeToScene();
            dialog.showAndWait();
            return confirmed.get();
        }
    }

    private sealed interface UsageScope permits GroupScope, AdmiralScope {
        String label();

        List<Admiral> resolve(Admirals admirals);

        boolean includes(Admiral admiral);
    }

    private enum GroupScope implements UsageScope {
        ALL(LabelAllAdmirals, EnumSet.allOf(PlayerFaction.class)),
        FEDERATION(LabelFederationAdmirals, EnumSet.of(
                PlayerFaction.Federation, PlayerFaction.RomulanFed, PlayerFaction.JemHadarFed)),
        KLINGON(LabelKlingonAdmirals, EnumSet.of(
                PlayerFaction.Klingon, PlayerFaction.RomulanKDF, PlayerFaction.JemHadarKDF)),
        ROMULAN(LabelRomulanAdmirals, EnumSet.of(
                PlayerFaction.RomulanFed, PlayerFaction.RomulanKDF)),
        JEM_HADAR(LabelJemHadarAdmirals, EnumSet.of(
                PlayerFaction.JemHadarFed, PlayerFaction.JemHadarKDF));

        private final String label;
        private final EnumSet<PlayerFaction> factions;

        GroupScope(String label, EnumSet<PlayerFaction> factions) {
            this.label = label;
            this.factions = factions;
        }

        private boolean isFactionGroup() {
            return this != ALL;
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public List<Admiral> resolve(Admirals admirals) {
            List<Admiral> liveAdmirals = admirals.getAdmirals();
            if (this == ALL) {
                return liveAdmirals;
            }
            List<Admiral> matching = new ArrayList<>();
            for (Admiral admiral : liveAdmirals) {
                if (includes(admiral)) {
                    matching.add(admiral);
                }
            }
            return List.copyOf(matching);
        }

        @Override
        public boolean includes(Admiral admiral) {
            return admiral != null && (this == ALL || factions.contains(admiral.getFaction()));
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final class AdmiralScope implements UsageScope {

        private final Admiral admiral;

        private AdmiralScope(Admiral admiral) {
            this.admiral = Objects.requireNonNull(admiral, "admiral");
        }

        private Admiral admiral() {
            return admiral;
        }

        @Override
        public String label() {
            String name = admiral.getName();
            return (name == null || name.isBlank()) ? LabelUnnamedAdmiral : name;
        }

        @Override
        public List<Admiral> resolve(Admirals admirals) {
            for (Admiral candidate : admirals.getAdmirals()) {
                if (candidate == admiral) {
                    return List.of(admiral);
                }
            }
            return List.of();
        }

        @Override
        public boolean includes(Admiral candidate) {
            return candidate == admiral;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof AdmiralScope that && this.admiral == that.admiral;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(admiral);
        }

        @Override
        public String toString() {
            return label();
        }
    }
}
