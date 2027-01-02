/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.base.controls.Sidebar;
import atlantafx.base.controls.SidebarNav;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.RosterChangeListener;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.FluentIcon;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.UiImages;
import com.kor.admiralty.ui.workspace.AdmiralWorkspace;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;
import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;

/**
 * Owns {@link Admirals} lifecycle, {@link IdentityHashMap}-backed live
 * {@link Sidebar} name and {@code Active/Maintenance} count-pill synchronization,
 * lazy construction and retention of {@link AdmiralWorkspace}s, {@code New Admiral}
 * creation, and host-owned Cancel-default Admiral deletion (ADR-0009, #117, #127).
 */
final class AdmiralWorkspaceHost {

    private static final String LABEL_DELETE_ADMIRAL_ACTION = "Delete Admiral";

    private final Sidebar<NavTarget> sidebar;
    private final SidebarNav<NavTarget> addAdmiralNav;
    private final Admirals admirals;
    private final GameData gameData;
    private final Path dataDirectory;
    private final ShipArtwork shipArtwork;
    private final Consumer<Admiral> onSelectAdmiral;
    private final Runnable onNoAdmiralsRemaining;
    private final DeletionConfirmation deletionConfirmation;

    private final Map<Admiral, TrackedAdmiral> trackedByAdmiral = new IdentityHashMap<>();
    private final PropertyChangeListener admiralsListener = this::handleAdmiralsChange;
    private final PropertyChangeListener admiralNameListener = this::handleAdmiralPropertyChange;

    private boolean mutatingAdmirals;
    private boolean disposed;

    /**
     * Constructs the workspace host backed by the production Cancel-default
     * modal deletion confirmation dialog anchored to {@code sidebar}'s window.
     */
    AdmiralWorkspaceHost(
            Sidebar<NavTarget> sidebar,
            SidebarNav<NavTarget> addAdmiralNav,
            Admirals admirals,
            GameData gameData,
            Path dataDirectory,
            ShipArtwork shipArtwork,
            Consumer<Admiral> onSelectAdmiral,
            Runnable onNoAdmiralsRemaining) {
        this(
                sidebar,
                addAdmiralNav,
                admirals,
                gameData,
                dataDirectory,
                shipArtwork,
                onSelectAdmiral,
                onNoAdmiralsRemaining,
                admiral -> confirmDeletionDialog(sidebar, admiral));
    }

    /**
     * Package-private constructor injecting a deterministic confirmation boundary
     * for Headless Glass tests.
     */
    AdmiralWorkspaceHost(
            Sidebar<NavTarget> sidebar,
            SidebarNav<NavTarget> addAdmiralNav,
            Admirals admirals,
            GameData gameData,
            Path dataDirectory,
            ShipArtwork shipArtwork,
            Consumer<Admiral> onSelectAdmiral,
            Runnable onNoAdmiralsRemaining,
            DeletionConfirmation deletionConfirmation) {
        FxThread.requireApplicationThread("construct AdmiralWorkspaceHost");
        this.sidebar = Objects.requireNonNull(sidebar, "sidebar");
        this.addAdmiralNav = Objects.requireNonNull(addAdmiralNav, "addAdmiralNav");
        this.admirals = Objects.requireNonNull(admirals, "admirals");
        this.gameData = Objects.requireNonNull(gameData, "gameData");
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
        this.shipArtwork = Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.onSelectAdmiral = Objects.requireNonNull(onSelectAdmiral, "onSelectAdmiral");
        this.onNoAdmiralsRemaining = Objects.requireNonNull(onNoAdmiralsRemaining, "onNoAdmiralsRemaining");
        this.deletionConfirmation = Objects.requireNonNull(deletionConfirmation, "deletionConfirmation");

        for (Admiral admiral : admirals.getAdmirals()) {
            trackAdmiral(admiral);
        }
        this.admirals.addPropertyChangeListener(admiralsListener);
    }

