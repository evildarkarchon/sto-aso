/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.cards.ShipCardView;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;
import com.kor.admiralty.ui.workspace.AdmiralWorkspace;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.LabelPlanAssignments;
import static com.kor.admiralty.ui.resources.Strings.AdmiralWorkspace.TabPrimary;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Automated 9-surface JavaFX {@link ShipArtwork} policy verification:
 * verifies {@code SPECIFIC} vs. {@code GENERIC} 64x64 {@link Image} pixel multisets
 * across every presentation surface (including {@code ShipDetailsView} on both
 * Ship selection surfaces), live {@link ReadOnlyObjectProperty} swaps without
 * rebuilding views or selection, and capture-directory archive isolation.
 */
@FxTest
class ShipArtworkViewsTest {

    @TempDir
    Path scratch;

    @Test
    void allNineSurfacesRetainExactSpecificVersusGenericArtworkPolicies() {
        Path artworkDir = scratch.resolve("artwork-state");
        FxToolkitExtension.fxRunAndWait(() -> {
            try (SurfaceSet set = buildNineSurfaces(artworkDir)) {
                Ship cruiser = set.gameData().ship("Cruiser");
                Ship warbird = set.gameData().ship("Dhelan Warbird");
                ShipArtwork artwork = set.artwork();

                Image cruiserSpecific = artwork.forShip(cruiser, ShipArtwork.Presentation.SPECIFIC).get();
                Image cruiserLocalSpecific = artwork.forShip(cruiser, ShipArtwork.Presentation.LOCAL_SPECIFIC).get();
                Image cruiserGeneric = artwork.forShip(cruiser, ShipArtwork.Presentation.GENERIC).get();
                Image warbirdSpecific = artwork.forShip(warbird, ShipArtwork.Presentation.SPECIFIC).get();
                Image warbirdLocalSpecific = artwork.forShip(warbird, ShipArtwork.Presentation.LOCAL_SPECIFIC).get();
                Image warbirdGeneric = artwork.forShip(warbird, ShipArtwork.Presentation.GENERIC).get();

                assertFalse(Arrays.equals(pixels(cruiserSpecific), pixels(cruiserGeneric)),
                        "Fixture must distinguish specific Cruiser artwork from generic artwork");
                assertFalse(Arrays.equals(pixels(warbirdSpecific), pixels(warbirdGeneric)),
                        "Fixture must distinguish specific Dhelan Warbird artwork from generic artwork");
                assertArrayEquals(pixels(cruiserSpecific), pixels(cruiserLocalSpecific),
                        "Bundled Cruiser must display specific artwork under LOCAL_SPECIFIC");
                assertArrayEquals(pixels(warbirdSpecific), pixels(warbirdLocalSpecific),
                        "Bundled Dhelan Warbird must display specific artwork under LOCAL_SPECIFIC");

                Map<String, List<Image>> expectedPolicies = Map.of(
                        "reusable-roster", List.of(cruiserSpecific, warbirdSpecific),
                        "one-time-ships", List.of(cruiserGeneric),
                        "roster-starship-traits", List.of(cruiserSpecific),
                        "gamedata-starship-traits", List.of(cruiserLocalSpecific),
                        "reusable-selection", List.of(cruiserLocalSpecific, warbirdLocalSpecific),
                        "one-time-selection", List.of(cruiserGeneric, warbirdGeneric),
                        "roster-card-selection", List.of(cruiserSpecific, warbirdSpecific),
                        "ship-usage", List.of(cruiserSpecific, warbirdGeneric),
                        "solution-cards", List.of(cruiserSpecific, warbirdSpecific, cruiserGeneric));

                assertEquals(expectedPolicies.keySet(), set.surfaces().keySet());
                Set<String> checkedSelectionDetails = new HashSet<>();

                for (Map.Entry<String, SurfaceEntry> entry : set.surfaces().entrySet()) {
                    String surfaceName = entry.getKey();
                    SurfaceEntry surface = entry.getValue();
                    List<Image> actual = extractSurfaceCardArtwork(surfaceName, surface.root());
                    List<Image> expected = expectedPolicies.get(surfaceName);
                    assertEquals(expected.size(), actual.size(), surfaceName);

                    List<String> actualKeys = actual.stream().map(ShipArtworkViewsTest::pixelKey).sorted().toList();
                    List<String> expectedKeys = expected.stream().map(ShipArtworkViewsTest::pixelKey).sorted().toList();
                    assertEquals(expectedKeys, actualKeys, surfaceName);

                    if (surface.root() instanceof ShipFilterView<?, ?> filterView && filterView.getRight() != null) {
                        Ship selectedShip = assertInstanceOf(Ship.class, filterView.selectedEntries().getFirst());
                        ShipArtwork.Presentation expectedDetailsPresentation = "reusable-selection".equals(surfaceName)
                                ? ShipArtwork.Presentation.LOCAL_SPECIFIC
                                : ShipArtwork.Presentation.GENERIC;
                        Image expectedDetailsArt = artwork.forShip(
                                selectedShip, expectedDetailsPresentation).get();
                        Image actualDetailsArt = FxTestNodes.shipArtworkView(filterView.getRight()).getImage();
                        assertArrayEquals(
                                pixels(expectedDetailsArt),
                                pixels(actualDetailsArt),
                                "Selection details must match " + expectedDetailsPresentation + " artwork: " + surfaceName);
                        checkedSelectionDetails.add(surfaceName);
                    }

                    WritableImage snapshot = surface.scene().snapshot(null);
                    assertNotNull(snapshot, surfaceName);
                    assertTrue(snapshot.getWidth() > 0 && snapshot.getHeight() > 0, surfaceName);
                }

                assertEquals(Set.of("reusable-selection", "one-time-selection"), checkedSelectionDetails,
                        "Both Ship selection surfaces must verify right-side ShipDetailsView artwork policies");
            }
        });
    }

