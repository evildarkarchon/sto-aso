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

import com.kor.admiralty.beans.Ship;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Exports and imports plain-text Ship-name lists encoded as UTF-8.
 */
public final class RosterTextTransfer {

    private static final char UTF8_BOM = '\uFEFF';

    private RosterTextTransfer() {
    }

    /**
     * Writes one Ship display name per line using UTF-8 encoding.
     * All elements are validated before the destination file is opened or modified.
     *
     * @param file  destination text file
     * @param ships Ships to export in collection iteration order
     * @throws IOException          if the file cannot be written
     * @throws NullPointerException if {@code file}, {@code ships}, or any element
     *                              in {@code ships} is null
     */
    public static void exportShips(Path file, Collection<? extends Ship> ships) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(ships, "ships");
        List<String> lines = new ArrayList<String>(ships.size());
        for (Ship ship : ships) {
            lines.add(Objects.requireNonNull(ship, "ship").getDisplayName());
        }
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    /**
     * Reads UTF-8 Ship names and resolves every recognized entry to its canonical
     * Ship in file order.
     * A leading UTF-8 BOM on the first line is stripped; blank and unrecognized
     * lines are skipped; duplicates and Renamed Ship names are preserved so callers
     * can observe the exact recognized-line count.
     *
     * @param file     source text file containing one Ship name per line
     * @param gameData reference data used for case-insensitive and Renamed Ship
     *                 lookup
     * @return unmodifiable list of recognized canonical Ships in file order
     * @throws IOException          if the file cannot be read
     * @throws NullPointerException if {@code file} or {@code gameData} is null
     */
    public static List<Ship> importShips(Path file, GameData gameData) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(gameData, "gameData");
        List<Ship> importedShips = new ArrayList<Ship>();
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            boolean firstLine = true;
            String line;
            while ((line = reader.readLine()) != null) {
                if (firstLine) {
                    firstLine = false;
                    if (!line.isEmpty() && line.charAt(0) == UTF8_BOM) {
                        line = line.substring(1);
                    }
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                Ship ship = gameData.ship(trimmed);
                if (ship != null) {
                    importedShips.add(ship);
                }
            }
        }
        return List.copyOf(importedShips);
    }
}
