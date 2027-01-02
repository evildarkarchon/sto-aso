/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.enums.ShipUsageSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.cards.ShipCardCells;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.net.URL;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.ShipFilter.LabelCancel;

/**
 * Named JavaFX factories and modal selection dialogs backed by the Ship Filter
 * module. Cell factories, layout choices, and modal geometry remain encapsulated
 * here (ADR-0004, ADR-0009).
 */
public final class ShipFilterViews {

    private final ShipArtwork artwork;
    private final ShipFilterDialog dialog;

    /**
     * Binds the application-owned Ship Artwork lifetime shared by views created
     * from this factory.
     *
     * @param artwork application-owned Ship Artwork lifetime
     * @throws NullPointerException if {@code artwork} is null
     */
    public ShipFilterViews(ShipArtwork artwork) {
        this(artwork, ShipFilterViews::showModalDialog);
    }

    /**
     * Package-private constructor injecting a deterministic non-blocking dialog
     * seam for tests.
     */
    ShipFilterViews(ShipArtwork artwork, ShipFilterDialog dialog) {
        this.artwork = Objects.requireNonNull(artwork, "artwork");
        this.dialog = Objects.requireNonNull(dialog, "dialog");
    }

    /**
     * Creates reusable Ship selection with the Admiral faction profile, canonical
     * Ship ordering, offline {@code LOCAL_SPECIFIC} Ship Artwork, and right-side
     * {@link ShipDetailsView}.
     */
    public ShipFilterView<Ship, ShipSortOrder> reusableShipSelection(
            PlayerFaction faction,
            Collection<? extends Ship> candidates) {
        return new ShipFilterView<>(
                ShipFilters.shipsForAdmiral(Objects.requireNonNull(faction, "faction")),
                Objects.requireNonNull(candidates, "candidates"),
                ShipCardCells.ships(artwork),
                ShipFilterView.Presentation.REUSABLE_SHIP_SELECTION,
                artwork);
    }

    /**
     * Creates One-Time Ship selection with the Admiral faction and Tier 6 profile,
     * canonical type deduplication, offline {@code GENERIC} Ship Artwork, and
     * right-side {@link ShipDetailsView}.
     */
    public ShipFilterView<Ship, ShipSortOrder> oneTimeShipSelection(
            PlayerFaction faction,
            Collection<? extends Ship> candidates) {
        return new ShipFilterView<>(
                ShipFilters.oneTimeShipsForAdmiral(Objects.requireNonNull(faction, "faction")),
                Objects.requireNonNull(candidates, "candidates"),
                ShipCardCells.oneTimeShips(artwork),
                ShipFilterView.Presentation.ONE_TIME_SHIP_SELECTION,
                artwork);
    }

    /**
     * Creates the list-only {@link RosterCard} selection path preserving every
     * exact card identity without {@link ShipDetailsView}.
     */
    public ShipFilterView<RosterCard, ShipSortOrder> rosterCardSelection(
            Collection<? extends RosterCard> candidates) {
        return new ShipFilterView<>(
                ShipFilters.rosterCards(),
                Objects.requireNonNull(candidates, "candidates"),
                ShipCardCells.rosterCards(artwork),
                ShipFilterView.Presentation.CARD_SELECTION,
                artwork);
    }

    /**
     * Creates the Ship Usage list presentation initialized in {@code MostUsed} order.
     */
    public ShipFilterView<ShipUsageRow, ShipUsageSortOrder> shipUsage(
            Collection<? extends ShipUsageRow> rows) {
        return new ShipFilterView<>(
                ShipFilters.usageRows().withOrder(ShipUsageSortOrder.MostUsed),
                Objects.requireNonNull(rows, "rows"),
                ShipCardCells.shipUsage(artwork),
                ShipFilterView.Presentation.SHIP_USAGE,
                artwork);
    }

    /**
     * Creates the reusable Roster card list view with collapsible Ship Filter and
     * {@code SPECIFIC} Ship Artwork.
     */
    public ShipFilterView<RosterCard, ShipSortOrder> reusableRoster(
            Collection<? extends RosterCard> cards) {
        return new ShipFilterView<>(
                ShipFilters.rosterCards(),
                Objects.requireNonNull(cards, "cards"),
                ShipCardCells.rosterCards(artwork),
                ShipFilterView.Presentation.REUSABLE_ROSTER,
                artwork);
    }

    /**
     * Creates the One-Time Roster card list view preserving every copy with
     * {@code "(1x) "} labels and offline {@code GENERIC} Ship Artwork.
     */
    public ShipFilterView<RosterCard, ShipSortOrder> oneTimeRoster(
            Collection<? extends RosterCard> cards) {
        return new ShipFilterView<>(
                ShipFilters.rosterCards(),
                Objects.requireNonNull(cards, "cards"),
                ShipCardCells.rosterCards(artwork),
                ShipFilterView.Presentation.ONE_TIME_ROSTER,
                artwork);
    }

