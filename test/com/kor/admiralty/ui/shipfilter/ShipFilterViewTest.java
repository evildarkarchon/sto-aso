/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.ui.shipfilter;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.*;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.swing.*;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import java.awt.*;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.kor.admiralty.ui.resources.Strings.ShipSelectionPanel.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the named Swing Ship Filter presentation through observable
 * component behavior rather than its internal projection machinery.
 */
class ShipFilterViewTest {
    @TempDir
    Path directory;

    private final List<ShipArtwork> openedArtwork = new ArrayList<>();

    /** Closes every artwork lifetime created by a named-view test. */
    @AfterEach
    void closeArtwork() {
        openedArtwork.forEach(ShipArtwork::close);
    }

    /** Opens a named view with canonical artwork for its Ship or Roster-card entries. */
    private ShipFilterViews viewsFor(List<?> entries) {
        return new ShipFilterViews(artworkFor(entries));
    }

    /**
     * Opens canonical Ship Artwork and retains it until the observed Swing view is finished.
     *
     * @param entries Ships or Roster cards that may be rendered by the view
     * @return an offline artwork lifetime for those canonical Ships
     * @throws IllegalArgumentException if an entry is neither a Ship nor a Roster card
     */
    private ShipArtwork artworkFor(List<?> entries) {
        List<Ship> ships = new ArrayList<>();
        for (Object entry : entries) {
            switch (entry) {
                case Ship ship -> ships.add(ship);
                case RosterCard card -> ships.add(card.getShip());
                case null, default -> throw new IllegalArgumentException("Unsupported test entry: " + entry);
            }
        }
        ShipArtwork artwork = ShipArtworkTestFixture.offline(directory, ships);
        openedArtwork.add(artwork);
        return artwork;
    }

