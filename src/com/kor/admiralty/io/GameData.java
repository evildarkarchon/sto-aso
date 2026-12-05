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
import com.kor.admiralty.beans.StarshipTrait;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Owns the application's read-only reference-data structure and immutable
 * canonical reference values.
 */
public final class GameData {

    private final SortedMap<String, Ship> shipsByName;
    private final SortedMap<String, String> renamedShips;
    private final SortedMap<String, Event> eventsByName;
    private final SortedMap<String, AssignmentTemplate> assignmentTemplatesByName;

    /**
     * Captures fully loaded maps so callers can never observe an in-progress
     * directory load.
     *
     * @param shipsByName               Ships keyed by case-folded current name
     * @param renamedShips              case-folded old names mapped to case-folded current
     *                                  names
     * @param eventsByName              Events keyed by case-folded name
     * @param assignmentTemplatesByName Assignment Templates keyed by case-folded name
     */
    private GameData(
            SortedMap<String, Ship> shipsByName,
            SortedMap<String, String> renamedShips,
            SortedMap<String, Event> eventsByName,
            SortedMap<String, AssignmentTemplate> assignmentTemplatesByName) {
        this.shipsByName = immutableCopy(shipsByName);
        this.renamedShips = immutableCopy(renamedShips);
        this.eventsByName = immutableCopy(eventsByName);
        this.assignmentTemplatesByName = immutableCopy(assignmentTemplatesByName);
    }

    /**
     * Reports whether the supplied directory contains the canonical Ships marker
     * file used to identify a GameData directory.
     *
     * @param directory candidate directory to inspect
     * @return {@code true} when {@code ships.csv} exists as a regular file inside
     *         {@code directory}
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    public static boolean hasDataDirectoryMarker(Path directory) {
        Objects.requireNonNull(directory, "directory");
        return Files.isRegularFile(directory.resolve(GameDataFiles.SHIPS));
    }

    /**
     * Loads all required reference-data CSVs from a directory, with traits parsed
     * before Ships.
     *
     * @param directory directory containing the five required GameData files
     * @return completely loaded GameData
     * @throws GameDataLoadException if a required file is missing, unreadable, or
     *                               fails validation
     */
    public static GameData load(Path directory) throws GameDataLoadException {
        Objects.requireNonNull(directory, "directory");
        GameDataIngestion.LoadedGameData loaded = GameDataIngestion.load(directory);
        return new GameData(
                loaded.ships(),
                loaded.renamedShips(),
                loaded.events(),
                loaded.assignmentTemplates());
    }

    /**
     * Creates an in-memory builder for tests and other callers that already own
     * reference values.
     *
     * @return an empty GameData builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Copies and freezes a sorted map.
     *
     * @param values sorted values to copy
     * @return an unmodifiable sorted-map copy
     */
    private static <K, V> SortedMap<K, V> immutableCopy(SortedMap<K, V> values) {
        return Collections.unmodifiableSortedMap(new TreeMap<K, V>(values));
    }

    /**
     * Looks up a Ship case-insensitively and follows one Renamed Ship entry when
     * present.
     *
     * @param name current or old Ship name; null is treated as unknown
     * @return the current Ship, or null when the name is unknown
     */
    public Ship ship(String name) {
        if (name == null) {
            return null;
        }
        String normalizedName = GameDataIngestion.normalizeKey(name);
        String currentName = renamedShips.get(normalizedName);
        return shipsByName.get(currentName == null ? normalizedName : currentName);
    }

    /**
     * Returns every Ship in case-insensitive name order.
     *
     * @return an unmodifiable collection backed by this GameData instance
     */
    public Collection<Ship> ships() {
        return shipsByName.values();
    }

    /**
     * Returns every Event in case-insensitive name order.
     *
     * @return an unmodifiable collection backed by this GameData instance
     */
    public Collection<Event> events() {
        return eventsByName.values();
    }

    /**
     * Returns every Assignment Template in case-insensitive name order.
     *
     * @return an unmodifiable collection backed by this GameData instance
     */
    public Collection<AssignmentTemplate> assignmentTemplates() {
        return assignmentTemplatesByName.values();
    }

    /**
     * Builds GameData from caller-supplied Ships, Renamed Ship entries, Starship
     * Traits, Events, and Assignment Templates.
     */
    public static final class Builder {

        private final List<Ship> ships = new ArrayList<Ship>();
        private final SortedMap<String, String> renamedShips = new TreeMap<String, String>();
        private final SortedMap<String, StarshipTrait> traits = new TreeMap<String, StarshipTrait>();
        private final SortedMap<String, Event> events = new TreeMap<String, Event>();
        private final SortedMap<String, AssignmentTemplate> assignmentTemplates =
                new TreeMap<String, AssignmentTemplate>();