    /**
     * Lazily constructs and retains the {@link AdmiralWorkspace} for {@code admiral}.
     *
     * @param admiral tracked Admiral
     * @return retained workspace for {@code admiral}
     */
    AdmiralWorkspace workspaceFor(Admiral admiral) {
        FxThread.requireApplicationThread("resolve Admiral workspace");
        Objects.requireNonNull(admiral, "admiral");
        if (disposed) {
            throw new IllegalStateException("AdmiralWorkspaceHost has been disposed");
        }
        TrackedAdmiral entry = trackedByAdmiral.get(admiral);
        if (entry == null) {
            throw new IllegalArgumentException("Admiral is not owned by this host");
        }
        if (entry.workspace == null) {
            entry.workspace = new AdmiralWorkspace(
                    admiral,
                    gameData,
                    dataDirectory,
                    shipArtwork,
                    () -> deleteAdmiral(admiral));
        }
        return entry.workspace;
    }

    /** Reports whether an {@link AdmiralWorkspace} has been lazily instantiated for {@code admiral}. */
    boolean hasInstantiatedWorkspace(Admiral admiral) {
        TrackedAdmiral entry = trackedByAdmiral.get(admiral);
        return entry != null && entry.workspace != null;
    }

    /** Returns the live {@link SidebarNav} item for {@code admiral}, or {@code null} if untracked. */
    SidebarNav<NavTarget> navItemFor(Admiral admiral) {
        TrackedAdmiral entry = trackedByAdmiral.get(admiral);
        return entry == null ? null : entry.navItem;
    }

    /**
     * Creates a new domain-default Admiral ({@code "New Admiral"}, Federation,
     * {@code prioritizeActive = true}), inserts its Sidebar item before
     * {@code New Admiral}, and invokes {@code onSelectAdmiral}.
     *
     * @return newly created Admiral
     */
    Admiral createNewAdmiral() {
        FxThread.requireApplicationThread("create New Admiral");
        if (disposed) {
            throw new IllegalStateException("AdmiralWorkspaceHost has been disposed");
        }
        Admiral created;
        mutatingAdmirals = true;
        try {
            created = admirals.addAdmiral();
            if (!trackedByAdmiral.containsKey(created)) {
                trackAdmiral(created);
            }
        } finally {
            mutatingAdmirals = false;
        }
        onSelectAdmiral.accept(created);
        return created;
    }

    /**
     * Executes the host-owned deletion sequence for {@code admiral}:
     * confirm -> detach host listeners -> dispose retained workspace ->
     * remove Sidebar item -> {@code admirals.removeAdmiral(admiral)} ->
     * transition selection to remaining Admiral or zero-Admiral empty state.
     *
     * @param admiral Admiral requested for deletion
     * @return {@code true} if confirmed and removed
     */
    boolean deleteAdmiral(Admiral admiral) {
        FxThread.requireApplicationThread("delete Admiral");
        Objects.requireNonNull(admiral, "admiral");
        if (disposed) {
            return false;
        }
        TrackedAdmiral entry = trackedByAdmiral.get(admiral);
        if (entry == null) {
            return false;
        }
        if (!deletionConfirmation.confirm(admiral) || disposed) {
            return false;
        }
        entry = trackedByAdmiral.remove(admiral);
        if (entry == null) {
            return false;
        }

        List<Admiral> beforeRemoval = admirals.getAdmirals();
        int priorIndex = identityIndexOf(beforeRemoval, admiral);

        // 1. Detach host listeners before disposing or mutating Admirals.
        admiral.removePropertyChangeListener(admiralNameListener);
        admiral.removeRosterChangeListener(entry.rosterListener);

        // 2. Dispose lazily instantiated workspace if present.
        if (entry.workspace != null) {
            entry.workspace.dispose();
            entry.workspace = null;
        }

        // 3. Remove Sidebar item.
        sidebar.getItems().remove(entry.navItem);

        // 4. Remove from Admirals container.
        mutatingAdmirals = true;
        try {
            admirals.removeAdmiral(admiral);
        } finally {
            mutatingAdmirals = false;
        }

        // 5. Transition selection cleanly.
        List<Admiral> remaining = admirals.getAdmirals();
        if (remaining.isEmpty()) {
            onNoAdmiralsRemaining.run();
        } else {
            int nextIndex = priorIndex < 0 ? 0 : Math.min(priorIndex, remaining.size() - 1);
            onSelectAdmiral.accept(remaining.get(nextIndex));
        }
        return true;
    }

