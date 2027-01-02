/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Top-level GameData Starship Traits view (uniform GENERIC artwork + CommonMark
 * TextFlow) and Ship Usage view (5 aggregate scopes + per-Admiral + 3 sort modes).
 */
package com.kor.admiralty.ui.prototype;

import atlantafx.base.controls.SegmentedControl;
import atlantafx.base.controls.ToggleLabel;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.enums.ShipUsageSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.shipfilter.ShipFilter;
import com.kor.admiralty.ui.shipfilter.ShipFilters;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Top-level reference and analytics views folded into AdmiraltyConsole per #107.
 */
public final class PrototypeReferenceViews {

    private PrototypeReferenceViews() {
    }

    public static Node createGameDataStarshipTraitsView(
            PrototypeState state,
            PrototypeFilterPane.Style filterStyle) {
        List<Ship> traitShips = state.gameData().ships().stream()
                .filter(Ship::hasTrait)
                .toList();

        Label countBadge = new Label();
        countBadge.getStyleClass().add("aso-count-badge");

        ListView<Ship> listView = new ListView<>();
        listView.getStyleClass().add("aso-ship-list");
        listView.setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(Ship ship, boolean empty) {
                super.updateItem(ship, empty);
                if (empty || ship == null) {
                    setGraphic(null);
                } else {
                    HBox card = PrototypeCards.traitCard(
                            ship, state.artwork(), ShipArtwork.Presentation.GENERIC, isSelected());
                    card.prefWidthProperty().bind(listView.widthProperty().subtract(28));
                    card.maxWidthProperty().bind(listView.widthProperty().subtract(28));
                    setGraphic(card);
                }
            }
        });

        Runnable[] applyRef = new Runnable[1];
        PrototypeFilterPane<Ship, ShipSortOrder> filterPane = new PrototypeFilterPane<>(
                ShipFilters.ships(),
                filter -> {
                    List<Ship> projected = filter.project(traitShips);
                    // Put Enhanced Power Condensers first when visible so reviewers immediately verify ## normalization.
                    List<Ship> ordered = new ArrayList<>(projected.size());
                    for (Ship s : projected) {
                        if ("Enhanced Power Condensers".equalsIgnoreCase(s.getTrait().name())) {
                            ordered.addFirst(s);
                        } else {
                            ordered.add(s);
                        }
                    }
                    listView.setItems(FXCollections.observableArrayList(ordered));
                    countBadge.setText(ordered.size() + " traits");
                });
        applyRef[0] = () -> {
            List<Ship> projected = filterPane.currentFilter().project(traitShips);
            List<Ship> ordered = new ArrayList<>(projected.size());
            for (Ship s : projected) {
                if ("Enhanced Power Condensers".equalsIgnoreCase(s.getTrait().name())) {
                    ordered.addFirst(s);
                } else {
                    ordered.add(s);
                }
            }
            listView.setItems(FXCollections.observableArrayList(ordered));
            countBadge.setText(ordered.size() + " traits");
        };
        applyRef[0].run();

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label("GameData Starship Traits");
        title.getStyleClass().add("aso-section-title");
        Label sub = new Label("Uniform offline GENERIC artwork · CommonMark → TextFlow (with ## legacy heading normalization)");
        sub.getStyleClass().add("aso-muted-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        header.getChildren().addAll(FluentIcon.BOOK_STAR.node(18), title, countBadge, spacer, sub);

        Node filterNode = filterPane.createView(filterStyle);
        BorderPane root = new BorderPane();
        root.setPadding(new Insets(14, 16, 62, 16));
        root.setTop(header);
        BorderPane.setMargin(header, new Insets(0, 0, 10, 0));

        if (filterStyle == PrototypeFilterPane.Style.LEFT_SIDEBAR) {
            ScrollPane filterScroll = new ScrollPane(filterNode);
            filterScroll.setFitToWidth(true);
            filterScroll.setStyle("-fx-background-color: transparent;");
            filterScroll.setPrefWidth(235);
            root.setLeft(filterScroll);
            BorderPane.setMargin(filterScroll, new Insets(0, 12, 0, 0));
            root.setCenter(listView);
        } else {
            VBox body = new VBox(8, filterNode, listView);
            VBox.setVgrow(listView, Priority.ALWAYS);
            root.setCenter(body);
        }
        return root;
    }

    public static Node createShipUsageView(
            PrototypeState state,
            Stage ownerStage,
            PrototypeFilterPane.Style filterStyle) {
        record UsageScopeOption(String label, List<Admiral> targetAdmirals) {
            @Override
            public String toString() {
                return label;
            }
        }

        List<UsageScopeOption> scopes = new ArrayList<>();
        List<Admiral> all = state.admirals().getAdmirals();
        scopes.add(new UsageScopeOption("All Admirals", all));
        scopes.add(new UsageScopeOption("Federation Admirals", filterAdmirals(all,
                EnumSet.of(PlayerFaction.Federation, PlayerFaction.RomulanFed, PlayerFaction.JemHadarFed))));
        scopes.add(new UsageScopeOption("Klingon Admirals", filterAdmirals(all,
                EnumSet.of(PlayerFaction.Klingon, PlayerFaction.RomulanKDF, PlayerFaction.JemHadarKDF))));
        scopes.add(new UsageScopeOption("Romulan Admirals", filterAdmirals(all,
                EnumSet.of(PlayerFaction.RomulanFed, PlayerFaction.RomulanKDF))));
        scopes.add(new UsageScopeOption("Jem'Hadar Admirals", filterAdmirals(all,
                EnumSet.of(PlayerFaction.JemHadarFed, PlayerFaction.JemHadarKDF))));
        for (Admiral adm : all) {
            scopes.add(new UsageScopeOption(adm.getName(), List.of(adm)));
        }

        ComboBox<UsageScopeOption> scopeBox = new ComboBox<>(FXCollections.observableArrayList(scopes));
        scopeBox.getSelectionModel().selectFirst();
        scopeBox.setPrefWidth(220);

        ToggleLabel segDefault = new ToggleLabel("Default");
        ToggleLabel segMost = new ToggleLabel("Most Used");
        ToggleLabel segLeast = new ToggleLabel("Least Used");

        Label countBadge = new Label();
        countBadge.getStyleClass().add("aso-count-badge");

        ListView<ShipUsageRow> listView = new ListView<>();
        listView.getStyleClass().add("aso-ship-list");
        listView.setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(ShipUsageRow row, boolean empty) {
                super.updateItem(row, empty);
                if (empty || row == null) {
                    setGraphic(null);
                } else {
                    HBox card = PrototypeCards.usageCard(row, state.artwork(), isSelected());
                    card.prefWidthProperty().bind(listView.widthProperty().subtract(28));
                    card.maxWidthProperty().bind(listView.widthProperty().subtract(28));
                    setGraphic(card);
                }
            }
        });

        ShipFilter<ShipUsageRow, ShipUsageSortOrder> initialFilter =
                ShipFilters.usageRows().withOrder(ShipUsageSortOrder.MostUsed);

        Runnable[] refreshRef = new Runnable[1];
        PrototypeFilterPane<ShipUsageRow, ShipUsageSortOrder> filterPane = new PrototypeFilterPane<>(
                initialFilter,
                _ -> {
                    if (refreshRef[0] != null) {
                        refreshRef[0].run();
                    }
                });

        refreshRef[0] = () -> {
            UsageScopeOption selected = scopeBox.getValue();
            List<Admiral> targets = selected == null ? all : selected.targetAdmirals();
            List<ShipUsageRow> rows = state.admirals().getShipUsageRows(targets);
            List<ShipUsageRow> projected = filterPane.currentFilter().project(rows);
            listView.setItems(FXCollections.observableArrayList(projected));
            int totalDeploys = projected.stream().mapToInt(ShipUsageRow::deploymentCount).sum();
            countBadge.setText(projected.size() + " ships · " + String.format("%,d", totalDeploys) + " deploys");
        };

        scopeBox.valueProperty().addListener((_, _, _) -> refreshRef[0].run());
        HBox sortControl = PrototypeCards.segmentedControl(1, idx -> {
            if (idx == 0) {
                filterPane.updateOrder(ShipUsageSortOrder.Default);
            } else if (idx == 2) {
                filterPane.updateOrder(ShipUsageSortOrder.LeastUsed);
            } else {
                filterPane.updateOrder(ShipUsageSortOrder.MostUsed);
            }
        }, segDefault, segMost, segLeast);

        Button clearBtn = new Button("Clear Data", FluentIcon.DELETE.node(14));
        clearBtn.getStyleClass().add("aso-subtle-button");
        clearBtn.setOnAction(_ -> {
            UsageScopeOption scope = scopeBox.getValue();
            String label = scope == null ? "All Admirals" : scope.label();
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.initOwner(ownerStage);
            confirm.setTitle("Clear Ship Usage Data?");
            confirm.setHeaderText("Clear all Ship Usage data for " + label + "?");
            confirm.setContentText("In-memory prototype action: resets counts to zero for this scope.");
            confirm.showAndWait().ifPresent(btn -> {
                if (btn == ButtonType.OK && scope != null) {
                    scope.targetAdmirals().forEach(Admiral::clearUsage);
                    refreshRef[0].run();
                    state.setLastActionStatus("Cleared in-memory Ship Usage for " + label);
                }
            });
        });

        refreshRef[0].run();

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label("Ship Usage");
        title.getStyleClass().add("aso-section-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        header.getChildren().addAll(FluentIcon.CHART.node(18), title, countBadge, spacer, clearBtn);

        HBox controlsBar = new HBox(12);
        controlsBar.setAlignment(Pos.CENTER_LEFT);
        controlsBar.getStyleClass().add("aso-card-panel");
        controlsBar.setPadding(new Insets(8, 12, 8, 12));
        Label scopeLbl = new Label("Scope:");
        scopeLbl.getStyleClass().add("aso-muted-label");
        Label sortLbl = new Label("Sort:");
        sortLbl.getStyleClass().add("aso-muted-label");
        Region barSpacer = new Region();
        HBox.setHgrow(barSpacer, Priority.ALWAYS);
        controlsBar.getChildren().addAll(scopeLbl, scopeBox, barSpacer, sortLbl, sortControl);

        VBox topArea = new VBox(8, header, controlsBar);

        Node filterNode = filterPane.createView(filterStyle);
        BorderPane root = new BorderPane();
        root.setPadding(new Insets(14, 16, 62, 16));
        root.setTop(topArea);
        BorderPane.setMargin(topArea, new Insets(0, 0, 10, 0));

        if (filterStyle == PrototypeFilterPane.Style.LEFT_SIDEBAR) {
            ScrollPane filterScroll = new ScrollPane(filterNode);
            filterScroll.setFitToWidth(true);
            filterScroll.setStyle("-fx-background-color: transparent;");
            filterScroll.setPrefWidth(235);
            root.setLeft(filterScroll);
            BorderPane.setMargin(filterScroll, new Insets(0, 12, 0, 0));
            root.setCenter(listView);
        } else {
            VBox body = new VBox(8, filterNode, listView);
            VBox.setVgrow(listView, Priority.ALWAYS);
            root.setCenter(body);
        }
        return root;
    }

    private static List<Admiral> filterAdmirals(List<Admiral> all, Set<PlayerFaction> factions) {
        return all.stream().filter(a -> factions.contains(a.getFaction())).toList();
    }
}
