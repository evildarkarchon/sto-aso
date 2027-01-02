/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Atomic Ship cards, Starship Trait TextFlow cards, Ship Usage cards,
 * stat badges, HeaderBar utility controls, and About dialog.
 */
package com.kor.admiralty.ui.prototype;

import atlantafx.base.controls.ToggleLabel;
import atlantafx.decorations.HeaderButtonGroup;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterCardKind;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.ui.artwork.PrototypeShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * Shared atomic card and chrome widgets reused across prototype variants
 * without imposing a shared shell layout.
 */
public final class PrototypeCards {

    private PrototypeCards() {
    }

    public static HBox shipCard(
            Ship ship,
            String displayName,
            PrototypeShipArtwork artwork,
            ShipArtwork.Presentation presentation,
            boolean selected,
            boolean compact) {
        HBox card = new HBox(compact ? 8 : 10);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("aso-ship-card");
        if (selected) {
            card.getStyleClass().add("selected");
        }

        double artSize = compact ? 48 : 64;
        ImageView artView = new ImageView();
        artView.setFitWidth(artSize);
        artView.setFitHeight(artSize);
        artView.setPreserveRatio(true);
        artView.setSmooth(true);
        if (ship != null) {
            artView.imageProperty().bind(artwork.forShip(ship, presentation));
        } else {
            artView.setImage(artwork.blankImage());
            card.getStyleClass().add("empty-slot");
        }

        StackPane artFrame = new StackPane(artView);
        artFrame.getStyleClass().add("aso-artwork-frame");
        artFrame.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        VBox details = new VBox(compact ? 2 : 4);
        details.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(details, Priority.ALWAYS);

        Label nameLabel = new Label(ship == null ? "Empty Slot" : displayName);
        nameLabel.getStyleClass().addAll("aso-ship-name", rarityStyleClass(ship == null ? null : ship.getRarity()));
        nameLabel.setWrapText(false);
        nameLabel.setMaxWidth(Double.MAX_VALUE);

        HBox statsRow = new HBox(6);
        statsRow.setAlignment(Pos.CENTER_LEFT);
        if (ship != null) {
            statsRow.getChildren().addAll(
                    statPill("eng", ship.getEng()),
                    statPill("tac", ship.getTac()),
                    statPill("sci", ship.getSci())
            );
            if (!compact) {
                Label meta = new Label(ship.getTier() + " · " + ship.getFaction());
                meta.getStyleClass().add("aso-ship-meta-tag");
                statsRow.getChildren().add(meta);
            }
        }

        Label abilityLabel = new Label(ship == null
                ? "Click Plan Assignments to assign a Ship"
                : ship.getSpecialAbility().toString());
        abilityLabel.getStyleClass().add("aso-ship-ability");
        abilityLabel.setWrapText(false);
        abilityLabel.setMaxWidth(Double.MAX_VALUE);

        details.getChildren().addAll(nameLabel, statsRow, abilityLabel);
        card.getChildren().addAll(artFrame, details);
        return card;
    }

    public static HBox rosterCard(
            RosterCard card,
            PrototypeShipArtwork artwork,
            boolean selected,
            boolean compact) {
        if (card == null) {
            return shipCard(null, "Empty Slot", artwork, ShipArtwork.Presentation.GENERIC, selected, compact);
        }
        String displayName = card.getKind() == RosterCardKind.ONE_TIME
                ? "(1x) " + card.getShip().getName()
                : card.getShip().getName();
        ShipArtwork.Presentation presentation = card.getKind() == RosterCardKind.REUSABLE
                ? ShipArtwork.Presentation.SPECIFIC
                : ShipArtwork.Presentation.GENERIC;
        return shipCard(
                card.getShip(),
                displayName,
                artwork,
                presentation,
                selected,
                compact);
    }

    public static HBox traitCard(
            Ship ship,
            PrototypeShipArtwork artwork,
            ShipArtwork.Presentation presentation,
            boolean selected) {
        HBox card = new HBox(12);
        card.setAlignment(Pos.TOP_LEFT);
        card.getStyleClass().add("aso-ship-card");
        if (selected) {
            card.getStyleClass().add("selected");
        }

        ImageView artView = new ImageView();
        artView.setFitWidth(64);
        artView.setFitHeight(64);
        artView.setPreserveRatio(true);
        artView.setSmooth(true);
        artView.imageProperty().bind(artwork.forShip(ship, presentation));
        StackPane artFrame = new StackPane(artView);
        artFrame.getStyleClass().add("aso-artwork-frame");
        artFrame.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        artFrame.setMaxHeight(Region.USE_PREF_SIZE);

        VBox content = new VBox(5);
        HBox.setHgrow(content, Priority.ALWAYS);

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        Label shipName = new Label(ship.getName());
        shipName.getStyleClass().addAll("aso-ship-name", rarityStyleClass(ship.getRarity()));
        Label meta = new Label(ship.getTier() + " · " + ship.getFaction() + " · " + ship.getRarity());
        meta.getStyleClass().add("aso-ship-meta-tag");
        header.getChildren().addAll(shipName, meta);

        VBox richTrait = StarshipTraitRichText.render(ship.getTrait());
        content.getChildren().addAll(header, richTrait);
        card.getChildren().addAll(artFrame, content);
        return card;
    }