    @Test
    void accompanyingIconsDirectorySuppliesUnbundledIconsInGameDataViewsWhileOneTimeStaysGeneric() throws Exception {
        Ship unbundled = ship(
                "Accompanying Unbundled Cruiser",
                ShipFaction.Federation,
                Role.Eng,
                Rarity.Epic,
                new StarshipTrait("Accompanying Trait", "Passive", "Boosts shields."));
        assertNull(ShipArtworkViewsTest.class.getResource("/com/kor/admiralty/ui/resources/" + unbundled.getIconName()),
                "Test Ship must not have a classpath-bundled PNG");

        Path dataDir = Files.createDirectory(scratch.resolve("unbundled-data"));
        Path iconsDir = Files.createDirectory(scratch.resolve("accompanying-icons"));
        assertTrue(ImageIO.write(solid(Color.MAGENTA), "png",
                iconsDir.resolve(unbundled.getIconName()).toFile()));

        GameData data = GameData.builder().ships(List.of(unbundled)).build();
        Ship canonical = data.ship(unbundled.getName());

        try (ShipArtwork artwork = ShipArtwork.open(dataDir, data, List.of(), List.of(iconsDir))) {
            FxToolkitExtension.fxRunAndWait(() -> {
                Image expectedSpecific = artwork.forShip(canonical, ShipArtwork.Presentation.LOCAL_SPECIFIC).get();
                Image expectedGeneric = artwork.forShip(canonical, ShipArtwork.Presentation.GENERIC).get();
                assertFalse(Arrays.equals(pixels(expectedSpecific), pixels(expectedGeneric)),
                        "Accompanying icons/ PNG must produce non-generic LOCAL_SPECIFIC artwork");

                ShipFilterViews views = new ShipFilterViews(artwork);

                // 1. Add Reusable Ship list + ShipDetailsView show accompanying icon
                ShipFilterView<Ship, ?> reusableSel = views.reusableShipSelection(
                        PlayerFaction.Federation, List.of(canonical));
                FxTestNodes.mountInScene(reusableSel, 880, 620);
                FxTestNodes.descendants(reusableSel, ListView.class).getFirst().getSelectionModel().select(0);
                reusableSel.applyCss();
                reusableSel.layout();
                assertArrayEquals(pixels(expectedSpecific),
                        pixels(FxTestNodes.shipArtworkView(reusableSel.getRight()).getImage()),
                        "Reusable selection ShipDetailsView must show accompanying icons/ artwork");
                assertArrayEquals(pixels(expectedSpecific),
                        pixels(extractSurfaceCardArtwork("reusable-selection", reusableSel).getFirst()),
                        "Reusable selection list must show accompanying icons/ artwork");
                reusableSel.dispose();

                // 2. GameData Starship Traits shows accompanying icon
                GameDataStarshipTraitsView traitsView = new GameDataStarshipTraitsView(data, artwork);
                FxTestNodes.mountInScene(traitsView, 960, 640);
                assertArrayEquals(pixels(expectedSpecific),
                        pixels(extractSurfaceCardArtwork("gamedata-starship-traits", traitsView).getFirst()),
                        "GameData Starship Traits must show accompanying icons/ artwork");
                traitsView.dispose();

                // 3. Add One-Time Ship list + ShipDetailsView stay strictly GENERIC
                ShipFilterView<Ship, ?> oneTimeSel = views.oneTimeShipSelection(
                        PlayerFaction.Federation, List.of(canonical));
                FxTestNodes.mountInScene(oneTimeSel, 880, 620);
                FxTestNodes.descendants(oneTimeSel, ListView.class).getFirst().getSelectionModel().select(0);
                oneTimeSel.applyCss();
                oneTimeSel.layout();
                assertArrayEquals(pixels(expectedGeneric),
                        pixels(FxTestNodes.shipArtworkView(oneTimeSel.getRight()).getImage()),
                        "One-Time selection ShipDetailsView must stay GENERIC");
                assertArrayEquals(pixels(expectedGeneric),
                        pixels(extractSurfaceCardArtwork("one-time-selection", oneTimeSel).getFirst()),
                        "One-Time selection list must stay GENERIC");
                oneTimeSel.dispose();
            });
        }
        assertFalse(Files.exists(dataDir.resolve("ship-artwork-v2.zip")),
                "Accompanying icons/ must satisfy artwork offline without creating ship-artwork-v2.zip");
    }

