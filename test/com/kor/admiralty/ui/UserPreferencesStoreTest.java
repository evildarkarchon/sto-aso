/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-JVM tests for {@link UserPreferencesStore} canonical UTF-8 LF serialization,
 * lenient per-field and atomic 4-tuple bounds recovery, schema-version handling,
 * unknown-key tolerance, and {@code AtomicFileReplacement} rollback delegation (#115).
 */
class UserPreferencesStoreTest {

    @TempDir
    Path dataDir;

    @Test
    void missingFileReturnsDefaultsWithCleanFalseSilently() {
        UserPreferencesStore store = new UserPreferencesStore();

        UserPreferencesStore.LoadResult result = store.load(dataDir);

        assertAll(
                () -> assertEquals(UserPreferences.defaults(), result.preferences()),
                () -> assertFalse(result.clean()),
                () -> assertFalse(Files.exists(dataDir.resolve(UserPreferencesStore.FILENAME))));
    }

    @Test
    void saveWritesCanonicalUtf8LfSortedKeysWithoutTimestampAndRoundTripsCleanly() throws IOException {
        UserPreferencesStore store = new UserPreferencesStore();
        UserPreferences prefs = new UserPreferences(
                ThemeMode.DARK,
                true,
                Optional.of(new WindowBounds(-1420.4, 48.6, 1360.2, 820.7)),
                true);

        store.save(dataDir, prefs);

        Path file = dataDir.resolve(UserPreferencesStore.FILENAME);
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        String expected = "# STO-ASO User Preferences\n"
                + "schemaVersion=1\n"
                + "theme.mode=DARK\n"
                + "window.height=821\n"
                + "window.maximized=true\n"
                + "window.stayOnTop=true\n"
                + "window.width=1360\n"
                + "window.x=-1420\n"
                + "window.y=49\n";
        assertEquals(expected, raw);
        assertFalse(raw.contains("\r"), "Serialized preferences must use LF endings only");

        UserPreferencesStore.LoadResult loaded = store.load(dataDir);
        assertAll(
                () -> assertTrue(loaded.clean()),
                () -> assertEquals(
                        new UserPreferences(
                                ThemeMode.DARK,
                                true,
                                Optional.of(new WindowBounds(-1420, 49, 1360, 821)),
                                true),
                        loaded.preferences()));
    }

    @Test
    void saveOmitsAllFourBoundsKeysWhenWindowBoundsAreEmpty() throws IOException {
        UserPreferencesStore store = new UserPreferencesStore();
        UserPreferences prefs = new UserPreferences(ThemeMode.LIGHT, false, Optional.empty(), false);

        store.save(dataDir, prefs);

        String raw = Files.readString(dataDir.resolve(UserPreferencesStore.FILENAME), StandardCharsets.UTF_8);
        String expected = "# STO-ASO User Preferences\n"
                + "schemaVersion=1\n"
                + "theme.mode=LIGHT\n"
                + "window.maximized=false\n"
                + "window.stayOnTop=false\n";
        assertEquals(expected, raw);

        UserPreferencesStore.LoadResult loaded = store.load(dataDir);
        assertAll(
                () -> assertTrue(loaded.clean()),
                () -> assertEquals(prefs, loaded.preferences()));
    }

    @Test
    void perFieldLenientLoadRecoversIndependentFieldsAndDropsPartialOrInvalidBoundsAtomically() throws IOException {
        Path file = dataDir.resolve(UserPreferencesStore.FILENAME);
        Files.writeString(file, """
                # STO-ASO User Preferences
                schemaVersion=1
                theme.mode=  dark \s
                window.stayOnTop=TRUE
                window.maximized=notABoolean
                window.x=100
                window.y=200
                window.width=1200
                unknown.futureKey=ignoredValue
                """, StandardCharsets.UTF_8);

        UserPreferencesStore store = new UserPreferencesStore();
        UserPreferencesStore.LoadResult loaded = store.load(dataDir);

        assertAll(
                () -> assertFalse(loaded.clean()),
                () -> assertEquals(ThemeMode.DARK, loaded.preferences().themeMode()),
                () -> assertTrue(loaded.preferences().stayOnTop()),
                () -> assertFalse(loaded.preferences().maximized()),
                () -> assertEquals(Optional.empty(), loaded.preferences().windowBounds()),
                () -> assertTrue(Files.isRegularFile(file), "Load must never delete or quarantine invalid file"));

        // Invalid non-positive width drops whole 4-tuple without discarding valid theme/pin/maximized
        Files.writeString(file, """
                schemaVersion=1
                theme.mode=light
                window.stayOnTop=false
                window.maximized=true
                window.x=10
                window.y=20
                window.width=0
                window.height=700
                """, StandardCharsets.UTF_8);

        UserPreferencesStore.LoadResult zeroWidthLoaded = store.load(dataDir);
        assertAll(
                () -> assertFalse(zeroWidthLoaded.clean()),
                () -> assertEquals(ThemeMode.LIGHT, zeroWidthLoaded.preferences().themeMode()),
                () -> assertFalse(zeroWidthLoaded.preferences().stayOnTop()),
                () -> assertTrue(zeroWidthLoaded.preferences().maximized()),
                () -> assertEquals(Optional.empty(), zeroWidthLoaded.preferences().windowBounds()));
    }

    @Test
    void unknownKeysAreIgnoredSilentlyOnLoadAndDroppedOnCanonicalSave() throws IOException {
        Path file = dataDir.resolve(UserPreferencesStore.FILENAME);
        Files.writeString(file, """
                # STO-ASO User Preferences
                schemaVersion=1
                theme.mode=LIGHT
                window.stayOnTop=true
                window.maximized=false
                future.experimental=abc
                """, StandardCharsets.UTF_8);

        UserPreferencesStore store = new UserPreferencesStore();
        UserPreferencesStore.LoadResult loaded = store.load(dataDir);

        assertAll(
                () -> assertTrue(loaded.clean()),
                () -> assertEquals(
                        new UserPreferences(ThemeMode.LIGHT, true, Optional.empty(), false),
                        loaded.preferences()));

        store.save(dataDir, loaded.preferences());
        String rewritten = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(rewritten.contains("future.experimental"));
    }

    @Test
    void unexpectedSchemaVersionMarksDirtyAndBestEffortParsesKnownKeys() throws IOException {
        Path file = dataDir.resolve(UserPreferencesStore.FILENAME);
        Files.writeString(file, """
                schemaVersion=99
                theme.mode=DARK
                window.stayOnTop=true
                window.maximized=false
                window.x=50
                window.y=60
                window.width=1100
                window.height=700
                """, StandardCharsets.UTF_8);

        UserPreferencesStore store = new UserPreferencesStore();
        UserPreferencesStore.LoadResult loaded = store.load(dataDir);

        assertAll(
                () -> assertFalse(loaded.clean()),
                () -> assertEquals(ThemeMode.DARK, loaded.preferences().themeMode()),
                () -> assertTrue(loaded.preferences().stayOnTop()),
                () -> assertEquals(Optional.of(new WindowBounds(50, 60, 1100, 700)), loaded.preferences().windowBounds()));
    }

    @Test
    void malformedEscapeOrUnreadableFileReturnsDefaultsWithCleanFalseWithoutDeletingFile() throws IOException {
        Path file = dataDir.resolve(UserPreferencesStore.FILENAME);
        Files.writeString(file, "theme.mode=\\uZZZZ\n", StandardCharsets.UTF_8);

        UserPreferencesStore store = new UserPreferencesStore();
        UserPreferencesStore.LoadResult loaded = store.load(dataDir);

        assertAll(
                () -> assertFalse(loaded.clean()),
                () -> assertEquals(UserPreferences.defaults(), loaded.preferences()),
                () -> assertTrue(Files.isRegularFile(file), "Corrupt file must not be deleted on load"));
    }

    @Test
    void saveDelegatesToAtomicFileReplacementWithRollbackOnFailedMove() throws IOException {
        UserPreferences initial = new UserPreferences(ThemeMode.LIGHT, false, Optional.empty(), false);
        UserPreferencesStore healthyStore = new UserPreferencesStore();
        healthyStore.save(dataDir, initial);
        String originalContent = Files.readString(
                dataDir.resolve(UserPreferencesStore.FILENAME), StandardCharsets.UTF_8);

        AtomicInteger moveAttempts = new AtomicInteger();
        UserPreferencesStore failingStore = new UserPreferencesStore((source, target, options) -> {
            int attempt = moveAttempts.incrementAndGet();
            if (List.of(options).contains(StandardCopyOption.ATOMIC_MOVE)) {
                throw new AtomicMoveNotSupportedException(source.toString(), target.toString(), "simulated");
            }
            // Corrupt live target then fail move to prove AtomicFileReplacement restores backup
            Files.writeString(target, "corrupted-partial", StandardCharsets.UTF_8);
            throw new IOException("simulated move failure on attempt " + attempt);
        });

        UserPreferences updated = new UserPreferences(ThemeMode.DARK, true, Optional.empty(), true);
        assertThrows(IOException.class, () -> failingStore.save(dataDir, updated));

        String afterRollback = Files.readString(
                dataDir.resolve(UserPreferencesStore.FILENAME), StandardCharsets.UTF_8);
        assertEquals(originalContent, afterRollback,
                "Failed non-atomic move must roll back to previous preferences.properties bytes");
    }
}
