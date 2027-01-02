/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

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
import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.UiImages;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static com.kor.admiralty.ui.resources.Strings.ShipFilter.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies JavaFX {@link ShipFilterView} and {@link ShipFilterViews} across
 * all named factories, uniform collapsible {@link TitledPane} controls,
 * per-column {@code All | None} links, filtered count badges, distinct empty vs.
 * zero-match placeholders, exact-identity selection reconciliation, empty-cell
 * double-click gating, and modal dialog contracts.
 */
@FxTest
class ShipFilterViewTest {

    @TempDir
    Path directory;

    private final List<ShipArtwork> openedArtwork = new ArrayList<>();

    @AfterEach
    void closeArtwork() {
        openedArtwork.forEach(ShipArtwork::close);
        openedArtwork.clear();
    }

    private ShipFilterViews viewsFor(List<?> entries) {
        return new ShipFilterViews(artworkFor(entries));
    }

    private ShipArtwork artworkFor(List<?> entries) {
        List<Ship> ships = new ArrayList<>();
        for (Object entry : entries) {
            if (entry instanceof Ship ship) {
                ships.add(ship);
            } else if (entry instanceof RosterCard card) {
                ships.add(card.getShip());
            } else {
                throw new IllegalArgumentException("Unsupported test entry: " + entry);
            }
        }
        ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, ships);
        openedArtwork.add(artwork);
        return artwork;
    }

    @Test
    void collapsibleFilterPaneIsPresentUniformlyCollapsedByDefaultWithNoFreeTextSearch() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship sample = ship(
                    "Uniform Probe",
                    ShipFaction.JemHadar,
                    Role.Eng,
                    Tier.Tier6,
                    Rarity.Epic,
                    new StarshipTrait("Probe Trait", "Passive", "Boosts shields."));
            Admiral admiral = new Admiral(GameData.builder().ships(List.of(sample)).build());
            admiral.addReusableShips(List.of(sample), RosterState.ACTIVE);
            admiral.adjustOneTimeShipQuantity(sample, 1);
            List<RosterCard> reusable = admiral.getRoster().getReusableCards();
            List<RosterCard> oneTime = admiral.getRoster().getOneTimeCards();

            ShipFilterViews views = viewsFor(List.of(sample));
            List<ShipFilterView<?, ?>> allViews = List.of(
                    views.reusableShipSelection(PlayerFaction.Federation, List.of(sample)),
                    views.oneTimeShipSelection(PlayerFaction.Federation, List.of(sample)),
                    views.rosterCardSelection(reusable),
                    views.reusableRoster(reusable),
                    views.oneTimeRoster(oneTime),
                    views.rosterStarshipTraits(reusable),
                    views.gameDataStarshipTraits(List.of(sample)));

            boolean expectedAnimated = !Platform.getPreferences().isReducedMotion();
            for (ShipFilterView<?, ?> view : allViews) {
                List<TitledPane> panes = FxTestNodes.descendants(view, TitledPane.class);
                assertEquals(1, panes.size(), "Every ShipFilterView must expose one collapsible TitledPane");
                TitledPane pane = panes.getFirst();
                assertFalse(pane.isExpanded(), "Filter TitledPane must start collapsed");
                assertEquals(expectedAnimated, pane.isAnimated(),
                        "Filter TitledPane animation must honor Platform.getPreferences().isReducedMotion()");
                assertEquals(21, FxTestNodes.descendants(view, CheckBox.class).size(),
                        "Filter pane must expose all 21 checkboxes");
                assertEquals(0, FxTestNodes.descendants(view, TextField.class).size(),
                        "Ship Filter must contain zero free-text search inputs");
                assertTrue(FxTestNodes.descendants(pane, Label.class).stream()
                        .anyMatch(label -> TitleFilter.equals(label.getText())));
                assertNotNull(checkBox(view, "Jem'Hadar"),
                        "ShipFaction.JemHadar checkbox must display as Jem'Hadar");
            }
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("filterControls")
    void eachOf21FilterControlsTogglesVisibilityAndUpdatesSummaryBadge(ControlCase controlCase) {
        FxToolkitExtension.fxRunAndWait(() -> {
            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(List.of(controlCase.candidate()))
                    .reusableShipSelection(PlayerFaction.RomulanFed, List.of(controlCase.candidate()));
            CheckBox control = checkBox(view, controlCase.label());
            ListView<Ship> list = shipList(view);
            List<List<String>> observed = new ArrayList<>();
            list.getItems().addListener((ListChangeListener<Ship>) change -> observed.add(visibleNames(view)));

            assertEquals(controlCase.initiallyVisible(), control.isSelected());
            assertEquals(
                    controlCase.initiallyVisible() ? List.of(controlCase.candidate().getName()) : List.of(),
                    visibleNames(view));
            assertEquals("20 / 21", filterBadgeText(view));

            control.fire();

            List<String> expected = controlCase.initiallyVisible()
                    ? List.of()
                    : List.of(controlCase.candidate().getName());
            assertEquals(List.of(expected), observed);
            assertEquals(expected, visibleNames(view));
            String expectedBadge = controlCase.initiallyVisible() ? "19 / 21" : LabelAll;
            assertEquals(expectedBadge, filterBadgeText(view));
        });
    }

    @Test
    void perColumnAllAndNoneLinksAndGlobalSelectAllPublishSingleAtomicProjection() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship fed = ship("Fed Ship", ShipFaction.Federation, Role.Eng, Tier.Tier6, Rarity.Epic);
            Ship kdf = ship("Kdf Ship", ShipFaction.Klingon, Role.Tac, Tier.Tier5, Rarity.Rare);
            Ship rom = ship("Rom Ship", ShipFaction.Romulan, Role.Sci, Tier.Tier4, Rarity.Common);
            // Use reusableRoster with all 21 boxes checked initially
            Admiral admiral = new Admiral(GameData.builder().ships(List.of(fed, kdf, rom)).build());
            admiral.addReusableShips(List.of(fed, kdf, rom), RosterState.ACTIVE);
            ShipFilterView<RosterCard, ShipSortOrder> roster = viewsFor(List.of(fed, kdf, rom))
                    .reusableRoster(admiral.getRoster().getReusableCards());
            ListView<RosterCard> list = listView(roster);
            AtomicInteger listEvents = new AtomicInteger();
            list.getItems().addListener((ListChangeListener<RosterCard>) change -> listEvents.incrementAndGet());

            assertEquals(LabelAll, filterBadgeText(roster));
            assertEquals("3 ships", roster.formatCount("ships"));
            assertFalse(roster.isFiltered());

            // Click Faction -> None: all 5 faction checkboxes uncheck in ONE list publication
            columnLink(roster, LabelFaction, LabelNone).fire();
            assertEquals(1, listEvents.get(), "Column None must publish a single atomic projection");
            assertEquals(0, roster.visibleCount());
            assertEquals(3, roster.totalCount());
            assertTrue(roster.isFiltered());
            assertEquals("0 of 3 ships", roster.formatCount("ships"));
            assertEquals("16 / 21", filterBadgeText(roster));

            // Click Faction -> All: restores all 5 faction checkboxes in ONE publication
            columnLink(roster, LabelFaction, LabelAll).fire();
            assertEquals(2, listEvents.get(), "Column All must publish a single atomic projection");
            assertEquals(3, roster.visibleCount());
            assertEquals("3 ships", roster.formatCount("ships"));
            assertEquals(LabelAll, filterBadgeText(roster));

            // Uncheck Role -> None and Tier -> None, then click global Select All
            columnLink(roster, LabelRole, LabelNone).fire();
            columnLink(roster, LabelTier, LabelNone).fire();
            assertEquals("11 / 21", filterBadgeText(roster));
            assertEquals(0, roster.visibleCount());

            int eventsBeforeSelectAll = listEvents.get();
            button(roster, LabelSelectAll).fire();
            assertEquals(eventsBeforeSelectAll + 1, listEvents.get(),
                    "Global Select All must publish one atomic projection");
            assertEquals(LabelAll, filterBadgeText(roster));
            assertEquals(3, roster.visibleCount());
            assertEquals("3 ships", roster.formatCount("ships"));
        });
    }

    @Test
    void distinguishesEmptySourceFromZeroFilterMatchPlaceholderWithWorkingResetButton() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship fed = ship("U.S.S. Odyssey", ShipFaction.Federation);
            Admiral admiral = new Admiral(GameData.builder().ships(List.of(fed)).build());
            admiral.addReusableShips(List.of(fed), RosterState.ACTIVE);
            List<RosterCard> cards = admiral.getRoster().getReusableCards();

            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(List.of(fed))
                    .reusableRoster(List.of());
            view.setEmptySourceMessage("No Active Ships — click Add Ship or move cards from Maintenance");
            FxTestNodes.mountInScene(view, 480, 360);
            ListView<RosterCard> list = listView(view);

            // Empty source shows custom empty-source message and NO Reset Filter button
            Node emptyPlaceholder = list.getPlaceholder();
            assertNotNull(emptyPlaceholder);
            assertTrue(labelTexts(emptyPlaceholder).contains(
                    "No Active Ships — click Add Ship or move cards from Maintenance"));
            assertTrue(FxTestNodes.selfAndDescendants(emptyPlaceholder, Button.class).isEmpty(),
                    "Empty-source placeholder must not display Reset Filter button");

            // Even if user unchecks Federation while source is empty, still empty source (0 total)
            checkBox(view, ShipFaction.Federation.toString()).fire();
            assertTrue(labelTexts(list.getPlaceholder()).contains(
                    "No Active Ships — click Add Ship or move cards from Maintenance"));
            assertEquals("0 ships", view.formatCount("ships"));

            // Now supply cards that are completely hidden by the unchecked Federation filter
            view.present(cards);
            assertEquals(0, view.visibleCount());
            assertEquals(1, view.totalCount());
            assertEquals("0 of 1 ships", view.formatCount("ships"));

            Node noMatchPlaceholder = list.getPlaceholder();
            assertTrue(labelTexts(noMatchPlaceholder).contains("No Ships match the current filter"));
            Button resetButton = FxTestNodes.selfAndDescendants(noMatchPlaceholder, Button.class).stream()
                    .filter(btn -> LabelResetFilter.equals(btn.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing inline Reset Filter button"));

            // Clicking Reset Filter checks all 21 boxes and restores the hidden Ship!
            resetButton.fire();
            assertEquals(LabelAll, filterBadgeText(view));
            assertEquals(1, view.visibleCount());
            assertEquals("1 ships", view.formatCount("ships"));
            assertSame(cards.getFirst(), list.getItems().getFirst());
        });
    }

    @Test
    void oneTimeRosterPreservesCopiesAndReconcilesSelectionByExactIdentity() {
        FxToolkitExtension.fxRunAndWait(() -> {
            List<RosterCard> cards = rosterCards(ship("Repeated", ShipFaction.Universal), 3);
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(cards)
                    .oneTimeRoster(List.of(cards.get(2), cards.get(0)));
            ListView<RosterCard> list = listView(view);
            assertEquals(SelectionMode.MULTIPLE, list.getSelectionModel().getSelectionMode());

            // Select index 1 (cards.get(0))
            list.getSelectionModel().select(1);
            assertSame(cards.get(0), view.selectedEntries().getFirst());

            // Replace items so cards.get(0) moves to index 0 and cards.get(1) occupies index 1
            view.present(List.of(cards.get(0), cards.get(1)));
            assertEquals(1, view.selectedEntries().size());
            assertSame(cards.get(0), view.selectedEntries().getFirst());
            assertEquals(0, list.getSelectionModel().getSelectedIndex());
            assertSame(cards.get(1), list.getItems().get(1));

            // Remove cards.get(0) completely -> selection clears rather than transferring to cards.get(2)
            view.present(List.of(cards.get(2), cards.get(1)));
            assertTrue(view.selectedEntries().isEmpty());
            assertEquals(0, view.selectedCount());

            // Transactional invalid update leaves prior projection intact
            assertThrows(NullPointerException.class, () -> view.present(Arrays.asList(cards.get(0), null)));
            assertSame(cards.get(2), list.getItems().get(0));
            assertSame(cards.get(1), list.getItems().get(1));
        });
    }

    @Test
    void rosterTraitsCountAndProjectOnlyTraitBearingEntriesAcrossReplacements() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship withTraitFed = ship(
                    "Alpha",
                    ShipFaction.Federation,
                    Role.Tac,
                    Tier.Tier6,
                    Rarity.Epic,
                    new StarshipTrait("Alpha Trait", "", "Trait details"));
            Ship withTraitKdf = ship(
                    "Beta",
                    ShipFaction.Klingon,
                    Role.Eng,
                    Tier.Tier6,
                    Rarity.Epic,
                    new StarshipTrait("Beta Trait", "", "KDF details"));
            Ship withoutTrait = ship("No Trait", ShipFaction.Universal);
            Admiral admiral = new Admiral(GameData.builder()
                    .ships(List.of(withTraitFed, withTraitKdf, withoutTrait)).build());
            admiral.addReusableShips(List.of(withoutTrait, withTraitKdf, withTraitFed), RosterState.ACTIVE);
            List<RosterCard> allCards = admiral.getRoster().getReusableCards();
            RosterCard fedCard = allCards.stream().filter(c -> c.getShip() == withTraitFed).findFirst().orElseThrow();
            RosterCard noTraitCard = allCards.stream().filter(c -> c.getShip() == withoutTrait).findFirst().orElseThrow();

            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(allCards)
                    .rosterStarshipTraits(allCards);

            assertEquals(2, view.visibleCount());
            assertEquals(2, view.totalCount(), "Trait views must exclude non-trait Ships from denominator");
            assertEquals("2 traits", view.formatCount("traits"));

            checkBox(view, ShipFaction.Klingon.toString()).fire();
            assertEquals(1, view.visibleCount());
            assertEquals(2, view.totalCount());
            assertEquals("1 of 2 traits", view.formatCount("traits"));
            assertSame(fedCard, view.visibleEntries().getFirst());

            view.present(List.of(noTraitCard));
            assertEquals(0, view.visibleCount());
            assertEquals(0, view.totalCount());
            assertEquals("0 traits", view.formatCount("traits"));
        });
    }

    @Test
    void doubleClickActivationGatesStrictlyOnNonEmptyPrimaryDoubleClick() {
        FxToolkitExtension.fxRunAndWait(() -> {
            List<RosterCard> cards = rosterCards(ship("Repeated", ShipFaction.Universal), 3);
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(cards)
                    .reusableRoster(List.of(cards.get(2), cards.get(0), cards.get(1)));
            FxTestNodes.mountInScene(view, 420, 420);
            ListView<RosterCard> list = listView(view);

            // Multi-select + actOnSelection returns exact identities in visible order
            list.getSelectionModel().selectIndices(2, 0);
            AtomicReference<List<RosterCard>> selectedSnapshot = new AtomicReference<>();
            view.actOnSelection(selectedSnapshot::set);
            assertEquals(2, selectedSnapshot.get().size());
            assertSame(cards.get(2), selectedSnapshot.get().get(0));
            assertSame(cards.get(1), selectedSnapshot.get().get(1));
            assertThrows(UnsupportedOperationException.class, () -> selectedSnapshot.get().clear());

            // selectAllVisible selects every visible row
            view.selectAllVisible();
            assertEquals(3, view.selectedCount());

            List<RosterCard> activated = new ArrayList<>();
            view.onActivation(card -> {
                activated.add(card);
                view.present(List.of(cards.get(2), cards.get(1)));
            });
            assertThrows(NullPointerException.class, () -> view.onActivation(null));
            assertThrows(NullPointerException.class, () -> view.actOnSelection(null));

            // Find real populated and empty ListCells rendered by VirtualFlow
            List<ListCell> cells = FxTestNodes.descendants(list, ListCell.class);
            ListCell<?> populatedCell = cells.stream()
                    .filter(cell -> !cell.isEmpty() && cell.getItem() == cards.get(0))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Expected rendered cell for cards.get(0)"));
            ListCell<?> emptyCell = cells.stream()
                    .filter(ListCell::isEmpty)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Expected at least one empty pooled ListCell"));

            // Single-click, secondary double-click, and empty-cell double-click must be ignored
            fireClick(populatedCell, MouseButton.PRIMARY, 1);
            fireClick(populatedCell, MouseButton.SECONDARY, 2);
            fireClick(emptyCell, MouseButton.PRIMARY, 2);
            assertTrue(activated.isEmpty());

            // Primary double-click on populated cell activates exact identity
            fireClick(populatedCell, MouseButton.PRIMARY, 2);
            assertEquals(1, activated.size());
            assertSame(cards.get(0), activated.getFirst());
            assertEquals(2, view.visibleCount());
        });
    }

    @Test
    void selectionViewsShowOrOmitShipDetailsAndStayStrictlyOffline() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship alpha = ship("Alpha", ShipFaction.Universal, Role.Eng, Tier.Tier6, Rarity.Epic,
                    new StarshipTrait("Alpha Mastery", "Passive", "Boosts hull."));
            Ship beta = ship("Beta", ShipFaction.Universal);
            AtomicInteger requests = new AtomicInteger();
            ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(alpha, beta),
                    (name, done) -> {
                        requests.incrementAndGet();
                        done.accept(null);
                    });
            openedArtwork.add(artwork);
            ShipFilterViews views = new ShipFilterViews(artwork);

            // REUSABLE_SHIP_SELECTION includes right-side ShipDetailsView with LOCAL_SPECIFIC offline artwork
            ShipFilterView<Ship, ShipSortOrder> shipSelection =
                    views.reusableShipSelection(PlayerFaction.Federation, List.of(beta, alpha));
            FxTestNodes.mountInScene(shipSelection, 880, 620);
            ShipDetailsView details = assertInstanceOf(ShipDetailsView.class, shipSelection.getRight());
            ListView<Ship> list = shipList(shipSelection);
            list.getSelectionModel().select(0);
            assertTrue(labelTexts(details).contains("Alpha"));
            assertTrue(labelTexts(details).contains("Alpha Mastery"));
            ImageView detailsArt = FxTestNodes.shipArtworkView(details);
            assertSame(artwork.forShip(alpha, ShipArtwork.Presentation.LOCAL_SPECIFIC).get(), detailsArt.getImage());
            assertEquals(0, requests.get(), "Ship selection cards and details must stay offline");

            // ONE_TIME_SHIP_SELECTION includes right-side ShipDetailsView with GENERIC offline artwork
            ShipFilterView<Ship, ShipSortOrder> oneTimeSelection =
                    views.oneTimeShipSelection(PlayerFaction.Federation, List.of(beta, alpha));
            FxTestNodes.mountInScene(oneTimeSelection, 880, 620);
            ShipDetailsView oneTimeDetails = assertInstanceOf(ShipDetailsView.class, oneTimeSelection.getRight());
            shipList(oneTimeSelection).getSelectionModel().select(0);
            assertSame(artwork.forShip(alpha, ShipArtwork.Presentation.GENERIC).get(),
                    FxTestNodes.shipArtworkView(oneTimeDetails).getImage());
            assertEquals(0, requests.get(), "One-Time Ship selection cards and details must stay offline");

            // Filtering out Alpha clears selection and clears ShipDetailsView
            checkBox(shipSelection, ShipFaction.Universal.toString()).fire();
            assertFalse(labelTexts(details).contains("Alpha"));
            assertNull(detailsArt.getImage());
            assertFalse(detailsArt.imageProperty().isBound());

            // CARD_SELECTION omits ShipDetailsView
            Admiral admiral = new Admiral(GameData.builder().ships(List.of(alpha)).build());
            admiral.addReusableShips(List.of(alpha), RosterState.ACTIVE);
            ShipFilterView<RosterCard, ShipSortOrder> cardSelection =
                    views.rosterCardSelection(admiral.getRoster().getReusableCards());
            assertNull(cardSelection.getRight());
            assertTrue(FxTestNodes.descendants(cardSelection, ShipDetailsView.class).isEmpty());
        });
    }

    @Test
    void oneTimeSelectionInstallsCompleteAdmiralFactionAndTier6Profile() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship firstDuplicate = ship("Duplicate", ShipFaction.Federation);
            Ship secondDuplicate = ship("Duplicate", ShipFaction.Federation);
            Ship historicalTier = ship("Historical Tier", ShipFaction.Universal, Role.Tac, Tier.None, Rarity.Epic);
            Ship wrongFaction = ship("Klingon", ShipFaction.Klingon);
            Ship wrongTier = ship("Tier Five", ShipFaction.Universal, Role.Tac, Tier.Tier5, Rarity.Epic);
            Ship allowed = ship("Zulu", ShipFaction.Universal);

            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(
                    List.of(allowed, wrongTier, secondDuplicate, wrongFaction, historicalTier))
                    .oneTimeShipSelection(
                            PlayerFaction.RomulanFed,
                            List.of(allowed, wrongTier, secondDuplicate, wrongFaction, historicalTier, firstDuplicate));

            assertAll(
                    () -> assertEquals(List.of("Historical Tier", "Duplicate", "Zulu"), visibleNames(view)),
                    () -> assertTrue(checkBox(view, ShipFaction.Federation.toString()).isSelected()),
                    () -> assertFalse(checkBox(view, ShipFaction.Klingon.toString()).isSelected()),
                    () -> assertTrue(checkBox(view, ShipFaction.Romulan.toString()).isSelected()),
                    () -> assertFalse(checkBox(view, Tier.SmallCraft.toString()).isSelected()),
                    () -> assertFalse(checkBox(view, Tier.Tier5.toString()).isSelected()),
                    () -> assertTrue(checkBox(view, Tier.Tier6.toString()).isSelected()),
                    () -> assertEquals("14 / 21", filterBadgeText(view)),
                    () -> assertInstanceOf(ShipDetailsView.class, view.getRight()));
        });
    }

    @Test
    void constructionAndPublicMethodsRejectOffFxThreadCalls() {
        Ship candidate = ship("Candidate", ShipFaction.Universal);
        ShipFilterViews views = viewsFor(List.of(candidate));

        assertAll(
                () -> assertThrows(IllegalStateException.class,
                        () -> views.reusableShipSelection(PlayerFaction.Federation, List.of(candidate))),
                () -> assertThrows(IllegalStateException.class, () -> views.reusableRoster(List.of())),
                () -> assertThrows(IllegalStateException.class, () -> views.oneTimeRoster(List.of())),
                () -> assertThrows(IllegalStateException.class, () -> views.rosterStarshipTraits(List.of())),
                () -> assertThrows(IllegalStateException.class, () -> views.gameDataStarshipTraits(List.of())));

        ShipFilterView<Ship, ShipSortOrder> view = FxToolkitExtension.fxCall(
                () -> views.reusableShipSelection(PlayerFaction.Federation, List.of(candidate)));

        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> view.present(List.of(candidate))),
                () -> assertThrows(IllegalStateException.class, () -> view.orderBy(ShipSortOrder.Default)),
                () -> assertThrows(IllegalStateException.class, () -> view.onActivation(ignored -> {})),
                () -> assertThrows(IllegalStateException.class, () -> view.actOnSelection(ignored -> {})),
                () -> assertThrows(IllegalStateException.class, view::visibleEntries),
                () -> assertThrows(IllegalStateException.class, view::selectedEntries),
                () -> assertThrows(IllegalStateException.class, view::selectAllVisible),
                () -> assertThrows(IllegalStateException.class, view::resetFilter),
                () -> assertThrows(IllegalStateException.class, () -> view.setEmptySourceMessage("Empty")),
                () -> assertThrows(IllegalStateException.class, view::dispose),
                () -> assertThrows(IllegalStateException.class, () -> ShipFilterViews.buildSelectionDialogContent(
                        view, ShipFilterViews.DialogKind.ADD, ignored -> {}, () -> {})),
                () -> assertThrows(IllegalStateException.class, () -> ShipFilterViews.createModalDialogStage(
                        null, view, "Add Active Ships", ShipFilterViews.DialogKind.ADD, ignored -> {})));
    }

    @Test
    void modalDialogStageSetsAppIconWindowModalDecoratedAndPropagatesLightAndDarkTheme() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship alpha = ship("Alpha", ShipFaction.Universal);
            ShipFilterViews views = viewsFor(List.of(alpha));
            String overridesCss = Strings.class.getResource("fluent-overrides.css").toExternalForm();

            // 1. Light owner -> app icon + theme-light + ColorScheme.LIGHT
            StackPane lightRoot = new StackPane();
            lightRoot.getStyleClass().add("theme-light");
            Stage lightOwner = FxToolkitExtension.trackStage(new Stage());
            Scene lightOwnerScene = new Scene(lightRoot, 400, 300);
            lightOwnerScene.getStylesheets().add(overridesCss);
            lightOwnerScene.getPreferences().setColorScheme(ColorScheme.LIGHT);
            lightOwner.setScene(lightOwnerScene);

            ShipFilterView<Ship, ShipSortOrder> lightView =
                    views.reusableShipSelection(PlayerFaction.Federation, List.of(alpha));
            try {
                Stage lightDialog = FxToolkitExtension.trackStage(ShipFilterViews.createModalDialogStage(
                        lightOwner, lightView, "Add Active Ships", ShipFilterViews.DialogKind.ADD, ignored -> {}));
                assertAll(
                        () -> assertEquals(StageStyle.DECORATED, lightDialog.getStyle()),
                        () -> assertEquals(Modality.WINDOW_MODAL, lightDialog.getModality()),
                        () -> assertSame(lightOwner, lightDialog.getOwner()),
                        () -> assertEquals(List.of(UiImages.appImage()), lightDialog.getIcons(),
                                "ShipFilterViews modal Stage must set the application icon"),
                        () -> assertTrue(lightDialog.getScene().getRoot().getStyleClass().contains("theme-light"),
                                "Light owner must propagate theme-light to ShipFilterViews modal dialog"),
                        () -> assertFalse(lightDialog.getScene().getRoot().getStyleClass().contains("theme-dark")),
                        () -> assertTrue(lightDialog.getScene().getStylesheets().contains(overridesCss)),
                        () -> assertEquals(ColorScheme.LIGHT, lightDialog.getScene().getPreferences().getColorScheme()));
            } finally {
                lightView.dispose();
            }

            // 2. Dark owner -> app icon + theme-dark + ColorScheme.DARK
            StackPane darkRoot = new StackPane();
            darkRoot.getStyleClass().add("theme-dark");
            Stage darkOwner = FxToolkitExtension.trackStage(new Stage());
            Scene darkOwnerScene = new Scene(darkRoot, 400, 300);
            darkOwnerScene.getStylesheets().add(overridesCss);
            darkOwnerScene.getPreferences().setColorScheme(ColorScheme.DARK);
            darkOwner.setScene(darkOwnerScene);

            ShipFilterView<Ship, ShipSortOrder> darkView =
                    views.reusableShipSelection(PlayerFaction.Federation, List.of(alpha));
            try {
                Stage darkDialog = FxToolkitExtension.trackStage(ShipFilterViews.createModalDialogStage(
                        darkOwner, darkView, "Remove Ships", ShipFilterViews.DialogKind.REMOVE, ignored -> {}));
                assertAll(
                        () -> assertEquals(List.of(UiImages.appImage()), darkDialog.getIcons()),
                        () -> assertTrue(darkDialog.getScene().getRoot().getStyleClass().contains("theme-dark")),
                        () -> assertFalse(darkDialog.getScene().getRoot().getStyleClass().contains("theme-light")),
                        () -> assertEquals(ColorScheme.DARK, darkDialog.getScene().getPreferences().getColorScheme()));
            } finally {
                darkView.dispose();
            }

            // 3. Unowned modal -> default fluent-overrides.css and app icon
            ShipFilterView<Ship, ShipSortOrder> unownedView =
                    views.reusableShipSelection(PlayerFaction.Federation, List.of(alpha));
            try {
                Stage unownedDialog = FxToolkitExtension.trackStage(ShipFilterViews.createModalDialogStage(
                        null, unownedView, "Add Active Ships", ShipFilterViews.DialogKind.ADD, ignored -> {}));
                assertAll(
                        () -> assertNull(unownedDialog.getOwner()),
                        () -> assertEquals(List.of(UiImages.appImage()), unownedDialog.getIcons()),
                        () -> assertTrue(unownedDialog.getScene().getStylesheets().contains(overridesCss)));
            } finally {
                unownedView.dispose();
            }
        });
    }

    @Test
    void modalSelectionDialogContentWiresLiveCountButtonsDefaultCancelAndDoubleClickAccept() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship alpha = ship("Alpha", ShipFaction.Universal);
            Ship beta = ship("Beta", ShipFaction.Universal);
            Ship gamma = ship("Gamma", ShipFaction.Universal);
            ShipFilterViews views = viewsFor(List.of(alpha, beta, gamma));

            // 1. Add dialog content ("Add (N)")
            ShipFilterView<Ship, ShipSortOrder> addView =
                    views.reusableShipSelection(PlayerFaction.Federation, List.of(gamma, alpha, beta));
            AtomicReference<List<Ship>> accepted = new AtomicReference<>();
            AtomicBoolean cancelled = new AtomicBoolean();
            Parent addRoot = ShipFilterViews.buildSelectionDialogContent(
                    addView,
                    ShipFilterViews.DialogKind.ADD,
                    accepted::set,
                    () -> cancelled.set(true));
            FxTestNodes.mountInScene(addRoot, 880, 620);

            Button primaryBtn = buttonByPrefix(addRoot, "Add (");
            Button cancelBtn = button(addRoot, LabelCancel);
            assertAll(
                    () -> assertEquals("Add (0)", primaryBtn.getText()),
                    () -> assertTrue(primaryBtn.isDisabled()),
                    () -> assertTrue(primaryBtn.isDefaultButton()),
                    () -> assertTrue(cancelBtn.isCancelButton()));

            ListView<Ship> list = shipList(addView);
            list.getSelectionModel().selectIndices(2, 0);
            assertEquals("Add (2)", primaryBtn.getText());
            assertFalse(primaryBtn.isDisabled());

            primaryBtn.fire();
            assertEquals(List.of(alpha, gamma), accepted.get());
            assertThrows(UnsupportedOperationException.class, () -> accepted.get().add(beta));

            // Double-click single item immediately accepts strictly that item
            accepted.set(null);
            ListCell<?> betaCell = FxTestNodes.descendants(list, ListCell.class).stream()
                    .map(c -> (ListCell<?>) c)
                    .filter(c -> !c.isEmpty() && c.getItem() == beta)
                    .findFirst()
                    .orElseThrow();
            fireClick(betaCell, MouseButton.PRIMARY, 2);
            assertEquals(List.of(beta), accepted.get());

            cancelBtn.fire();
            assertTrue(cancelled.get());

            // 2. Remove dialog content ("Remove (N)")
            List<RosterCard> cards = rosterCards(alpha, 2);
            ShipFilterView<RosterCard, ShipSortOrder> removeView = views.rosterCardSelection(cards);
            Parent removeRoot = ShipFilterViews.buildSelectionDialogContent(
                    removeView,
                    ShipFilterViews.DialogKind.REMOVE,
                    ignored -> {},
                    () -> {});
            Button removeBtn = buttonByPrefix(removeRoot, "Remove (");
            assertEquals("Remove (0)", removeBtn.getText());
            assertTrue(removeBtn.isDisabled());
            listView(removeView).getSelectionModel().select(0);
            assertEquals("Remove (1)", removeBtn.getText());
            assertFalse(removeBtn.isDisabled());
        });
    }

    @Test
    void chooseMethodsDelegateToModalSeamAndReturnImmutableResults() {
        FxToolkitExtension.fxRunAndWait(() -> {
            Ship alpha = ship("Alpha", ShipFaction.Universal);
            Ship beta = ship("Beta", ShipFaction.Universal);
            Ship gamma = ship("Gamma", ShipFaction.Universal);
            List<RosterCard> cards = List.of(
                    rosterCards(alpha, 1).getFirst(),
                    rosterCards(beta, 1).getFirst());

            ShipFilterViews acceptingViews = new ShipFilterViews(
                    artworkFor(List.of(alpha, beta, gamma)),
                    new ShipFilterDialog() {
                        @Override
                        public <E, O> List<E> show(
                                Window owner,
                                ShipFilterView<E, O> content,
                                String title,
                                ShipFilterViews.DialogKind kind) {
                            content.selectAllVisible();
                            return content.selectedEntries();
                        }
                    });
            ShipFilterViews cancellingViews = new ShipFilterViews(
                    artworkFor(List.of(alpha, beta, gamma)),
                    new ShipFilterDialog() {
                        @Override
                        public <E, O> List<E> show(
                                Window owner,
                                ShipFilterView<E, O> content,
                                String title,
                                ShipFilterViews.DialogKind kind) {
                            return List.of();
                        }
                    });

            List<Ship> reusableAccepted = acceptingViews.chooseReusableShips(
                    null, PlayerFaction.Federation, List.of(gamma, alpha, beta), "Add Active Ships");
            List<Ship> oneTimeAccepted = acceptingViews.chooseOneTimeShips(
                    null, PlayerFaction.Federation, List.of(gamma, alpha, beta), "Add One-Time Ships");
            List<RosterCard> cardsAccepted = acceptingViews.chooseRosterCards(
                    null, cards, "Remove Ships");

            assertAll(
                    () -> assertEquals(List.of(alpha, beta, gamma), reusableAccepted),
                    () -> assertEquals(List.of(alpha, beta, gamma), oneTimeAccepted),
                    () -> assertEquals(cards, cardsAccepted),
                    () -> assertThrows(UnsupportedOperationException.class, () -> reusableAccepted.add(alpha)),
                    () -> assertEquals(List.of(), cancellingViews.chooseReusableShips(
                            null, PlayerFaction.Federation, List.of(alpha), "Add Active Ships")),
                    () -> assertEquals(List.of(), cancellingViews.chooseOneTimeShips(
                            null, PlayerFaction.Federation, List.of(alpha), "Add One-Time Ships")),
                    () -> assertEquals(List.of(), cancellingViews.chooseRosterCards(
                            null, cards, "Remove Ships")));
        });
    }

    private static Stream<ControlCase> filterControls() {
        return Stream.of(
                new ControlCase(ShipFaction.Federation.toString(), ship("Federation", ShipFaction.Federation), true),
                new ControlCase(ShipFaction.Klingon.toString(), ship("Klingon", ShipFaction.Klingon), false),
                new ControlCase(ShipFaction.Romulan.toString(), ship("Romulan", ShipFaction.Romulan), true),
                new ControlCase("Jem'Hadar", ship("JemHadar", ShipFaction.JemHadar), true),
                new ControlCase(ShipFaction.Universal.toString(), ship("Universal", ShipFaction.Universal), true),
                new ControlCase(LabelEngineering, ship("Engineering", ShipFaction.Universal, Role.Eng, Tier.Tier6, Rarity.Epic), true),
                new ControlCase(LabelTactical, ship("Tactical", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Epic), true),
                new ControlCase(LabelScience, ship("Science", ShipFaction.Universal, Role.Sci, Tier.Tier6, Rarity.Epic), true),
                new ControlCase(Tier.SmallCraft.toString(), ship("Small Craft", ShipFaction.Universal, Role.Smc, Tier.SmallCraft, Rarity.Epic), true),
                new ControlCase(Tier.Tier1.toString(), ship("Tier 1", ShipFaction.Universal, Role.Tac, Tier.Tier1, Rarity.Epic), true),
                new ControlCase(Tier.Tier2.toString(), ship("Tier 2", ShipFaction.Universal, Role.Tac, Tier.Tier2, Rarity.Epic), true),
                new ControlCase(Tier.Tier3.toString(), ship("Tier 3", ShipFaction.Universal, Role.Tac, Tier.Tier3, Rarity.Epic), true),
                new ControlCase(Tier.Tier4.toString(), ship("Tier 4", ShipFaction.Universal, Role.Tac, Tier.Tier4, Rarity.Epic), true),
                new ControlCase(Tier.Tier5.toString(), ship("Tier 5", ShipFaction.Universal, Role.Tac, Tier.Tier5, Rarity.Epic), true),
                new ControlCase(Tier.Tier6.toString(), ship("Tier 6", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Epic), true),
                new ControlCase(Rarity.Common.toString(), ship("Common", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Common), true),
                new ControlCase(Rarity.Uncommon.toString(), ship("Uncommon", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Uncommon), true),
                new ControlCase(Rarity.Rare.toString(), ship("Rare", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Rare), true),
                new ControlCase(Rarity.VeryRare.toString(), ship("Very Rare", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.VeryRare), true),
                new ControlCase(Rarity.UltraRare.toString(), ship("Ultra Rare", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.UltraRare), true),
                new ControlCase(Rarity.Epic.toString(), ship("Epic", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Epic), true));
    }

    private static Ship ship(String name, ShipFaction faction) {
        return ship(name, faction, Role.Tac, Tier.Tier6, Rarity.Epic);
    }

    private static Ship ship(String name, ShipFaction faction, Role role, Tier tier, Rarity rarity) {
        return ship(name, faction, role, tier, rarity, StarshipTrait.none());
    }

    private static Ship ship(
            String name,
            ShipFaction faction,
            Role role,
            Tier tier,
            Rarity rarity,
            StarshipTrait trait) {
        return new Ship(faction, tier, rarity, role, name, 10, 20, 30, SpecialAbility.none(), trait);
    }

    private static List<RosterCard> rosterCards(Ship ship, int count) {
        Admiral admiral = new Admiral(GameData.builder().ships(List.of(ship)).build());
        admiral.adjustOneTimeShipQuantity(ship, count);
        return admiral.getRoster().getOneTimeCards();
    }

    @SuppressWarnings("unchecked")
    private static <E> ListView<E> listView(Node root) {
        return (ListView<E>) FxTestNodes.descendants(root, ListView.class).getFirst();
    }

    private static ListView<Ship> shipList(Node root) {
        return listView(root);
    }

    private static List<String> visibleNames(ShipFilterView<Ship, ?> view) {
        return view.visibleEntries().stream().map(Ship::getName).toList();
    }

    private static CheckBox checkBox(Node root, String label) {
        return FxTestNodes.descendants(root, CheckBox.class).stream()
                .filter(cb -> label.equals(cb.getText()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("CheckBox: " + label));
    }

    private static Hyperlink columnLink(Node root, String columnHeading, String linkText) {
        for (HBox header : FxTestNodes.descendants(root, HBox.class)) {
            boolean matchesHeading = header.getChildren().stream()
                    .filter(Label.class::isInstance)
                    .map(Label.class::cast)
                    .anyMatch(label -> columnHeading.equals(label.getText()));
            if (matchesHeading) {
                return header.getChildren().stream()
                        .filter(Hyperlink.class::isInstance)
                        .map(Hyperlink.class::cast)
                        .filter(link -> linkText.equals(link.getText()))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(columnHeading + " -> " + linkText));
            }
        }
        throw new NoSuchElementException("Column header: " + columnHeading);
    }

    private static Button button(Node root, String text) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(btn -> text.equals(btn.getText()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Button: " + text));
    }

    private static Button buttonByPrefix(Node root, String prefix) {
        return FxTestNodes.descendants(root, Button.class).stream()
                .filter(btn -> btn.getText() != null && btn.getText().startsWith(prefix))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Button starting with: " + prefix));
    }

    private static String filterBadgeText(Node root) {
        TitledPane pane = FxTestNodes.descendants(root, TitledPane.class).getFirst();
        return FxTestNodes.descendants(pane.getGraphic(), Label.class).stream()
                .filter(label -> label.getStyleClass().contains("aso-neutral-badge"))
                .map(Label::getText)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing filter summary badge"));
    }

    private static List<String> labelTexts(Node root) {
        return FxTestNodes.selfAndDescendants(root, Label.class).stream()
                .map(Label::getText)
                .toList();
    }

    private static void fireClick(Node target, MouseButton button, int clickCount) {
        MouseEvent event = new MouseEvent(
                MouseEvent.MOUSE_CLICKED,
                10,
                10,
                10,
                10,
                button,
                clickCount,
                false,
                false,
                false,
                false,
                button == MouseButton.PRIMARY,
                false,
                button == MouseButton.SECONDARY,
                false,
                false,
                true,
                new PickResult(target, 10, 10));
        Event.fireEvent(target, event);
    }

    private record ControlCase(String label, Ship candidate, boolean initiallyVisible) {
        @Override
        public String toString() {
            return label;
        }
    }
}
