/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import atlantafx.base.controls.Sidebar;
import atlantafx.base.controls.SidebarItem;
import com.kor.admiralty.AppBootstrapException;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.ShipSortOrder;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.shipfilter.ShipFilterDialogTestAccess;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import com.kor.admiralty.ui.workspace.AdmiralWorkspace;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;
import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.*;
import static com.kor.admiralty.ui.resources.Strings.AssignmentEditor.LabelEditNumbers;
import static com.kor.admiralty.ui.resources.Strings.ErrorDialog.LabelErrorDetails;

/**
 * Headless Glass visual verification gallery capturing deterministic Light and
 * Dark Variant A 1280x800 snapshots, modal dialog content panes, and a live
 * Ship Artwork swap pair to {@code build/ui-visual-baselines/} (or a
 * caller-supplied output directory) with optional {@code --compare} diffing
 * against a baseline directory (#113, #128).
 */
public final class UiVisualBaselines {

    static final Path DEFAULT_OUTPUT_DIRECTORY = Path.of("build", "ui-visual-baselines");
    static final int WINDOW_WIDTH = 1280;
    static final int WINDOW_HEIGHT = 800;

    private UiVisualBaselines() {
    }

    /**
     * CLI entry point invoked by Gradle's {@code captureUiVisualBaselines} task.
     *
     * @param args optional {@code <outputDir>} and/or {@code --compare <baselineDir>}
     * @throws Exception if capture fails or {@code --compare} detects visual differences
     */
    public static void main(String[] args) throws Exception {
        Options options = parseArgs(args, DEFAULT_OUTPUT_DIRECTORY);
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            started.countDown();
        });
        if (!started.await(15, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for OpenJFX Headless Glass startup");
        }
        try {
            int capturedCount = captureGalleryOnActiveToolkit(options.outputDirectory());
            System.out.println("Captured " + capturedCount + " visual baseline PNG(s) under "
                    + options.outputDirectory().toAbsolutePath());
            if (options.compareDirectory().isPresent()) {
                ComparisonResult result = compareDirectories(
                        options.outputDirectory(),
                        options.compareDirectory().get());
                System.out.println(result.formatSummary());
                if (!result.matches()) {
                    throw new IllegalStateException(result.formatSummary());
                }
            }
        } finally {
            Platform.exit();
        }
    }

    /** Parsed CLI configuration for {@link UiVisualBaselines}. */
    record Options(Path outputDirectory, Optional<Path> compareDirectory) {
    }

    /** Result of comparing captured PNGs against a baseline directory. */
    record ComparisonResult(int comparedCount, List<String> mismatches) {

        boolean matches() {
            return mismatches.isEmpty();
        }

        String formatSummary() {
            if (mismatches.isEmpty()) {
                return "Visual comparison passed: " + comparedCount + " PNG(s) matched exactly.";
            }
            StringBuilder builder = new StringBuilder();
            builder.append("Visual comparison found ")
                    .append(mismatches.size())
                    .append(" mismatch(es) across ")
                    .append(comparedCount)
                    .append(" compared PNG(s):");
            for (String mismatch : mismatches) {
                builder.append("\n  - ").append(mismatch);
            }
            return builder.toString();
        }
    }

    /**
     * Parses optional positional {@code <outputDir>} and {@code --compare <baselineDir>}
     * arguments in either order.
     */
    static Options parseArgs(String[] args, Path defaultOutputDirectory) {
        Objects.requireNonNull(args, "args");
        Objects.requireNonNull(defaultOutputDirectory, "defaultOutputDirectory");
        Path outputDirectory = null;
        Path compareDirectory = null;
        for (int i = 0; i < args.length; i++) {
            String token = args[i];
            if (token == null || token.isBlank()) {
                throw new IllegalArgumentException("Blank argument at index " + i);
            }
            if ("--compare".equals(token)) {
                if (compareDirectory != null) {
                    throw new IllegalArgumentException("Duplicate --compare flag");
                }
                if (i + 1 >= args.length || args[i + 1] == null || args[i + 1].isBlank()
                        || args[i + 1].startsWith("--")) {
                    throw new IllegalArgumentException("Expected baseline directory after --compare");
                }
                compareDirectory = Path.of(args[++i]);
            } else if (token.startsWith("-")) {
                throw new IllegalArgumentException("Unsupported option: " + token);
            } else {
                if (outputDirectory != null) {
                    throw new IllegalArgumentException("Unexpected extra output directory argument: " + token);
                }
                outputDirectory = Path.of(token);
            }
        }
        return new Options(
                outputDirectory != null ? outputDirectory : defaultOutputDirectory,
                Optional.ofNullable(compareDirectory));
    }

    /**
     * Captures the complete Light and Dark Variant A 1280x800 gallery, modal
     * dialog content panes, and live Ship Artwork swap pair on an already-started
     * JavaFX toolkit.
     *
     * @param outputDirectory target root directory (created if absent)
     * @return total number of PNG files written
     */
    static int captureGalleryOnActiveToolkit(Path outputDirectory) throws Exception {
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        Files.createDirectories(outputDirectory);
        int totalWritten = 0;
        for (ThemeMode theme : List.of(ThemeMode.LIGHT, ThemeMode.DARK)) {
            Path themeDir = Files.createDirectories(outputDirectory.resolve(theme.name().toLowerCase(Locale.ROOT)));
            totalWritten += captureThemedViews(themeDir, theme);
            totalWritten += captureThemedDialogs(themeDir, theme);
        }
        totalWritten += captureLiveArtworkSwapPair(Files.createDirectories(outputDirectory.resolve("live")));
        runOnFxAndWait(() -> Application.setUserAgentStylesheet(null));
        return totalWritten;
    }

    /**
     * Compares all PNGs under {@code candidateDirectory} against {@code baselineDirectory}
     * by relative normalized path, image dimensions, and pixel ARGB values.
     */
    static ComparisonResult compareDirectories(Path candidateDirectory, Path baselineDirectory) throws IOException {
        Objects.requireNonNull(candidateDirectory, "candidateDirectory");
        Objects.requireNonNull(baselineDirectory, "baselineDirectory");
        if (!Files.isDirectory(candidateDirectory)) {
            throw new IllegalArgumentException("Candidate directory does not exist: " + candidateDirectory);
        }
        if (!Files.isDirectory(baselineDirectory)) {
            throw new IllegalArgumentException("Baseline directory does not exist: " + baselineDirectory);
        }

        Map<String, Path> candidatePngs = collectPngs(candidateDirectory);
        Map<String, Path> baselinePngs = collectPngs(baselineDirectory);
        TreeSet<String> allPaths = new TreeSet<>();
        allPaths.addAll(candidatePngs.keySet());
        allPaths.addAll(baselinePngs.keySet());

        List<String> mismatches = new ArrayList<>();
        int compared = 0;
        for (String relativePath : allPaths) {
            Path candidatePath = candidatePngs.get(relativePath);
            Path baselinePath = baselinePngs.get(relativePath);
            if (candidatePath == null) {
                mismatches.add(relativePath + ": missing in candidate directory");
                continue;
            }
            if (baselinePath == null) {
                mismatches.add(relativePath + ": missing in baseline directory");
                continue;
            }
            compared++;
            BufferedImage candidateImage = readPng(candidatePath);
            BufferedImage baselineImage = readPng(baselinePath);
            if (candidateImage.getWidth() != baselineImage.getWidth()
                    || candidateImage.getHeight() != baselineImage.getHeight()) {
                mismatches.add(relativePath + ": dimension mismatch (expected "
                        + baselineImage.getWidth() + "x" + baselineImage.getHeight()
                        + ", actual " + candidateImage.getWidth() + "x" + candidateImage.getHeight() + ")");
                continue;
            }
            int width = candidateImage.getWidth();
            int height = candidateImage.getHeight();
            long changedPixels = 0L;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (candidateImage.getRGB(x, y) != baselineImage.getRGB(x, y)) {
                        changedPixels++;
                    }
                }
            }
            if (changedPixels > 0L) {
                long totalPixels = (long) width * height;
                mismatches.add(relativePath + ": " + changedPixels + " / " + totalPixels + " pixels differ");
            }
        }
        return new ComparisonResult(compared, List.copyOf(mismatches));
    }

    private static int captureThemedViews(Path themeDir, ThemeMode themeMode) throws Exception {
        int written = 0;
        try (UiVerificationFixture populated = UiVerificationFixture.openPopulated()) {
            AppSession session = populated.session();

            // 1. Assignments: 1-slot solved
            captureShellView(session, themeMode, themeDir.resolve("assignments-1slot-solved.png"), shell -> {
                AdmiralWorkspace workspace = findWorkspace(shell);
                selectPivotTab(workspace, TabAssignments);
                layoutRoot(shell.root());
                selectAssignmentCombos(workspace, 0, "Chart the B'Tran Cluster", "First Contact Day");
                layoutRoot(shell.root());
                fireButton(workspace, LabelPlanAssignments);
            });
            written++;

            // 2. Assignments: pre-Plan selected Template/Event with default-expanded 2-row numeric editor
            captureShellView(session, themeMode, themeDir.resolve("assignments-numeric-editor.png"), shell -> {
                AdmiralWorkspace workspace = findWorkspace(shell);
                selectPivotTab(workspace, TabAssignments);
                layoutRoot(shell.root());
                selectAssignmentCombos(workspace, 0, "Chart the B'Tran Cluster", "First Contact Day");
                TitledPane numericPane = findTitledPane(workspace, LabelEditNumbers);
                if (!numericPane.isExpanded()) {
                    throw new IllegalStateException("Expected '" + LabelEditNumbers + "' to start expanded");
                }
            });
            written++;

            // 3. Assignments: 3-slot solved (reusable + One-Time Ship cards)
            captureShellView(session, themeMode, themeDir.resolve("assignments-3slot-solved.png"), shell -> {
                AdmiralWorkspace workspace = findWorkspace(shell);
                selectPivotTab(workspace, TabAssignments);
                layoutRoot(shell.root());
                selectAssignmentCombos(workspace, 0, "Chart the B'Tran Cluster", "First Contact Day");
                fireToggle(workspace, "3");
                layoutRoot(shell.root());
                selectAssignmentCombos(workspace, 1, "Patrol the Neutral Zone", "Dilithium Bonus");
                selectAssignmentCombos(workspace, 2, "Survey the Badlands", null);
                layoutRoot(shell.root());
                fireButton(workspace, LabelPlanAssignments);
            });
            written++;

            // Reset Admiral 1 slot count back to 1 for consistent subsequent views
            session.admirals().getAdmirals().getFirst().setAssignmentCount(1);

            // 4. Primary Ships (default collapsed filter + selected Active Ship card)
            captureShellView(session, themeMode, themeDir.resolve("primary-ships.png"), shell -> {
                AdmiralWorkspace workspace = findWorkspace(shell);
                selectPivotTab(workspace, TabPrimary);
                layoutRoot(shell.root());
                List<ListView> primaryLists = FxTestNodes.descendants(workspace.getCenter(), ListView.class);
                if (!primaryLists.isEmpty()) {
                    primaryLists.getFirst().getSelectionModel().select(0);
                }
            });
            written++;

            // 5. Primary Ships (+ expanded Ship Filter on Active Ships)
            captureShellView(session, themeMode, themeDir.resolve("primary-ships-filter-expanded.png"), shell -> {
                AdmiralWorkspace workspace = findWorkspace(shell);
                selectPivotTab(workspace, TabPrimary);
                layoutRoot(shell.root());
                List<ListView> primaryLists = FxTestNodes.descendants(workspace.getCenter(), ListView.class);
                if (!primaryLists.isEmpty()) {
                    primaryLists.getFirst().getSelectionModel().select(0);
                }
                List<TitledPane> filterPanes = FxTestNodes.descendants(workspace.getCenter(), TitledPane.class);
                TitledPane activeFilter = filterPanes.getFirst();
                activeFilter.setAnimated(false);
                activeFilter.setExpanded(true);
            });
            written++;

            // 6. One-Time Ships
            captureShellView(session, themeMode, themeDir.resolve("one-time-ships.png"), shell -> {
                AdmiralWorkspace workspace = findWorkspace(shell);
                selectPivotTab(workspace, TabOneTime);
            });
            written++;

            // 7. Roster Starship Traits (Enhanced Power Condensers ## + Delphic Phasing 2-level bullets)
            captureShellView(session, themeMode, themeDir.resolve("roster-starship-traits.png"), shell -> {
                AdmiralWorkspace workspace = findWorkspace(shell);
                selectPivotTab(workspace, TabStarshipTraits);
            });
            written++;

            // 8. GameData Starship Traits (top-level nav view)
            captureShellView(session, themeMode, themeDir.resolve("gamedata-starship-traits.png"), shell ->
                    selectSidebarItem(shell.sidebar(), LabelStarshipTraits));
            written++;

            // 9. Ship Usage (Most Used)
            captureShellView(session, themeMode, themeDir.resolve("ship-usage.png"), shell ->
                    selectSidebarItem(shell.sidebar(), LabelShipUsage));
            written++;
        }

        // 10. Zero-Admiral empty state
        try (UiVerificationFixture empty = UiVerificationFixture.openEmptyAdmirals()) {
            captureShellView(empty.session(), themeMode, themeDir.resolve("empty-admirals.png"), shell -> {});
            written++;
        }
        return written;
    }

    private static void captureShellView(
            AppSession session,
            ThemeMode themeMode,
            Path outputFile,
            Consumer<ConsoleShell> configureView) throws Exception {
        runOnFxAndWait(() -> {
            ConsoleShell shell = new ConsoleShell(session, themeMode, false, path -> {});
            Scene scene = new Scene(shell.root(), WINDOW_WIDTH, WINDOW_HEIGHT);
            FluentThemeController theme = new FluentThemeController(scene, themeMode, false);
            try {
                configureView.accept(shell);
                layoutRoot(shell.root());
                snapshotScene(scene, outputFile, WINDOW_WIDTH, WINDOW_HEIGHT);
            } finally {
                theme.dispose();
                shell.dispose();
            }
        });
    }

    private static int captureThemedDialogs(Path themeDir, ThemeMode themeMode) throws Exception {
        int[] written = {0};
        try (UiVerificationFixture fixture = UiVerificationFixture.openPopulated()) {
            AppSession session = fixture.session();
            GameData gameData = session.gameData();
            ShipArtwork artwork = session.shipArtwork();
            Admiral picard = session.admirals().getAdmirals().getFirst();

            runOnFxAndWait(() -> {
                ShipFilterViews views = new ShipFilterViews(artwork);

                // 1. Add Active Ships selection dialog (expanded Ship Filter + ShipDetailsView with Starship Trait)
                ShipFilterView<Ship, ShipSortOrder> addReusableView =
                        views.reusableShipSelection(PlayerFaction.Federation, gameData.ships());
                try {
                    Parent addReusableRoot = ShipFilterDialogTestAccess.buildAddDialogContent(
                            addReusableView, selected -> {}, () -> {});
                    Scene scene = new Scene(addReusableRoot, 880, 620);
                    FluentThemeController theme = new FluentThemeController(scene, themeMode, false);
                    try {
                        expandFirstTitledPane(addReusableView);
                        selectFirstTraitShipOrFirst(addReusableView);
                        layoutRoot(addReusableRoot);
                        snapshotScene(scene, themeDir.resolve("dialog-add-active-ships.png"), 880, 620);
                        written[0]++;
                    } finally {
                        theme.dispose();
                    }
                } finally {
                    addReusableView.dispose();
                }

                // 2. Add One-Time Ships selection dialog
                ShipFilterView<Ship, ShipSortOrder> addOneTimeView =
                        views.oneTimeShipSelection(PlayerFaction.Federation, gameData.ships());
                try {
                    Parent addOneTimeRoot = ShipFilterDialogTestAccess.buildAddDialogContent(
                            addOneTimeView, selected -> {}, () -> {});
                    Scene scene = new Scene(addOneTimeRoot, 880, 620);
                    FluentThemeController theme = new FluentThemeController(scene, themeMode, false);
                    try {
                        expandFirstTitledPane(addOneTimeView);
                        selectFirstListItem(addOneTimeView);
                        layoutRoot(addOneTimeRoot);
                        snapshotScene(scene, themeDir.resolve("dialog-add-onetime-ships.png"), 880, 620);
                        written[0]++;
                    } finally {
                        theme.dispose();
                    }
                } finally {
                    addOneTimeView.dispose();
                }

                // 3. Remove Roster Cards selection dialog
                ShipFilterView<RosterCard, ShipSortOrder> removeCardsView =
                        views.rosterCardSelection(picard.getRoster().getReusableCards());
                try {
                    Parent removeRoot = ShipFilterDialogTestAccess.buildRemoveDialogContent(
                            removeCardsView, selected -> {}, () -> {});
                    Scene scene = new Scene(removeRoot, 640, 620);
                    FluentThemeController theme = new FluentThemeController(scene, themeMode, false);
                    try {
                        ListView<?> list = FxTestNodes.descendants(removeCardsView, ListView.class).getFirst();
                        list.getSelectionModel().selectIndices(0, 1);
                        layoutRoot(removeRoot);
                        snapshotScene(scene, themeDir.resolve("dialog-remove-roster-cards.png"), 640, 620);
                        written[0]++;
                    } finally {
                        theme.dispose();
                    }
                } finally {
                    removeCardsView.dispose();
                }

                // 4. AboutDialog content pane
                Parent aboutRoot = AboutDialog.buildContent(fixture.dataDirectory(), path -> {}, () -> {});
                captureAutoSizedDialog(aboutRoot, themeMode, 520, 460, themeDir.resolve("dialog-about.png"));
                written[0]++;

                // 5. ErrorDialog collapsed & expanded stack trace
                AppBootstrapException sampleError = new AppBootstrapException(
                        "Unable to load GameData from ships.csv: missing required header column 'Trait'.",
                        new IOException("Malformed CSV header at line 1"));
                Parent errorRoot = ErrorDialog.buildContent(
                        TitleError, sampleError, copied -> {}, () -> {});
                Scene errorScene = new Scene(errorRoot, 560, 260);
                FluentThemeController errorTheme = new FluentThemeController(errorScene, themeMode, false);
                try {
                    layoutRoot(errorRoot);
                    snapshotScene(errorScene, themeDir.resolve("dialog-error-collapsed.png"), 560, 260);
                    written[0]++;
                } finally {
                    errorTheme.dispose();
                }

                Parent errorExpandedRoot = ErrorDialog.buildContent(
                        TitleError, sampleError, copied -> {}, () -> {});
                Scene errorExpandedScene = new Scene(errorExpandedRoot, 560, 460);
                FluentThemeController errorExpandedTheme =
                        new FluentThemeController(errorExpandedScene, themeMode, false);
                try {
                    TitledPane detailsPane = findTitledPane(errorExpandedRoot, LabelErrorDetails);
                    detailsPane.setAnimated(false);
                    detailsPane.setExpanded(true);
                    layoutRoot(errorExpandedRoot);
                    snapshotScene(errorExpandedScene, themeDir.resolve("dialog-error-expanded.png"), 560, 460);
                    written[0]++;
                } finally {
                    errorExpandedTheme.dispose();
                }

                // 6. Delete Admiral & Clear Ship Usage Cancel-default confirmation panes
                Parent deleteConfirm = AdmiralWorkspaceHost.buildDeletionConfirmationContent(picard, r -> {});
                captureAutoSizedDialog(deleteConfirm, themeMode, 430, 190,
                        themeDir.resolve("dialog-confirm-delete-admiral.png"));
                written[0]++;

                Parent clearUsageConfirm = ShipUsageView.buildClearConfirmationContent(
                        "All Admirals", r -> {});
                captureAutoSizedDialog(clearUsageConfirm, themeMode, 430, 200,
                        themeDir.resolve("dialog-confirm-clear-usage.png"));
                written[0]++;
            });
        }
        return written[0];
    }

    private static int captureLiveArtworkSwapPair(Path liveDir) throws Exception {
        Ship liveShip = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "Live Capture Cruiser",
                56, 48, 32,
                SpecialAbility.none(),
                StarshipTrait.none());
        GameData data = GameData.builder().ships(List.of(liveShip)).build();
        Ship canonicalShip = data.ship("Live Capture Cruiser");
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(canonicalShip), RosterState.ACTIVE);

        Path isolatedArtworkDir = Files.createTempDirectory("aso-live-swap-artwork-");
        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        AtomicReference<ShipFilterView<RosterCard, ShipSortOrder>> viewRef = new AtomicReference<>();
        AtomicReference<Scene> sceneRef = new AtomicReference<>();
        AtomicReference<FluentThemeController> themeRef = new AtomicReference<>();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(isolatedArtworkDir, data, (name, done) -> {
            completion.set(done);
        })) {
            runOnFxAndWait(() -> {
                ShipFilterView<RosterCard, ShipSortOrder> rosterView =
                        new ShipFilterViews(artwork).reusableRoster(admiral.getRoster().getActiveCards());
                Scene scene = new Scene(rosterView, 760, 240);
                FluentThemeController theme = new FluentThemeController(scene, ThemeMode.DARK, false);
                viewRef.set(rosterView);
                sceneRef.set(scene);
                themeRef.set(theme);

                ListView<?> list = FxTestNodes.descendants(rosterView, ListView.class).getFirst();
                list.getSelectionModel().select(0);
                layoutRoot(rosterView);
                snapshotScene(scene, liveDir.resolve("live-before.png"), 760, 240);
            });

            Consumer<BufferedImage> done = completion.get();
            if (done == null) {
                throw new IllegalStateException("Scripted ShipArtwork acquisition did not trigger for live swap");
            }
            done.accept(createDistinctShipEmblem());
            drainFxQueue();

            runOnFxAndWait(() -> {
                try {
                    layoutRoot(viewRef.get());
                    snapshotScene(sceneRef.get(), liveDir.resolve("live-after.png"), 760, 240);
                } finally {
                    themeRef.get().dispose();
                    viewRef.get().dispose();
                }
            });
        } finally {
            UiVerificationFixture.deleteQuietly(isolatedArtworkDir);
        }
        return 2;
    }

    private static void captureAutoSizedDialog(
            Parent root,
            ThemeMode themeMode,
            int width,
            int height,
            Path outputFile) throws IOException {
        Scene scene = new Scene(root, width, height);
        FluentThemeController theme = new FluentThemeController(scene, themeMode, false);
        try {
            layoutRoot(root);
            snapshotScene(scene, outputFile, width, height);
        } finally {
            theme.dispose();
        }
    }

    private static void snapshotScene(Scene scene, Path outputFile, int expectedWidth, int expectedHeight)
            throws IOException {
        WritableImage fxImage = scene.snapshot(null);
        int width = (int) Math.round(fxImage.getWidth());
        int height = (int) Math.round(fxImage.getHeight());
        if (width != expectedWidth || height != expectedHeight) {
            throw new IllegalStateException("Expected " + expectedWidth + "x" + expectedHeight
                    + " snapshot for " + outputFile.getFileName() + " but got " + width + "x" + height);
        }
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = fxImage.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffered.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        Files.createDirectories(outputFile.getParent());
        if (!ImageIO.write(buffered, "png", outputFile.toFile())) {
            throw new IOException("No PNG writer available for " + outputFile);
        }
    }

    private static void layoutRoot(Parent root) {
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
    }

    private static AdmiralWorkspace findWorkspace(ConsoleShell shell) {
        return FxTestNodes.descendants(shell.root(), AdmiralWorkspace.class).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing mounted AdmiralWorkspace"));
    }

    private static void selectPivotTab(AdmiralWorkspace workspace, String label) {
        FxTestNodes.descendants(workspace, ToggleButton.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing Pivot tab: " + label))
                .fire();
    }

    private static void fireButton(Parent root, String label) {
        FxTestNodes.descendants(root, Button.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing Button: " + label))
                .fire();
    }

    private static void fireToggle(Parent root, String label) {
        FxTestNodes.descendants(root, ToggleButton.class).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing ToggleButton: " + label))
                .fire();
    }

    private static TitledPane findTitledPane(Parent root, String text) {
        return FxTestNodes.descendants(root, TitledPane.class).stream()
                .filter(pane -> text.equals(pane.getText()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing TitledPane: " + text));
    }

    private static void expandFirstTitledPane(Parent root) {
        TitledPane pane = FxTestNodes.descendants(root, TitledPane.class).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing TitledPane"));
        pane.setAnimated(false);
        pane.setExpanded(true);
    }

    private static void selectFirstListItem(Parent root) {
        ListView<?> list = FxTestNodes.descendants(root, ListView.class).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing ListView"));
        if (!list.getItems().isEmpty()) {
            list.getSelectionModel().select(0);
        }
    }

    private static void selectFirstTraitShipOrFirst(Parent root) {
        ListView<?> list = FxTestNodes.descendants(root, ListView.class).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing ListView"));
        for (int i = 0; i < list.getItems().size(); i++) {
            if (list.getItems().get(i) instanceof Ship ship && ship.hasTrait()) {
                list.getSelectionModel().select(i);
                return;
            }
        }
        if (!list.getItems().isEmpty()) {
            list.getSelectionModel().select(0);
        }
    }

    private static void selectSidebarItem(Sidebar<AdmiralWorkspaceHost.NavTarget> sidebar, String text) {
        SidebarItem<AdmiralWorkspaceHost.NavTarget> target = sidebar.getItems().stream()
                .filter(item -> text.equals(item.getText()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing Sidebar item: " + text));
        sidebar.getSelectionModel().select(target);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void selectAssignmentCombos(
            AdmiralWorkspace workspace,
            int slotIndex,
            String templateName,
            String eventName) {
        List<ComboBox> combos = FxTestNodes.descendants(workspace.getCenter(), ComboBox.class);
        int base = slotIndex * 2;
        if (base + 1 >= combos.size()) {
            return;
        }
        if (templateName != null) {
            selectComboByLabel(combos.get(base), templateName);
        }
        if (eventName != null) {
            selectComboByLabel(combos.get(base + 1), eventName);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void selectComboByLabel(ComboBox combo, String label) {
        for (Object item : combo.getItems()) {
            if (item != null && label.equals(item.toString())) {
                combo.getSelectionModel().select(item);
                return;
            }
        }
    }

    private static BufferedImage createDistinctShipEmblem() {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(0x0B, 0x72, 0x85));
            g.fillRect(0, 0, 64, 64);
            g.setColor(new Color(0xF5, 0x9F, 0x00));
            g.fillOval(12, 12, 40, 40);
            g.setColor(new Color(0xFF, 0xF9, 0xDB));
            g.fillRect(26, 16, 12, 32);
        } finally {
            g.dispose();
        }
        return image;
    }

    @FunctionalInterface
    private interface FxAction {
        void run() throws Exception;
    }

    private static void runOnFxAndWait(FxAction action) throws Exception {
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable thrown) {
                failure.set(thrown);
            } finally {
                completed.countDown();
            }
        });
        if (!completed.await(30, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for FX visual baseline action");
        }
        Throwable thrown = failure.get();
        if (thrown != null) {
            if (thrown instanceof Exception exception) {
                throw exception;
            }
            if (thrown instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(thrown);
        }
    }

    private static void drainFxQueue() throws Exception {
        runOnFxAndWait(() -> {
            // FIFO barrier ensuring Platform.runLater artwork updates have executed.
        });
    }

    private static Map<String, Path> collectPngs(Path root) throws IOException {
        Map<String, Path> files = new TreeMap<>();
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                    .forEach(path -> {
                        String key = root.relativize(path).toString().replace('\\', '/');
                        files.put(key, path);
                    });
        }
        return files;
    }

    private static BufferedImage readPng(Path path) throws IOException {
        BufferedImage image = ImageIO.read(path.toFile());
        if (image == null) {
            throw new IOException("Unable to decode PNG: " + path);
        }
        return image;
    }
}
