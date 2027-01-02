/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.io.AtomicFileReplacement;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Stateless JavaFX-free persistence store for {@code preferences.properties}
 * inside {@code AppSession.dataDirectory()}, delegating atomic writes and
 * rollback directly to {@link AtomicFileReplacement} (#115).
 */
final class UserPreferencesStore {

    static final String FILENAME = "preferences.properties";
    static final int SCHEMA_VERSION = 1;
    static final String HEADER_COMMENT = "# STO-ASO User Preferences";

    private static final String KEY_SCHEMA_VERSION = "schemaVersion";
    private static final String KEY_THEME_MODE = "theme.mode";
    private static final String KEY_STAY_ON_TOP = "window.stayOnTop";
    private static final String KEY_MAXIMIZED = "window.maximized";
    private static final String KEY_WINDOW_X = "window.x";
    private static final String KEY_WINDOW_Y = "window.y";
    private static final String KEY_WINDOW_WIDTH = "window.width";
    private static final String KEY_WINDOW_HEIGHT = "window.height";

    private static final System.Logger LOGGER = System.getLogger(UserPreferencesStore.class.getName());

    private final AtomicFileReplacement.FileMover fileMover;

    /** Creates a store using the default filesystem move operation. */
    UserPreferencesStore() {
        this(Files::move);
    }

    /** Creates a store with an injectable move operation for deterministic rollback tests. */
    UserPreferencesStore(AtomicFileReplacement.FileMover fileMover) {
        this.fileMover = Objects.requireNonNull(fileMover, "fileMover");
    }

    /**
     * Leniently loads {@code preferences.properties} from {@code dataDirectory},
     * never throwing checked exceptions and never deleting unreadable or corrupt files.
     *
     * @param dataDirectory resolved writable application data directory
     * @return loaded preferences and whether the file parsed cleanly without fallback
     */
    LoadResult load(Path dataDirectory) {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Path file = dataDirectory.resolve(FILENAME);
        if (Files.notExists(file)) {
            return new LoadResult(UserPreferences.defaults(), false);
        }

        Properties properties = new Properties();
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException cause) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Unable to read " + file + "; falling back to default user preferences.",
                    cause);
            return new LoadResult(UserPreferences.defaults(), false);
        }

        boolean clean = true;
        String rawVersion = properties.getProperty(KEY_SCHEMA_VERSION);
        if (!isExpectedSchemaVersion(rawVersion)) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Unexpected schemaVersion '" + rawVersion + "' in " + file
                            + "; attempting best-effort parse.");
            clean = false;
        }

        ParsedField<ThemeMode> themeMode = parseThemeMode(properties.getProperty(KEY_THEME_MODE), file);
        if (!themeMode.clean()) {
            clean = false;
        }

        ParsedField<Boolean> stayOnTop = parseStrictBoolean(
                KEY_STAY_ON_TOP, properties.getProperty(KEY_STAY_ON_TOP), file);
        if (!stayOnTop.clean()) {
            clean = false;
        }

        ParsedField<Boolean> maximized = parseStrictBoolean(
                KEY_MAXIMIZED, properties.getProperty(KEY_MAXIMIZED), file);
        if (!maximized.clean()) {
            clean = false;
        }

        ParsedField<Optional<WindowBounds>> bounds = parseWindowBounds(properties, file);
        if (!bounds.clean()) {
            clean = false;
        }

        return new LoadResult(
                new UserPreferences(
                        themeMode.value(),
                        stayOnTop.value(),
                        bounds.value(),
                        maximized.value()),
                clean);
    }

    /**
     * Atomically writes canonical UTF-8 LF sorted {@code preferences.properties}
     * without timestamp comments via {@link AtomicFileReplacement}.
     *
     * @param dataDirectory resolved writable application data directory
     * @param preferences   preferences snapshot to persist
     * @throws IOException if directory creation, staging, or atomic move fails
     */
    void save(Path dataDirectory, UserPreferences preferences) throws IOException {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(preferences, "preferences");
        Files.createDirectories(dataDirectory);

        Map<String, String> entries = new TreeMap<>();
        entries.put(KEY_SCHEMA_VERSION, Integer.toString(SCHEMA_VERSION));
        entries.put(KEY_THEME_MODE, preferences.themeMode().name());
        entries.put(KEY_STAY_ON_TOP, Boolean.toString(preferences.stayOnTop()));
        entries.put(KEY_MAXIMIZED, Boolean.toString(preferences.maximized()));
        preferences.windowBounds().ifPresent(bounds -> {
            entries.put(KEY_WINDOW_X, Long.toString(Math.round(bounds.x())));
            entries.put(KEY_WINDOW_Y, Long.toString(Math.round(bounds.y())));
            entries.put(KEY_WINDOW_WIDTH, Long.toString(Math.max(1L, Math.round(bounds.width()))));
            entries.put(KEY_WINDOW_HEIGHT, Long.toString(Math.max(1L, Math.round(bounds.height()))));
        });

        StringBuilder content = new StringBuilder(256);
        content.append(HEADER_COMMENT).append('\n');
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            content.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        byte[] bytes = content.toString().getBytes(StandardCharsets.UTF_8);

        AtomicFileReplacement.replace(
                dataDirectory.resolve(FILENAME),
                output -> output.write(bytes),
                fileMover);
    }

    private static boolean isExpectedSchemaVersion(String rawVersion) {
        if (rawVersion == null) {
            return false;
        }
        try {
            return Integer.parseInt(rawVersion.trim()) == SCHEMA_VERSION;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static ParsedField<ThemeMode> parseThemeMode(String rawValue, Path file) {
        if (rawValue == null) {
            return new ParsedField<>(ThemeMode.SYSTEM, false);
        }
        String normalized = rawValue.trim().toUpperCase(Locale.ROOT);
        for (ThemeMode mode : ThemeMode.values()) {
            if (mode.name().equals(normalized)) {
                return new ParsedField<>(mode, true);
            }
        }
        LOGGER.log(
                System.Logger.Level.WARNING,
                "Invalid " + KEY_THEME_MODE + " value '" + rawValue + "' in " + file
                        + "; defaulting to SYSTEM.");
        return new ParsedField<>(ThemeMode.SYSTEM, false);
    }

    private static ParsedField<Boolean> parseStrictBoolean(String key, String rawValue, Path file) {
        if (rawValue == null) {
            return new ParsedField<>(false, false);
        }
        String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return new ParsedField<>(true, true);
        }
        if ("false".equals(normalized)) {
            return new ParsedField<>(false, true);
        }
        LOGGER.log(
                System.Logger.Level.WARNING,
                "Invalid " + key + " value '" + rawValue + "' in " + file + "; defaulting to false.");
        return new ParsedField<>(false, false);
    }

    private static ParsedField<Optional<WindowBounds>> parseWindowBounds(Properties properties, Path file) {
        String rawX = properties.getProperty(KEY_WINDOW_X);
        String rawY = properties.getProperty(KEY_WINDOW_Y);
        String rawW = properties.getProperty(KEY_WINDOW_WIDTH);
        String rawH = properties.getProperty(KEY_WINDOW_HEIGHT);

        if (rawX == null && rawY == null && rawW == null && rawH == null) {
            return new ParsedField<>(Optional.empty(), true);
        }
        if (rawX == null || rawY == null || rawW == null || rawH == null) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Incomplete window bounds tuple in " + file + "; ignoring saved bounds.");
            return new ParsedField<>(Optional.empty(), false);
        }
        try {
            double x = Double.parseDouble(rawX.trim());
            double y = Double.parseDouble(rawY.trim());
            double width = Double.parseDouble(rawW.trim());
            double height = Double.parseDouble(rawH.trim());
            return new ParsedField<>(Optional.of(new WindowBounds(x, y, width, height)), true);
        } catch (IllegalArgumentException cause) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Invalid window bounds in " + file + "; ignoring saved bounds.",
                    cause);
            return new ParsedField<>(Optional.empty(), false);
        }
    }

    /**
     * Loaded preferences and cleanliness indicator (when {@code false}, the next
     * normal close persists canonical {@code preferences.properties}).
     */
    record LoadResult(UserPreferences preferences, boolean clean) {

        LoadResult {
            Objects.requireNonNull(preferences, "preferences");
        }
    }

    private record ParsedField<T>(T value, boolean clean) {
    }
}