        private Builder() {
        }

        /**
         * Adds canonical Ships keyed on build by case-folded Ship name.
         *
         * @param ships non-null collection of non-null Ships to include
         * @return this builder
         * @throws NullPointerException if {@code ships} or any element is {@code null}
         */
        public Builder ships(Collection<? extends Ship> ships) {
            Objects.requireNonNull(ships, "ships");
            List<Ship> validated = new ArrayList<Ship>(ships.size());
            for (Ship ship : ships) {
                validated.add(Objects.requireNonNull(ship, "ship"));
            }
            this.ships.addAll(validated);
            return this;
        }

        /**
         * Adds old-to-current Renamed Ship entries, case-folding both names with
         * {@link Locale#ROOT}.
         *
         * @param renamedShips old names mapped to current names
         * @return this builder
         */
        public Builder renamedShips(Map<String, String> renamedShips) {
            for (Map.Entry<String, String> entry : Objects.requireNonNull(renamedShips, "renamedShips").entrySet()) {
                String oldName = Objects.requireNonNull(entry.getKey(), "renamedShips key");
                String currentName = Objects.requireNonNull(entry.getValue(), "renamedShips value");
                this.renamedShips.put(
                        GameDataIngestion.normalizeKey(oldName),
                        GameDataIngestion.normalizeKey(currentName));
            }
            return this;
        }

        /**
         * Adds canonical Starship Traits keyed internally by case-folded trait name.
         *
         * @param traits non-null collection of present Starship Traits
         * @return this builder
         * @throws NullPointerException     if {@code traits} or any element is {@code null}
         * @throws IllegalArgumentException if any element is not present
         */
        public Builder traits(Collection<StarshipTrait> traits) {
            Objects.requireNonNull(traits, "traits");
            for (StarshipTrait trait : traits) {
                Objects.requireNonNull(trait, "trait");
                if (!trait.isPresent()) {
                    throw new IllegalArgumentException("StarshipTrait must be present");
                }
                this.traits.put(GameDataIngestion.normalizeKey(trait.name()), trait);
            }
            return this;
        }

        /**
         * Adds canonical Events keyed internally by case-folded Event name using
         * last-wins semantics.
         *
         * @param events non-null collection of non-null Events
         * @return this builder
         * @throws NullPointerException if {@code events} or any element is {@code null}
         */
        public Builder events(Collection<Event> events) {
            Objects.requireNonNull(events, "events");
            List<Event> validated = new ArrayList<Event>(events.size());
            for (Event event : events) {
                validated.add(Objects.requireNonNull(event, "event"));
            }
            for (Event event : validated) {
                this.events.put(GameDataIngestion.normalizeKey(event.name()), event);
            }
            return this;
        }

        /**
         * Adds canonical Assignment Templates keyed internally by case-folded
         * template name using last-wins semantics.
         *
         * @param assignmentTemplates non-null collection of non-null Assignment Templates
         * @return this builder
         * @throws NullPointerException if {@code assignmentTemplates} or any element is {@code null}
         */
        public Builder assignmentTemplates(Collection<AssignmentTemplate> assignmentTemplates) {
            Objects.requireNonNull(assignmentTemplates, "assignmentTemplates");
            List<AssignmentTemplate> validated = new ArrayList<AssignmentTemplate>(assignmentTemplates.size());
            for (AssignmentTemplate template : assignmentTemplates) {
                validated.add(Objects.requireNonNull(template, "assignmentTemplate"));
            }
            for (AssignmentTemplate template : validated) {
                this.assignmentTemplates.put(GameDataIngestion.normalizeKey(template.name()), template);
            }
            return this;
        }

        /**
         * Resolves supplied Ship trait names against builder traits without mutating
         * input Ships, preserving the supplied {@link Ship} reference whenever its
         * trait is unchanged, and creates read-only GameData.
         *
         * @return read-only GameData containing immutable reference models
         */
        public GameData build() {
            SortedMap<String, Ship> shipsByName = new TreeMap<String, Ship>();
            for (Ship ship : ships) {
                StarshipTrait resolved = GameDataIngestion.resolveStarshipTrait(ship.getTrait(), traits);
                Ship resolvedShip = resolved.equals(ship.getTrait())
                        ? ship
                        : new Ship(
                                ship.getFaction(),
                                ship.getTier(),
                                ship.getRarity(),
                                ship.getRole(),
                                ship.getName(),
                                ship.getEng(),
                                ship.getTac(),
                                ship.getSci(),
                                ship.getSpecialAbility(),
                                resolved);
                shipsByName.put(GameDataIngestion.normalizeKey(resolvedShip.getName()), resolvedShip);
            }
            return new GameData(
                    shipsByName,
                    renamedShips,
                    events,
                    assignmentTemplates);
        }
    }
}
