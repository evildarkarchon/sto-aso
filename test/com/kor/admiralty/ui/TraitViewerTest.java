/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipImpl;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.*;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.artwork.ShipArtworkTestFixture;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies that the standalone Trait Viewer defers all UI and data access
 * until its entry point runs.
 */
class TraitViewerTest {
    @TempDir
    Path tempDir;

    /**
     * Creates canonical Ship facts with optional Starship Trait content.
     *
     * @param name  canonical Ship name
     * @param tier  canonical tier used by presentation ordering
     * @param trait canonical Starship Trait, or {@link StarshipTrait#none()} when none is unlocked
     * @return canonical test Ship
     */
    private static Ship ship(String name, Tier tier, StarshipTrait trait) {
        return new ShipImpl(
                ShipFaction.Federation,
                tier,
                Rarity.Epic,
                Role.Tac,
                name,
                10,
                20,
                30,
                SpecialAbility.none(),
                trait);
    }

    /**
     * Verifies loading the entry-point class does not construct a frame or read
     * unbootstrapped application state.
     */
    @Test
    void classInitializationDoesNotRequireApplicationBootstrap() {
        assertDoesNotThrow(() -> Class.forName(
                "com.kor.admiralty.ui.TraitViewer",
                true,
                TraitViewerTest.class.getClassLoader()));
    }

    /**
     * Verifies TraitViewer drops Runnable and retains its narrow domain
     * constructor rather than accepting AppSession directly.
     */
    @Test
    void dropsRunnableAndRetainsNarrowDomainConstructor() {
        Constructor<?>[] constructors = TraitViewer.class.getDeclaredConstructors();

        assertAll(
                () -> assertFalse(Runnable.class.isAssignableFrom(TraitViewer.class),
                        "TraitViewer must not implement Runnable"),
                () -> assertThrows(NoSuchMethodException.class,
                        () -> TraitViewer.class.getDeclaredMethod("run"),
                        "TraitViewer must not declare Runnable.run()"),
                () -> assertEquals(1, constructors.length,
                        "TraitViewer must expose only its narrow domain constructor"),
                () -> assertArrayEquals(
                        new Class<?>[]{Collection.class, ShipArtwork.class},
                        constructors[0].getParameterTypes()));
    }

    /**
     * Verifies TraitViewer delegates standalone startup to read-only DesktopLaunch
     * without configuring Look-and-Feel in its constructor or referencing legacy
     * App launch helpers.
     *
     * @throws Exception if the production source cannot be read
     */
    @Test
    void standaloneLaunchUsesReadOnlyDesktopLaunchWithoutConstructorLookAndFeel() throws Exception {
        String source = Files.readString(Path.of("src", "com", "kor", "admiralty", "ui", "TraitViewer.java"));

        assertAll(
                () -> assertTrue(source.contains("DesktopLaunch.launchReadOnly("),
                        "TraitViewer must launch through DesktopLaunch in read-only mode"),
                () -> assertFalse(source.contains("setLookAndFeel"),
                        "TraitViewer must not call Swing.setLookAndFeel() in its constructor"),
                () -> assertFalse(source.contains("com.kor.admiralty.App;"),
                        "TraitViewer must not import App"),
                () -> assertFalse(source.contains("StandaloneArtworkCloseListener"),
                        "TraitViewer must not attach StandaloneArtworkCloseListener"),
                () -> assertFalse(source.contains("SwingWorkerExecutor"),
                        "TraitViewer must not reference SwingWorkerExecutor"));
    }