    @Test
    void liveReadOnlyObjectPropertySwapUpdatesMountedWorkspaceViewWithoutRebuildingViewOrSelection() {
        Ship liveShip = ship("Live Capture Cruiser", ShipFaction.Federation, Role.Eng, Rarity.Epic, StarshipTrait.none());
        assertNull(ShipArtworkViewsTest.class.getResource("/com/kor/admiralty/ui/resources/" + liveShip.getIconName()),
                "Live swap ship must not have a bundled image");

        GameData data = GameData.builder().ships(List.of(liveShip)).build();
        Ship canonicalShip = data.ship("Live Capture Cruiser");
        Admiral admiral = new Admiral(data);
        admiral.addReusableShips(List.of(canonicalShip), RosterState.ACTIVE);
        RosterCard activeCard = admiral.getRoster().getActiveCards().getFirst();

        AtomicReference<Consumer<BufferedImage>> completion = new AtomicReference<>();
        Path artworkDir = scratch.resolve("live-artwork");

        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(artworkDir, data, (name, done) -> {
            assertEquals(canonicalShip.getIconName(), name);
            completion.set(done);
        })) {
            AtomicReference<AdmiralWorkspace> workspaceRef = new AtomicReference<>();
            AtomicReference<ReadOnlyObjectProperty<Image>> handleRef = new AtomicReference<>();
            AtomicReference<ListView<RosterCard>> listRef = new AtomicReference<>();
            AtomicReference<ObservableList<RosterCard>> itemsRef = new AtomicReference<>();
            AtomicReference<ImageView> cellArtRef = new AtomicReference<>();
            AtomicInteger fallbackCenterPixel = new AtomicInteger();
            AtomicInteger listMutationEvents = new AtomicInteger();

            FxToolkitExtension.fxRunAndWait(() -> {
                ReadOnlyObjectProperty<Image> handle = artwork.forShip(
                        canonicalShip, ShipArtwork.Presentation.SPECIFIC);
                handleRef.set(handle);
                fallbackCenterPixel.set(handle.get().getPixelReader().getArgb(32, 32));

                AdmiralWorkspace workspace = new AdmiralWorkspace(
                        admiral, data, scratch, artwork, () -> {});
                workspaceRef.set(workspace);
                FxTestNodes.mountInScene(workspace, 1080, 720);

                // Switch to Primary Ships tab and select the Active card
                FxTestNodes.descendants(workspace, ToggleButton.class).stream()
                        .filter(tb -> TabPrimary.equals(tb.getText()))
                        .findFirst()
                        .orElseThrow()
                        .fire();
                workspace.applyCss();
                workspace.layout();

                @SuppressWarnings("unchecked")
                ListView<RosterCard> activeList = FxTestNodes.descendants(workspace.getCenter(), ListView.class).getFirst();
                activeList.getSelectionModel().select(0);
                workspace.applyCss();
                workspace.layout();

                listRef.set(activeList);
                itemsRef.set(activeList.getItems());
                assertSame(activeCard, activeList.getSelectionModel().getSelectedItem());

                ListCell<?> cell = FxTestNodes.descendants(activeList, ListCell.class).stream()
                        .map(c -> (ListCell<?>) c)
                        .filter(c -> !c.isEmpty() && c.getItem() == activeCard)
                        .findFirst()
                        .orElseThrow();
                ImageView artView = FxTestNodes.shipArtworkView(cell);
                cellArtRef.set(artView);
                assertSame(handle.get(), artView.getImage());

                activeList.getItems().addListener(
                        (ListChangeListener<RosterCard>) change -> listMutationEvents.incrementAndGet());
            });

            Consumer<BufferedImage> done = completion.get();
            assertNotNull(done, "Expected scripted artwork acquisition callback");
            done.accept(solid(Color.MAGENTA));
            FxToolkitExtension.drainFxQueue();

            FxToolkitExtension.fxRunAndWait(() -> {
                try {
                    int expectedRgb = Color.MAGENTA.getRGB();
                    assertNotEquals(fallbackCenterPixel.get(), expectedRgb);
                    assertSame(handleRef.get(), artwork.forShip(canonicalShip, ShipArtwork.Presentation.SPECIFIC));
                    assertEquals(expectedRgb, cellArtRef.get().getImage().getPixelReader().getArgb(32, 32),
                            "Rendered ListCell ImageView must update live in place");

                    @SuppressWarnings("unchecked")
                    ListView<RosterCard> currentList = FxTestNodes.descendants(
                            workspaceRef.get().getCenter(), ListView.class).getFirst();
                    assertAll(
                            () -> assertSame(listRef.get(), currentList),
                            () -> assertSame(itemsRef.get(), currentList.getItems()),
                            () -> assertSame(activeCard, currentList.getSelectionModel().getSelectedItem()),
                            () -> assertEquals(0, listMutationEvents.get(),
                                    "Live artwork swap must not rebuild list items or disturb selection"));
                } finally {
                    workspaceRef.get().dispose();
                }
            });
        }
    }

    @Test
    void captureDirectoryIsolationNeverReadsOrMutatesPreExistingArchiveFiles() throws IOException {
        Path captureOutput = Files.createDirectories(scratch.resolve("capture-output"));
        byte[] sentinel = {1, 2, 3, 4};
        Path legacyArchive = Files.write(captureOutput.resolve("icons.zip"), sentinel);
        Path versionedArchive = Files.write(captureOutput.resolve("ship-artwork-v2.zip"), sentinel);

        Path isolatedArtworkDir = Files.createTempDirectory(scratch, "isolated-artwork-");
        FxToolkitExtension.fxRunAndWait(() -> {
            try (SurfaceSet set = buildNineSurfaces(isolatedArtworkDir)) {
                for (Map.Entry<String, SurfaceEntry> entry : set.surfaces().entrySet()) {
                    WritableImage snapshot = entry.getValue().scene().snapshot(null);
                    writePng(snapshot, captureOutput.resolve(entry.getKey() + ".png"));
                }
            } catch (IOException cause) {
                throw new AssertionError("Failed writing capture PNGs", cause);
            }
        });

        assertAll(
                () -> assertArrayEquals(sentinel, Files.readAllBytes(legacyArchive),
                        "Capture output directory's legacy icons.zip must never be touched"),
                () -> assertArrayEquals(sentinel, Files.readAllBytes(versionedArchive),
                        "Capture output directory's ship-artwork-v2.zip must never be touched"),
                () -> assertTrue(Files.isRegularFile(captureOutput.resolve("ship-usage.png"))),
                () -> assertTrue(Files.isRegularFile(captureOutput.resolve("solution-cards.png"))),
                () -> assertTrue(Files.size(captureOutput.resolve("ship-usage.png")) > 0));
    }

    private SurfaceSet buildNineSurfaces(Path artworkDir) {
        Ship cruiser = ship("Cruiser", ShipFaction.Federation, Role.Eng, Rarity.Epic,
                StarshipTrait.named("Artwork baseline trait"));
        Ship warbird = ship("Dhelan Warbird", ShipFaction.Romulan, Role.Sci, Rarity.VeryRare, StarshipTrait.none());
        GameData data = GameData.builder()
                .ships(List.of(cruiser, warbird))
                .traits(List.of(new StarshipTrait(
                        "Artwork baseline trait",
                        "",
                        "A stable trait description for artwork review.")))
                .build();
        Ship canonicalCruiser = data.ship("Cruiser");
        Ship canonicalWarbird = data.ship("Dhelan Warbird");
        Admiral admiral = Admiral.restore(
                data,
                "Artwork baseline",
                PlayerFaction.RomulanFed,
                List.of(canonicalCruiser, canonicalWarbird),
                List.of(),
                List.of(canonicalCruiser),
                Map.of(),
                true);
        Assignment assignment = new Assignment(150, 150, 150, 0, 0, 0, 0, 80, 120);
        admiral.setAssignment(0, assignment);

        ShipArtwork artwork = ShipArtworkTestFixture.offline(
                artworkDir, data, List.of(canonicalCruiser, canonicalWarbird));
        List<Runnable> disposers = new ArrayList<>();
        try {
            ShipFilterViews views = new ShipFilterViews(artwork);
            Map<String, SurfaceEntry> surfaces = new LinkedHashMap<>();

            surfaces.put("reusable-roster", mountFilterSurface(
                    views.reusableRoster(admiral.getRoster().getReusableCards()), false, disposers));
            surfaces.put("one-time-ships", mountFilterSurface(
                    views.oneTimeRoster(admiral.getRoster().getOneTimeCards()), false, disposers));
            surfaces.put("roster-starship-traits", mountFilterSurface(
                    views.rosterStarshipTraits(admiral.getRoster().getReusableCards()), false, disposers));
            surfaces.put("gamedata-starship-traits", mountFilterSurface(
                    views.gameDataStarshipTraits(data.ships()), false, disposers));
            surfaces.put("reusable-selection", mountFilterSurface(
                    views.reusableShipSelection(PlayerFaction.RomulanFed, data.ships()), true, disposers));
            surfaces.put("one-time-selection", mountFilterSurface(
                    views.oneTimeShipSelection(PlayerFaction.RomulanFed, data.ships()), true, disposers));
            surfaces.put("roster-card-selection", mountFilterSurface(
                    views.rosterCardSelection(admiral.getRoster().getReusableCards()), false, disposers));
            surfaces.put("ship-usage", mountFilterSurface(
                    views.shipUsage(List.of(
                            new ShipUsageRow(canonicalCruiser, 12, true, true),
                            new ShipUsageRow(canonicalWarbird, 7, false, false))),
                    false,
                    disposers));

            AdmiralWorkspace workspace = new AdmiralWorkspace(
                    admiral, data, artworkDir, artwork, () -> {});
            disposers.add(workspace::dispose);
            Scene workspaceScene = FxTestNodes.mountInScene(workspace, 1080, 720);
            FxTestNodes.descendants(workspace, Button.class).stream()
                    .filter(btn -> LabelPlanAssignments.equals(btn.getText()))
                    .findFirst()
                    .orElseThrow()
                    .fire();
            workspace.applyCss();
            workspace.layout();
            surfaces.put("solution-cards", new SurfaceEntry(workspace, workspaceScene));

            return new SurfaceSet(data, artwork, surfaces, disposers);
        } catch (RuntimeException | Error failure) {
            disposers.forEach(Runnable::run);
            artwork.close();
            throw failure;
        }
    }

    private static SurfaceEntry mountFilterSurface(
            ShipFilterView<?, ?> view,
            boolean selectFirstForDetails,
            List<Runnable> disposers) {
        disposers.add(view::dispose);
        Scene scene = FxTestNodes.mountInScene(view, 1000, 420);
        if (selectFirstForDetails) {
            ListView<?> list = FxTestNodes.descendants(view, ListView.class).getFirst();
            list.getSelectionModel().select(0);
            view.applyCss();
            view.layout();
        }
        return new SurfaceEntry(view, scene);
    }

    private static List<Image> extractSurfaceCardArtwork(String surfaceName, Parent root) {
        if ("solution-cards".equals(surfaceName)) {
            AdmiralWorkspace workspace = assertInstanceOf(AdmiralWorkspace.class, root);
            List<Image> images = new ArrayList<>();
            for (ShipCardView card : FxTestNodes.descendants(workspace.getCenter(), ShipCardView.class)) {
                if (card.isVisible()
                        && card.getParent() != null
                        && card.getParent().getParent() != null
                        && card.getParent().getParent().isVisible()
                        && !card.getStyleClass().contains("empty-slot")) {
                    Image img = FxTestNodes.shipArtworkView(card).getImage();
                    assertNotNull(img, "Slotted ShipCardView must bind a 64x64 Image");
                    images.add(img);
                }
            }
            return images;
        }

        List<Image> images = new ArrayList<>();
        for (ListView<?> list : FxTestNodes.descendants(root, ListView.class)) {
            for (ListCell<?> cell : FxTestNodes.descendants(list, ListCell.class)) {
                if (!cell.isEmpty() && cell.getItem() != null) {
                    Image img = FxTestNodes.shipArtworkView(cell).getImage();
                    assertNotNull(img, "Populated ListCell must bind a 64x64 Image in " + surfaceName);
                    images.add(img);
                }
            }
        }
        return images;
    }

    private static Ship ship(String name, ShipFaction faction, Role role, Rarity rarity, StarshipTrait trait) {
        return new Ship(faction, Tier.Tier6, rarity, role, name, 50, 50, 50, SpecialAbility.none(), trait);
    }

    private static String pixelKey(Image image) {
        return Arrays.toString(pixels(image));
    }

    private static int[] pixels(Image image) {
        assertNotNull(image, "Ship Artwork Image must not be null");
        assertEquals(64.0, image.getWidth(), "Ship Artwork width must be 64");
        assertEquals(64.0, image.getHeight(), "Ship Artwork height must be 64");
        PixelReader reader = image.getPixelReader();
        assertNotNull(reader);
        int[] argb = new int[64 * 64];
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                argb[y * 64 + x] = reader.getArgb(x, y);
            }
        }
        return argb;
    }

    private static BufferedImage solid(Color color) {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, 64, 64);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static void writePng(WritableImage fxImage, Path destination) throws IOException {
        int width = (int) Math.ceil(fxImage.getWidth());
        int height = (int) Math.ceil(fxImage.getHeight());
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = fxImage.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffered.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        if (!ImageIO.write(buffered, "png", destination.toFile())) {
            throw new IOException("No PNG writer available");
        }
    }

    private record SurfaceEntry(Parent root, Scene scene) {
    }

    private record SurfaceSet(
            GameData gameData,
            ShipArtwork artwork,
            Map<String, SurfaceEntry> surfaces,
            List<Runnable> disposers) implements AutoCloseable {

        @Override
        public void close() {
            for (Runnable disposer : disposers) {
                disposer.run();
            }
            artwork.close();
        }
    }
}