    /**
     * Creates the per-Admiral Starship Traits view displaying trait-bearing
     * reusable Roster cards with {@code SPECIFIC} Ship Artwork.
     */
    public ShipFilterView<RosterCard, ShipSortOrder> rosterStarshipTraits(
            Collection<? extends RosterCard> cards) {
        return new ShipFilterView<>(
                ShipFilters.rosterCards(),
                Objects.requireNonNull(cards, "cards"),
                ShipCardCells.rosterStarshipTraits(artwork),
                ShipFilterView.Presentation.ROSTER_TRAITS,
                artwork);
    }

    /**
     * Creates the GameData Starship Traits view displaying trait-bearing
     * GameData Ships with offline {@code LOCAL_SPECIFIC} Ship Artwork (no
     * network requests; generic fallback when unavailable locally).
     */
    public ShipFilterView<Ship, ShipSortOrder> gameDataStarshipTraits(
            Collection<? extends Ship> ships) {
        return new ShipFilterView<>(
                ShipFilters.ships(),
                Objects.requireNonNull(ships, "ships"),
                ShipCardCells.gameDataStarshipTraits(artwork),
                ShipFilterView.Presentation.GAME_DATA_TRAITS,
                artwork);
    }

    /**
     * Opens the modal Add Reusable Ships dialog and returns immutable accepted
     * Ships in visible order, or an empty list if cancelled or closed.
     */
    public List<Ship> chooseReusableShips(
            Window owner,
            PlayerFaction faction,
            Collection<? extends Ship> candidates,
            String title) {
        FxThread.requireApplicationThread("open reusable Ship selection dialog");
        Objects.requireNonNull(title, "title");
        ShipFilterView<Ship, ShipSortOrder> view = reusableShipSelection(faction, candidates);
        return List.copyOf(dialog.show(owner, view, title, DialogKind.ADD));
    }

    /**
     * Opens the modal Add One-Time Ships dialog and returns immutable accepted
     * Ships in visible order, or an empty list if cancelled or closed.
     */
    public List<Ship> chooseOneTimeShips(
            Window owner,
            PlayerFaction faction,
            Collection<? extends Ship> candidates,
            String title) {
        FxThread.requireApplicationThread("open One-Time Ship selection dialog");
        Objects.requireNonNull(title, "title");
        ShipFilterView<Ship, ShipSortOrder> view = oneTimeShipSelection(faction, candidates);
        return List.copyOf(dialog.show(owner, view, title, DialogKind.ADD));
    }

    /**
     * Opens the modal Remove Roster Cards dialog and returns immutable exact card
     * identities in visible order, or an empty list if cancelled or closed.
     */
    public List<RosterCard> chooseRosterCards(
            Window owner,
            Collection<? extends RosterCard> candidates,
            String title) {
        FxThread.requireApplicationThread("open Roster card selection dialog");
        Objects.requireNonNull(title, "title");
        ShipFilterView<RosterCard, ShipSortOrder> view = rosterCardSelection(candidates);
        return List.copyOf(dialog.show(owner, view, title, DialogKind.REMOVE));
    }

    /**
     * Builds the modal selection dialog root pane pairing {@code view} with a live
     * {@code "Add (N)"} / {@code "Remove (N)"} default button, {@code "Cancel"} button,
     * and immediate single-item double-click acceptance.
     *
     * @throws IllegalStateException if invoked outside the JavaFX Application Thread
     */
    static <E, O> Parent buildSelectionDialogContent(
            ShipFilterView<E, O> view,
            DialogKind kind,
            Consumer<List<E>> onAccept,
            Runnable onCancel) {
        FxThread.requireApplicationThread("build Ship Filter selection dialog content");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(onAccept, "onAccept");
        Objects.requireNonNull(onCancel, "onCancel");

        Button primaryButton = new Button();
        primaryButton.getStyleClass().add("aso-accent-button");
        primaryButton.setDefaultButton(true);
        primaryButton.textProperty().bind(Bindings.createStringBinding(
                () -> kind.actionVerb() + " (" + view.selectedCount() + ")",
                view.selectedCountProperty()));
        primaryButton.disableProperty().bind(view.selectedCountProperty().lessThanOrEqualTo(0));
        primaryButton.setOnAction(event -> {
            List<E> selected = view.selectedEntries();
            if (!selected.isEmpty()) {
                onAccept.accept(selected);
            }
        });

        Button cancelButton = new Button(LabelCancel);
        cancelButton.getStyleClass().add("aso-subtle-button");
        cancelButton.setCancelButton(true);
        cancelButton.setOnAction(event -> onCancel.run());

        view.onActivation(entry -> onAccept.accept(List.of(entry)));

        HBox footer = new HBox(8, cancelButton, primaryButton);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.getStyleClass().add("aso-dialog-footer");

        BorderPane root = new BorderPane();
        root.getStyleClass().add("aso-shell-root");
        BorderPane.setMargin(view, new Insets(12));
        root.setCenter(view);
        root.setBottom(footer);
        return root;
    }