    /**
     * Verifies the standalone GameData Starship Trait presentation remains
     * vertically ordered, non-horizontally-scrolling, trait-only, and rendered
     * with generic rather than owned Roster artwork.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void gameDataTraitPresentationRetainsOrderingScrollingAndArtwork() throws Exception {
        Ship tierSix = ship("Tier Six Trait", Tier.Tier6, new StarshipTrait("Tier Six", "", "Tier Six description"));
        Ship tierOne = ship("Tier One Trait", Tier.Tier1, new StarshipTrait("Tier One", "", "Tier One description"));
        Ship noTrait = ship("No Trait", Tier.Tier3, StarshipTrait.none());
        AtomicInteger acquisitions = new AtomicInteger();
        try (ShipArtwork artwork = ShipArtworkTestFixture.scripted(
                tempDir.resolve("trait-presentation"), List.of(tierSix, noTrait, tierOne),
                (name, completed) -> {
                    acquisitions.incrementAndGet();
                    completed.accept(null);
                })) {
            SwingUtilities.invokeAndWait(() -> {
                ShipFilterView<Ship, ShipSortOrder> presentation = TraitViewer.presentation(
                        List.of(tierSix, noTrait, tierOne), artwork);

                JList<?> list = child(presentation, JList.class);
                JScrollPane scrollPane = child(presentation, JScrollPane.class);
                assertEquals(2, list.getModel().getSize());
                assertSame(tierOne, list.getModel().getElementAt(0));
                assertSame(tierSix, list.getModel().getElementAt(1));
                assertEquals(JList.VERTICAL, list.getLayoutOrientation());
                assertEquals(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER,
                        scrollPane.getHorizontalScrollBarPolicy());
                assertSame(list, scrollPane.getViewport().getView());
                assertTrue(list.getScrollableTracksViewportWidth());

                Component rendered = renderFirstEntry(list);
                JLabel icon = child((Container) rendered, JLabel.class);
                assertNotNull(icon);
                assertSame(artwork.forShip(tierOne, ShipArtwork.Presentation.GENERIC), icon.getIcon());
                assertEquals(0, acquisitions.get());
            });
        }
    }

    /**
     * Verifies replacement keeps the trait-only policy and stable canonical
     * ordering, including exact identities for comparator-equal Ships.
     *
     * @throws Exception if event-thread dispatch fails
     */
    @Test
    void replacementRetainsOnlyTraitsInStableCanonicalOrder() throws Exception {
        Ship alpha = ship("Alpha", Tier.Tier6, StarshipTrait.named("First Trait"));
        Ship equalAlpha = ship("Alpha", Tier.Tier6, StarshipTrait.named("Second Trait"));
        Ship zulu = ship("Zulu", Tier.Tier6, StarshipTrait.named("Last Trait"));
        Ship noTrait = ship("No Trait", Tier.Tier1, StarshipTrait.none());

        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("trait-replacement"), List.of(zulu, noTrait, alpha))) {
            SwingUtilities.invokeAndWait(() -> {
                ShipFilterView<Ship, ShipSortOrder> presentation = TraitViewer.presentation(List.of(), artwork);
                // GameData keys Ships by name, so this filter-only case never renders the distinct equal-name Ship.
                presentation.present(List.of(zulu, equalAlpha, noTrait, alpha));

                JList<?> list = child(presentation, JList.class);
                assertEquals(3, list.getModel().getSize());
                assertSame(equalAlpha, list.getModel().getElementAt(0));
                assertSame(alpha, list.getModel().getElementAt(1));
                assertSame(zulu, list.getModel().getElementAt(2));

                presentation.present(List.of(noTrait));
                assertEquals(0, list.getModel().getSize());
            });
        }
    }

    /**
     * Verifies callers cannot construct the standalone content outside Swing's
     * event-dispatch thread.
     */
    @Test
    void presentationRequiresEventDispatchThread() {
        try (ShipArtwork artwork = ShipArtworkTestFixture.offline(
                tempDir.resolve("trait-off-thread"), List.of())) {
            assertThrows(IllegalStateException.class, () -> TraitViewer.presentation(List.of(), artwork));
        }
    }

    /**
     * Renders a visible entry through Swing's public renderer contract.
     *
     * @param list displayed entries
     * @param <E> entry type captured from the list
     * @return configured renderer component
     */
    private static <E> Component renderFirstEntry(JList<E> list) {
        return list.getCellRenderer().getListCellRendererComponent(
                list, list.getModel().getElementAt(0), 0, false, false);
    }

    /**
     * Finds a displayed Swing component without depending on private view state.
     *
     * @param root presentation subtree
     * @param type displayed component type
     * @param <T> component type
     * @return first matching component, or null when absent
     */
    private static <T extends Component> T child(Container root, Class<T> type) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof Container container) {
                T found = child(container, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
