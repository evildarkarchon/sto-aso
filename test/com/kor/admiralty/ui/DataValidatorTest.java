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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.ShipImpl;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Specifies constructor-injected GameData validation and read-only launch
 * wiring for {@link DataValidator} without requiring {@code App} bootstrap.
 */
class DataValidatorTest {

    @TempDir
    Path tempDir;

    /**
     * Creates a canonical Ship for exercising DataValidator rules.
     */
    private static Ship ship(String name, Tier tier, Rarity rarity, StarshipTrait trait) {
        return new ShipImpl(
                ShipFaction.Federation,
                tier,
                rarity,
                Role.Tac,
                name,
                10,
                20,
                30,
                SpecialAbility.none(),
                trait);
    }

    /**
     * Verifies loading DataValidator does not read unbootstrapped App state.
     */
    @Test
    void classInitializationDoesNotRequireApplicationBootstrap() {
        assertDoesNotThrow(() -> Class.forName(
                "com.kor.admiralty.ui.DataValidator",
                true,
                DataValidatorTest.class.getClassLoader()));
    }

    /**
     * Verifies DataValidator injects GameData through its sole constructor and
     * rejects null GameData before native frame initialization.
     */
    @Test
    void constructorInjectsGameDataAndRejectsNull() {
        Constructor<?>[] constructors = DataValidator.class.getDeclaredConstructors();

        assertAll(
                () -> assertEquals(1, constructors.length,
                        "DataValidator must expose only its GameData constructor"),
                () -> assertArrayEquals(
                        new Class<?>[]{GameData.class},
                        constructors[0].getParameterTypes()),
                () -> assertThrows(NullPointerException.class, () -> new DataValidator(null)));
    }

    /**
     * Verifies DataValidator delegates standalone launch to read-only
     * DesktopLaunch and removes all references to App and AdmiraltyConsole.
     *
     * @throws Exception if the production source cannot be read
     */
    @Test
    void standaloneLaunchUsesReadOnlyDesktopLaunchWithoutAppReferences() throws Exception {
        String source = Files.readString(Path.of("src", "com", "kor", "admiralty", "ui", "DataValidator.java"));

        assertAll(
                () -> assertTrue(source.contains("DesktopLaunch.launchReadOnly("),
                        "DataValidator must launch through DesktopLaunch in read-only mode"),
                () -> assertFalse(source.contains("com.kor.admiralty.App;"),
                        "DataValidator must not import App"),
                () -> assertFalse(source.contains("App.gameData()"),
                        "DataValidator must not read App.gameData()"),
                () -> assertFalse(source.contains("AdmiraltyConsole"),
                        "DataValidator must not reference AdmiraltyConsole"));
    }

    /**
     * Verifies missing-trait validation runs against injected GameData without
     * App bootstrap and preserves its T6 non-Epic non-Fleet filtering rules.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void missingTraitsValidationUsesInjectedGameDataAndPreservesRules() throws Exception {
        Ship missingTrait = ship("Arbiter Battlecruiser", Tier.Tier6, Rarity.UltraRare, StarshipTrait.none());
        Ship hasTrait = ship(
                "Gagarin Miracle Worker",
                Tier.Tier6,
                Rarity.UltraRare,
                StarshipTrait.named("Entwined Tactical Matrices"));
        Ship epicNoTrait = ship("Epic Event Ship", Tier.Tier6, Rarity.Epic, StarshipTrait.none());
        Ship fleetNoTrait = ship("Fleet Arbiter Battlecruiser", Tier.Tier6, Rarity.UltraRare, StarshipTrait.none());
        Ship tierFiveNoTrait = ship("Avenger Battlecruiser", Tier.Tier5, Rarity.UltraRare, StarshipTrait.none());
        GameData gameData = GameData.builder()
                .ships(List.of(missingTrait, hasTrait, epicNoTrait, fleetNoTrait, tierFiveNoTrait))
                .traits(List.of(new StarshipTrait(
                        "Entwined Tactical Matrices",
                        "",
                        "Torpedo Spread grants FAW and CSV")))
                .build();

        String traitsHtml = runAndReadTabHtml(gameData, tempDir, "Missing Traits");

        assertEquals(
                "<html><p>Ship with no trait: " + missingTrait.getDisplayName() + "</p></html>",
                traitsHtml);
    }

    /**
     * Verifies missing-trait validation reports success when all eligible T6
     * ships have traits.
     *
     * @throws Exception if EDT dispatch fails
     */
    @Test
    void missingTraitsValidationReportsSuccessWhenNoneMissing() throws Exception {
        Ship hasTrait = ship(
                "Gagarin Miracle Worker",
                Tier.Tier6,
                Rarity.UltraRare,
                StarshipTrait.named("Entwined Tactical Matrices"));
        Ship epicNoTrait = ship("Epic Event Ship", Tier.Tier6, Rarity.Epic, StarshipTrait.none());
        Ship fleetNoTrait = ship("Fleet Gagarin", Tier.Tier6, Rarity.UltraRare, StarshipTrait.none());
        GameData gameData = GameData.builder()
                .ships(List.of(hasTrait, epicNoTrait, fleetNoTrait))
                .traits(List.of(new StarshipTrait(
                        "Entwined Tactical Matrices",
                        "",
                        "Torpedo Spread grants FAW and CSV")))
                .build();

        String traitsHtml = runAndReadTabHtml(gameData, tempDir, "Missing Traits");

        assertEquals("<html><p>All T6 ships have traits.</p></html>", traitsHtml);
    }

