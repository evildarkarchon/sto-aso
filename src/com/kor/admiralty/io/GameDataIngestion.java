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
import com.kor.admiralty.enums.EventReward;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Package-private CSV ingestion pipeline for {@link GameData}. Reads all
 * required CSV files completely, decodes UTF-8 with Windows-1252 fallback,
 * enforces strict per-file validation, and folds lookup keys in one pass.
 */
final class GameDataIngestion {

    private static final Charset LEGACY_GAME_DATA_CHARSET = Charset.forName("windows-1252");
    private static final CSVFormat GAME_DATA_CSV_FORMAT = CSVFormat.EXCEL.builder()
            .setHeader()
            .setSkipHeaderRecord(true)
            .get();

    private static final List<String> TRAIT_HEADERS = List.of("Trait", "Attributes", "Description");
    private static final List<String> SHIP_HEADERS = List.of(
            "Faction", "Tier", "Name", "Rarity", "Type", "Eng", "Tac", "Sci", "Bonus", "Trait");
    private static final List<String> RENAMED_HEADERS = List.of("Old", "New");
    private static final List<String> EVENT_HEADERS = List.of("Event", "Eng", "Tac", "Sci", "Crit", "Reward");
    private static final List<String> ASSIGNMENT_HEADERS = List.of(
            "Assignment", "Rarity", "Eng", "Tac", "Sci", "Hours", "Minutes");

    private GameDataIngestion() {
    }

    /**
     * Loads and validates all five canonical GameData CSV files from a directory,
     * reading every file completely before parsing so partial data cannot be
     * observed on failure.
     *
     * @param directory directory containing the five required GameData CSV files
     * @return completely parsed and normalized GameData maps
     * @throws GameDataLoadException if any required file is missing, unreadable,
     *                               empty, or fails validation
     */
    static LoadedGameData load(Path directory) throws GameDataLoadException {
        Path shipsFile = directory.resolve(GameDataFiles.SHIPS);
        Path renamedFile = directory.resolve(GameDataFiles.RENAMED);
        Path traitsFile = directory.resolve(GameDataFiles.TRAITS);
        Path eventsFile = directory.resolve(GameDataFiles.EVENTS);
        Path assignmentsFile = directory.resolve(GameDataFiles.ASSIGNMENTS);

        String shipsCsv = readRequiredFile(shipsFile);
        String renamedCsv = readRequiredFile(renamedFile);
        String traitsCsv = readRequiredFile(traitsFile);
        String eventsCsv = readRequiredFile(eventsFile);
        String assignmentsCsv = readRequiredFile(assignmentsFile);

        SortedMap<String, StarshipTrait> traits = parseTraits(traitsFile, traitsCsv);
        SortedMap<String, Ship> ships = parseShips(shipsFile, shipsCsv, traits);
        SortedMap<String, String> renamed = parseRenamedShips(renamedFile, renamedCsv);
        SortedMap<String, Event> events = parseEvents(eventsFile, eventsCsv);
        SortedMap<String, AssignmentTemplate> assignmentTemplates =
                parseAssignmentTemplates(assignmentsFile, assignmentsCsv);

        return new LoadedGameData(ships, renamed, events, assignmentTemplates);
    }

