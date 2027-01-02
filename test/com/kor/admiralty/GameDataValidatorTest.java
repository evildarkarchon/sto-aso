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
package com.kor.admiralty;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.ToIntBiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies {@link GameDataValidator}'s typed validation seam and headless CLI
 * contract over isolated synthetic fixtures.
 */
class GameDataValidatorTest {

    @TempDir
    Path tempDir;

    /**
     * Verifies {@link GameDataValidator#validate(GameData, Path)} returns a clean,
     * immutable report when all Ships match their PNG images and carry expected
     * Starship Traits.
     *
     * @throws Exception if fixture setup or validation unexpectedly fails
     */
    @Test
    void validateReturnsCleanImmutableReportWhenAllShipsMatchAndHaveStarshipTraits() throws Exception {
        Ship enterprise = ship("U.S.S. Enterprise", Tier.Tier6, Rarity.VeryRare, StarshipTrait.named("Emergency Weapon Cycle"));
        Ship shuttle = ship("Class F Shuttle", Tier.SmallCraft, Rarity.Common, StarshipTrait.none());
        GameData gameData = GameData.builder().ships(List.of(enterprise, shuttle)).build();
        Path iconsDir = Files.createDirectory(tempDir.resolve("icons"));
        Files.write(iconsDir.resolve("USS_Enterprise.png"), new byte[]{1});
        Files.write(iconsDir.resolve("Class_F_Shuttle.png"), new byte[]{1});

        GameDataValidator.ValidationReport report = GameDataValidator.validate(gameData, iconsDir);

        assertAll(
                () -> assertFalse(report.hasFindings()),
                () -> assertEquals(List.of(), report.missingShipImages()),
                () -> assertEquals(List.of(), report.orphanImages()),
                () -> assertEquals(List.of(), report.missingStarshipTraits()),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> report.missingShipImages().add(new GameDataValidator.MissingShipImage("A", "A.png"))),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> report.orphanImages().add("Extra.png")),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> report.missingStarshipTraits().add("A")));
    }

    /**
     * Verifies {@link GameDataValidator.ValidationReport} and
     * {@link GameDataValidator.MissingShipImage} defensively copy finding lists
     * and reject null inputs or elements.
     */
    @Test
    void recordsDefensivelyCopyListsAndRejectNulls() {
        List<GameDataValidator.MissingShipImage> missing = new ArrayList<>();
        missing.add(new GameDataValidator.MissingShipImage("Alpha", "Alpha.png"));
        List<String> orphans = new ArrayList<>(List.of("Extra.png"));
        List<String> missingStarshipTraits = new ArrayList<>(List.of("Alpha"));

        GameDataValidator.ValidationReport report =
                new GameDataValidator.ValidationReport(missing, orphans, missingStarshipTraits);
        missing.clear();
        orphans.clear();
        missingStarshipTraits.clear();

        List<GameDataValidator.MissingShipImage> listWithNullImage = new ArrayList<>();
        listWithNullImage.add(null);
        List<String> listWithNullString = new ArrayList<>();
        listWithNullString.add(null);

        GameDataValidator.ValidationReport missingOnly = new GameDataValidator.ValidationReport(
                List.of(new GameDataValidator.MissingShipImage("Alpha", "Alpha.png")), List.of(), List.of());
        GameDataValidator.ValidationReport orphanOnly = new GameDataValidator.ValidationReport(
                List.of(), List.of("Extra.png"), List.of());
        GameDataValidator.ValidationReport missingStarshipTraitOnly = new GameDataValidator.ValidationReport(
                List.of(), List.of(), List.of("Alpha"));

        assertAll(
                () -> assertTrue(report.hasFindings()),
                () -> assertTrue(missingOnly.hasFindings()),
                () -> assertTrue(orphanOnly.hasFindings()),
                () -> assertTrue(missingStarshipTraitOnly.hasFindings()),
                () -> assertEquals(List.of(new GameDataValidator.MissingShipImage("Alpha", "Alpha.png")),
                        report.missingShipImages()),
                () -> assertEquals(List.of("Extra.png"), report.orphanImages()),
                () -> assertEquals(List.of("Alpha"), report.missingStarshipTraits()),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.MissingShipImage(null, "Alpha.png")),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.MissingShipImage("Alpha", null)),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.ValidationReport(null, List.of(), List.of())),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.ValidationReport(List.of(), null, List.of())),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.ValidationReport(List.of(), List.of(), null)),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.ValidationReport(listWithNullImage, List.of(), List.of())),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.ValidationReport(List.of(), listWithNullString, List.of())),
                () -> assertThrows(NullPointerException.class,
                        () -> new GameDataValidator.ValidationReport(List.of(), List.of(), listWithNullString)));
    }

    /**
     * Verifies Ship image matching is case-sensitive even on case-insensitive
     * filesystems and sorts missing-image and orphan findings deterministically.
     *
     * @throws Exception if fixture setup or validation unexpectedly fails
     */
    @Test
    void validateMatchesShipImagesCaseSensitivelyAndSortsDeterministically() throws Exception {
        Ship risian = ship("Risian corvette", Tier.Tier5, Rarity.UltraRare, StarshipTrait.none());
        Ship lowerAlpha = ship("alpha Scout", Tier.Tier3, Rarity.Rare, StarshipTrait.none());
        Ship upperBeta = ship("Beta Cruiser", Tier.Tier4, Rarity.Rare, StarshipTrait.none());
        Ship matched = ship("Danube Runabout", Tier.SmallCraft, Rarity.Common, StarshipTrait.none());
        GameData gameData = GameData.builder()
                .ships(List.of(risian, lowerAlpha, upperBeta, matched))
                .build();
        Path iconsDir = Files.createDirectory(tempDir.resolve("case-icons"));
        Files.write(iconsDir.resolve("Danube_Runabout.png"), new byte[]{1});
        // Differing case on disk must fail matching AND appear as an orphan even on Windows.
        Files.write(iconsDir.resolve("Risian_Corvette.png"), new byte[]{1});
        Files.write(iconsDir.resolve("zeta_extra.png"), new byte[]{1});
        Files.write(iconsDir.resolve("Alpha_Orphan.png"), new byte[]{1});

        GameDataValidator.ValidationReport report = GameDataValidator.validate(gameData, iconsDir);

        assertAll(
                () -> assertTrue(report.hasFindings()),
                () -> assertEquals(
                        List.of(
                                new GameDataValidator.MissingShipImage("Beta Cruiser", "Beta_Cruiser.png"),
                                new GameDataValidator.MissingShipImage("Risian corvette", "Risian_corvette.png"),
                                new GameDataValidator.MissingShipImage("alpha Scout", "alpha_Scout.png")),
                        report.missingShipImages()),
                () -> assertEquals(
                        List.of("Alpha_Orphan.png", "Risian_Corvette.png", "zeta_extra.png"),
                        report.orphanImages()),
                () -> assertEquals(List.of(), report.missingStarshipTraits()));
    }

    /**
     * Verifies icon discovery considers only direct regular files ending with
     * lowercase {@code .png}, ignoring non-PNG files, uppercase extensions,
     * subdirectories, and symlinks.
     *
     * @throws Exception if fixture setup or validation unexpectedly fails
     */
    @Test
    void validateIncludesOnlyDirectRegularLowercasePngFiles() throws Exception {
        Ship matched = ship("Class F Shuttle", Tier.SmallCraft, Rarity.Common, StarshipTrait.none());
        Ship uppercaseOnly = ship("Oberth", Tier.Tier1, Rarity.Common, StarshipTrait.none());
        Ship directoryNamedPng = ship("Miranda", Tier.Tier1, Rarity.Common, StarshipTrait.none());
        Ship symlinked = ship("Defiant", Tier.Tier4, Rarity.Rare, StarshipTrait.none());
        GameData gameData = GameData.builder()
                .ships(List.of(matched, uppercaseOnly, directoryNamedPng, symlinked))
                .build();
        Path iconsDir = Files.createDirectory(tempDir.resolve("filtered-icons"));
        Files.write(iconsDir.resolve("Class_F_Shuttle.png"), new byte[]{1});
        Files.write(iconsDir.resolve("Oberth.PNG"), new byte[]{1});
        Files.writeString(iconsDir.resolve("README.txt"), "ignore non-png");
        Files.write(iconsDir.resolve("UPPERCASE_ORPHAN.PNG"), new byte[]{1});
        Path nestedPngDir = Files.createDirectory(iconsDir.resolve("Miranda.png"));
        Files.write(nestedPngDir.resolve("Nested_Orphan.png"), new byte[]{1});
        Path nestedRegularDir = Files.createDirectory(iconsDir.resolve("subdir"));
        Files.write(nestedRegularDir.resolve("Defiant.png"), new byte[]{1});

        Path symlinkTarget = Files.write(tempDir.resolve("external-target.png"), new byte[]{1});
        try {
            Files.createSymbolicLink(iconsDir.resolve("Defiant.png"), symlinkTarget);
            Files.createSymbolicLink(iconsDir.resolve("Symlink_Orphan.png"), symlinkTarget);
        } catch (UnsupportedOperationException | IOException | SecurityException ignored) {
            // Symlink creation can require elevated privileges on Windows; non-symlink checks still hold.
        }

        GameDataValidator.ValidationReport report = GameDataValidator.validate(gameData, iconsDir);

        assertAll(
                () -> assertTrue(report.hasFindings()),
                () -> assertEquals(
                        List.of(
                                new GameDataValidator.MissingShipImage("Defiant", "Defiant.png"),
                                new GameDataValidator.MissingShipImage("Miranda", "Miranda.png"),
                                new GameDataValidator.MissingShipImage("Oberth", "Oberth.png")),
                        report.missingShipImages()),
                () -> assertEquals(List.of(), report.orphanImages()),
                () -> assertEquals(List.of(), report.missingStarshipTraits()));
    }

    /**
     * Verifies Tier 6 non-Epic non-Fleet Ships lacking a Starship Trait are
     * reported lexicographically across both the default locale and Turkish
     * ({@code tr-TR}).
     *
     * @throws Exception if fixture setup or validation unexpectedly fails
     */
    @Test
    void validateAppliesTier6StarshipTraitRulesAcrossLocalesAndSortsLexicographically() throws Exception {
        Ship missingUltraRare = ship("I.K.S. Bortas", Tier.Tier6, Rarity.UltraRare, StarshipTrait.none());
        Ship missingLowercase = ship("alpha Escort", Tier.Tier6, Rarity.VeryRare, StarshipTrait.none());
        Ship missingIntrepid = ship("Intrepid Cruiser", Tier.Tier6, Rarity.Rare, StarshipTrait.none());
        Ship epicWithoutStarshipTrait = ship("U.S.S. Vengeance", Tier.Tier6, Rarity.Epic, StarshipTrait.none());
        Ship fleetTitleCase = ship("Fleet Arbiter Battlecruiser", Tier.Tier6, Rarity.UltraRare, StarshipTrait.none());
        Ship fleetUpperCase = ship("FLEET Intrepid Science Vessel", Tier.Tier6, Rarity.UltraRare, StarshipTrait.none());
        Ship fleetLowerCase = ship("fleet Saber Escort", Tier.Tier6, Rarity.VeryRare, StarshipTrait.none());
        Ship tier5WithoutStarshipTrait = ship("R.R.W. Dhelan", Tier.Tier5, Rarity.VeryRare, StarshipTrait.none());
        Ship tier6WithStarshipTrait = ship("U.S.S. Enterprise", Tier.Tier6, Rarity.VeryRare,
                StarshipTrait.named("Emergency Weapon Cycle"));
        List<Ship> ships = List.of(
                missingUltraRare,
                missingLowercase,
                missingIntrepid,
                epicWithoutStarshipTrait,
                fleetTitleCase,
                fleetUpperCase,
                fleetLowerCase,
                tier5WithoutStarshipTrait,
                tier6WithStarshipTrait);
        GameData gameData = GameData.builder().ships(ships).build();
        Path iconsDir = Files.createDirectory(tempDir.resolve("starship-trait-icons"));
        for (Ship ship : ships) {
            Files.write(iconsDir.resolve(ship.getIconName()), new byte[]{1});
        }

        List<String> expectedMissingStarshipTraits = List.of("I.K.S. Bortas", "Intrepid Cruiser", "alpha Escort");
        GameDataValidator.ValidationReport defaultLocaleReport = GameDataValidator.validate(gameData, iconsDir);

        Locale previousLocale = Locale.getDefault();
        GameDataValidator.ValidationReport turkishLocaleReport;
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            turkishLocaleReport = GameDataValidator.validate(gameData, iconsDir);
        } finally {
            Locale.setDefault(previousLocale);
        }

        assertAll(
                () -> assertTrue(defaultLocaleReport.hasFindings()),
                () -> assertEquals(List.of(), defaultLocaleReport.missingShipImages()),
                () -> assertEquals(List.of(), defaultLocaleReport.orphanImages()),
                () -> assertEquals(expectedMissingStarshipTraits, defaultLocaleReport.missingStarshipTraits()),
                () -> assertEquals(expectedMissingStarshipTraits, turkishLocaleReport.missingStarshipTraits()));
    }

    /**
     * Verifies {@link GameDataValidator#validate(GameData, Path)} rejects null
     * arguments and missing or non-directory icon paths.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void validateRejectsNullArgumentsAndInvalidIconsDirectories() throws Exception {
        GameData gameData = GameData.builder().build();
        Path iconsDir = Files.createDirectory(tempDir.resolve("valid-icons"));
        Path missingDir = tempDir.resolve("does-not-exist");
        Path regularFile = Files.writeString(tempDir.resolve("not-a-directory.txt"), "content");

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> GameDataValidator.validate(null, iconsDir)),
                () -> assertThrows(NullPointerException.class, () -> GameDataValidator.validate(null, missingDir)),
                () -> assertThrows(NullPointerException.class, () -> GameDataValidator.validate(gameData, null)),
                () -> assertThrows(NoSuchFileException.class, () -> GameDataValidator.validate(gameData, missingDir)),
                () -> assertThrows(NotDirectoryException.class, () -> GameDataValidator.validate(gameData, regularFile)));
    }

    /**
     * Verifies a clean run with an explicit {@code --data-directory} exits with
     * code {@code 0} on {@code stdout} in human and JSON modes without
     * consulting {@link AppBootstrap}.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runCleanExplicitDataDirectoryReturnsZeroOnStdoutWithoutConsultingBootstrap() throws Exception {
        Path dataDir = Files.createDirectory(tempDir.resolve("clean-data"));
        writeGameData(dataDir,
                "Federation,6,U.S.S. Enterprise,Very Rare,Eng,50,40,30,,Emergency Weapon Cycle",
                "Federation,0,Class F Shuttle,Common,Smc,2,2,2,,");
        Path iconsDir = Files.createDirectory(tempDir.resolve("clean-icons"));
        Files.write(iconsDir.resolve("USS_Enterprise.png"), new byte[]{1});
        Files.write(iconsDir.resolve("Class_F_Shuttle.png"), new byte[]{1});
        GameDataValidator.BootstrapProvider failIfCalled = () -> {
            throw new AssertionError("AppBootstrap must not be consulted when --data-directory is explicit");
        };

        Invocation human = invokeWithSeams(
                failIfCalled,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString(),
                "--data-directory", dataDir.toString());
        Invocation json = invokeWithSeams(
                failIfCalled,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--json",
                "--data-directory", dataDir.toString(),
                "--icons-directory", iconsDir.toString());

        String canonicalDataDir = dataDir.toRealPath().toString();
        String canonicalIconsDir = iconsDir.toRealPath().toString();
        assertAll(
                () -> assertEquals(0, human.exitCode()),
                () -> assertEquals("", human.error()),
                () -> assertTrue(human.output().contains(canonicalDataDir)),
                () -> assertTrue(human.output().contains(canonicalIconsDir)),
                () -> assertTrue(human.output().contains("Result: ok (exit 0)")),
                () -> assertEquals(0, json.exitCode()),
                () -> assertEquals("", json.error()),
                () -> assertTrue(json.output().stripLeading().startsWith("{")),
                () -> assertTrue(json.output().contains("\"status\":\"ok\"")),
                () -> assertTrue(json.output().contains("\"exitCode\":0")),
                () -> assertTrue(json.output().contains("\"dataDirectory\":\"" + escapeJson(canonicalDataDir) + "\"")),
                () -> assertTrue(json.output().contains("\"iconsDirectory\":\"" + escapeJson(canonicalIconsDir) + "\"")),
                () -> assertTrue(json.output().contains("\"missingShipImages\":[]")),
                () -> assertTrue(json.output().contains("\"orphanImages\":[]")),
                () -> assertTrue(json.output().contains("\"missingStarshipTraits\":[]")),
                () -> assertTrue(json.output().contains("\"error\":null")));
    }

    /**
     * Verifies a run with validation findings exits with code {@code 3} on
     * {@code stdout} and properly escapes quotes, backslashes, and control
     * characters in JSON mode.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runWithFindingsReturnsThreeOnStdoutAndEscapesJsonStrings() throws Exception {
        Path dataDir = Files.createDirectory(tempDir.resolve("findings-data"));
        writeGameData(dataDir,
                "Federation,6,\"Ship \"\"Alpha\"\" \\\\ Test\tOne\",Rare,Tac,40,50,20,,",
                "Universal,5,Risian corvette,Ultra Rare,Tac,33,51,21,,");
        Path iconsDir = Files.createDirectory(tempDir.resolve("findings-icons"));
        Files.write(iconsDir.resolve("Risian_Corvette.png"), new byte[]{1});

        Invocation human = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", dataDir.toString());
        Invocation json = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", dataDir.toString(),
                "--json");

        assertAll(
                () -> assertEquals(3, human.exitCode()),
                () -> assertEquals("", human.error()),
                () -> assertTrue(human.output().contains("Risian corvette")),
                () -> assertTrue(human.output().contains("Risian_corvette.png")),
                () -> assertTrue(human.output().contains("Risian_Corvette.png")),
                () -> assertTrue(human.output().contains("Result: findings (exit 3)")),
                () -> assertEquals(3, json.exitCode()),
                () -> assertEquals("", json.error()),
                () -> assertTrue(json.output().contains("\"status\":\"findings\"")),
                () -> assertTrue(json.output().contains("\"exitCode\":3")),
                () -> assertTrue(json.output().contains(
                        "{\"shipName\":\"Risian corvette\",\"iconFilename\":\"Risian_corvette.png\"}")),
                () -> assertTrue(json.output().contains(
                        "{\"shipName\":\"Ship \\\"Alpha\\\" \\\\\\\\ Test\\tOne\",\"iconFilename\":\"Ship_\\\"Alpha\\\"_\\\\\\\\_Test\\tOne.png\"}")),
                () -> assertTrue(json.output().contains("\"orphanImages\":[\"Risian_Corvette.png\"]")),
                () -> assertTrue(json.output().contains(
                        "\"missingStarshipTraits\":[\"Ship \\\"Alpha\\\" \\\\\\\\ Test\\tOne\"]")),
                () -> assertTrue(json.output().contains("\"error\":null")));
    }

    /**
     * Verifies omitting {@code --data-directory} loads GameData only through
     * ADR-0001 {@link AppBootstrap} resolution without reading or creating
     * Admirals, opening Ship Artwork, or scheduling GameData Refresh.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runUsesAdr0001AppBootstrapFallbackWithoutTouchingAdmiralsArtworkOrRefresh() throws Exception {
        Path executableDir = Files.createDirectory(tempDir.resolve("executable"));
        Path workingDir = Files.createDirectory(tempDir.resolve("repo-root"));
        Path devDataDir = Files.createDirectory(workingDir.resolve("data"));
        writeGameData(devDataDir,
                "Federation,6,U.S.S. Enterprise,Very Rare,Eng,50,40,30,,Emergency Weapon Cycle");
        Path iconsDir = Files.createDirectory(tempDir.resolve("bootstrap-icons"));
        Files.write(iconsDir.resolve("USS_Enterprise.png"), new byte[]{1});

        Set<String> initialDataEntries = directoryEntries(devDataDir);
        Set<Long> refreshThreadsBefore = activeRefreshThreadIds();
        GameDataValidator.BootstrapProvider guardedBootstrap = () -> new AppBootstrap(
                executableDir,
                workingDir,
                (session, refresh) -> {
                    throw new AssertionError("GameData Refresh must not be scheduled");
                },
                refresh -> {
                    throw new AssertionError("GameData Refresh freshness must not be consulted");
                },
                (dataDir, gameData, rosterShips) -> {
                    throw new AssertionError("Ship Artwork must not be opened");
                });

        Invocation human = invokeWithSeams(
                guardedBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString());
        Invocation json = invokeWithSeams(
                guardedBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString(),
                "--json");

        // Also confirm corrupt admirals.xml is completely ignored by GameData-only loading.
        Path corruptAdmirals = Files.writeString(
                devDataDir.resolve("admirals.xml"),
                "<<<corrupt admirals xml>>>",
                StandardCharsets.UTF_8);
        Invocation withCorruptAdmirals = invokeWithSeams(
                guardedBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString());

        String canonicalDevDataDir = devDataDir.toRealPath().toString();
        assertAll(
                () -> assertEquals(0, human.exitCode()),
                () -> assertEquals("", human.error()),
                () -> assertTrue(human.output().contains("Data directory: " + canonicalDevDataDir)),
                () -> assertTrue(human.output().contains("Result: ok (exit 0)")),
                () -> assertEquals(0, json.exitCode()),
                () -> assertEquals("", json.error()),
                () -> assertTrue(json.output().contains("\"status\":\"ok\"")),
                () -> assertTrue(json.output().contains("\"dataDirectory\":\"" + escapeJson(canonicalDevDataDir) + "\"")),
                () -> assertEquals(0, withCorruptAdmirals.exitCode()),
                () -> assertEquals("<<<corrupt admirals xml>>>",
                        Files.readString(corruptAdmirals, StandardCharsets.UTF_8)),
                () -> assertTrue(refreshThreadsBefore.containsAll(activeRefreshThreadIds()),
                        "Validation must not spawn a GameData Refresh thread"));

        Files.delete(corruptAdmirals);
        assertEquals(initialDataEntries, directoryEntries(devDataDir),
                "Validation must not create admirals.xml, artwork cache, or refresh files");
    }

    /**
     * Verifies {@link AppBootstrapException} failures map to exit code
     * {@code 4} with human output on {@code stderr} and JSON output on
     * {@code stdout}.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runMapsAppBootstrapExceptionsToExitFourWithProperStreamRouting() throws Exception {
        Path iconsDir = Files.createDirectory(tempDir.resolve("bootstrap-failure-icons"));
        GameDataValidator.BootstrapProvider failingRuntimeBootstrap = () -> {
            throw new AppBootstrapException("Unable to resolve executable location", new IOException("bad URI"));
        };

        Invocation providerHuman = invokeWithSeams(
                failingRuntimeBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString());
        Invocation providerJson = invokeWithSeams(
                failingRuntimeBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString(),
                "--json");

        Path emptyExecDir = Files.createDirectory(tempDir.resolve("empty-exec"));
        Path emptyWorkingDir = Files.createDirectory(tempDir.resolve("empty-work"));
        GameDataValidator.BootstrapProvider missingDataBootstrap =
                () -> new AppBootstrap(emptyExecDir, emptyWorkingDir);

        Invocation loadHuman = invokeWithSeams(
                missingDataBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString());
        Invocation loadJson = invokeWithSeams(
                missingDataBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString(),
                "--json");

        assertAll(
                () -> assertEquals(4, providerHuman.exitCode()),
                () -> assertEquals("", providerHuman.output()),
                () -> assertTrue(providerHuman.error().contains("Unable to resolve executable location: bad URI")),
                () -> assertTrue(providerHuman.error().contains("Result: operational-failure (exit 4)")),
                () -> assertEquals(4, providerJson.exitCode()),
                () -> assertEquals("", providerJson.error()),
                () -> assertTrue(providerJson.output().contains("\"status\":\"operational-failure\"")),
                () -> assertTrue(providerJson.output().contains("\"exitCode\":4")),
                () -> assertTrue(providerJson.output().contains("\"dataDirectory\":null")),
                () -> assertTrue(providerJson.output().contains("Unable to resolve executable location: bad URI")),
                () -> assertEquals(4, loadHuman.exitCode()),
                () -> assertEquals("", loadHuman.output()),
                () -> assertTrue(loadHuman.error().contains("Unable to load GameData")),
                () -> assertTrue(loadHuman.error().contains("Result: operational-failure (exit 4)")),
                () -> assertEquals(4, loadJson.exitCode()),
                () -> assertEquals("", loadJson.error()),
                () -> assertTrue(loadJson.output().contains("\"status\":\"operational-failure\"")),
                () -> assertTrue(loadJson.output().contains("\"exitCode\":4")),
                () -> assertTrue(loadJson.output().contains(
                        "\"dataDirectory\":\"" + escapeJson(emptyWorkingDir.toRealPath().toString()) + "\"")));
    }

    /**
     * Verifies ADR-0001 bootstrap load failures report the canonical real path
     * for an existing non-canonical or symlinked data directory and fall back
     * to the normalized path when the resolved directory does not exist.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runCanonicalizesExistingBootstrapDataDirectoryOnLoadFailureAndFallsBackWhenAbsent() throws Exception {
        Path iconsDir = Files.createDirectory(tempDir.resolve("canonical-failure-icons"));
        Path emptyExecDir = Files.createDirectory(tempDir.resolve("canonical-empty-exec"));
        Path realWorkingDir = Files.createDirectory(tempDir.resolve("Real-Bootstrap-Failure-Work"));
        Files.writeString(realWorkingDir.resolve("ships.csv"), "corrupt-header-only\n", StandardCharsets.UTF_8);
        Path canonicalWorkingDir = realWorkingDir.toRealPath();

        List<Path> nonCanonicalAliases = new ArrayList<>();
        Path symlinkWorkingDir = tempDir.resolve("symlink-bootstrap-work");
        try {
            Files.createSymbolicLink(symlinkWorkingDir, realWorkingDir);
            if (!symlinkWorkingDir.toAbsolutePath().normalize().equals(canonicalWorkingDir)) {
                nonCanonicalAliases.add(symlinkWorkingDir);
            }
        } catch (UnsupportedOperationException | IOException | SecurityException ignored) {
            // Symlink creation can require elevated privileges on Windows; case-variant alias below still runs.
        }
        Path caseVariantWorkingDir = tempDir.resolve("real-bootstrap-failure-work");
        if (Files.isDirectory(caseVariantWorkingDir)
                && Files.isSameFile(caseVariantWorkingDir, realWorkingDir)
                && !caseVariantWorkingDir.toAbsolutePath().normalize().equals(canonicalWorkingDir)) {
            nonCanonicalAliases.add(caseVariantWorkingDir);
        }
        assertFalse(nonCanonicalAliases.isEmpty(),
                "Expected at least one symlink or case-variant non-canonical directory alias");

        String expectedCanonical = canonicalWorkingDir.toString();
        for (Path alias : nonCanonicalAliases) {
            GameDataValidator.BootstrapProvider failingBootstrap = () -> new AppBootstrap(emptyExecDir, alias);
            Invocation human = invokeWithSeams(
                    failingBootstrap,
                    GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                    "--icons-directory", iconsDir.toString());
            Invocation json = invokeWithSeams(
                    failingBootstrap,
                    GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                    "--icons-directory", iconsDir.toString(),
                    "--json");

            assertAll(
                    () -> assertEquals(4, human.exitCode()),
                    () -> assertEquals("", human.output()),
                    () -> assertTrue(human.error().contains("Data directory: " + expectedCanonical),
                            () -> "Expected canonical path " + expectedCanonical + " in:\n" + human.error()),
                    () -> assertTrue(human.error().contains("Unable to load GameData")),
                    () -> assertTrue(human.error().contains("Result: operational-failure (exit 4)")),
                    () -> assertEquals(4, json.exitCode()),
                    () -> assertEquals("", json.error()),
                    () -> assertTrue(json.output().contains("\"status\":\"operational-failure\"")),
                    () -> assertTrue(json.output().contains("\"exitCode\":4")),
                    () -> assertTrue(json.output().contains(
                            "\"dataDirectory\":\"" + escapeJson(expectedCanonical) + "\""),
                            () -> "Expected canonical path " + expectedCanonical + " in:\n" + json.output()),
                    () -> assertTrue(json.output().contains("Unable to load GameData")));
        }

        Path absentWorkingDir = tempDir.resolve("absent-bootstrap-work");
        String expectedAbsent = absentWorkingDir.toAbsolutePath().normalize().toString();
        GameDataValidator.BootstrapProvider absentBootstrap = () -> new AppBootstrap(emptyExecDir, absentWorkingDir);
        Invocation absentHuman = invokeWithSeams(
                absentBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString());
        Invocation absentJson = invokeWithSeams(
                absentBootstrap,
                GameDataValidator.DEFAULT_DIRECTORY_PROBE,
                "--icons-directory", iconsDir.toString(),
                "--json");

        assertAll(
                () -> assertEquals(4, absentHuman.exitCode()),
                () -> assertEquals("", absentHuman.output()),
                () -> assertTrue(absentHuman.error().contains("Data directory: " + expectedAbsent)),
                () -> assertTrue(absentHuman.error().contains("Unable to load GameData")),
                () -> assertEquals(4, absentJson.exitCode()),
                () -> assertEquals("", absentJson.error()),
                () -> assertTrue(absentJson.output().contains(
                        "\"dataDirectory\":\"" + escapeJson(expectedAbsent) + "\"")),
                () -> assertTrue(absentJson.output().contains("Unable to load GameData")));
    }

    /**
     * Verifies invalid CLI invocations, missing or blank values, repeated or
     * unknown flags, unexpected positional arguments, and nonexistent or
     * non-directory paths exit with code {@code 2} and expected stream routing.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runRejectsInvalidArgumentsWithExitTwoAndProperStreamRouting() throws Exception {
        Path iconsDir = Files.createDirectory(tempDir.resolve("arg-icons"));
        Path dataDir = Files.createDirectory(tempDir.resolve("arg-data"));
        Path regularFile = Files.writeString(tempDir.resolve("plain-file.txt"), "not a directory");
        Path missingDir = tempDir.resolve("nonexistent");

        Invocation nullArgs = capture((out, err) -> GameDataValidator.run(null, out, err));
        Invocation emptyArgs = invoke();
        Invocation nullElement = capture((out, err) ->
                GameDataValidator.run(new String[]{"--icons-directory", null}, out, err));
        Invocation nullElementWithJson = capture((out, err) ->
                GameDataValidator.run(new String[]{null, "--json"}, out, err));
        Invocation missingIcons = invoke("--data-directory", dataDir.toString());
        Invocation missingIconsJson = invoke("--json");
        Invocation unknownFlag = invoke("--icons-directory", iconsDir.toString(), "--unknown");
        Invocation positionalArg = invoke("--icons-directory", iconsDir.toString(), "unexpected");
        Invocation repeatedIcons = invoke(
                "--icons-directory", iconsDir.toString(),
                "--icons-directory", iconsDir.toString());
        Invocation repeatedData = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", dataDir.toString(),
                "--data-directory", dataDir.toString());
        Invocation repeatedJson = invoke("--icons-directory", iconsDir.toString(), "--json", "--json");
        Invocation missingIconsValue = invoke("--icons-directory");
        Invocation blankIcons = invoke("--icons-directory", "   ");
        Invocation missingDataValue = invoke("--icons-directory", iconsDir.toString(), "--data-directory");
        Invocation nullDataValue = capture((out, err) -> GameDataValidator.run(
                new String[]{"--icons-directory", iconsDir.toString(), "--data-directory", null}, out, err));
        Invocation blankDataValue = invoke("--icons-directory", iconsDir.toString(), "--data-directory", "");
        Invocation missingIconsDir = invoke("--icons-directory", missingDir.toString());
        Invocation fileIconsDir = invoke("--icons-directory", regularFile.toString());
        Invocation missingDataDir = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", missingDir.toString());
        Invocation fileDataDir = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", regularFile.toString());

        assertAll(
                () -> assertInvalidHuman(nullArgs),
                () -> assertInvalidHuman(emptyArgs),
                () -> assertInvalidHuman(nullElement),
                () -> assertInvalidJson(nullElementWithJson),
                () -> assertInvalidHuman(missingIcons),
                () -> assertInvalidJson(missingIconsJson),
                () -> assertInvalidHuman(unknownFlag),
                () -> assertInvalidHuman(positionalArg),
                () -> assertInvalidHuman(repeatedIcons),
                () -> assertInvalidHuman(repeatedData),
                () -> assertInvalidJson(repeatedJson),
                () -> assertInvalidHuman(missingIconsValue),
                () -> assertInvalidHuman(blankIcons),
                () -> assertInvalidHuman(missingDataValue),
                () -> assertInvalidHuman(nullDataValue),
                () -> assertInvalidHuman(blankDataValue),
                () -> assertInvalidHuman(missingIconsDir),
                () -> assertInvalidHuman(fileIconsDir),
                () -> assertInvalidHuman(missingDataDir),
                () -> assertInvalidHuman(fileDataDir));
    }

    /**
     * Verifies option-prefixed ({@code --...}) tokens after value-taking flags
     * are rejected as missing option values while keeping {@code --json}
     * detection coherent and avoiding false positives on non-option tokens.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runRejectsOptionPrefixedValuesAndKeepsJsonDetectionCoherent() throws Exception {
        Path dataDir = Files.createDirectory(tempDir.resolve("opt-data"));
        writeGameData(dataDir,
                "Federation,6,U.S.S. Enterprise,Very Rare,Eng,50,40,30,,Emergency Weapon Cycle");
        Path iconsDir = Files.createDirectory(tempDir.resolve("opt-icons"));
        Files.write(iconsDir.resolve("USS_Enterprise.png"), new byte[]{1});
        Path iconsDirWithJsonSubstring = Files.createDirectory(tempDir.resolve("dir--json"));
        Files.write(iconsDirWithJsonSubstring.resolve("USS_Enterprise.png"), new byte[]{1});

        Invocation iconsBeforeJson = invoke("--icons-directory", "--json");
        Invocation iconsBeforeJsonAndUnknown = invoke("--icons-directory", "--json", "--unknown");
        Invocation dataBeforeJson = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", "--json");
        Invocation iconsBeforeDataFlag = invoke("--icons-directory", "--data-directory", dataDir.toString());
        Invocation iconsBeforeUnknown = invoke("--icons-directory", "--unknown");
        Invocation dataBeforeUnknown = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", "--unknown");
        Invocation nonOptionPathWithJsonSubstring = invoke(
                "--icons-directory", iconsDirWithJsonSubstring.toString(),
                "--data-directory", dataDir.toString());
        Invocation singleDashMissingPath = invoke("--icons-directory", "-nonexistent-icons-dir");
        Invocation nonOptionPositionalJsonWord = invoke("--icons-directory", iconsDir.toString(), "json");

        assertAll(
                () -> assertInvalidJson(iconsBeforeJson),
                () -> assertTrue(iconsBeforeJson.output().contains("Expected one --icons-directory value")),
                () -> assertFalse(iconsBeforeJson.output().contains("does not exist")),
                () -> assertInvalidJson(iconsBeforeJsonAndUnknown),
                () -> assertTrue(iconsBeforeJsonAndUnknown.output().contains("Expected one --icons-directory value")),
                () -> assertInvalidJson(dataBeforeJson),
                () -> assertTrue(dataBeforeJson.output().contains("Expected one --data-directory value")),
                () -> assertFalse(dataBeforeJson.output().contains("does not exist")),
                () -> assertInvalidHuman(iconsBeforeDataFlag),
                () -> assertTrue(iconsBeforeDataFlag.error().contains("Expected one --icons-directory value")),
                () -> assertInvalidHuman(iconsBeforeUnknown),
                () -> assertTrue(iconsBeforeUnknown.error().contains("Expected one --icons-directory value")),
                () -> assertInvalidHuman(dataBeforeUnknown),
                () -> assertTrue(dataBeforeUnknown.error().contains("Expected one --data-directory value")),
                () -> assertEquals(0, nonOptionPathWithJsonSubstring.exitCode()),
                () -> assertEquals("", nonOptionPathWithJsonSubstring.error()),
                () -> assertTrue(nonOptionPathWithJsonSubstring.output().contains("Result: ok (exit 0)")),
                () -> assertFalse(nonOptionPathWithJsonSubstring.output().stripLeading().startsWith("{")),
                () -> assertInvalidHuman(singleDashMissingPath),
                () -> assertTrue(singleDashMissingPath.error().contains("Icons directory does not exist")),
                () -> assertInvalidHuman(nonOptionPositionalJsonWord),
                () -> assertTrue(nonOptionPositionalJsonWord.error().contains("Unexpected argument: json")));
    }

    /**
     * Verifies malformed GameData and directory probe {@link IOException} or
     * {@link SecurityException} failures map to exit code {@code 4} with proper
     * stream routing and control-character JSON escaping.
     *
     * @throws Exception if fixture setup unexpectedly fails
     */
    @Test
    void runMapsGameDataLoadAndDirectoryProbeFailuresToExitFour() throws Exception {
        Path iconsDir = Files.createDirectory(tempDir.resolve("op-icons"));
        Path malformedDataDir = Files.createDirectory(tempDir.resolve("malformed-data"));
        Files.writeString(malformedDataDir.resolve("ships.csv"), "corrupt-header-only\n", StandardCharsets.UTF_8);

        Invocation badDataHuman = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", malformedDataDir.toString());
        Invocation badDataJson = invoke(
                "--icons-directory", iconsDir.toString(),
                "--data-directory", malformedDataDir.toString(),
                "--json");

        GameDataValidator.DirectoryProbe accessDeniedProbe = path -> {
            throw new AccessDeniedException(path.toString(), null, "permission denied\u0007");
        };
        Invocation deniedHuman = invokeWithSeams(
                GameDataValidator.DEFAULT_BOOTSTRAP_PROVIDER,
                accessDeniedProbe,
                "--icons-directory", iconsDir.toString());
        Invocation deniedJson = invokeWithSeams(
                GameDataValidator.DEFAULT_BOOTSTRAP_PROVIDER,
                accessDeniedProbe,
                "--icons-directory", iconsDir.toString(),
                "--json");

        GameDataValidator.DirectoryProbe securityFailureProbe = path -> {
            throw new SecurityException("filesystem access blocked");
        };
        Invocation securityJson = invokeWithSeams(
                GameDataValidator.DEFAULT_BOOTSTRAP_PROVIDER,
                securityFailureProbe,
                "--icons-directory", iconsDir.toString(),
                "--json");

        assertAll(
                () -> assertEquals(4, badDataHuman.exitCode()),
                () -> assertEquals("", badDataHuman.output()),
                () -> assertTrue(badDataHuman.error().contains("Result: operational-failure (exit 4)")),
                () -> assertTrue(badDataHuman.error().contains(malformedDataDir.toRealPath().toString())),
                () -> assertEquals(4, badDataJson.exitCode()),
                () -> assertEquals("", badDataJson.error()),
                () -> assertTrue(badDataJson.output().contains("\"status\":\"operational-failure\"")),
                () -> assertTrue(badDataJson.output().contains("\"exitCode\":4")),
                () -> assertTrue(badDataJson.output().contains(
                        "\"dataDirectory\":\"" + escapeJson(malformedDataDir.toRealPath().toString()) + "\"")),
                () -> assertEquals(4, deniedHuman.exitCode()),
                () -> assertEquals("", deniedHuman.output()),
                () -> assertTrue(deniedHuman.error().contains("permission denied")),
                () -> assertTrue(deniedHuman.error().contains("Result: operational-failure (exit 4)")),
                () -> assertEquals(4, deniedJson.exitCode()),
                () -> assertEquals("", deniedJson.error()),
                () -> assertTrue(deniedJson.output().contains("\"status\":\"operational-failure\"")),
                () -> assertTrue(deniedJson.output().contains("\"exitCode\":4")),
                () -> assertTrue(deniedJson.output().contains("permission denied\\u0007")),
                () -> assertEquals(4, securityJson.exitCode()),
                () -> assertEquals("", securityJson.error()),
                () -> assertTrue(securityJson.output().contains("\"status\":\"operational-failure\"")),
                () -> assertTrue(securityJson.output().contains("filesystem access blocked")));
    }

    /**
     * Asserts an invalid-arguments CLI invocation routed human output to
     * {@code stderr} with exit code {@code 2} and usage guidance.
     *
     * @param invocation captured CLI invocation outcome
     */
    private static void assertInvalidHuman(Invocation invocation) {
        assertAll(
                () -> assertEquals(2, invocation.exitCode()),
                () -> assertEquals("", invocation.output()),
                () -> assertTrue(invocation.error().contains("Usage:")),
                () -> assertTrue(invocation.error().contains("Result: invalid-arguments (exit 2)")));
    }

    /**
     * Asserts an invalid-arguments CLI invocation routed JSON output to
     * {@code stdout} with exit code {@code 2} and usage guidance.
     *
     * @param invocation captured CLI invocation outcome
     */
    private static void assertInvalidJson(Invocation invocation) {
        assertAll(
                () -> assertEquals(2, invocation.exitCode()),
                () -> assertEquals("", invocation.error()),
                () -> assertTrue(invocation.output().stripLeading().startsWith("{")),
                () -> assertTrue(invocation.output().contains("\"status\":\"invalid-arguments\"")),
                () -> assertTrue(invocation.output().contains("\"exitCode\":2")),
                () -> assertTrue(invocation.output().contains("Usage:")));
    }

    /**
     * Lists direct entry filenames inside {@code directory}.
     *
     * @param directory directory to list
     * @return set of direct child filenames
     * @throws IOException if {@code directory} cannot be listed
     */
    private static Set<String> directoryEntries(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    /**
     * Returns thread IDs of any currently live GameData Refresh worker threads.
     *
     * @return set of active refresh thread IDs
     */
    private static Set<Long> activeRefreshThreadIds() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> "aso-gamedata-refresh".equals(thread.getName()))
                .map(Thread::threadId)
                .collect(Collectors.toSet());
    }

    /**
     * Runs {@link GameDataValidator#run(String[], PrintStream, PrintStream)}
     * and captures its exit code and output streams.
     *
     * @param arguments command-line arguments
     * @return captured invocation result
     */
    private static Invocation invoke(String... arguments) {
        return capture((out, err) -> GameDataValidator.run(arguments, out, err));
    }

    /**
     * Runs {@link GameDataValidator} with injected bootstrap and directory-probe
     * seams and captures its exit code and output streams.
     *
     * @param bootstrapProvider injected ADR-0001 bootstrap provider
     * @param directoryProbe    injected directory attribute probe
     * @param arguments         command-line arguments
     * @return captured invocation result
     */
    private static Invocation invokeWithSeams(
            GameDataValidator.BootstrapProvider bootstrapProvider,
            GameDataValidator.DirectoryProbe directoryProbe,
            String... arguments) {
        return capture((out, err) -> GameDataValidator.run(arguments, out, err, bootstrapProvider, directoryProbe));
    }

    /**
     * Executes a CLI entry callback against UTF-8 in-memory {@code stdout} and
     * {@code stderr} streams.
     *
     * @param command CLI invocation returning an exit code
     * @return captured exit code and stream contents
     */
    private static Invocation capture(ToIntBiFunction<PrintStream, PrintStream> command) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);
             PrintStream err = new PrintStream(error, true, StandardCharsets.UTF_8)) {
            int exitCode = command.applyAsInt(out, err);
            return new Invocation(
                    exitCode,
                    output.toString(StandardCharsets.UTF_8),
                    error.toString(StandardCharsets.UTF_8));
        }
    }

    /**
     * Writes a minimal valid set of GameData CSV files containing the given
     * Ship rows into {@code dataDirectory}.
     *
     * @param dataDirectory target fixture directory
     * @param shipRows      CSV data rows for {@code ships.csv}
     * @throws IOException if any fixture CSV cannot be written
     */
    private static void writeGameData(Path dataDirectory, String... shipRows) throws IOException {
        StringBuilder shipsCsv = new StringBuilder("Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait\n");
        for (String row : shipRows) {
            shipsCsv.append(row).append('\n');
        }
        Files.writeString(dataDirectory.resolve("ships.csv"), shipsCsv.toString(), StandardCharsets.UTF_8);
        Files.writeString(
                dataDirectory.resolve("renamed.csv"),
                "Old,New\nEnterprise Refit,U.S.S. Enterprise\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                dataDirectory.resolve("traits.csv"),
                "Trait,Attributes,Description\nEmergency Weapon Cycle,,Fires faster.\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                dataDirectory.resolve("events.csv"),
                "Event,Eng,Tac,Sci,Crit,Reward\nFirst Contact Day,0,10,0,5,None\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                dataDirectory.resolve("assignments.csv"),
                "Assignment,Rarity,Eng,Tac,Sci,Hours,Minutes\nChart the B'Tran Cluster,Uncommon,45,40,65,2,30\n",
                StandardCharsets.UTF_8);
    }

    /**
     * Escapes backslashes and quotes for expected path fragments inside JSON
     * assertions.
     *
     * @param value raw text to escape
     * @return JSON-escaped text fragment
     */
    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * Captured exit code and UTF-8 {@code stdout}/{@code stderr} text from one
     * CLI invocation.
     *
     * @param exitCode returned process exit code
     * @param output   captured standard output text
     * @param error    captured standard error text
     */
    private record Invocation(int exitCode, String output, String error) {
    }

    /**
     * Creates a minimal synthetic {@link Ship} fixture with the given identity,
     * Tier, Rarity, and Starship Trait.
     *
     * @param name          canonical Ship name
     * @param tier          Ship tier
     * @param rarity        Ship rarity
     * @param starshipTrait unlocked Starship Trait (or {@link StarshipTrait#none()})
     * @return synthetic Ship fixture
     */
    private static Ship ship(String name, Tier tier, Rarity rarity, StarshipTrait starshipTrait) {
        return new Ship(
                ShipFaction.Federation,
                tier,
                rarity,
                Role.Eng,
                name,
                40,
                30,
                20,
                SpecialAbility.none(),
                starshipTrait);
    }
}
