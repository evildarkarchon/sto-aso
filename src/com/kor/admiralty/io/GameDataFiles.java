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

import java.util.List;
import java.util.Set;

/**
 * Single internal source of truth for the canonical GameData CSV filenames and
 * digest manifest filename shared across loading and GameData Refresh.
 */
final class GameDataFiles {

    static final String SHIPS = "ships.csv";
    static final String RENAMED = "renamed.csv";
    static final String TRAITS = "traits.csv";
    static final String EVENTS = "events.csv";
    static final String ASSIGNMENTS = "assignments.csv";
    static final String HASHES = "hashes.md5";

    /**
     * Stable ordered list of the five required GameData CSV files.
     */
    static final List<String> REQUIRED_CSV_FILES = List.of(
            SHIPS,
            RENAMED,
            EVENTS,
            ASSIGNMENTS,
            TRAITS);

    /**
     * Exact set of the five required GameData CSV filenames.
     */
    static final Set<String> REQUIRED_CSV_FILE_SET = Set.copyOf(REQUIRED_CSV_FILES);

    private GameDataFiles() {
    }
}
