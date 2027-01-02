/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 *
 * Plan: Three structurally different Fluent JavaFX 27 + AtlantaFX 3.0.0 shell
 * variants (A: Sidebar NavigationView, B: Top Command Shell + Parallel Columns,
 * C: Split Command Deck Cockpit) plus a Side-by-Side Ship Card Polarity Lab,
 * switchable from a bottom-center floating prototype bar via `.\gradlew.bat runFluentPrototype`.
 */
package com.kor.admiralty.ui.prototype;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Entry point for the throwaway Fluent UI prototype (Wayfinder #112).
 * Supports interactive desktop run ({@code .\gradlew.bat runFluentPrototype})
 * and optional headless snapshot verification ({@code --capture-previews <dir>}).
 */
public final class FluentPrototypeApp extends Application {

    private PrototypeState state;
    private FluentThemeController themeController;
    private StackPane variantHost;
    private Runnable currentDisposer = () -> {};

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        this.state = new PrototypeState();

        // Try finalized JavaFX 27 StageStyle.EXTENDED; fallback gracefully if compositor declines.
        try {
            stage.initStyle(StageStyle.EXTENDED);
        } catch (RuntimeException fallback) {
            stage.initStyle(StageStyle.DECORATED);
        }
        stage.setTitle("STO Admiralty System Optimizer — Fluent UI Prototype");
        stage.getIcons().add(FluentIcon.appImage());
        stage.setMinWidth(1040);
        stage.setMinHeight(680);

        variantHost = new StackPane();
        StackPane compareOverlay = CardPolarityComparisonOverlay.create(state);
        StackPane rootStack = new StackPane(variantHost, compareOverlay);

        Rectangle2D visual = Screen.getPrimary().getVisualBounds();
        double width = Math.min(1420, Math.max(1180, visual.getWidth() * 0.84));
        double height = Math.min(900, Math.max(760, visual.getHeight() * 0.85));
        Scene scene = new Scene(rootStack, width, height);

        Node floatingSwitcher = PrototypeFloatingSwitcher.create(state, scene);
        rootStack.getChildren().add(floatingSwitcher);

        this.themeController = new FluentThemeController(state, scene);

        state.stayOnTopProperty().addListener((_, _, pinned) -> stage.setAlwaysOnTop(pinned));
        state.variantProperty().addListener((_, _, _) -> mountActiveVariant(stage));
        mountActiveVariant(stage);

        stage.setScene(scene);
        stage.setX(visual.getMinX() + (visual.getWidth() - width) / 2.0);
        stage.setY(visual.getMinY() + (visual.getHeight() - height) / 2.0);
        stage.setOnCloseRequest(_ -> currentDisposer.run());
        stage.show();

        List<String> rawArgs = getParameters().getRaw();
        if (rawArgs.size() >= 2 && "--capture-previews".equals(rawArgs.getFirst())) {
            Path outputDir = Path.of(rawArgs.get(1));
            scheduleHeadlessCaptures(stage, scene, outputDir);
        }
    }

    private void mountActiveVariant(Stage stage) {
        currentDisposer.run();
        switch (state.getVariant()) {
            case A -> {
                VariantAView view = new VariantAView(state, stage);
                variantHost.getChildren().setAll(view.root());
                currentDisposer = view::dispose;
            }
            case B -> {
                VariantBView view = new VariantBView(state, stage);
                variantHost.getChildren().setAll(view.root());
                currentDisposer = view::dispose;
            }
            case C -> {
                VariantCView view = new VariantCView(state, stage);
                variantHost.getChildren().setAll(view.root());
                currentDisposer = view::dispose;
            }
        }
        themeController.applyAll();
    }

    private void scheduleHeadlessCaptures(Stage stage, Scene scene, Path outputDir) {
        List<Runnable> steps = List.of(
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.LIGHT);
                    state.setCardPolarity(PrototypeState.CardPolarity.ADAPTIVE);
                    state.setTopSection(PrototypeState.TopSection.ADMIRALS);
                    state.setAdmiralTab(PrototypeState.AdmiralTab.ASSIGNMENTS);
                    state.setVariant(PrototypeState.Variant.A);
                    mountActiveVariant(stage);
                },
                () -> saveSnapshot(scene, outputDir.resolve("01-variant-a-light-assignments.png")),
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.DARK);
                    mountActiveVariant(stage);
                },
                () -> saveSnapshot(scene, outputDir.resolve("02-variant-a-dark-assignments.png")),
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.LIGHT);
                    state.setAdmiralTab(PrototypeState.AdmiralTab.PRIMARY_SHIPS);
                    mountActiveVariant(stage);
                },
                () -> saveSnapshot(scene, outputDir.resolve("03-variant-a-light-roster.png")),
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.LIGHT);
                    state.setAdmiralTab(PrototypeState.AdmiralTab.ASSIGNMENTS);
                    state.setSelectedAdmiral(state.observableAdmirals().get(2)); // 3 active assignments!
                    state.setVariant(PrototypeState.Variant.B);
                    mountActiveVariant(stage);
                },
                () -> saveSnapshot(scene, outputDir.resolve("04-variant-b-light-parallel-3-assignments.png")),
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.DARK);
                    state.setSelectedAdmiral(state.observableAdmirals().getFirst());
                    state.setVariant(PrototypeState.Variant.C);
                    mountActiveVariant(stage);
                },
                () -> saveSnapshot(scene, outputDir.resolve("05-variant-c-dark-cockpit.png")),
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.LIGHT);
                    state.setTopSection(PrototypeState.TopSection.STARSHIP_TRAITS);
                    state.setVariant(PrototypeState.Variant.A);
                    mountActiveVariant(stage);
                },
                () -> saveSnapshot(scene, outputDir.resolve("06-traits-light-textflow.png")),
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.DARK);
                    state.setTopSection(PrototypeState.TopSection.SHIP_USAGE);
                    state.setVariant(PrototypeState.Variant.A);
                    mountActiveVariant(stage);
                },
                () -> saveSnapshot(scene, outputDir.resolve("07-ship-usage-dark.png")),
                () -> {
                    state.setThemeMode(PrototypeState.ThemeMode.LIGHT);
                    state.setCompareCardsOpen(true);
                },
                () -> saveSnapshot(scene, outputDir.resolve("08-polarity-comparison-lab.png")),
                () -> {
                    stage.close();
                    Platform.exit();
                }
        );
        runStepChain(steps, 0);
    }

    private void runStepChain(List<Runnable> steps, int idx) {
        if (idx >= steps.size()) {
            return;
        }
        Platform.runLater(() -> {
            steps.get(idx).run();
            // Give layout & CSS two FX pulses before capturing the next frame.
            Platform.runLater(() -> runStepChain(steps, idx + 1));
        });
    }

    private static void saveSnapshot(Scene scene, Path target) {
        try {
            Files.createDirectories(target.getParent());
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            WritableImage fxImage = scene.snapshot(null);
            int w = (int) fxImage.getWidth();
            int h = (int) fxImage.getHeight();
            BufferedImage buffered = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            PixelReader reader = fxImage.getPixelReader();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    buffered.setRGB(x, y, reader.getArgb(x, y));
                }
            }
            ImageIO.write(buffered, "png", target.toFile());
            System.out.println("Captured preview: " + target.toAbsolutePath());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to capture preview " + target, e);
        }
    }
}
