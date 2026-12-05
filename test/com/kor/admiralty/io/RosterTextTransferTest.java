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
import com.kor.admiralty.beans.ShipImpl;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies UTF-8 plain-text Ship list import and export behavior.
 */
class RosterTextTransferTest {

    @TempDir
    Path tempDir;

    /**
     * Creates a Ship with the requested canonical name for transfer tests.
     *
     * @param name canonical Ship name
     * @return representative Ship with the requested name
     */
    private static Ship ship(String name) {
        return new ShipImpl(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                name,
                50,
                50,
                50,
                SpecialAbility.none(),
                "");
    }

    /**
     * Verifies UTF-8 export and import round-trip non-ASCII Ship display names
     * without loss or platform-encoding corruption.
     *
     * @throws IOException if the temporary transfer file cannot be written or read
     */
    @Test
    void utf8RoundTripPreservesNonAsciiShipNames() throws IOException {
        Ship etoile = ship("U.S.S. Étoile — Ω");
        Ship qonos = ship("I.K.S. Q’onoS Ü");
        GameData gameData = GameData.builder().ships(List.of(etoile, qonos)).build();
        Path file = tempDir.resolve("non-ascii-ships.txt");

        RosterTextTransfer.exportShips(file, List.of(etoile, qonos));

        assertEquals(
                List.of(etoile.getDisplayName(), qonos.getDisplayName()),
                Files.readAllLines(file, StandardCharsets.UTF_8));
        List<Ship> imported = RosterTextTransfer.importShips(file, gameData);
        assertEquals(List.of(etoile, qonos), imported);
        assertSame(etoile, imported.get(0));
        assertSame(qonos, imported.get(1));
    }

    /**
     * Verifies a leading UTF-8 BOM is stripped on the first line only.
     *
     * @throws IOException if the temporary transfer file cannot be written or read
     */
    @Test
    void importStripsLeadingUtf8BomOnFirstLineOnly() throws IOException {
        Ship alpha = ship("Canonical Alpha");
        Ship beta = ship("Canonical Beta");
        GameData gameData = GameData.builder().ships(List.of(alpha, beta)).build();
        Path file = tempDir.resolve("bom-ships.txt");
        byte[] content = ("\uFEFF  " + alpha.getDisplayName() + "  \n\uFEFF" + beta.getDisplayName() + "\n")
                .getBytes(StandardCharsets.UTF_8);
        Files.write(file, content);

        List<Ship> imported = RosterTextTransfer.importShips(file, gameData);

        assertEquals(List.of(alpha), imported);
        assertSame(alpha, imported.getFirst());
    }

    /**
     * Verifies blank lines, whitespace-only lines, and unrecognized names are
     * skipped while trimmed recognized names resolve canonically.
     *
     * @throws IOException if the temporary transfer file cannot be written or read
     */
    @Test
    void importSkipsBlankAndUnrecognizedLines() throws IOException {
        Ship alpha = ship("Canonical Alpha");
        Ship beta = ship("Canonical Beta");
        GameData gameData = GameData.builder().ships(List.of(alpha, beta)).build();
        Path file = tempDir.resolve("mixed-lines.txt");
        Files.write(
                file,
                List.of(
                        "",
                        "   \t  ",
                        "Unknown Ship",
                        "  " + alpha.getDisplayName() + "  ",
                        "Another Unknown Ship",
                        "\t" + beta.getDisplayName() + "\t",
                        ""),
                StandardCharsets.UTF_8);

        List<Ship> imported = RosterTextTransfer.importShips(file, gameData);

        assertEquals(List.of(alpha, beta), imported);
    }