    /**
     * Creates the configured modal {@link StageStyle#DECORATED} selection dialog
     * stage without blocking on {@code showAndWait()}, enabling Headless Glass
     * verification of modality, window icon, and theme propagation.
     */
    static <E, O> Stage createModalDialogStage(
            Window owner,
            ShipFilterView<E, O> view,
            String title,
            DialogKind kind,
            Consumer<List<E>> onAccept) {
        FxThread.requireApplicationThread("create Ship Filter modal dialog stage");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(onAccept, "onAccept");

        Stage stage = new Stage(StageStyle.DECORATED);
        stage.initModality(Modality.WINDOW_MODAL);
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setTitle(title);
        stage.setResizable(true);
        stage.setMinWidth(kind.minWidth());
        stage.setMinHeight(kind.minHeight());
        stage.getIcons().setAll(UiImages.appImage());

        Parent content = buildSelectionDialogContent(
                view,
                kind,
                accepted -> {
                    onAccept.accept(List.copyOf(accepted));
                    stage.close();
                },
                stage::close);

        Scene scene = new Scene(content, kind.prefWidth(), kind.prefHeight());
        propagateTheme(owner, scene);
        stage.setScene(scene);
        return stage;
    }

    private static <E, O> List<E> showModalDialog(
            Window owner,
            ShipFilterView<E, O> view,
            String title,
            DialogKind kind) {
        FxThread.requireApplicationThread("show Ship Filter modal dialog");
        AtomicReference<List<E>> result = new AtomicReference<>(List.of());
        Stage stage = createModalDialogStage(owner, view, title, kind, result::set);
        try {
            stage.showAndWait();
        } finally {
            view.dispose();
        }
        return result.get();
    }

    private static void propagateTheme(Window owner, Scene targetScene) {
        FxThread.requireApplicationThread("propagate theme");
        Objects.requireNonNull(targetScene, "targetScene");
        if (owner != null && owner.getScene() != null) {
            Scene ownerScene = owner.getScene();
            if (!ownerScene.getStylesheets().isEmpty()) {
                for (String stylesheet : ownerScene.getStylesheets()) {
                    if (!targetScene.getStylesheets().contains(stylesheet)) {
                        targetScene.getStylesheets().add(stylesheet);
                    }
                }
            } else {
                addDefaultStylesheet(targetScene);
            }
            if (ownerScene.getRoot() != null && targetScene.getRoot() != null) {
                targetScene.getRoot().getStyleClass().removeAll("theme-dark", "theme-light");
                if (ownerScene.getRoot().getStyleClass().contains("theme-dark")) {
                    targetScene.getRoot().getStyleClass().add("theme-dark");
                } else if (ownerScene.getRoot().getStyleClass().contains("theme-light")) {
                    targetScene.getRoot().getStyleClass().add("theme-light");
                }
            }
            targetScene.getPreferences().setColorScheme(ownerScene.getPreferences().getColorScheme());
        } else {
            addDefaultStylesheet(targetScene);
        }
    }

    private static void addDefaultStylesheet(Scene scene) {
        URL overrides = Strings.class.getResource("fluent-overrides.css");
        if (overrides != null && !scene.getStylesheets().contains(overrides.toExternalForm())) {
            scene.getStylesheets().add(overrides.toExternalForm());
        }
    }

    /** Modal selection geometry and primary-action verb per Issue #117. */
    enum DialogKind {
        ADD("Add", 880, 620, 680, 480),
        REMOVE("Remove", 640, 620, 520, 480);

        private final String actionVerb;
        private final double prefWidth;
        private final double prefHeight;
        private final double minWidth;
        private final double minHeight;

        DialogKind(String actionVerb, double prefWidth, double prefHeight, double minWidth, double minHeight) {
            this.actionVerb = actionVerb;
            this.prefWidth = prefWidth;
            this.prefHeight = prefHeight;
            this.minWidth = minWidth;
            this.minHeight = minHeight;
        }

        String actionVerb() {
            return actionVerb;
        }

        double prefWidth() {
            return prefWidth;
        }

        double prefHeight() {
            return prefHeight;
        }

        double minWidth() {
            return minWidth;
        }

        double minHeight() {
            return minHeight;
        }
    }
}