    public static HBox usageCard(
            ShipUsageRow row,
            PrototypeShipArtwork artwork,
            boolean selected) {
        Ship ship = row.ship();
        ShipArtwork.Presentation presentation = row.inReusableRoster()
                ? ShipArtwork.Presentation.SPECIFIC
                : ShipArtwork.Presentation.GENERIC;
        HBox card = shipCard(ship, ship.getName(), artwork, presentation, selected, false);

        VBox countBox = new VBox(1);
        countBox.setAlignment(Pos.CENTER);
        countBox.setMinWidth(74);
        countBox.setPadding(new Insets(0, 4, 0, 8));
        Label count = new Label(String.format("%,d", row.deploymentCount()));
        count.getStyleClass().add("aso-usage-count");
        Label caption = new Label(row.inReusableRoster() ? "owned" : "historical");
        caption.getStyleClass().add("aso-usage-caption");
        countBox.getChildren().addAll(count, caption);

        card.getChildren().add(countBox);
        return card;
    }

    public static HBox statBadge(String label, int slotted, int required) {
        boolean met = slotted >= required;
        HBox badge = new HBox(4);
        badge.setAlignment(Pos.CENTER_LEFT);
        badge.getStyleClass().addAll("aso-stat-badge", met ? "stat-met" : "stat-unmet");

        Label lbl = new Label(label);
        lbl.getStyleClass().add("aso-stat-badge-label");
        Label val = new Label(String.valueOf(slotted));
        val.getStyleClass().add(met ? "aso-stat-badge-value-met" : "aso-stat-badge-value-unmet");
        Label req = new Label("/ " + required);
        req.getStyleClass().add("aso-stat-badge-req");

        badge.getChildren().addAll(lbl, val, req);
        return badge;
    }

    private static HBox statPill(String iconName, int value) {
        HBox pill = new HBox(4);
        pill.setAlignment(Pos.CENTER_LEFT);
        pill.getStyleClass().add("aso-ship-stat-pill");
        Label val = new Label(String.valueOf(value));
        val.getStyleClass().add("aso-ship-stat-value");
        pill.getChildren().addAll(FluentIcon.statIcon(iconName, 14), val);
        return pill;
    }

    public static String rarityStyleClass(Rarity rarity) {
        if (rarity == null) {
            return "rarity-common";
        }
        return switch (rarity) {
            case Common, None -> "rarity-common";
            case Uncommon -> "rarity-uncommon";
            case Rare -> "rarity-rare";
            case VeryRare -> "rarity-veryrare";
            case UltraRare -> "rarity-ultrarare";
            case Epic -> "rarity-epic";
        };
    }

    public static HBox headerUtilityControls(PrototypeState state, Stage stage) {
        HBox utilities = new HBox(4);
        utilities.setAlignment(Pos.CENTER_RIGHT);

        ToggleButton pinBtn = new ToggleButton();
        pinBtn.getStyleClass().add("aso-header-chip");
        pinBtn.selectedProperty().bindBidirectional(state.stayOnTopProperty());
        Runnable updatePinGraphic = () -> {
            boolean pinned = state.isStayOnTop();
            pinBtn.setGraphic((pinned ? FluentIcon.PIN_FILLED : FluentIcon.PIN).node(15));
            pinBtn.setText(pinned ? "Pinned" : "");
            pinBtn.setTooltip(new Tooltip(pinned
                    ? "Stay on Top: active (click to unpin)"
                    : "Float this window above the STO game client"));
        };
        updatePinGraphic.run();
        state.stayOnTopProperty().addListener((_, _, _) -> updatePinGraphic.run());

        Button themeBtn = new Button();
        themeBtn.getStyleClass().add("aso-header-chip");
        Runnable updateThemeBtn = () -> {
            PrototypeState.ThemeMode mode = state.getThemeMode();
            FluentIcon icon = switch (mode) {
                case LIGHT -> FluentIcon.THEME_LIGHT;
                case DARK -> FluentIcon.THEME_DARK;
                case SYSTEM -> FluentIcon.THEME_SYSTEM;
            };
            themeBtn.setGraphic(icon.node(15));
            themeBtn.setText(mode.label());
            themeBtn.setTooltip(new Tooltip("Cycle Theme Mode: System → Light → Dark"));
        };
        updateThemeBtn.run();
        state.themeModeProperty().addListener((_, _, _) -> updateThemeBtn.run());
        themeBtn.setOnAction(_ -> state.setThemeMode(state.getThemeMode().next()));

        Button aboutBtn = new Button();
        aboutBtn.getStyleClass().add("aso-header-chip");
        aboutBtn.setGraphic(FluentIcon.INFO.node(15));
        aboutBtn.setTooltip(new Tooltip("About STO Admiralty System Optimizer"));
        aboutBtn.setOnAction(_ -> showAboutDialog(stage, state));

        utilities.getChildren().addAll(pinBtn, themeBtn, aboutBtn);
        return utilities;
    }