    /**
     * Idempotently detaches all domain listeners and disposes every lazily
     * instantiated {@link AdmiralWorkspace}.
     */
    void dispose() {
        FxThread.requireApplicationThread("dispose AdmiralWorkspaceHost");
        if (disposed) {
            return;
        }
        disposed = true;
        admirals.removePropertyChangeListener(admiralsListener);
        for (Map.Entry<Admiral, TrackedAdmiral> pair : List.copyOf(trackedByAdmiral.entrySet())) {
            Admiral admiral = pair.getKey();
            TrackedAdmiral entry = pair.getValue();
            admiral.removePropertyChangeListener(admiralNameListener);
            admiral.removeRosterChangeListener(entry.rosterListener);
            if (entry.workspace != null) {
                entry.workspace.dispose();
                entry.workspace = null;
            }
        }
        trackedByAdmiral.clear();
    }

    /** Returns {@code admiral}'s name or {@code "(Unnamed Admiral)"} when blank. */
    static String displayName(Admiral admiral) {
        Objects.requireNonNull(admiral, "admiral");
        String raw = admiral.getName();
        return (raw == null || raw.isBlank()) ? LabelUnnamedAdmiral : raw;
    }

    /**
     * Builds the Cancel-default destructive confirmation content pane for
     * {@code Delete Admiral} (#117).
     */
    static Parent buildDeletionConfirmationContent(Admiral admiral, Consumer<Boolean> onResult) {
        FxThread.requireApplicationThread("build Delete Admiral confirmation content");
        Objects.requireNonNull(admiral, "admiral");
        Objects.requireNonNull(onResult, "onResult");

        Label title = new Label(TitleConfirmDelete);
        title.getStyleClass().add("aso-section-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label message = new Label(String.format(MsgConfirmDeleteQuestion, displayName(admiral)));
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

        Button deleteButton = new Button(LABEL_DELETE_ADMIRAL_ACTION);
        deleteButton.getStyleClass().add("aso-danger-button");
        deleteButton.setMinWidth(Region.USE_PREF_SIZE);
        deleteButton.setDefaultButton(false);
        deleteButton.setOnAction(event -> onResult.accept(true));

        HBox footer = new HBox(8, cancelButton, deleteButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("aso-dialog-footer");

        VBox root = new VBox(body, footer);
        root.getStyleClass().add("aso-shell-root");
        return root;
    }

    private void trackAdmiral(Admiral admiral) {
        Label countPill = new Label(formatRosterCounts(admiral.getRoster()));
        countPill.getStyleClass().add("aso-neutral-badge");

        SidebarNav<NavTarget> navItem = new SidebarNav<>(
                displayName(admiral),
                FluentIcon.PERSON.node(16),
                countPill);
        navItem.setValue(new AdmiralTarget(admiral));

        RosterChangeListener rosterListener = change -> handleAdmiralRosterChange(admiral, change.getAfter());
        TrackedAdmiral entry = new TrackedAdmiral(navItem, countPill, rosterListener);
        trackedByAdmiral.put(admiral, entry);

        int insertIndex = sidebar.getItems().indexOf(addAdmiralNav);
        if (insertIndex >= 0) {
            sidebar.getItems().add(insertIndex, navItem);
        } else {
            sidebar.getItems().add(navItem);
        }

        admiral.addPropertyChangeListener(admiralNameListener);
        admiral.addRosterChangeListener(rosterListener);
    }

    private void handleAdmiralsChange(PropertyChangeEvent event) {
        if (disposed || mutatingAdmirals || !Admirals.PROP_ADMIRALS.equals(event.getPropertyName())) {
            return;
        }
        FxThread.requireApplicationThread("synchronize Sidebar Admirals");
        if (event.getNewValue() instanceof Admiral added && !trackedByAdmiral.containsKey(added)) {
            trackAdmiral(added);
        } else if (event.getOldValue() instanceof Admiral removed) {
            TrackedAdmiral entry = trackedByAdmiral.remove(removed);
            if (entry != null) {
                removed.removePropertyChangeListener(admiralNameListener);
                removed.removeRosterChangeListener(entry.rosterListener);
                if (entry.workspace != null) {
                    entry.workspace.dispose();
                    entry.workspace = null;
                }
                sidebar.getItems().remove(entry.navItem);
                List<Admiral> remaining = admirals.getAdmirals();
                if (remaining.isEmpty()) {
                    onNoAdmiralsRemaining.run();
                }
            }
        }
    }

    private void handleAdmiralPropertyChange(PropertyChangeEvent event) {
        if (disposed
                || !Admiral.PROP_NAME.equals(event.getPropertyName())
                || !(event.getSource() instanceof Admiral admiral)) {
            return;
        }
        FxThread.requireApplicationThread("update Sidebar Admiral name");
        TrackedAdmiral entry = trackedByAdmiral.get(admiral);
        if (entry != null) {
            entry.navItem.setText(displayName(admiral));
        }
    }

    private void handleAdmiralRosterChange(Admiral admiral, RosterView after) {
        if (disposed) {
            return;
        }
        FxThread.requireApplicationThread("update Sidebar Roster counts");
        TrackedAdmiral entry = trackedByAdmiral.get(admiral);
        if (entry != null) {
            entry.countPill.setText(formatRosterCounts(after));
        }
    }

    private static String formatRosterCounts(RosterView roster) {
        return roster.getActiveCards().size() + "/" + roster.getMaintenanceCards().size();
    }

    private static int identityIndexOf(List<Admiral> list, Admiral target) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == target) {
                return i;
            }
        }
        return -1;
    }

    private static boolean confirmDeletionDialog(Sidebar<NavTarget> sidebar, Admiral admiral) {
        Window owner = sidebar.getScene() != null ? sidebar.getScene().getWindow() : null;
        Stage dialog = new Stage(StageStyle.DECORATED);
        dialog.initModality(Modality.WINDOW_MODAL);
        if (owner != null && owner.isShowing()) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(TitleConfirmDelete);
        dialog.setResizable(false);
        dialog.getIcons().setAll(UiImages.appImage());

        AtomicBoolean confirmed = new AtomicBoolean(false);
        Parent content = buildDeletionConfirmationContent(admiral, accepted -> {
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

    private static final class TrackedAdmiral {
        private final SidebarNav<NavTarget> navItem;
        private final Label countPill;
        private final RosterChangeListener rosterListener;
        private AdmiralWorkspace workspace;

        private TrackedAdmiral(
                SidebarNav<NavTarget> navItem,
                Label countPill,
                RosterChangeListener rosterListener) {
            this.navItem = navItem;
            this.countPill = countPill;
            this.rosterListener = rosterListener;
        }
    }

    /** Confirms whether one Admiral may cross the destructive deletion boundary. */
    @FunctionalInterface
    interface DeletionConfirmation {
        boolean confirm(Admiral admiral);
    }

    /** Typed Variant A Sidebar navigation target values. */
    sealed interface NavTarget permits AdmiralTarget, AddAdmiralTarget, StarshipTraitsTarget, ShipUsageTarget {
    }

    /** Sidebar target referencing one Admiral by runtime identity. */
    static final class AdmiralTarget implements NavTarget {
        private final Admiral admiral;

        AdmiralTarget(Admiral admiral) {
            this.admiral = Objects.requireNonNull(admiral, "admiral");
        }

        Admiral admiral() {
            return admiral;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof AdmiralTarget that && this.admiral == that.admiral;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(admiral);
        }
    }

    record AddAdmiralTarget() implements NavTarget {
    }

    record StarshipTraitsTarget() implements NavTarget {
    }

    record ShipUsageTarget() implements NavTarget {
    }
}
