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

import com.kor.admiralty.beans.AdmAssignment;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.StarshipTrait;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Owns the application's read-only reference-data structure while preserving
 * its mutable Ship values.
 */
public final class GameData {

    private final SortedMap<String, Ship> shipsByName;
    private final SortedMap<String, String> renamedShips;
    private final SortedMap<String, Event> eventsByName;
    private final SortedMap<String, AdmAssignment> assignmentsByName;

    /**
     * Captures fully loaded maps so callers can never observe an in-progress
     * directory load.
     *
     * @param shipsByName       Ships keyed by case-folded current name
     * @param renamedShips      case-folded old names mapped to case-folded current
     *                          names
     * @param eventsByName      Events keyed by case-folded name
     * @param assignmentsByName Assignments keyed by case-folded name
     */
    private GameData(
            SortedMap<String, Ship> shipsByName,
            SortedMap<String, String> renamedShips,
            SortedMap<String, Event> eventsByName,
            SortedMap<String, AdmAssignment> assignmentsByName) {
        this.shipsByName = immutableCopy(shipsByName);
        this.renamedShips = immutableCopy(renamedShips);
        this.eventsByName = immutableCopy(eventsByName);
        this.assignmentsByName = immutableCopy(assignmentsByName);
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
                loaded.assignments());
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
     * Copies and freezes a sorted map without cloning its mutable values.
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
     * @return the current mutable Ship object, or null when the name is unknown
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
     * Returns every mutable Ship in case-insensitive name order.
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
     * Returns every Assignment in case-insensitive name order.
     *
     * @return an unmodifiable collection backed by this GameData instance
     */
    public Collection<AdmAssignment> assignments() {
        return assignmentsByName.values();
    }

    /**
     * Builds GameData from caller-owned Ships, Renamed Ship entries, and Starship
     * Traits.
     */
    public static final class Builder {

        private final List<Ship> ships = new ArrayList<Ship>();
        private final SortedMap<String, String> renamedShips = new TreeMap<String, String>();
        private final SortedMap<String, StarshipTrait> traits = new TreeMap<String, StarshipTrait>();

        private Builder() {
        }

        /**
         * Adds caller-owned mutable Ships without cloning them.
         *
         * @param ships Ships to include
         * @return this builder
         */
        public Builder ships(Collection<? extends Ship> ships) {
            this.ships.addAll(Objects.requireNonNull(ships, "ships"));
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
         * Resolves supplied Ship trait names against builder traits while preserving
         * unmatched or already-resolved traits, and creates structurally read-only
         * GameData.
         *
         * @return GameData containing the same mutable Ship instances supplied to this
         *         builder
         */
        public GameData build() {
            SortedMap<String, Ship> shipsByName = new TreeMap<String, Ship>();
            for (Ship ship : ships) {
                ship.setTrait(GameDataIngestion.resolveStarshipTrait(ship.getTrait(), traits));
                shipsByName.put(GameDataIngestion.normalizeKey(ship.getName()), ship);
            }
            return new GameData(
                    shipsByName,
                    renamedShips,
                    new TreeMap<String, Event>(),
                    new TreeMap<String, AdmAssignment>());
        }
    }
}