    /**
     * Returns a locale-stable lookup key case-folded with {@link Locale#ROOT}.
     *
     * @param value name to fold
     * @return case-folded key
     */
    static String normalizeKey(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    /**
     * Resolves a Ship's Starship Trait against case-folded reference traits when
     * the Ship carries a name-only trait, preserving absent, unmatched, or
     * already-resolved traits.
     *
     * @param current Ship's current Starship Trait, or {@code null}
     * @param traits  case-folded Starship Trait names mapped to canonical traits
     * @return resolved non-null Starship Trait
     */
    static StarshipTrait resolveStarshipTrait(StarshipTrait current, Map<String, StarshipTrait> traits) {
        if (current == null || !current.isPresent()) {
            return StarshipTrait.none();
        }
        if (current.hasAttributes() || current.hasDescription()) {
            return current;
        }
        StarshipTrait resolved = traits.get(normalizeKey(current.name()));
        return resolved != null ? resolved : current;
    }

    /**
     * Parses {@code traits.csv} into canonical {@link StarshipTrait} records
     * with {@code $} line breaks normalized to {@code \n}.
     *
     * @param file       path to {@code traits.csv} for failure attribution
     * @param csvContent decoded CSV text
     * @return traits keyed by case-folded trait name
     * @throws GameDataLoadException if parsing or validation fails
     */
    private static SortedMap<String, StarshipTrait> parseTraits(Path file, String csvContent)
            throws GameDataLoadException {
        SortedMap<String, StarshipTrait> traits = new TreeMap<>();
        parseCsv(file, csvContent, TRAIT_HEADERS, traits, record -> {
            String name = requireNonBlank(record.get("Trait"), "Trait");
            String attributes = record.get("Attributes").trim();
            String description = requireNonBlank(record.get("Description").replace('$', '\n'), "Description");
            StarshipTrait trait = new StarshipTrait(name, attributes, description);
            putUnique(traits, normalizeKey(trait.name()), trait, "Starship Trait");
        });
        return traits;
    }

    /**
     * Parses {@code ships.csv} and resolves each Ship's Starship Trait against
     * already-parsed traits, falling back to {@link StarshipTrait#named(String)}
     * when a trait name is unresolved.
     *
     * @param file       path to {@code ships.csv} for failure attribution
     * @param csvContent decoded CSV text
     * @param traits     case-folded Starship Traits loaded from {@code traits.csv}
     * @return Ships keyed by case-folded Ship name
     * @throws GameDataLoadException if parsing or validation fails
     */
    private static SortedMap<String, Ship> parseShips(
            Path file,
            String csvContent,
            Map<String, StarshipTrait> traits) throws GameDataLoadException {
        SortedMap<String, Ship> ships = new TreeMap<>();
        parseCsv(file, csvContent, SHIP_HEADERS, ships, record -> {
            ShipFaction faction = ShipFaction.valueOf(record.get("Faction").trim());
            Tier tier = parseTier(record.get("Tier").trim());
            Rarity rarity = Rarity.fromString(record.get("Rarity").trim());
            if (rarity == Rarity.None) {
                throw new IllegalArgumentException("Ship Rarity must not be None");
            }
            Role role = Role.valueOf(record.get("Type").trim());
            // Normalize smart apostrophes potentially introduced by spreadsheet exports.
            String name = requireNonBlank(record.get("Name").replace('’', '\''), "Name");
            int eng = parseNonNegativeInt(record.get("Eng"), "Eng");
            int tac = parseNonNegativeInt(record.get("Tac"), "Tac");
            int sci = parseNonNegativeInt(record.get("Sci"), "Sci");
            SpecialAbility ability = SpecialAbility.parse(record.get("Bonus"));
            StarshipTrait trait = resolveStarshipTrait(StarshipTrait.named(record.get("Trait")), traits);
            Ship ship = new Ship(faction, tier, rarity, role, name, eng, tac, sci, ability, trait);
            putUnique(ships, normalizeKey(ship.getName()), ship, "Ship");
        });
        return ships;
    }

    /**
     * Parses {@code renamed.csv} and folds both old and new Ship names in one pass.
     *
     * @param file       path to {@code renamed.csv} for failure attribution
     * @param csvContent decoded CSV text
     * @return case-folded old names mapped to case-folded current names
     * @throws GameDataLoadException if parsing or validation fails
     */
    private static SortedMap<String, String> parseRenamedShips(Path file, String csvContent)
            throws GameDataLoadException {
        SortedMap<String, String> renamed = new TreeMap<>();
        parseCsv(file, csvContent, RENAMED_HEADERS, renamed, record -> {
            String oldName = requireNonBlank(record.get("Old"), "Old");
            String newName = requireNonBlank(record.get("New"), "New");
            putUnique(renamed, normalizeKey(oldName), normalizeKey(newName), "Renamed Ship");
        });
        return renamed;
    }

    /**
     * Parses {@code events.csv}, allowing signed Event stat and critical-rate
     * modifiers.
     *
     * @param file       path to {@code events.csv} for failure attribution
     * @param csvContent decoded CSV text
     * @return Events keyed by case-folded Event name
     * @throws GameDataLoadException if parsing or validation fails
     */
    private static SortedMap<String, Event> parseEvents(Path file, String csvContent)
            throws GameDataLoadException {
        SortedMap<String, Event> events = new TreeMap<>();
        parseCsv(file, csvContent, EVENT_HEADERS, events, record -> {
            String name = requireNonBlank(record.get("Event"), "Event");
            int eng = Integer.parseInt(record.get("Eng").trim());
            int tac = Integer.parseInt(record.get("Tac").trim());
            int sci = Integer.parseInt(record.get("Sci").trim());
            int critRate = Integer.parseInt(record.get("Crit").trim());
            EventReward reward = EventReward.valueOf(record.get("Reward").trim());
            Event event = new Event(name, eng, tac, sci, critRate, reward);
            putUnique(events, normalizeKey(event.name()), event, "Event");
        });
        return events;
    }

    /**
     * Parses {@code assignments.csv}, normalizing en-dashes in Assignment Template
     * names and rejecting invalid Rarity or negative stats and durations.
     *
     * @param file       path to {@code assignments.csv} for failure attribution
     * @param csvContent decoded CSV text
     * @return Assignment Templates keyed by case-folded template name
     * @throws GameDataLoadException if parsing or validation fails
     */
    private static SortedMap<String, AssignmentTemplate> parseAssignmentTemplates(Path file, String csvContent)
            throws GameDataLoadException {
        SortedMap<String, AssignmentTemplate> assignmentTemplates = new TreeMap<>();
        parseCsv(file, csvContent, ASSIGNMENT_HEADERS, assignmentTemplates, record -> {
            // Normalize en-dashes potentially introduced by spreadsheet exports.
            String name = requireNonBlank(record.get("Assignment").replace('–', '-'), "Assignment");
            Rarity rarity = Rarity.valueOf(record.get("Rarity").trim());
            if (rarity == Rarity.None) {
                throw new IllegalArgumentException("Assignment Template Rarity must not be None");
            }
            int eng = parseNonNegativeInt(record.get("Eng"), "Eng");
            int tac = parseNonNegativeInt(record.get("Tac"), "Tac");
            int sci = parseNonNegativeInt(record.get("Sci"), "Sci");
            int hours = parseNonNegativeInt(record.get("Hours"), "Hours");
            int minutes = parseNonNegativeInt(record.get("Minutes"), "Minutes");
            AssignmentTemplate template = new AssignmentTemplate(name, rarity, eng, tac, sci, hours, minutes);
            putUnique(assignmentTemplates, normalizeKey(template.name()), template, "Assignment Template");
        });
        return assignmentTemplates;
    }

    /**
     * Parses one CSV file, validates its required header columns and non-empty
     * entry count, and attributes every I/O or validation failure to {@code file}.
     *
     * @param file            CSV source path
     * @param csvContent      decoded CSV text
     * @param requiredHeaders column names that must be present in the header
     * @param destination     map populated by {@code recordConsumer}
     * @param recordConsumer  row parser and validator
     * @throws GameDataLoadException if parsing fails, headers are missing, or no
     *                               entries are produced
     */
    private static void parseCsv(
            Path file,
            String csvContent,
            List<String> requiredHeaders,
            Map<?, ?> destination,
            Consumer<CSVRecord> recordConsumer) throws GameDataLoadException {
        try (CSVParser parser = GAME_DATA_CSV_FORMAT.parse(new StringReader(csvContent))) {
            Map<String, Integer> headerMap = parser.getHeaderMap();
            if (headerMap == null) {
                throw new IllegalArgumentException("Missing CSV header row");
            }
            for (String requiredHeader : requiredHeaders) {
                if (!headerMap.containsKey(requiredHeader)) {
                    throw new IllegalArgumentException("Missing required CSV column: " + requiredHeader);
                }
            }
            for (CSVRecord record : parser) {
                recordConsumer.accept(record);
            }
        } catch (IOException | RuntimeException cause) {
            throw new GameDataLoadException(file, cause);
        }
        if (destination.isEmpty()) {
            throw new GameDataLoadException(
                    file,
                    new IllegalArgumentException("Required GameData file contains no entries"));
        }
    }

    /**
     * Reads a required file completely before parsing so mid-read I/O cannot
     * produce partial GameData.
     *
     * @param file required CSV file
     * @return decoded CSV contents
     * @throws GameDataLoadException if the file cannot be read completely
     */
    private static String readRequiredFile(Path file) throws GameDataLoadException {
        try {
            return decodeGameData(Files.readAllBytes(file));
        } catch (IOException | SecurityException cause) {
            throw new GameDataLoadException(file, cause);
        }
    }

    /**
     * Decodes normalized UTF-8 data while retaining compatibility with legacy
     * Windows-1252 update sources.
     *
     * @param bytes complete CSV bytes
     * @return decoded CSV text without replacement characters
     */
    private static String decodeGameData(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException legacyEncoding) {
            // The configured upstream still publishes several historical CSVs as Windows-1252.
            return LEGACY_GAME_DATA_CHARSET.decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    private static Tier parseTier(String value) {
        int tierNumber = Integer.parseInt(value);
        return switch (tierNumber) {
            case 0 -> Tier.SmallCraft;
            case 1 -> Tier.Tier1;
            case 2 -> Tier.Tier2;
            case 3 -> Tier.Tier3;
            case 4 -> Tier.Tier4;
            case 5 -> Tier.Tier5;
            case 6 -> Tier.Tier6;
            default -> throw new IllegalArgumentException(
                    "Ship Tier must be between 0 and 6; received " + tierNumber);
        };
    }

    private static String requireNonBlank(String value, String fieldName) {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }

    private static int parseNonNegativeInt(String rawValue, String fieldName) {
        int value = Integer.parseInt(rawValue.trim());
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must be non-negative; received " + value);
        }
        return value;
    }

    private static <V> void putUnique(
            SortedMap<String, V> destination,
            String key,
            V value,
            String entityLabel) {
        if (destination.putIfAbsent(key, value) != null) {
            throw new IllegalArgumentException("Duplicate " + entityLabel + " key: " + key);
        }
    }

    /**
     * Package-private carrier for completely parsed and normalized GameData maps.
     */
    record LoadedGameData(
            SortedMap<String, Ship> ships,
            SortedMap<String, String> renamedShips,
            SortedMap<String, Event> events,
            SortedMap<String, AssignmentTemplate> assignmentTemplates) {
    }
}
