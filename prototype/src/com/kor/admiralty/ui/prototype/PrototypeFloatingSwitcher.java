/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Visually distinct floating bottom-center switcher pill (per prototype/UI.md)
 * with variant cycling (buttons + Left/Right keys), Ship card polarity toggle,
 * Side-by-Side Comparison Lab trigger, Accent/Chrome toggles, and live state readout.
 */
package com.kor.admiralty.ui.prototype;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Floating bottom-center prototype bar so the user can flip rapidly between
 * structural variants and inspect live theme/polarity/accent/chrome state.
 */
public final class PrototypeFloatingSwitcher {

    private PrototypeFloatingSwitcher() {
    }

    public static Node create(PrototypeState state, Scene scene) {
        Label protoBadge = new Label("PROTOTYPE");
        protoBadge.getStyleClass().add("proto-tag");

        Button prevVariantBtn = new Button("", FluentIcon.CHEVRON_LEFT.node(14));
        prevVariantBtn.getStyleClass().add("proto-pill-btn");
        prevVariantBtn.setTooltip(new Tooltip("Previous Variant (← key)"));
        prevVariantBtn.setOnAction(_ -> state.setVariant(state.getVariant().previous()));

        Label variantLabel = new Label();
        variantLabel.getStyleClass().add("proto-variant-label");

        Button nextVariantBtn = new Button("", FluentIcon.CHEVRON_RIGHT.node(14));
        nextVariantBtn.getStyleClass().add("proto-pill-btn");
        nextVariantBtn.setTooltip(new Tooltip("Next Variant (→ key)"));
        nextVariantBtn.setOnAction(_ -> state.setVariant(state.getVariant().next()));

        Button polarityBtn = new Button();
        polarityBtn.getStyleClass().add("proto-pill-btn");
        polarityBtn.setTooltip(new Tooltip("Toggle Ship Card Polarity in Light mode: Theme-Adaptive vs Always-Dark STO"));
        polarityBtn.setOnAction(_ -> state.setCardPolarity(
                state.getCardPolarity() == PrototypeState.CardPolarity.ADAPTIVE
                        ? PrototypeState.CardPolarity.ALWAYS_DARK
                        : PrototypeState.CardPolarity.ADAPTIVE));

        Button compareBtn = new Button("Compare Cards");
        compareBtn.getStyleClass().add("proto-pill-btn");
        compareBtn.setTooltip(new Tooltip("Open Side-by-Side Light Ship Card Polarity & Token Lab"));
        compareBtn.setOnAction(_ -> state.setCompareCardsOpen(!state.isCompareCardsOpen()));

        Button accentBtn = new Button();
        accentBtn.getStyleClass().add("proto-pill-btn");
        accentBtn.setTooltip(new Tooltip("Toggle Accent Source: Live OS Accent vs Fluent Blue"));
        accentBtn.setOnAction(_ -> state.setAccentSource(
                state.getAccentSource() == PrototypeState.AccentSource.OS_LIVE
                        ? PrototypeState.AccentSource.FLUENT_BLUE
                        : PrototypeState.AccentSource.OS_LIVE));

        Button chromeBtn = new Button();
        chromeBtn.getStyleClass().add("proto-pill-btn");
        chromeBtn.setTooltip(new Tooltip("Toggle StageStyle.EXTENDED caption buttons: Native OS vs AtlantaFX Fluent CSD"));
        chromeBtn.setOnAction(_ -> state.setChromeMode(
                state.getChromeMode() == PrototypeState.ChromeMode.NATIVE_EXTENDED
                        ? PrototypeState.ChromeMode.ATLANTAFX_CSD
                        : PrototypeState.ChromeMode.NATIVE_EXTENDED));

        Label stateReadout = new Label();
        stateReadout.getStyleClass().add("proto-state-label");

        Runnable syncLabels = () -> {
            PrototypeState.Variant v = state.getVariant();
            variantLabel.setText(v.code() + " (" + v.title() + ")");
            polarityBtn.setText("Cards: " + state.getCardPolarity().label());
            accentBtn.setText("Accent: " + state.getAccentSource().label());
            chromeBtn.setText("Chrome: " + (state.getChromeMode() == PrototypeState.ChromeMode.NATIVE_EXTENDED ? "Native" : "CSD"));

            compareBtn.getStyleClass().remove("proto-pill-active");
            if (state.isCompareCardsOpen()) {
                compareBtn.getStyleClass().add("proto-pill-active");
            }

            stateReadout.setText(String.format(
                    "Theme: %s (%s)  ·  Accent: %s  ·  %s",
                    state.getThemeMode().label(),
                    state.effectiveSchemeReadoutProperty().get(),
                    state.activeAccentReadoutProperty().get(),
                    state.lastActionStatusProperty().get()));
        };

        state.variantProperty().addListener((_, _, _) -> syncLabels.run());
        state.themeModeProperty().addListener((_, _, _) -> syncLabels.run());
        state.cardPolarityProperty().addListener((_, _, _) -> syncLabels.run());
        state.accentSourceProperty().addListener((_, _, _) -> syncLabels.run());
        state.chromeModeProperty().addListener((_, _, _) -> syncLabels.run());
        state.compareCardsOpenProperty().addListener((_, _, _) -> syncLabels.run());
        state.lastActionStatusProperty().addListener((_, _, _) -> syncLabels.run());
        state.activeAccentReadoutProperty().addListener((_, _, _) -> syncLabels.run());
        state.effectiveSchemeReadoutProperty().addListener((_, _, _) -> syncLabels.run());
        syncLabels.run();

        HBox controlsRow = new HBox(8,
                protoBadge,
                prevVariantBtn, variantLabel, nextVariantBtn,
                polarityBtn, compareBtn, accentBtn, chromeBtn);
        controlsRow.setAlignment(Pos.CENTER);

        VBox pill = new VBox(2, controlsRow, stateReadout);
        pill.setAlignment(Pos.CENTER);
        pill.getStyleClass().add("proto-floating-bar");
        pill.setMaxWidth(RegionMaxPrefWidth.WRAP);
        pill.setMaxHeight(RegionMaxPrefWidth.WRAP);

        StackPane wrapper = new StackPane(pill);
        wrapper.setPickOnBounds(false);
        wrapper.setAlignment(Pos.BOTTOM_CENTER);
        wrapper.setPadding(new Insets(0, 12, 10, 12));

        // Keyboard Left / Right cycles variants when not inside a text input control.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (scene.getFocusOwner() instanceof TextInputControl) {
                return;
            }
            if (event.getCode() == KeyCode.LEFT && !event.isAltDown() && !event.isControlDown()) {
                state.setVariant(state.getVariant().previous());
                event.consume();
            } else if (event.getCode() == KeyCode.RIGHT && !event.isAltDown() && !event.isControlDown()) {
                state.setVariant(state.getVariant().next());
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE && state.isCompareCardsOpen()) {
                state.setCompareCardsOpen(false);
                event.consume();
            }
        });

        return wrapper;
    }

    private static final class RegionMaxPrefWidth {
        private static final double WRAP = javafx.scene.layout.Region.USE_PREF_SIZE;
    }
}