    /**
     * Keeps equal One-Time card identities in input order and preserves selection
     * only while that exact copy remains in the atomically replaced projection.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void oneTimeRosterPreservesCopiesAndPublishesReconciledSelectionOnce() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<RosterCard> cards = rosterCards(ship("Repeated", ShipFaction.Universal), 3);
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(cards)
                    .oneTimeRoster(List.of(cards.get(2), cards.getFirst()));
            JList<?> list = child(view, JList.class);
            list.setSelectedIndex(1);
            int[] events = new int[1];
            list.getModel().addListDataListener(countEvents(events));
            view.orderBy(ShipSortOrder.Default);
            events[0] = 0;

            view.present(List.of(cards.getFirst(), cards.get(1)));
            assertEquals(1, events[0]);
            assertSame(cards.getFirst(), list.getSelectedValue());
            assertSame(cards.get(1), list.getModel().getElementAt(1));
            view.present(List.of(cards.get(2), cards.get(1)));
            assertEquals(2, events[0]);
            assertTrue(list.isSelectionEmpty());
            assertThrows(NullPointerException.class, () -> view.present(java.util.Arrays.asList(cards.getFirst(), null)));
            assertEquals(2, events[0]);
            assertSame(cards.get(2), list.getModel().getElementAt(0));
            assertThrows(NoSuchElementException.class, () -> child(view, JCheckBox.class));
            JScrollPane scroll = child(view, JScrollPane.class);
            scroll.getVerticalScrollBar().setValue(1);
            assertEquals(76, scroll.getVerticalScrollBar().getBlockIncrement());
        });
    }

    /**
     * Applies trait-only visibility inside the embedded view on every replacement,
     * retaining width-tracking layout and clearing removed selection identities.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void rosterTraitsRetainTraitOnlyProjectionAcrossReplacement() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Ship alpha = ship(
                    "Alpha",
                    ShipFaction.Universal,
                    Role.Tac,
                    Tier.Tier6,
                    Rarity.Epic,
                    new StarshipTrait("Alpha Trait", "", "Trait details"));
            Ship hidden = ship("No Trait", ShipFaction.Universal);
            Admiral admiral = new Admiral(GameData.builder().ships(List.of(alpha, hidden)).build());
            admiral.addReusableShips(List.of(hidden, alpha), com.kor.admiralty.beans.RosterState.ACTIVE);
            List<RosterCard> cards = admiral.getRoster().getReusableCards();
            RosterCard alphaCard = cards.stream().filter(card -> card.getShip() == alpha).findFirst().orElseThrow();
            RosterCard hiddenCard = cards.stream().filter(card -> card.getShip() == hidden).findFirst().orElseThrow();
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(cards)
                    .rosterStarshipTraits(cards);
            JList<?> list = child(view, JList.class);
            assertEquals(1, list.getModel().getSize());
            assertSame(alphaCard, list.getModel().getElementAt(0));
            assertTrue(list.getScrollableTracksViewportWidth());
            assertEquals(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER,
                    child(view, JScrollPane.class).getHorizontalScrollBarPolicy());
            assertThrows(NoSuchElementException.class, () -> child(view, JCheckBox.class));
            List<Integer> recalculatedHeights = new ArrayList<>();
            list.addPropertyChangeListener("fixedCellHeight",
                    event -> recalculatedHeights.add((Integer) event.getNewValue()));
            view.dispatchEvent(new ComponentEvent(view, ComponentEvent.COMPONENT_RESIZED));
            assertEquals(List.of(10, -1), recalculatedHeights);
            recalculatedHeights.clear();
            view.dispatchEvent(new ComponentEvent(view, ComponentEvent.COMPONENT_SHOWN));
            assertEquals(List.of(10, -1), recalculatedHeights);
            list.setSelectedIndex(0);
            view.orderBy(ShipSortOrder.Default);
            view.present(List.of(hiddenCard, alphaCard));
            assertSame(alphaCard, list.getSelectedValue());
            view.present(List.of(hiddenCard));
            assertEquals(0, list.getModel().getSize());
            assertTrue(list.isSelectionEmpty());
        });
    }

    /**
     * Delivers exact visible identities for double-clicks and button actions,
     * allowing callbacks to replace entries without exposing list machinery.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void embeddedActionsReceiveExactVisibleIdentitiesAndIgnoreEmptySpace() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<RosterCard> cards = rosterCards(ship("Repeated", ShipFaction.Universal), 3);
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(cards)
                    .reusableRoster(List.of(cards.get(2), cards.getFirst(), cards.get(1)));
            JList<?> list = child(view, JList.class);
            list.setSelectedIndices(new int[]{2, 0});
            AtomicReference<List<RosterCard>> selected = new AtomicReference<>();
            view.actOnSelection(selected::set);
            assertSame(cards.get(2), selected.get().getFirst());
            assertSame(cards.get(1), selected.get().get(1));
            assertThrows(UnsupportedOperationException.class, () -> selected.get().clear());

            List<RosterCard> activated = new ArrayList<>();
            view.onActivation(card -> {
                activated.add(card);
                view.present(List.of(cards.get(2), cards.get(1)));
            });
            assertThrows(NullPointerException.class, () -> view.onActivation(null));
            assertThrows(NullPointerException.class, () -> view.actOnSelection(null));
            list.setFixedCellHeight(76);
            list.setSize(320, 400);
            click(list, 77, 1, MouseEvent.BUTTON1);
            click(list, 77, 2, MouseEvent.BUTTON3);
            click(list, 350, 2, MouseEvent.BUTTON1);
            assertTrue(activated.isEmpty());
            click(list, 77, 2, MouseEvent.BUTTON1);
            assertSame(cards.getFirst(), activated.getFirst());
            assertEquals(1, activated.size());

            view.present(List.of());
            click(list, 1, 2, MouseEvent.BUTTON1);
            view.actOnSelection(ignored -> fail("Empty selection must not invoke an action"));
            assertEquals(1, activated.size());
        });
    }

    /** Dispatches a real list mouse event at one visible vertical coordinate. */
    private static void click(JList<?> list, int y, int count, int button) {
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 1, y, count, false, button));
    }

    /**
     * Verifies the embedded reusable path keeps canonical identity order and
     * card-sized scrolling without adding dialog controls or details.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void reusableRosterEmbedsOnlyCanonicalCardsWithEstablishedScrolling() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RosterCard alpha = rosterCards(ship("Alpha", ShipFaction.Universal), 1).getFirst();
            RosterCard beta = rosterCards(ship("Beta", ShipFaction.Universal), 1).getFirst();
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(List.of(beta, alpha))
                    .reusableRoster(List.of(beta, alpha));
            JList<?> list = child(view, JList.class);
            JScrollPane scroll = child(view, JScrollPane.class);

            assertSame(alpha, list.getModel().getElementAt(0));
            assertSame(beta, list.getModel().getElementAt(1));
            assertThrows(NoSuchElementException.class, () -> child(view, JCheckBox.class));
            assertThrows(NoSuchElementException.class, () -> child(view, ShipDetailsPanel.class));
            assertTrue(scroll.isWheelScrollingEnabled());
            assertEquals(76, scroll.getVerticalScrollBar().getUnitIncrement());
            scroll.getVerticalScrollBar().setValue(1);
            assertEquals(76, scroll.getVerticalScrollBar().getBlockIncrement());
        });
    }

    /**
     * Runs one named selection through a deterministic modal option adapter.
     *
     * @param option        Swing option result to return
     * @param select        whether to select the first and third visible entries
     * @param candidates    exact entries supplied to the named path
     * @param title         expected dialog title
     * @param selectionPath named path under test
     * @param <E>           selected entry type
     * @return named dialog path result
     * @throws Exception if event-thread dispatch fails
     */
    private <E> List<E> chooseForOption(
            int option,
            boolean select,
            List<E> candidates,
            String title,
            DialogSelection<E> selectionPath) throws Exception {
        AtomicReference<List<E>> outcome = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ShipFilterViews views = new ShipFilterViews(artworkFor(candidates), (owner, content, actualTitle) -> {
                assertEquals(title, actualTitle);
                if (select) {
                    child(content, JList.class).setSelectedIndices(new int[]{2, 0});
                }
                return option;
            });
            outcome.set(selectionPath.choose(views, candidates, title));
        });
        return outcome.get();
    }

    /**
     * Verifies the common accepted, cancelled, closed, empty, identity, and
     * immutability contract for one named selection path.
     *
     * @param candidates       exact entries supplied to the named path
     * @param title            expected dialog title
     * @param selectionPath    named path under test
     * @param expectedAccepted exact entries expected in visible order
     * @param rejectedAddition entry used to verify result immutability
     * @param <E>              selected entry type
     * @throws Exception if event-thread dispatch fails
     */
    private <E> void assertDialogContract(
            List<E> candidates,
            String title,
            DialogSelection<E> selectionPath,
            List<E> expectedAccepted,
            E rejectedAddition) throws Exception {
        List<E> accepted = chooseForOption(
                JOptionPane.OK_OPTION, true, candidates, title, selectionPath);
        List<E> cancelled = chooseForOption(
                JOptionPane.CANCEL_OPTION, true, candidates, title, selectionPath);
        List<E> closed = chooseForOption(
                JOptionPane.CLOSED_OPTION, true, candidates, title, selectionPath);
        List<E> emptyAcceptance = chooseForOption(
                JOptionPane.OK_OPTION, false, candidates, title, selectionPath);

        assertEquals(expectedAccepted.size(), accepted.size());
        for (int index = 0; index < expectedAccepted.size(); index++) {
            assertSame(expectedAccepted.get(index), accepted.get(index));
        }
        assertEquals(List.of(), cancelled);
        assertEquals(List.of(), closed);
        assertEquals(List.of(), emptyAcceptance);
        assertThrows(UnsupportedOperationException.class, () -> accepted.add(rejectedAddition));
        assertThrows(UnsupportedOperationException.class, () -> cancelled.add(rejectedAddition));
        assertThrows(UnsupportedOperationException.class, () -> closed.add(rejectedAddition));
        assertThrows(UnsupportedOperationException.class, () -> emptyAcceptance.add(rejectedAddition));
    }

    /**
     * Supplies one independently observable case for all five faction, three
     * role, seven tier, and six rarity controls.
     *
     * @return all 21 established filter controls
     */
    private static Stream<ControlCase> filterControls() {
        return Stream.of(
                new ControlCase(
                        ShipFaction.Federation.toString(),
                        ship("Federation", ShipFaction.Federation),
                        true),
                new ControlCase(
                        ShipFaction.Klingon.toString(),
                        ship("Klingon", ShipFaction.Klingon),
                        false),
                new ControlCase(
                        ShipFaction.Romulan.toString(),
                        ship("Romulan", ShipFaction.Romulan),
                        true),
                new ControlCase(
                        ShipFaction.JemHadar.toString(),
                        ship("JemHadar", ShipFaction.JemHadar),
                        true),
                new ControlCase(
                        ShipFaction.Universal.toString(),
                        ship("Universal", ShipFaction.Universal),
                        true),
                new ControlCase(
                        LabelEngineering,
                        ship("Engineering", ShipFaction.Universal, Role.Eng, Tier.Tier6, Rarity.Epic),
                        true),
                new ControlCase(
                        LabelTactical,
                        ship("Tactical", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Epic),
                        true),
                new ControlCase(
                        LabelScience,
                        ship("Science", ShipFaction.Universal, Role.Sci, Tier.Tier6, Rarity.Epic),
                        true),
                new ControlCase(
                        Tier.SmallCraft.toString(),
                        ship("Small Craft", ShipFaction.Universal, Role.Smc, Tier.SmallCraft, Rarity.Epic),
                        true),
                new ControlCase(
                        Tier.Tier1.toString(),
                        ship("Tier 1", ShipFaction.Universal, Role.Tac, Tier.Tier1, Rarity.Epic),
                        true),
                new ControlCase(
                        Tier.Tier2.toString(),
                        ship("Tier 2", ShipFaction.Universal, Role.Tac, Tier.Tier2, Rarity.Epic),
                        true),
                new ControlCase(
                        Tier.Tier3.toString(),
                        ship("Tier 3", ShipFaction.Universal, Role.Tac, Tier.Tier3, Rarity.Epic),
                        true),
                new ControlCase(
                        Tier.Tier4.toString(),
                        ship("Tier 4", ShipFaction.Universal, Role.Tac, Tier.Tier4, Rarity.Epic),
                        true),
                new ControlCase(
                        Tier.Tier5.toString(),
                        ship("Tier 5", ShipFaction.Universal, Role.Tac, Tier.Tier5, Rarity.Epic),
                        true),
                new ControlCase(
                        Tier.Tier6.toString(),
                        ship("Tier 6", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Epic),
                        true),
                new ControlCase(
                        Rarity.Common.toString(),
                        ship("Common", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Common),
                        true),
                new ControlCase(
                        Rarity.Uncommon.toString(),
                        ship("Uncommon", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Uncommon),
                        true),
                new ControlCase(
                        Rarity.Rare.toString(),
                        ship("Rare", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Rare),
                        true),
                new ControlCase(
                        Rarity.VeryRare.toString(),
                        ship("Very Rare", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.VeryRare),
                        true),
                new ControlCase(
                        Rarity.UltraRare.toString(),
                        ship("Ultra Rare", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.UltraRare),
                        true),
                new ControlCase(
                        Rarity.Epic.toString(),
                        ship("Epic", ShipFaction.Universal, Role.Tac, Tier.Tier6, Rarity.Epic),
                        true));
    }

    /**
     * Creates one canonical Ship with fixed non-faction filter facts.
     *
     * @param name    canonical Ship name
     * @param faction faction filter value
     * @return deterministic test Ship
     */
    private static Ship ship(String name, ShipFaction faction) {
        return ship(name, faction, Role.Tac, Tier.Tier6, Rarity.Epic);
    }

    /**
     * Creates one canonical Ship with explicit filter-dimension facts.
     *
     * @param name    canonical Ship name
     * @param faction faction filter value
     * @param role    role filter value
     * @param tier    tier filter value
     * @param rarity  rarity filter value
     * @return deterministic test Ship
     */
    private static Ship ship(String name, ShipFaction faction, Role role, Tier tier, Rarity rarity) {
        return ship(name, faction, role, tier, rarity, StarshipTrait.none());
    }

    /**
     * Creates one canonical Ship with explicit filter-dimension facts and Starship Trait.
     *
     * @param name    canonical Ship name
     * @param faction faction filter value
     * @param role    role filter value
     * @param tier    tier filter value
     * @param rarity  rarity filter value
     * @param trait   canonical Starship Trait
     * @return deterministic test Ship
     */
    private static Ship ship(
            String name,
            ShipFaction faction,
            Role role,
            Tier tier,
            Rarity rarity,
            StarshipTrait trait) {
        return new Ship(
                faction,
                tier,
                rarity,
                role,
                name,
                10,
                20,
                30,
                SpecialAbility.none(),
                trait);
    }

    /**
     * Creates the requested number of exact RosterCard identities for one Ship.
     *
     * @param ship  canonical Ship carried by each card
     * @param count number of One-Time identities to create
     * @return immutable cards in their Roster input order
     */
    private static List<RosterCard> rosterCards(Ship ship, int count) {
        Admiral admiral = new Admiral(GameData.builder().ships(List.of(ship)).build());
        admiral.adjustOneTimeShipQuantity(ship, count);
        return admiral.getRoster().getOneTimeCards();
    }

    /**
     * Reads visible canonical names from the presentation's Swing list model.
     *
     * @param root named Ship Filter presentation
     * @return visible names in presentation order
     */
    private static List<String> visibleNames(Container root) {
        JList<?> list = child(root, JList.class);
        return IntStream.range(0, list.getModel().getSize())
                .mapToObj(index -> ((Ship) list.getModel().getElementAt(index)).getName())
                .toList();
    }

    /**
     * Returns the Ship list exposed by the named reusable-Ship presentation.
     *
     * @param root reusable-Ship view
     * @return typed observable Ship list
     */
    @SuppressWarnings("unchecked")
    private static JList<Ship> shipList(Container root) {
        return (JList<Ship>) (JList<?>) child(root, JList.class);
    }

    /**
     * Creates a listener that counts every list-data event in one shared slot.
     *
     * @param events one-element event counter
     * @return listener counting every event kind
     */
    private static ListDataListener countEvents(int[] events) {
        return new ListDataListener() {
            @Override
            public void intervalAdded(ListDataEvent event) {
                events[0]++;
            }

            @Override
            public void intervalRemoved(ListDataEvent event) {
                events[0]++;
            }

            @Override
            public void contentsChanged(ListDataEvent event) {
                events[0]++;
            }
        };
    }

    /**
     * Creates a listener that snapshots the selection visible to observers at
     * each completed projection event.
     *
     * @param view               named Ship Filter presentation
     * @param observedSelections destination for event-time selection snapshots
     * @return listener recording every event kind
     */
    private static ListDataListener observeSelections(
            ShipFilterView<Ship, ShipSortOrder> view,
            List<List<Ship>> observedSelections) {
        return new ListDataListener() {
            @Override
            public void intervalAdded(ListDataEvent event) {
                observedSelections.add(view.selectedEntries());
            }

            @Override
            public void intervalRemoved(ListDataEvent event) {
                observedSelections.add(view.selectedEntries());
            }

            @Override
            public void contentsChanged(ListDataEvent event) {
                observedSelections.add(view.selectedEntries());
            }
        };
    }

    /**
     * Finds one visible filter control by its established label.
     *
     * @param root presentation subtree
     * @param text exact checkbox label
     * @return matching filter control
     * @throws NoSuchElementException if the control is absent
     */
    private static JCheckBox checkBox(Container root, String text) {
        for (Component component : root.getComponents()) {
            if (component instanceof JCheckBox checkBox && text.equals(checkBox.getText())) {
                return checkBox;
            }
            if (component instanceof Container container) {
                try {
                    return checkBox(container, text);
                } catch (NoSuchElementException ignored) {
                    // Continue through sibling containers until the requested control is found.
                }
            }
        }
        throw new NoSuchElementException(text);
    }

    /**
     * Reports whether a component subtree contains one exact visible label.
     *
     * @param root         component subtree
     * @param expectedText exact label text
     * @return whether a matching label is present
     */
    private static boolean hasLabel(Component root, String expectedText) {
        if (root instanceof javax.swing.JLabel label && expectedText.equals(label.getText())) {
            return true;
        }
        if (root instanceof Container container) {
            for (Component component : container.getComponents()) {
                if (hasLabel(component, expectedText)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Finds whether a rendered card or details panel uses the exact live artwork handle. */
    private static boolean hasIcon(Component root, Icon expected) {
        if (root instanceof JLabel label && label.getIcon() == expected) {
            return true;
        }
        if (root instanceof Container container) {
            for (Component component : container.getComponents()) {
                if (hasIcon(component, expected)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Finds the first descendant of one component type.
     *
     * @param root          component subtree
     * @param componentType requested component type
     * @param <T>           component type
     * @return first matching descendant
     * @throws NoSuchElementException if no descendant matches
     */
    private static <T extends Component> T child(Container root, Class<T> componentType) {
        for (Component component : root.getComponents()) {
            if (componentType.isInstance(component)) {
                return componentType.cast(component);
            }
            if (component instanceof Container container) {
                try {
                    return child(container, componentType);
                } catch (NoSuchElementException ignored) {
                    // Continue through sibling containers until the requested child is found.
                }
            }
        }
        throw new NoSuchElementException(componentType.getName());
    }

    /**
     * Verifies reusable Ship selection installs the complete Admiral profile
     * before candidates become visible and uses canonical presentation order.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void reusableSelectionUsesAdmiralProfileInCanonicalOrder() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Ship federation = ship("Federation", ShipFaction.Federation);
            Ship klingon = ship("Klingon", ShipFaction.Klingon);
            Ship romulan = ship("Romulan", ShipFaction.Romulan);
            Ship jemHadar = ship("JemHadar", ShipFaction.JemHadar);
            Ship universal = ship("Universal", ShipFaction.Universal);
            Ship historical = ship("Historical", ShipFaction.None);

            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(
                    List.of(universal, klingon, romulan, historical, jemHadar, federation))
                    .reusableShipSelection(
                            PlayerFaction.RomulanFed,
                            List.of(universal, klingon, romulan, historical, jemHadar, federation));

            assertEquals(
                    List.of("Federation", "Historical", "JemHadar", "Romulan", "Universal"),
                    visibleNames(view));
        });
    }

    /**
     * Verifies One-Time Ship selection exposes only the final combined Admiral
     * faction and Tier 6 profile, with canonical types deduplicated in visible
     * order before callers can observe the presentation.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void oneTimeSelectionInstallsCompleteProfileBeforePublishingCandidates() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Ship firstDuplicate = ship("Duplicate", ShipFaction.Federation);
            Ship secondDuplicate = ship("Duplicate", ShipFaction.Federation);
            Ship historicalTier = ship(
                    "Historical Tier",
                    ShipFaction.Universal,
                    Role.Tac,
                    Tier.None,
                    Rarity.Epic);
            Ship wrongFaction = ship("Klingon", ShipFaction.Klingon);
            Ship wrongTier = ship(
                    "Tier Five",
                    ShipFaction.Universal,
                    Role.Tac,
                    Tier.Tier5,
                    Rarity.Epic);
            Ship allowed = ship("Zulu", ShipFaction.Universal);

            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(
                    List.of(allowed, wrongTier, secondDuplicate, wrongFaction, historicalTier))
                    .oneTimeShipSelection(
                            PlayerFaction.RomulanFed,
                            List.of(allowed, wrongTier, secondDuplicate, wrongFaction, historicalTier, firstDuplicate));

            assertAll(
                    () -> assertEquals(
                            List.of("Historical Tier", "Duplicate", "Zulu"),
                            visibleNames(view)),
                    () -> assertTrue(checkBox(view, ShipFaction.Federation.toString()).isSelected()),
                    () -> assertFalse(checkBox(view, ShipFaction.Klingon.toString()).isSelected()),
                    () -> assertTrue(checkBox(view, ShipFaction.Romulan.toString()).isSelected()),
                    () -> assertFalse(checkBox(view, Tier.SmallCraft.toString()).isSelected()),
                    () -> assertFalse(checkBox(view, Tier.Tier5.toString()).isSelected()),
                    () -> assertTrue(checkBox(view, Tier.Tier6.toString()).isSelected()),
                    () -> assertEquals(2, view.getComponentCount()),
                    () -> assertInstanceOf(ShipDetailsPanel.class, child(view, ShipDetailsPanel.class)));
        });
    }

    /**
     * Verifies RosterCard selection uses canonical Ship facts while retaining
     * every exact equal-Ship identity in stable input order and omitting the Ship
     * details column.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void rosterCardSelectionRetainsStableExactIdentitiesInListOnlyPresentation() throws Exception {
        Ship repeated = ship("Repeated", ShipFaction.Federation);
        Ship zulu = ship("Zulu", ShipFaction.Federation);
        List<RosterCard> equalCards = rosterCards(repeated, 3);
        RosterCard zuluCard = rosterCards(zulu, 1).getFirst();
        List<RosterCard> input = List.of(
                zuluCard,
                equalCards.get(2),
                equalCards.getFirst(),
                equalCards.get(1));

        SwingUtilities.invokeAndWait(() -> {
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(input)
                    .rosterCardSelection(input);
            JList<?> list = child(view, JList.class);

            assertAll(
                    () -> assertInstanceOf(BorderLayout.class, view.getLayout()),
                    () -> assertEquals(1, view.getComponentCount()),
                    () -> assertThrows(
                            NoSuchElementException.class,
                            () -> child(view, ShipDetailsPanel.class)),
                    () -> assertEquals(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION, list.getSelectionMode()),
                    () -> assertSame(equalCards.get(2), list.getModel().getElementAt(0)),
                    () -> assertSame(equalCards.getFirst(), list.getModel().getElementAt(1)),
                    () -> assertSame(equalCards.get(1), list.getModel().getElementAt(2)),
                    () -> assertSame(zuluCard, list.getModel().getElementAt(3)));
        });
    }

    /**
     * Verifies RosterCard replacement follows the exact retained card when its
     * visible index changes, never transfers selection to the new occupant of the
     * old index, and clears the identity when filtering hides it.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void rosterCardSelectionRetainsAndClearsSelectionByExactIdentity() throws Exception {
        RosterCard alpha = rosterCards(ship("Alpha", ShipFaction.Universal), 1).getFirst();
        RosterCard retained = rosterCards(ship("Beta", ShipFaction.Federation), 1).getFirst();
        RosterCard replacementAtSelectedIndex = rosterCards(
                ship("Gamma", ShipFaction.Universal),
                1).getFirst();

        SwingUtilities.invokeAndWait(() -> {
            ShipFilterView<RosterCard, ShipSortOrder> view = viewsFor(
                    List.of(retained, alpha, replacementAtSelectedIndex))
                    .rosterCardSelection(List.of(retained, alpha));
            JList<?> list = child(view, JList.class);
            list.setSelectedIndex(1);

            view.present(List.of(replacementAtSelectedIndex, retained));

            assertEquals(1, view.selectedEntries().size());
            assertSame(retained, view.selectedEntries().getFirst());
            assertEquals(0, list.getSelectedIndex());

            checkBox(view, ShipFaction.Federation.toString()).doClick();

            assertEquals(List.of(), view.selectedEntries());
            assertEquals(1, list.getModel().getSize());
            assertSame(replacementAtSelectedIndex, list.getModel().getElementAt(0));
        });
    }

    /**
     * Verifies every established control publishes exactly one completed
     * projection when it changes one dimension of the immutable Ship Filter.
     *
     * @param controlCase control and canonical Ship fact exercised by the case
     * @throws Exception if event-thread dispatch fails
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("filterControls")
    void eachControlPublishesOneFinalProjection(ControlCase controlCase) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(List.of(controlCase.candidate()))
                    .reusableShipSelection(PlayerFaction.RomulanFed, List.of(controlCase.candidate()));
            JCheckBox control = checkBox(view, controlCase.label());
            JList<Ship> list = shipList(view);
            List<List<String>> observedProjections = new ArrayList<List<String>>();
            list.getModel().addListDataListener(new ListDataListener() {
                @Override
                public void intervalAdded(ListDataEvent event) {
                    observedProjections.add(visibleNames(view));
                }

                @Override
                public void intervalRemoved(ListDataEvent event) {
                    observedProjections.add(visibleNames(view));
                }

                @Override
                public void contentsChanged(ListDataEvent event) {
                    observedProjections.add(visibleNames(view));
                }
            });

            assertEquals(controlCase.initiallyVisible(), control.isSelected());
            assertEquals(
                    controlCase.initiallyVisible() ? List.of(controlCase.candidate().getName()) : List.of(),
                    visibleNames(view));

            control.doClick();

            List<String> expected = controlCase.initiallyVisible()
                    ? List.of()
                    : List.of(controlCase.candidate().getName());
            assertEquals(List.of(expected), observedProjections);
            assertEquals(expected, visibleNames(view));
        });
    }

    /**
     * Verifies entry replacement retains the current filter and exact selected
     * identities while rejecting raw-index selection transfer.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void replacementRetainsFilterAndSelectionByExactIdentity() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Ship alpha = ship("Alpha", ShipFaction.Universal);
            Ship retained = ship("Beta", ShipFaction.Universal);
            Ship hidden = ship("Federation", ShipFaction.Federation);
            Ship replacementAtSelectedIndex = ship("Zulu", ShipFaction.Universal);
            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(
                    List.of(retained, alpha, hidden, replacementAtSelectedIndex))
                    .reusableShipSelection(PlayerFaction.RomulanFed, List.of(retained, alpha));
            JList<?> list = child(view, JList.class);
            list.setSelectedIndex(1);
            checkBox(view, ShipFaction.Federation.toString()).doClick();
            int[] events = new int[1];
            list.getModel().addListDataListener(countEvents(events));
            List<List<Ship>> observedSelections = new ArrayList<List<Ship>>();
            list.getModel().addListDataListener(observeSelections(view, observedSelections));

            view.present(List.of(replacementAtSelectedIndex, retained, hidden));

            assertEquals(1, events[0]);
            assertEquals(1, observedSelections.size());
            assertEquals(1, observedSelections.getFirst().size());
            assertSame(retained, observedSelections.getFirst().getFirst());
            assertEquals(List.of("Beta", "Zulu"), visibleNames(view));
            assertEquals(1, view.selectedEntries().size());
            assertSame(retained, view.selectedEntries().getFirst());
            assertEquals(0, list.getSelectedIndex());

            view.present(List.of(replacementAtSelectedIndex, hidden));

            assertEquals(2, events[0]);
            assertEquals(List.of(), observedSelections.get(1));
            assertEquals(List.of("Zulu"), visibleNames(view));
            assertEquals(List.of(), view.selectedEntries());

            view.present(List.of(hidden));

            assertEquals(3, events[0]);
            assertEquals(List.of(), observedSelections.get(2));
            assertEquals(List.of(), visibleNames(view));
        });
    }

    /**
     * Verifies reusable selection retains the established two-column artwork and
     * details presentation while returning an immutable visible-order selection.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void selectionRetainsLayoutArtworkDetailsAndImmutableVisibleOrder() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Ship alpha = ship("Alpha", ShipFaction.Universal);
            Ship beta = ship("Beta", ShipFaction.Universal);
            Ship gamma = ship("Gamma", ShipFaction.Universal);
            AtomicInteger acquisitionRequests = new AtomicInteger();
            ShipArtwork artwork = ShipArtworkTestFixture.scripted(directory, List.of(alpha, beta, gamma),
                    (name, completed) -> {
                        acquisitionRequests.incrementAndGet();
                        completed.accept(null);
                    });
            openedArtwork.add(artwork);
            ShipFilterView<Ship, ShipSortOrder> view = new ShipFilterViews(artwork)
                    .reusableShipSelection(PlayerFaction.Federation, List.of(gamma, alpha, beta));
            JList<Ship> list = shipList(view);
            ShipDetailsPanel details = child(view, ShipDetailsPanel.class);

            assertInstanceOf(GridBagLayout.class, view.getLayout());
            assertEquals(2, view.getComponentCount());
            assertInstanceOf(JScrollPane.class, child(view, JScrollPane.class));
            assertInstanceOf(ShipDetailsPanel.class, details);
            assertEquals(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION, list.getSelectionMode());

            Component rendered = list.getCellRenderer().getListCellRendererComponent(list, alpha, 0, false, false);
            assertTrue(hasIcon(rendered, artwork.forShip(alpha, ShipArtwork.Presentation.GENERIC)));

            list.setSelectedIndex(1);
            assertSame(beta, list.getSelectedValue());
            assertTrue(hasLabel(details, "Beta"));
            assertTrue(hasIcon(details, artwork.forShip(beta, ShipArtwork.Presentation.GENERIC)));
            assertEquals(0, acquisitionRequests.get(), "GameData cards and details stay offline");
            list.setSelectedIndices(new int[]{2, 0});

            assertEquals(List.of(alpha, gamma), view.selectedEntries());
            assertThrows(UnsupportedOperationException.class, () -> view.selectedEntries().add(beta));

            checkBox(view, ShipFaction.Universal.toString()).doClick();

            assertEquals(List.of(), view.selectedEntries());
            assertFalse(hasLabel(details, "Alpha"));
            assertFalse(hasLabel(details, "Beta"));
            assertFalse(hasLabel(details, "Gamma"));
            assertEquals(0, acquisitionRequests.get());
        });
    }

    /**
     * Verifies Swing view construction and every public mutation fail near their
     * cause when invoked outside the event-dispatch thread.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void constructionAndMutationRequireTheEventDispatchThread() throws Exception {
        Ship candidate = ship("Candidate", ShipFaction.Universal);
        ShipFilterViews views = viewsFor(List.of(candidate));

        assertThrows(
                IllegalStateException.class,
                () -> views.reusableShipSelection(PlayerFaction.Federation, List.of(candidate)));

        AtomicReference<ShipFilterView<Ship, ShipSortOrder>> reference = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> reference.set(
                views.reusableShipSelection(PlayerFaction.Federation, List.of(candidate))));

        ShipFilterView<Ship, ShipSortOrder> view = reference.get();
        assertThrows(IllegalStateException.class, () -> view.present(List.of(candidate)));
        assertThrows(IllegalStateException.class, () -> view.orderBy(ShipSortOrder.Default));
        assertThrows(IllegalStateException.class, () -> view.onActivation(ignored -> fail("Off-EDT activation")));
        assertThrows(IllegalStateException.class, () -> view.actOnSelection(ignored -> fail("Off-EDT selection")));

        assertThrows(IllegalStateException.class, () -> views.reusableRoster(List.of()));
        assertThrows(IllegalStateException.class, () -> views.oneTimeRoster(List.of()));
        assertThrows(IllegalStateException.class, () -> views.rosterStarshipTraits(List.of()));
    }

    /**
     * Verifies invalid replacements and ordering are transactional: prior
     * projection, exact selection, details, and publication count remain intact.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void invalidUpdatesLeavePriorProjectionAndSelectionIntact() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Ship alpha = ship("Alpha", ShipFaction.Universal);
            Ship beta = ship("Beta", ShipFaction.Universal);
            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(List.of(alpha, beta))
                    .reusableShipSelection(PlayerFaction.Federation, List.of(alpha, beta));
            JList<Ship> list = shipList(view);
            ShipDetailsPanel details = child(view, ShipDetailsPanel.class);
            list.setSelectedIndex(1);
            int[] events = new int[1];
            list.getModel().addListDataListener(countEvents(events));

            assertThrows(NullPointerException.class, () -> view.present(null));
            assertThrows(NullPointerException.class, () -> view.present(java.util.Arrays.asList(alpha, null)));
            assertThrows(NullPointerException.class, () -> view.orderBy(null));

            assertEquals(0, events[0]);
            assertEquals(List.of("Alpha", "Beta"), visibleNames(view));
            assertEquals(1, view.selectedEntries().size());
            assertSame(beta, view.selectedEntries().getFirst());
            assertTrue(hasLabel(details, "Beta"));
        });
    }

    /**
     * Verifies the named reusable dialog path translates every modal outcome and
     * never exposes a mutable selected-entry list.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void reusableDialogReturnsImmutableVisibleOrderOnlyForAcceptance() throws Exception {
        Ship alpha = ship("Alpha", ShipFaction.Universal);
        Ship beta = ship("Beta", ShipFaction.Universal);
        Ship gamma = ship("Gamma", ShipFaction.Universal);
        List<Ship> candidates = List.of(gamma, alpha, beta);

        assertDialogContract(
                candidates,
                "Choose Ships",
                (views, entries, title) -> views.chooseReusableShips(
                        null,
                        PlayerFaction.Federation,
                        entries,
                        title),
                List.of(alpha, gamma),
                beta);
    }

    /**
     * Verifies the named One-Time dialog returns immutable visible-order Ships
     * only after explicit non-empty acceptance.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void oneTimeDialogReturnsImmutableVisibleOrderOnlyForAcceptance() throws Exception {
        Ship alpha = ship("Alpha", ShipFaction.Universal);
        Ship beta = ship("Beta", ShipFaction.Universal);
        Ship gamma = ship("Gamma", ShipFaction.Universal);
        List<Ship> candidates = List.of(gamma, alpha, beta);

        assertDialogContract(
                candidates,
                "Choose One-Time Ships",
                (views, entries, title) -> views.chooseOneTimeShips(
                        null,
                        PlayerFaction.Federation,
                        entries,
                        title),
                List.of(alpha, gamma),
                beta);
    }

    /**
     * Verifies the named RosterCard dialog returns immutable exact identities in
     * visible order only after explicit non-empty acceptance.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void rosterCardDialogReturnsImmutableExactIdentitiesOnlyForAcceptance() throws Exception {
        RosterCard alpha = rosterCards(ship("Alpha", ShipFaction.Federation), 1).getFirst();
        RosterCard beta = rosterCards(ship("Beta", ShipFaction.Federation), 1).getFirst();
        RosterCard gamma = rosterCards(ship("Gamma", ShipFaction.Federation), 1).getFirst();
        List<RosterCard> candidates = List.of(gamma, alpha, beta);

        assertDialogContract(
                candidates,
                "Choose Roster Cards",
                (views, entries, title) -> views.chooseRosterCards(null, entries, title),
                List.of(alpha, gamma),
                beta);
    }

    /**
     * Verifies complete filter and entry updates still publish one final-state
     * event when both the prior and resulting projections are empty.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void emptyProjectionStillPublishesOneEventPerCompleteUpdate() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ShipFilterView<Ship, ShipSortOrder> view = viewsFor(List.of())
                    .reusableShipSelection(PlayerFaction.Federation, List.of());
            JList<?> list = child(view, JList.class);
            int[] events = new int[1];
            list.getModel().addListDataListener(countEvents(events));

            checkBox(view, ShipFaction.Federation.toString()).doClick();
            view.present(List.of());

            assertEquals(2, events[0]);
            assertEquals(List.of(), visibleNames(view));
        });
    }

    /**
     * Invokes one typed named selection path against a deterministic
     * {@link ShipFilterViews} instance.
     *
     * @param <E> selected entry type
     */
    @FunctionalInterface
    private interface DialogSelection<E> {

        /**
         * Opens the configured path through the supplied modal adapter.
         *
         * @param views      named Ship Filter paths
         * @param candidates exact candidate entries
         * @param title      action-specific dialog title
         * @return selected entries according to the deterministic modal outcome
         */
        List<E> choose(ShipFilterViews views, List<E> candidates, String title);
    }

    /**
     * One control label, its representative Ship, and initial Admiral-profile
     * visibility.
     *
     * @param label            established visible control label
     * @param candidate        Ship governed by that control
     * @param initiallyVisible whether the complete initial profile permits it
     */
    private record ControlCase(String label, Ship candidate, boolean initiallyVisible) {

        @Override
        public String toString() {
            return label;
        }
    }
}