    /**
     * Verifies ship-icon validation reports missing icons and unaccounted PNG
     * files while ignoring non-PNG files.
     *
     * @throws Exception if fixture setup or EDT dispatch fails
     */
    @Test
    void missingShipIconsValidationReportsMissingAndUnaccountedPngs() throws Exception {
        Ship present = ship("Present Ship", Tier.Tier6, Rarity.Epic, StarshipTrait.none());
        Ship missing = ship("Missing Ship", Tier.Tier6, Rarity.Epic, StarshipTrait.none());
        GameData gameData = GameData.builder().ships(List.of(present, missing)).build();
        Path iconsDir = Files.createDirectory(tempDir.resolve("icons"));
        Files.writeString(iconsDir.resolve(present.getIconName()), "png");
        Files.writeString(iconsDir.resolve("extra_ship.png"), "png");
        Files.writeString(iconsDir.resolve("notes.txt"), "ignored");

        String iconsHtml = runAndReadTabHtml(gameData, iconsDir, "Missing Ship Icons");

        assertAll(
                () -> assertTrue(iconsHtml.contains(String.format("  1: %s\t%s", missing.getName(), missing.getIconName())),
                        "Expected missing ship icon entry in: " + iconsHtml),
                () -> assertFalse(iconsHtml.contains(present.getName()),
                        "Ship with existing icon must not be reported as missing: " + iconsHtml),
                () -> assertTrue(iconsHtml.contains("<p>extra_ship.png</p>"),
                        "Unaccounted PNG must be reported in: " + iconsHtml),
                () -> assertFalse(iconsHtml.contains("notes.txt"),
                        "Non-PNG files must be ignored: " + iconsHtml));
    }

    /**
     * Verifies ship-icon validation reports success when all icons match and
     * preserves legacy error logging when the icon folder does not exist.
     *
     * @throws Exception if fixture setup or EDT dispatch fails
     */
    @Test
    void missingShipIconsValidationReportsAllMatchedAndLogsMissingFolderError() throws Exception {
        Ship present = ship("Present Ship", Tier.Tier6, Rarity.Epic, StarshipTrait.none());
        GameData gameData = GameData.builder().ships(List.of(present)).build();
        Path iconsDir = Files.createDirectory(tempDir.resolve("matched-icons"));
        Files.writeString(iconsDir.resolve(present.getIconName()), "png");

        String matchedHtml = runAndReadTabHtml(gameData, iconsDir, "Missing Ship Icons");
        String missingFolderHtml = runAndReadTabHtml(gameData, tempDir.resolve("does-not-exist"), "Missing Ship Icons");

        assertAll(
                () -> assertEquals(
                        "<html><p>All ships have icons.</p><p>All images are accounted for.</p></html>",
                        matchedHtml),
                () -> assertTrue(missingFolderHtml.startsWith("<html>") && missingFolderHtml.endsWith("</html>")),
                () -> assertTrue(missingFolderHtml.contains("<p>Error: "),
                        "Missing icon folder must preserve LoggingAction error capture: " + missingFolderHtml));
    }

    /**
     * Builds validation tabs on the EDT and extracts the HTML text for one tab.
     */
    private static String runAndReadTabHtml(GameData gameData, Path iconFolder, String tabTitle) throws Exception {
        AtomicReference<String> html = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = DataValidator.validationTabs(gameData, iconFolder.toFile());
            int index = tabs.indexOfTab(tabTitle);
            assertTrue(index >= 0, "Missing expected validation tab: " + tabTitle);
            JScrollPane scrollPane = (JScrollPane) tabs.getComponentAt(index);
            JLabel label = (JLabel) scrollPane.getViewport().getView();
            html.set(label.getText());
        });
        return html.get();
    }
}