    /**
     * Verifies case-folded names and Renamed Ship entries resolve canonically and
     * preserve duplicates in file order so recognized-line count is retained.
     *
     * @throws IOException if the temporary transfer file cannot be written or read
     */
    @Test
    void importResolvesCaseFoldedAndRenamedShipsAndPreservesDuplicatesInOrder() throws IOException {
        Ship alpha = ship("Canonical Alpha");
        Ship beta = ship("Canonical Beta");
        GameData gameData = GameData.builder()
                .ships(List.of(alpha, beta))
                .renamedShips(Map.of("Former Alpha", alpha.getName()))
                .build();
        Path file = tempDir.resolve("duplicates-and-renames.txt");
        Files.write(
                file,
                List.of(
                        "cAnOnIcAl aLpHa",
                        "Former Alpha",
                        "CANONICAL BETA",
                        "canonical alpha",
                        "FORMER ALPHA"),
                StandardCharsets.UTF_8);

        List<Ship> imported = RosterTextTransfer.importShips(file, gameData);

        assertEquals(5, imported.size());
        assertEquals(List.of(alpha, alpha, beta, alpha, alpha), imported);
        assertSame(alpha, imported.get(0));
        assertSame(alpha, imported.get(1));
        assertSame(beta, imported.get(2));
        assertSame(alpha, imported.get(3));
        assertSame(alpha, imported.get(4));
    }

    /**
     * Verifies the list returned by importShips cannot be mutated by callers.
     *
     * @throws IOException if the temporary transfer file cannot be written or read
     */
    @Test
    void importReturnsUnmodifiableList() throws IOException {
        Ship alpha = ship("Canonical Alpha");
        GameData gameData = GameData.builder().ships(List.of(alpha)).build();
        Path file = tempDir.resolve("unmodifiable.txt");
        RosterTextTransfer.exportShips(file, List.of(alpha));

        List<Ship> imported = RosterTextTransfer.importShips(file, gameData);

        assertThrows(UnsupportedOperationException.class, () -> imported.add(alpha));
        assertThrows(UnsupportedOperationException.class, imported::clear);
    }

    /**
     * Verifies null arguments and null Ship elements fail upfront without creating
     * or truncating the destination file.
     *
     * @throws IOException if the existing fixture file cannot be prepared or read
     */
    @Test
    void exportAndImportRejectNullArgumentsWithoutTouchingFile() throws IOException {
        Ship alpha = ship("Canonical Alpha");
        GameData gameData = GameData.builder().ships(List.of(alpha)).build();
        Path missingFile = tempDir.resolve("never-created.txt");
        Path existingFile = tempDir.resolve("existing.txt");
        Files.writeString(existingFile, "preserve-me", StandardCharsets.UTF_8);

        assertThrows(NullPointerException.class, () -> RosterTextTransfer.exportShips(null, List.of(alpha)));
        assertThrows(NullPointerException.class, () -> RosterTextTransfer.exportShips(missingFile, null));
        assertFalse(Files.exists(missingFile));

        assertThrows(
                NullPointerException.class,
                () -> RosterTextTransfer.exportShips(missingFile, Arrays.asList(alpha, null)));
        assertFalse(Files.exists(missingFile));

        assertThrows(
                NullPointerException.class,
                () -> RosterTextTransfer.exportShips(existingFile, Arrays.asList(alpha, null)));
        assertEquals("preserve-me", Files.readString(existingFile, StandardCharsets.UTF_8));

        assertThrows(NullPointerException.class, () -> RosterTextTransfer.importShips(null, gameData));
        assertThrows(NullPointerException.class, () -> RosterTextTransfer.importShips(existingFile, null));
    }

    /**
     * Verifies importing from a missing file propagates IOException.
     */
    @Test
    void importThrowsIoExceptionWhenSourceFileIsMissing() {
        GameData gameData = GameData.builder().build();
        Path missingFile = tempDir.resolve("does-not-exist.txt");

        assertThrows(IOException.class, () -> RosterTextTransfer.importShips(missingFile, gameData));
    }

    /**
     * Verifies exporting to an unwritable destination propagates IOException.
     */
    @Test
    void exportThrowsIoExceptionWhenDestinationCannotBeWritten() {
        Ship alpha = ship("Canonical Alpha");
        Path missingParentDestination = tempDir.resolve("missing-dir").resolve("ships.txt");

        assertThrows(IOException.class, () -> RosterTextTransfer.exportShips(tempDir, List.of(alpha)));
        assertThrows(IOException.class, () -> RosterTextTransfer.exportShips(missingParentDestination, List.of(alpha)));
    }
}
