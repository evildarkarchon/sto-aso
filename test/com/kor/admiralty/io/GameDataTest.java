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
package com.kor.admiralty.io;

import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies the public GameData seam for directory-backed and in-memory
 * reference data.
 */
class GameDataTest {

    private static final List<String> FIXTURE_FILES = List.of(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv");
    private static final String CURRENT_SHIP_NAME = "U.S.S. Enterprise";
    private static final String OLD_SHIP_NAME = "Enterprise Refit";
    private static final String TRAIT_NAME = "Emergency Weapon Cycle";

    @TempDir
    Path tempDir;

    private GameData gameData;

    /**
     * Creates a Ship with a name-only Starship Trait for exercising the
     * in-memory GameData builder.
     *
     * @param name  Ship name
     * @param trait Starship Trait name
     * @return a Ship with representative fixture stats
     */
    private static Ship ship(String name, String trait) {
        return ship(name, StarshipTrait.named(trait));
    }

    /**
     * Creates a Ship with an explicit {@link StarshipTrait}.
     *
     * @param name  Ship name
     * @param trait canonical Starship Trait
     * @return a Ship with representative fixture stats
     */
    private static Ship ship(String name, StarshipTrait trait) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                name,
                50,
                50,
                50,
                SpecialAbility.none(),
                trait);
    }

    /**
     * Copies the complete fixture directory and loads it through the production
     * factory.
     *
     * @throws IOException           if a fixture cannot be copied
     * @throws GameDataLoadException if the copied fixture directory cannot be
     *                               loaded
     */
    @BeforeEach
    void loadFixtureGameData() throws IOException, GameDataLoadException {
        copyFixtureFilesExcept();
        gameData = GameData.load(tempDir);
    }

    /**
     * Verifies Ship lookup folds case without requiring callers to normalize names.
     */
    @Test
    void shipLookupFoldsCase() {
        Ship ship = gameData.ship("u.s.s. eNtErPrIsE");

        assertEquals(CURRENT_SHIP_NAME, ship.getName());
    }

    /**
     * Verifies a differently-cased old name resolves to the current Ship
     * internally.
     */
    @Test
    void shipLookupFollowsRenamedShip() {
        Ship ship = gameData.ship("eNtErPrIsE rEfIt");

        assertEquals(CURRENT_SHIP_NAME, ship.getName());
    }

    /**
     * Verifies an unknown Ship name has no reference-data match.
     */
    @Test
    void unknownShipLookupReturnsNull() {
        assertNull(gameData.ship("U.S.S. Definitely Not A Ship"));
    }

    /**
     * Verifies {@link GameData#hasDataDirectoryMarker(Path)} checks for a regular
     * {@code ships.csv} file and rejects {@code null}.
     *
     * @throws IOException if test paths cannot be created
     */
    @Test
    void hasDataDirectoryMarkerChecksRegularShipsFileAndRejectsNull() throws IOException {
        assertThrows(NullPointerException.class, () -> GameData.hasDataDirectoryMarker(null));
        assertTrue(GameData.hasDataDirectoryMarker(tempDir));

        Path emptyDirectory = Files.createDirectory(tempDir.resolve("empty-dir"));
        assertFalse(GameData.hasDataDirectoryMarker(emptyDirectory));

        Path dirWithSubdirNamedShips = Files.createDirectory(tempDir.resolve("dir-with-subdir"));
        Files.createDirectory(dirWithSubdirNamedShips.resolve("ships.csv"));
        assertFalse(GameData.hasDataDirectoryMarker(dirWithSubdirNamedShips));
    }

    /**
     * Verifies a missing required Ships file is reported as a checked load failure.
     *
     * @throws IOException if the incomplete temporary directory cannot be prepared
     */
    @Test
    void missingShipsFileThrowsCheckedLoadException() throws IOException {
        Path incompleteDirectory = Files.createDirectory(tempDir.resolve("missing-ships"));
        copyFixtureFilesExcept(incompleteDirectory, "ships.csv");

        GameDataLoadException exception = assertThrows(
                GameDataLoadException.class,
                () -> GameData.load(incompleteDirectory));

        assertEquals(incompleteDirectory.resolve("ships.csv"), exception.getPath());
        assertTrue(exception.getMessage().contains("ships.csv"));
    }

    /**
     * Verifies a readable Ships file with no records cannot produce silently empty
     * GameData.
     *
     * @throws IOException if the temporary fixture cannot be replaced
     */
    @Test
    void emptyShipsFileThrowsCheckedLoadException() throws IOException {
        Files.writeString(
                tempDir.resolve("ships.csv"),
                "Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait\n");

        GameDataLoadException exception = assertThrows(GameDataLoadException.class, () -> GameData.load(tempDir));

        assertEquals(tempDir.resolve("ships.csv"), exception.getPath());
    }

    /**
     * Verifies missing required header columns fail load and attribute the exact CSV.
     *
     * @throws IOException if the temporary fixture cannot be replaced
     */
    @Test
    void missingRequiredColumnThrowsCheckedLoadExceptionAttributedToFile() throws IOException {
        Files.writeString(
                tempDir.resolve("events.csv"),
                """
                        Event,Eng,Tac,Sci,Crit
                        First Contact Day,0,10,0,5
                        """);

        GameDataLoadException exception = assertThrows(GameDataLoadException.class, () -> GameData.load(tempDir));

        assertEquals(tempDir.resolve("events.csv"), exception.getPath());
    }

    /**
     * Verifies a zero-byte CSV file with no header row fails load with exact file
     * attribution.
     *
     * @throws IOException if temporary fixtures cannot be created
     */
    @Test
    void zeroByteCsvFileThrowsCheckedLoadExceptionAttributedToFile() throws IOException {
        assertSingleFileFailure("events.csv", "");
        assertSingleFileFailure("ships.csv", "");
    }

    /**
     * Verifies one malformed Ship record fails the whole load instead of publishing
     * partial data.
     *
     * @throws IOException if the temporary fixture cannot be replaced
     */
    @Test
    void malformedShipRecordThrowsCheckedLoadException() throws IOException {
        Files.writeString(
                tempDir.resolve("ships.csv"),
                """
                        Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait
                        Federation,0,Class F Shuttle,Common,Smc,2,2,2,,
                        Federation,not-a-tier,U.S.S. Enterprise,Epic,Eng,50,50,50,,
                        """);

        GameDataLoadException exception = assertThrows(
                GameDataLoadException.class,
                () -> GameData.load(tempDir));

        assertEquals(tempDir.resolve("ships.csv"), exception.getPath());
    }

    /**
     * Verifies out-of-range integer Ship Tiers ({@code -1} and {@code 7}) are
     * rejected rather than silently becoming {@link Tier#None}.
     *
     * @throws IOException if the temporary fixture cannot be replaced
     */
    @Test
    void outOfRangeShipTierThrowsCheckedLoadExceptionAttributedToShipsCsv() throws IOException {
        for (int invalidTier : new int[] { -1, 7 }) {
            Files.writeString(
                    tempDir.resolve("ships.csv"),
                    "Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait\n"
                            + "Federation," + invalidTier + ",U.S.S. Enterprise,Epic,Eng,50,50,50,,\n");

            GameDataLoadException exception = assertThrows(
                    GameDataLoadException.class,
                    () -> GameData.load(tempDir));

            assertEquals(tempDir.resolve("ships.csv"), exception.getPath());
        }
    }

    /**
     * Verifies {@link Rarity#None} ({@code "Unknown"} in {@code ships.csv} and
     * {@code "None"} in {@code assignments.csv}) is rejected per file.
     *
     * @throws IOException if temporary fixtures cannot be replaced
     */
    @Test
    void rarityNoneIsRejectedInShipsAndAssignments() throws IOException {
        Files.writeString(
                tempDir.resolve("ships.csv"),
                """
                        Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait
                        Federation,6,U.S.S. Enterprise,Unknown,Eng,50,50,50,,
                        """);
        GameDataLoadException shipException = assertThrows(
                GameDataLoadException.class,
                () -> GameData.load(tempDir));
        assertEquals(tempDir.resolve("ships.csv"), shipException.getPath());

        Path assignmentsDir = Files.createDirectory(tempDir.resolve("bad-assignment-rarity"));
        copyFixtureFilesExcept(assignmentsDir);
        Files.writeString(
                assignmentsDir.resolve("assignments.csv"),
                """
                        Assignment,Rarity,Eng,Tac,Sci,Hours,Minutes
                        Chart the B'Tran Cluster,None,45,40,65,2,30
                        """);
        GameDataLoadException assignmentException = assertThrows(
                GameDataLoadException.class,
                () -> GameData.load(assignmentsDir));
        assertEquals(assignmentsDir.resolve("assignments.csv"), assignmentException.getPath());
    }

    /**
     * Verifies negative Ship stats are rejected and attributed to {@code ships.csv}.
     *
     * @throws IOException if temporary fixtures cannot be replaced
     */
    @Test
    void negativeShipStatsAreRejected() throws IOException {
        String[] badRows = {
                "Federation,6,U.S.S. Enterprise,Epic,Eng,-1,50,50,,",
                "Federation,6,U.S.S. Enterprise,Epic,Eng,50,-1,50,,",
                "Federation,6,U.S.S. Enterprise,Epic,Eng,50,50,-1,,"
        };
        for (String row : badRows) {
            Files.writeString(
                    tempDir.resolve("ships.csv"),
                    "Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait\n" + row + "\n");

            GameDataLoadException exception = assertThrows(
                    GameDataLoadException.class,
                    () -> GameData.load(tempDir));

            assertEquals(tempDir.resolve("ships.csv"), exception.getPath());
        }
    }

    /**
     * Verifies negative Assignment stats and durations are rejected and attributed
     * to {@code assignments.csv}.
     *
     * @throws IOException if temporary fixtures cannot be replaced
     */
    @Test
    void negativeAssignmentStatsAndDurationsAreRejected() throws IOException {
        String[] badRows = {
                "Chart the B'Tran Cluster,Uncommon,-1,40,65,2,30",
                "Chart the B'Tran Cluster,Uncommon,45,-1,65,2,30",
                "Chart the B'Tran Cluster,Uncommon,45,40,-1,2,30",
                "Chart the B'Tran Cluster,Uncommon,45,40,65,-1,30",
                "Chart the B'Tran Cluster,Uncommon,45,40,65,2,-1"
        };
        for (String row : badRows) {
            Files.writeString(
                    tempDir.resolve("assignments.csv"),
                    "Assignment,Rarity,Eng,Tac,Sci,Hours,Minutes\n" + row + "\n");

            GameDataLoadException exception = assertThrows(
                    GameDataLoadException.class,
                    () -> GameData.load(tempDir));

            assertEquals(tempDir.resolve("assignments.csv"), exception.getPath());
        }
    }

    /**
     * Verifies blank required keys are rejected across all five CSVs with exact
     * path attribution.
     *
     * @throws IOException if temporary fixtures cannot be created
     */
    @Test
    void blankRequiredKeysAreRejectedInEveryCsv() throws IOException {
        assertSingleFileFailure("traits.csv", "Trait,Attributes,Description\n   ,,Some description\n");
        assertSingleFileFailure("ships.csv",
                "Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait\nFederation,6,   ,Epic,Eng,50,50,50,,\n");
        assertSingleFileFailure("renamed.csv", "Old,New\n   ,U.S.S. Enterprise\n");
        assertSingleFileFailure("renamed.csv", "Old,New\nEnterprise Refit,   \n");
        assertSingleFileFailure("events.csv", "Event,Eng,Tac,Sci,Crit,Reward\n   ,0,10,0,5,None\n");
        assertSingleFileFailure("assignments.csv",
                "Assignment,Rarity,Eng,Tac,Sci,Hours,Minutes\n   ,Uncommon,45,40,65,2,30\n");
    }

    /**
     * Verifies duplicate case-folded keys are rejected across all five CSVs rather
     * than silently overwriting earlier rows.
     *
     * @throws IOException if temporary fixtures cannot be created
     */
    @Test
    void duplicateNormalizedKeysAreRejectedInEveryCsv() throws IOException {
        assertSingleFileFailure("traits.csv", """
                Trait,Attributes,Description
                Emergency Weapon Cycle,,First description
                emergency weapon cycle,,Second description
                """);
        assertSingleFileFailure("ships.csv", """
                Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait
                Federation,6,U.S.S. Enterprise,Epic,Eng,50,50,50,,
                Federation,6,u.s.s. enterprise,Epic,Eng,40,40,40,,
                """);
        assertSingleFileFailure("renamed.csv", """
                Old,New
                Enterprise Refit,U.S.S. Enterprise
                ENTERPRISE REFIT,U.S.S. Enterprise
                """);
        assertSingleFileFailure("events.csv", """
                Event,Eng,Tac,Sci,Crit,Reward
                First Contact Day,0,10,0,5,None
                first contact day,5,5,5,0,None
                """);
        assertSingleFileFailure("assignments.csv", """
                Assignment,Rarity,Eng,Tac,Sci,Hours,Minutes
                Chart the B'Tran Cluster,Uncommon,45,40,65,2,30
                CHART THE B'TRAN CLUSTER,Rare,50,50,50,1,0
                """);
    }

    /**
     * Verifies {@code traits.csv} rejects blank or {@code $}-only descriptions.
     *
     * @throws IOException if temporary fixtures cannot be created
     */
    @Test
    void emptyTraitDescriptionIsRejected() throws IOException {
        assertSingleFileFailure("traits.csv", "Trait,Attributes,Description\nEmergency Weapon Cycle,Passive,   \n");
        assertSingleFileFailure("traits.csv", "Trait,Attributes,Description\nEmergency Weapon Cycle,,$$$\n");
    }

    /**
     * Verifies signed Event stats and non-fatal cross-file Renamed Ship targets
     * remain accepted.
     *
     * @throws IOException           if temporary fixtures cannot be written
     * @throws GameDataLoadException if valid data fails to load
     */
    @Test
    void signedEventStatsAndUnmatchedRenamedTargetRemainAllowed() throws IOException, GameDataLoadException {
        Files.writeString(
                tempDir.resolve("events.csv"),
                """
                        Event,Eng,Tac,Sci,Crit,Reward
                        Ion Storm,-20,-10,15,-5,None
                        """);
        Files.writeString(
                tempDir.resolve("renamed.csv"),
                """
                        Old,New
                        Enterprise Refit,U.S.S. Enterprise
                        Legacy Ship,Ship Not In Override File
                        """);

        GameData loaded = GameData.load(tempDir);

        Event event = loaded.events().iterator().next();
        assertEquals("Ion Storm", event.name());
        assertEquals(-20, event.eng());
        assertEquals(-10, event.tac());
        assertEquals(15, event.sci());
        assertEquals(-5, event.critRate());
        assertNull(loaded.ship("Legacy Ship"));
    }

    /**
     * Verifies malformed quoting after a valid Ship record rejects the complete CSV
     * instead of publishing its prefix.
     *
     * @throws IOException if the temporary fixture cannot be replaced
     */
    @Test
    void malformedShipQuotingAfterValidRecordRejectsWholeFile() throws IOException {
        Files.writeString(
                tempDir.resolve("ships.csv"),
                """
                        Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait
                        Federation,0,Class F Shuttle,Common,Smc,2,2,2,,
                        Federation,6,"Unterminated Ship,Epic,Eng,50,50,50,,
                        """);

        GameDataLoadException exception = assertThrows(
                GameDataLoadException.class,
                () -> GameData.load(tempDir));

        assertEquals(tempDir.resolve("ships.csv"), exception.getPath());
    }

    /**
     * Verifies one malformed Event record fails the whole load instead of
     * publishing partial data.
     *
     * @throws IOException if the temporary fixture cannot be replaced
     */
    @Test
    void malformedEventRecordThrowsCheckedLoadException() throws IOException {
        Files.writeString(
                tempDir.resolve("events.csv"),
                """
                        Event,Eng,Tac,Sci,Crit,Reward
                        First Contact Day,0,10,0,5,None
                        Broken Event,not-eng,0,0,0,None
                        """);

        GameDataLoadException exception = assertThrows(GameDataLoadException.class, () -> GameData.load(tempDir));

        assertEquals(tempDir.resolve("events.csv"), exception.getPath());
    }

    /**
     * Verifies one malformed Assignment record fails the whole load instead of
     * publishing partial data.
     *
     * @throws IOException if the temporary fixture cannot be replaced
     */
    @Test
    void malformedAssignmentRecordThrowsCheckedLoadException() throws IOException {
        Files.writeString(
                tempDir.resolve("assignments.csv"),
                """
                        Assignment,Rarity,Eng,Tac,Sci,Hours,Minutes
                        Chart the B'Tran Cluster,Uncommon,45,40,65,2,30
                        Broken Assignment,Rare,not-eng,0,0,1,0
                        """);

        GameDataLoadException exception = assertThrows(GameDataLoadException.class, () -> GameData.load(tempDir));

        assertEquals(tempDir.resolve("assignments.csv"), exception.getPath());
    }

    /**
     * Verifies builder-made data has the same lookup, rename, and immutable trait
     * resolution behavior as CSV data, preserves exact Ship identity when traits
     * are unchanged, supports Events and Assignment Templates, and eagerly rejects
     * invalid arguments.
     */
    @Test
    void builderMatchesDirectoryLoadedLookupAndTraitResolutionBehavior() {
        StarshipTrait unresolvedInputTrait = StarshipTrait.named(TRAIT_NAME.toLowerCase(Locale.ROOT));
        Ship resolvedByBuilder = ship(CURRENT_SHIP_NAME, unresolvedInputTrait);
        Ship unmatchedShip = ship("U.S.S. Unmatched", "Unknown Trait");
        StarshipTrait preResolved = new StarshipTrait(TRAIT_NAME, "Custom", "Pre-resolved description");
        Ship preResolvedShip = ship("U.S.S. PreResolved", preResolved);
        Ship traitlessShip = ship("U.S.S. Plain", StarshipTrait.none());
        Event originalEvent = new Event("First Contact Day", 0, 10, 0, 5, EventReward.None);
        Event updatedEvent = new Event("first contact day", -5, 15, 5, 10, EventReward.DilithiumM);
        AssignmentTemplate originalTemplate = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        AssignmentTemplate updatedTemplate = new AssignmentTemplate(
                "CHART THE B'TRAN CLUSTER", Rarity.Rare, 50, 55, 70, 3, 15);

        StarshipTrait loadedTrait = gameData.ship(CURRENT_SHIP_NAME).getTrait();
        GameData builtData = GameData.builder()
                .ships(List.of(resolvedByBuilder, unmatchedShip, preResolvedShip, traitlessShip))
                .renamedShips(Map.of(OLD_SHIP_NAME, CURRENT_SHIP_NAME))
                .traits(List.of(loadedTrait))
                .events(List.of(originalEvent, updatedEvent))
                .assignmentTemplates(List.of(originalTemplate, updatedTemplate))
                .build();

        Ship builtResolved = builtData.ship("u.s.s. enterprise");
        assertNotNull(builtResolved);
        assertSame(builtResolved, builtData.ship("ENTERPRISE REFIT"));
        assertNotSame(resolvedByBuilder, builtResolved);
        assertEquals(unresolvedInputTrait, resolvedByBuilder.getTrait());
        assertEquals(loadedTrait, builtResolved.getTrait());
        assertEquals(resolvedByBuilder.getName(), builtResolved.getName());
        assertEquals(resolvedByBuilder.getFaction(), builtResolved.getFaction());
        assertEquals(resolvedByBuilder.getTier(), builtResolved.getTier());
        assertEquals(resolvedByBuilder.getRarity(), builtResolved.getRarity());
        assertEquals(resolvedByBuilder.getRole(), builtResolved.getRole());
        assertEquals(resolvedByBuilder.getEng(), builtResolved.getEng());
        assertEquals(resolvedByBuilder.getTac(), builtResolved.getTac());
        assertEquals(resolvedByBuilder.getSci(), builtResolved.getSci());
        assertEquals(resolvedByBuilder.getSpecialAbility(), builtResolved.getSpecialAbility());

        assertSame(unmatchedShip, builtData.ship("U.S.S. Unmatched"));
        assertSame(preResolvedShip, builtData.ship("U.S.S. PreResolved"));
        assertSame(traitlessShip, builtData.ship("U.S.S. Plain"));
        assertNull(builtData.ship("U.S.S. Definitely Not A Ship"));
        assertEquals(StarshipTrait.named("Unknown Trait"), unmatchedShip.getTrait());
        assertEquals(preResolved, preResolvedShip.getTrait());
        assertSame(StarshipTrait.none(), traitlessShip.getTrait());

        assertEquals(List.of(updatedEvent), List.copyOf(builtData.events()));
        assertEquals(List.of(updatedTemplate), List.copyOf(builtData.assignmentTemplates()));

        assertThrows(NullPointerException.class, () -> GameData.builder().ships(null));
        assertThrows(NullPointerException.class, () -> GameData.builder().ships(Arrays.asList((Ship) null)));
        assertThrows(NullPointerException.class, () -> GameData.builder().traits(null));
        assertThrows(NullPointerException.class, () -> GameData.builder().traits(Arrays.asList((StarshipTrait) null)));
        assertThrows(IllegalArgumentException.class, () -> GameData.builder().traits(List.of(StarshipTrait.none())));
        assertThrows(NullPointerException.class, () -> GameData.builder().events(null));
        assertThrows(NullPointerException.class, () -> GameData.builder().events(Arrays.asList((Event) null)));
        assertThrows(NullPointerException.class, () -> GameData.builder().assignmentTemplates(null));
        assertThrows(NullPointerException.class,
                () -> GameData.builder().assignmentTemplates(Arrays.asList((AssignmentTemplate) null)));
    }

    /**
     * Verifies directory loading resolves a Ship's Starship Trait into structured
     * domain text with {@code \n} line breaks and no HTML tags, while unresolved
     * trait names fall back to {@link StarshipTrait#named(String)}.
     *
     * @throws IOException           if temporary fixtures cannot be replaced
     * @throws GameDataLoadException if valid data fails to load
     */
    @Test
    void loadedShipHasStructuredStarshipTraitWithoutHtmlAndUnresolvedFallback()
            throws IOException, GameDataLoadException {
        Files.writeString(
                tempDir.resolve("traits.csv"),
                """
                        Trait,Attributes,Description
                        Emergency Response,Passive,Line one.$$ * Bullet one$$ * Bullet two
                        """);
        Files.writeString(
                tempDir.resolve("ships.csv"),
                """
                        Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait
                        Federation,6,U.S.S. Resolved,Epic,Eng,50,50,50,,Emergency Response
                        Federation,6,U.S.S. Unresolved,Epic,Eng,50,50,50,,Majority – Minority
                        Federation,6,U.S.S. NoTrait,Epic,Eng,50,50,50,,
                        """);

        GameData loaded = GameData.load(tempDir);

        StarshipTrait resolved = loaded.ship("U.S.S. Resolved").getTrait();
        assertEquals("Emergency Response", resolved.name());
        assertEquals("Passive", resolved.attributes());
        assertEquals("Line one.\n\n * Bullet one\n\n * Bullet two", resolved.description());
        assertFalse(resolved.description().contains("<html>"));
        assertFalse(resolved.description().contains("$"));

        StarshipTrait unresolved = loaded.ship("U.S.S. Unresolved").getTrait();
        assertEquals(StarshipTrait.named("Majority – Minority"), unresolved);
        assertTrue(unresolved.isPresent());
        assertFalse(unresolved.hasAttributes());
        assertFalse(unresolved.hasDescription());

        assertSame(StarshipTrait.none(), loaded.ship("U.S.S. NoTrait").getTrait());
    }

    /**
     * Verifies directory loading resolves a Ship's Starship Trait through the
     * supplied trait data without HTML wrapping.
     */
    @Test
    void loadedShipHasResolvedStarshipTrait() {
        StarshipTrait trait = gameData.ship(CURRENT_SHIP_NAME).getTrait();

        assertEquals(TRAIT_NAME, trait.name());
        assertEquals("", trait.attributes());
        assertEquals("Fires faster while Emergency Power to Weapons is active.", trait.description());
        assertFalse(trait.description().contains("<html>"));
    }

    /**
     * Verifies Starship Trait production and lookup use the same locale-stable key
     * under a Turkish default locale.
     *
     * @throws IOException           if the temporary fixture cannot be replaced
     * @throws GameDataLoadException if the complete fixture cannot be loaded
     */
    @Test
    void starshipTraitLookupIsStableUnderTurkishDefaultLocale() throws IOException, GameDataLoadException {
        Files.writeString(
                tempDir.resolve("traits.csv"),
                """
                        Trait,Attributes,Description
                        Improved Gravity Well,,Resolved trait description
                        """);
        Files.writeString(
                tempDir.resolve("ships.csv"),
                """
                        Faction,Tier,Name,Rarity,Type,Eng,Tac,Sci,Bonus,Trait
                        Federation,6,Locale Test Ship,Epic,Eng,50,50,50,,Improved Gravity Well
                        """);
        Locale previousLocale = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));

            GameData localizedData = GameData.load(tempDir);

            assertEquals(
                    "Resolved trait description",
                    localizedData.ship("Locale Test Ship").getTrait().description());
        } finally {
            Locale.setDefault(previousLocale);
        }
    }

    /**
     * Verifies the bundled production data remains loadable and non-trivial.
     *
     * @throws GameDataLoadException if the bundled data cannot be loaded
     */
    @Test
    void bundledDataLoadsWithShipsEventsAndAssignments() throws GameDataLoadException {
        Path bundledDataDirectory = Path.of(System.getProperty("user.dir"), "data");

        GameData bundledData = GameData.load(bundledDataDirectory);

        assertTrue(bundledData.ships().size() > 100);
        assertFalse(bundledData.events().isEmpty());
        assertFalse(bundledData.assignmentTemplates().isEmpty());
    }

    /**
     * Verifies bundled Windows punctuation survives the production UTF-8 decoding
     * path and bundled traits carry canonical domain text without HTML tags.
     *
     * @throws GameDataLoadException if the bundled data cannot be loaded
     */
    @Test
    void bundledDataPreservesWindowsPunctuation() throws GameDataLoadException {
        Path bundledDataDirectory = Path.of(System.getProperty("user.dir"), "data");

        GameData bundledData = GameData.load(bundledDataDirectory);

        assertTrue(bundledData.assignmentTemplates().stream()
                .anyMatch(template -> template.name()
                        .equals("Divert Comet Approaching Trade-Partner’s Planet")));
        assertEquals(
                StarshipTrait.named("Majority – Minority"),
                bundledData.ship("Tellarite Pralim Flight-Deck Assault Cruiser (T6)").getTrait());
        StarshipTrait qehpuTrait = bundledData.ship("Advanced Light Cruiser (T6)").getTrait();
        assertTrue(qehpuTrait.description().contains("QeHpu’"));
        assertFalse(qehpuTrait.description().contains("<html>"));
        StarshipTrait jemHadarTrait = bundledData.ship("Jem'Hadar Light Battlecruiser [T6]").getTrait();
        assertTrue(jemHadarTrait.description().contains("ally’s help"));
        assertFalse(jemHadarTrait.description().contains("<html>"));
    }

    /**
     * Verifies a legacy Windows-1252 download is decoded explicitly rather than
     * with UTF-8 replacement characters.
     *
     * @throws IOException           if the temporary Assignment fixture cannot be
     *                               replaced
     * @throws GameDataLoadException if the complete fixture cannot be loaded
     */
    @Test
    void legacyWindows1252GameDataDecodesWithoutReplacement() throws IOException, GameDataLoadException {
        String assignmentName = "Divert Comet Approaching Trade-Partner’s Planet";
        String csv = "Assignment,Rarity,Eng,Tac,Sci,Hours,Minutes\n"
                + assignmentName + ",Uncommon,45,40,65,2,30\n";
        Files.write(tempDir.resolve("assignments.csv"), csv.getBytes(Charset.forName("windows-1252")));

        GameData legacyData = GameData.load(tempDir);

        assertEquals(assignmentName, legacyData.assignmentTemplates().iterator().next().name());
    }

    /**
     * Replaces one CSV file in an isolated copy of the valid fixture directory and
     * asserts that loading fails with {@link GameDataLoadException} attributed to
     * that exact file.
     *
     * @param filename   CSV filename to replace
     * @param csvContent invalid CSV text
     * @throws IOException if the temporary fixture directory cannot be prepared
     */
    private void assertSingleFileFailure(String filename, String csvContent) throws IOException {
        Path caseDir = Files.createTempDirectory(tempDir, "invalid-");
        copyFixtureFilesExcept(caseDir);
        Path targetFile = caseDir.resolve(filename);
        Files.writeString(targetFile, csvContent);

        GameDataLoadException exception = assertThrows(
                GameDataLoadException.class,
                () -> GameData.load(caseDir));

        assertEquals(targetFile, exception.getPath());
    }

    /**
     * Copies all fixture files except any names explicitly omitted.
     *
     * @param omittedFiles fixture filenames not to copy
     * @throws IOException if a fixture is absent or cannot be copied
     */
    private void copyFixtureFilesExcept(String... omittedFiles) throws IOException {
        copyFixtureFilesExcept(tempDir, omittedFiles);
    }

    /**
     * Copies fixture files into a caller-selected temporary directory.
     *
     * @param destination  temporary directory receiving the fixtures
     * @param omittedFiles fixture filenames not to copy
     * @throws IOException if a fixture is absent or cannot be copied
     */
    private void copyFixtureFilesExcept(Path destination, String... omittedFiles) throws IOException {
        List<String> omitted = List.of(omittedFiles);
        for (String filename : FIXTURE_FILES) {
            if (omitted.contains(filename)) {
                continue;
            }
            try (InputStream fixture = getClass().getResourceAsStream("/gamedata/" + filename)) {
                if (fixture == null) {
                    throw new IOException("Missing test fixture: " + filename);
                }
                Files.copy(fixture, destination.resolve(filename));
            }
        }
    }
}