    public static HeaderButtonGroup attachHeaderChrome(HeaderBar headerBar, Stage stage, PrototypeState state) {
        HeaderButtonGroup group = HeaderButtonGroup.standardGroup();
        Runnable sync = () -> {
            if (state.getChromeMode() == PrototypeState.ChromeMode.ATLANTAFX_CSD) {
                group.install(headerBar, stage);
            } else {
                group.uninstall(headerBar, stage);
            }
        };
        sync.run();
        state.chromeModeProperty().addListener((_, _, _) -> sync.run());
        return group;
    }

    public static Node appBrandBadge(boolean showFullTitle) {
        HBox brand = new HBox(8);
        brand.setAlignment(Pos.CENTER_LEFT);
        ImageView icon = new ImageView(FluentIcon.appImage());
        icon.setFitWidth(20);
        icon.setFitHeight(20);
        icon.setPreserveRatio(true);
        icon.setSmooth(true);
        Label title = new Label(showFullTitle ? "STO Admiralty System Optimizer" : "STO ASO");
        title.getStyleClass().add("aso-app-title");
        brand.getChildren().addAll(icon, title);
        return brand;
    }

    public static void showAboutDialog(Stage owner, PrototypeState state) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(owner);
        alert.setTitle("About STO Admiralty System Optimizer");
        alert.setHeaderText("Star Trek Online — Admiralty System Optimizer (v2.0.0-SNAPSHOT Prototype)");
        alert.setContentText("""
                Written by @intrinsical (modernized onto OpenJFX 27 + AtlantaFX 3.0.0 Fluent UI).

                Data Folder (ADR-0006): %LOCALAPPDATA%\\STO-ASO (prototype runs 100% in-memory)

                Thank you to @daBelgrave, thealexofevil, pteal1979, LootCritter, @boredoftheworld, and @UniversalSpartan.

                Star Trek Online® is a registered trademark of Cryptic Studios Inc.
                """);
        ButtonType openFolder = new ButtonType("Open Data Folder (Stub)");
        alert.getButtonTypes().setAll(openFolder, ButtonType.CLOSE);
        alert.showAndWait().ifPresent(choice -> {
            if (choice == openFolder) {
                state.setLastActionStatus("About: Open Data Folder clicked (prototype no-op)");
            }
        });
    }

    /**
     * Builds a deterministic Fluent segmented control with guaranteed initial
     * selection and non-deselectable active toggle semantics.
     */
    public static HBox segmentedControl(
            int initialIndex,
            java.util.function.IntConsumer onSelectedIndex,
            ToggleLabel... labels) {
        HBox box = new HBox(2);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("aso-segmented");
        ToggleGroup group = new ToggleGroup();
        int clamped = Math.max(0, Math.min(initialIndex, labels.length - 1));
        ToggleButton[] buttons = new ToggleButton[labels.length];
        for (int i = 0; i < labels.length; i++) {
            int idx = i;
            ToggleButton btn = new ToggleButton();
            btn.textProperty().bind(labels[i].textProperty());
            btn.setMinWidth(Region.USE_PREF_SIZE);
            btn.getStyleClass().add("aso-segmented-btn");
            btn.setToggleGroup(group);
            if (i == clamped) {
                btn.setSelected(true);
            }
            btn.setOnAction(_ -> {
                if (!btn.isSelected()) {
                    btn.setSelected(true);
                    return;
                }
                onSelectedIndex.accept(idx);
            });
            buttons[i] = btn;
            box.getChildren().add(btn);
        }
        return box;
    }

    public static HBox pivotTabBar(
            int initialIndex,
            java.util.function.IntConsumer onSelectedIndex,
            String... titles) {
        HBox bar = new HBox(4);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("aso-pivot-bar");
        ToggleGroup group = new ToggleGroup();
        int clamped = Math.max(0, Math.min(initialIndex, titles.length - 1));
        for (int i = 0; i < titles.length; i++) {
            int idx = i;
            ToggleButton tab = new ToggleButton(titles[i]);
            tab.setMinWidth(Region.USE_PREF_SIZE);
            tab.getStyleClass().add("aso-pivot-tab");
            tab.setToggleGroup(group);
            if (i == clamped) {
                tab.setSelected(true);
            }
            tab.setOnAction(_ -> {
                if (!tab.isSelected()) {
                    tab.setSelected(true);
                    return;
                }
                onSelectedIndex.accept(idx);
            });
            bar.getChildren().add(tab);
        }
        return bar;
    }

    public static Button noTruncate(Button button) {
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }
}
