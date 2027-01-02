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
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.io.GameDataLoadException;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Headless validator and command-line entry point for canonical GameData
 * against a directory of raw Ship image files, reporting missing Ship images,
 * orphan PNG files, and missing Tier 6 Starship Traits.
 */
public final class GameDataValidator {

    private static final String USAGE =
            "Usage: GameDataValidator --icons-directory <directory> [--data-directory <directory>] [--json]";
    private static final String PNG_SUFFIX = ".png";
    private static final Comparator<MissingShipImage> MISSING_SHIP_IMAGE_ORDER =
            Comparator.comparing(MissingShipImage::shipName)
                    .thenComparing(MissingShipImage::iconFilename);
    static final BootstrapProvider DEFAULT_BOOTSTRAP_PROVIDER = AppBootstrap::forRuntime;
    static final DirectoryProbe DEFAULT_DIRECTORY_PROBE =
            path -> Files.readAttributes(path, BasicFileAttributes.class).isDirectory();

    private GameDataValidator() {
    }

    /**
     * Runs GameData validation from the command line and terminates with the
     * resulting exit status ({@code 0} ok, {@code 2} invalid arguments,
     * {@code 3} findings, {@code 4} operational failure).
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    /**
     * Validates canonical GameData against direct regular lowercase {@code .png}
     * files inside {@code iconsDirectory}.
     *
     * @param gameData       canonical GameData to validate
     * @param iconsDirectory directory containing raw Ship image files
     * @return immutable, deterministically sorted validation findings
     * @throws NullPointerException if either argument is {@code null}
     * @throws IOException          if {@code iconsDirectory} is missing, not a
     *                              directory, or cannot be read
     */
    public static ValidationReport validate(GameData gameData, Path iconsDirectory) throws IOException {
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(iconsDirectory, "iconsDirectory");
        BasicFileAttributes attributes = Files.readAttributes(iconsDirectory, BasicFileAttributes.class);
        if (!attributes.isDirectory()) {
            throw new NotDirectoryException(iconsDirectory.toString());
        }

        Set<String> discoveredPngs = discoverDirectPngs(iconsDirectory);
        Set<String> expectedIconNames = new HashSet<>();
        List<MissingShipImage> missingShipImages = new ArrayList<>();
        List<String> missingStarshipTraits = new ArrayList<>();

        for (Ship ship : gameData.ships()) {
            String iconFilename = ship.getIconName();
            expectedIconNames.add(iconFilename);
            if (!discoveredPngs.contains(iconFilename)) {
                missingShipImages.add(new MissingShipImage(ship.getName(), iconFilename));
            }
            if (isMissingExpectedStarshipTrait(ship)) {
                missingStarshipTraits.add(ship.getName());
            }
        }
        missingShipImages.sort(MISSING_SHIP_IMAGE_ORDER);

        List<String> orphanImages = new ArrayList<>();
        for (String filename : discoveredPngs) {
            if (!expectedIconNames.contains(filename)) {
                orphanImages.add(filename);
            }
        }
        orphanImages.sort(Comparator.naturalOrder());
        missingStarshipTraits.sort(Comparator.naturalOrder());

        return new ValidationReport(missingShipImages, orphanImages, missingStarshipTraits);
    }

    /**
     * Executes one CLI validation invocation without exiting the JVM so tests
     * can inspect the exit code and output streams directly.
     *
     * @param args command-line arguments
     * @param out  standard output stream
     * @param err  standard error stream
     * @return exit status ({@code 0}, {@code 2}, {@code 3}, or {@code 4})
     */
    static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, out, err, DEFAULT_BOOTSTRAP_PROVIDER, DEFAULT_DIRECTORY_PROBE);
    }

    /**
     * Executes one CLI validation invocation with injectable ADR-0001 bootstrap
     * and directory-probing boundaries for deterministic headless tests.
     *
     * @param args              command-line arguments
     * @param out               standard output stream
     * @param err               standard error stream
     * @param bootstrapProvider supplies {@link AppBootstrap} when {@code --data-directory} is omitted
     * @param directoryProbe    checks directory existence and type without hiding I/O failures
     * @return exit status ({@code 0}, {@code 2}, {@code 3}, or {@code 4})
     */
    static int run(
            String[] args,
            PrintStream out,
            PrintStream err,
            BootstrapProvider bootstrapProvider,
            DirectoryProbe directoryProbe) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        Objects.requireNonNull(bootstrapProvider, "bootstrapProvider");
        Objects.requireNonNull(directoryProbe, "directoryProbe");

        boolean json = hasJsonFlag(args);
        CliReport report;
        try {
            Options options = parse(args, directoryProbe);
            json = options.json();
            report = execute(options, bootstrapProvider);
        } catch (IllegalArgumentException failure) {
            report = CliReport.invalidArguments(failure.getMessage() + ". " + USAGE);
        } catch (IOException | SecurityException failure) {
            report = CliReport.operationalFailure(null, null, explanation(failure));
        }

        PrintStream destination = report.status.outputStream(json, out, err);
        destination.println(json ? report.json() : report.human());
        return report.status.exitCode();
    }

    /**
     * Scans raw arguments safely for a standalone {@code --json} flag using
     * the same option-value consumption rules as {@link #parse}, so parse and
     * operational failures emit JSON on {@code stdout} coherently.
     *
     * @param args raw argument array, possibly {@code null} or containing {@code null}
     * @return {@code true} if {@code --json} appears as a flag in {@code args}
     */
    private static boolean hasJsonFlag(String[] args) {
        if (args == null) {
            return false;
        }
        for (int index = 0; index < args.length; index++) {
            String arg = args[index];
            if (takesOptionValue(arg)) {
                if (index + 1 < args.length && isValidOptionValue(args[index + 1])) {
                    index++;
                }
            } else if ("--json".equals(arg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a CLI option flag consumes a following value token.
     *
     * @param option candidate CLI option token, possibly {@code null}
     * @return {@code true} if {@code option} is {@code --icons-directory} or {@code --data-directory}
     */
    private static boolean takesOptionValue(String option) {
        return "--icons-directory".equals(option) || "--data-directory".equals(option);
    }

    /**
     * Reports whether a raw token is a valid option value rather than missing,
     * blank, or another long option ({@code --...}).
     *
     * @param value candidate option value token, possibly {@code null}
     * @return {@code true} if {@code value} is non-null, non-blank, and not prefixed with {@code --}
     */
    private static boolean isValidOptionValue(String value) {
        return value != null && !value.isBlank() && !value.startsWith("--");
    }

    /**
     * Reads one required non-blank, non-option value for a single-occurrence
     * option flag.
     *
     * @param args          raw command-line arguments
     * @param optionIndex   index of the option flag in {@code args}
     * @param optionName    canonical option flag name for error diagnostics
     * @param existingValue previously parsed value for {@code optionName}, or {@code null}
     * @return validated option value at {@code optionIndex + 1}
     * @throws IllegalArgumentException if the option is repeated or its value is
     *                                  missing, {@code null}, blank, or prefixed with {@code --}
     */
    private static String parseOptionValue(
            String[] args,
            int optionIndex,
            String optionName,
            String existingValue) {
        if (existingValue != null) {
            throw new IllegalArgumentException("Repeated " + optionName + " option");
        }
        int valueIndex = optionIndex + 1;
        if (valueIndex >= args.length || !isValidOptionValue(args[valueIndex])) {
            throw new IllegalArgumentException("Expected one " + optionName + " value");
        }
        return args[valueIndex];
    }

    /**
     * Parses CLI flags and validates explicitly supplied directory paths.
     *
     * @param args           raw command-line arguments
     * @param directoryProbe filesystem directory probe
     * @return validated CLI options with canonicalized explicit paths
     * @throws IllegalArgumentException if arguments or target directories are invalid
     * @throws IOException              if directory attributes or real paths cannot be read
     */
    private static Options parse(String[] args, DirectoryProbe directoryProbe) throws IOException {
        if (args == null || args.length == 0) {
            throw new IllegalArgumentException("Missing --icons-directory option");
        }
        String iconsDirectoryArg = null;
        String dataDirectoryArg = null;
        boolean json = false;
        for (int index = 0; index < args.length; index++) {
            String arg = args[index];
            if (arg == null) {
                throw new IllegalArgumentException("Unexpected null argument");
            }
            switch (arg) {
                case "--icons-directory" -> {
                    iconsDirectoryArg = parseOptionValue(args, index, "--icons-directory", iconsDirectoryArg);
                    index++;
                }
                case "--data-directory" -> {
                    dataDirectoryArg = parseOptionValue(args, index, "--data-directory", dataDirectoryArg);
                    index++;
                }
                case "--json" -> {
                    if (json) {
                        throw new IllegalArgumentException("Repeated --json option");
                    }
                    json = true;
                }
                default -> {
                    if (arg.startsWith("-")) {
                        throw new IllegalArgumentException("Unknown option: " + arg);
                    }
                    throw new IllegalArgumentException("Unexpected argument: " + arg);
                }
            }
        }
        if (iconsDirectoryArg == null) {
            throw new IllegalArgumentException("Missing --icons-directory option");
        }

        Path iconsDirectory = resolveExplicitDirectory(iconsDirectoryArg, "Icons directory", directoryProbe);
        Path dataDirectory = dataDirectoryArg == null
                ? null
                : resolveExplicitDirectory(dataDirectoryArg, "Data directory", directoryProbe);
        return new Options(iconsDirectory, dataDirectory, json);
    }

    /**
     * Verifies an explicitly provided path exists as a directory and resolves
     * its canonical real path.
     *
     * @param rawPath        user-provided path string
     * @param label          human-readable label for diagnostics
     * @param directoryProbe directory attribute probe
     * @return canonicalized real path of the directory
     * @throws IllegalArgumentException if the path is absent or not a directory
     * @throws IOException              if directory attributes or real path cannot be read
     */
    private static Path resolveExplicitDirectory(
            String rawPath,
            String label,
            DirectoryProbe directoryProbe) throws IOException {
        Path target = Path.of(rawPath).toAbsolutePath().normalize();
        boolean isDirectory;
        try {
            isDirectory = directoryProbe.isDirectory(target);
        } catch (NoSuchFileException absent) {
            throw new IllegalArgumentException(label + " does not exist: " + target);
        }
        if (!isDirectory) {
            throw new IllegalArgumentException(label + " is not a directory: " + target);
        }
        return target.toRealPath();
    }

    /**
     * Loads canonical GameData (explicitly or through ADR-0001 bootstrap) and
     * runs headless validation against the canonicalized icons directory.
     *
     * @param options           parsed CLI options
     * @param bootstrapProvider supplies {@link AppBootstrap} when {@code --data-directory} is absent
     * @return structured CLI report ready for human or JSON projection
     */
    private static CliReport execute(Options options, BootstrapProvider bootstrapProvider) {
        Path dataDirectory = options.dataDirectory();
        Path iconsDirectory = options.iconsDirectory();
        try {
            GameData gameData;
            if (dataDirectory != null) {
                gameData = GameData.load(dataDirectory);
            } else {
                AppBootstrap bootstrap = Objects.requireNonNull(bootstrapProvider.create(), "bootstrap");
                Path resolved = bootstrap.resolveDataDirectory().toAbsolutePath().normalize();
                Path canonical = tryToRealPath(resolved);
                dataDirectory = canonical != null ? canonical : resolved;
                gameData = bootstrap.loadGameData();
                if (canonical == null) {
                    dataDirectory = resolved.toRealPath();
                }
            }
            ValidationReport validation = validate(gameData, iconsDirectory);
            return CliReport.completed(dataDirectory, iconsDirectory, validation);
        } catch (IOException | SecurityException | GameDataLoadException | AppBootstrapException failure) {
            return CliReport.operationalFailure(dataDirectory, iconsDirectory, explanation(failure));
        }
    }

    /**
     * Resolves the canonical real path of {@code path} when it exists and can
     * be inspected, returning {@code null} otherwise so callers can fall back
     * to the normalized path without obscuring downstream load failures.
     *
     * @param path normalized path to canonicalize on a best-effort basis
     * @return canonical real path, or {@code null} if {@code path} cannot be canonicalized
     */
    private static Path tryToRealPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    /**
     * Lists exact filenames of direct regular lowercase {@code .png} files in
     * {@code iconsDirectory}, ignoring subdirectories, symlinks, and other files.
     *
     * @param iconsDirectory directory to inspect
     * @return exact case-sensitive PNG filenames directly inside {@code iconsDirectory}
     * @throws IOException if {@code iconsDirectory} cannot be listed
     */
    private static Set<String> discoverDirectPngs(Path iconsDirectory) throws IOException {
        Set<String> discovered = new HashSet<>();
        try (Stream<Path> entries = Files.list(iconsDirectory)) {
            entries.forEach(entry -> {
                if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    Path fileName = entry.getFileName();
                    if (fileName != null) {
                        String name = fileName.toString();
                        if (name.endsWith(PNG_SUFFIX)) {
                            discovered.add(name);
                        }
                    }
                }
            });
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
        return discovered;
    }

    /**
     * Reports whether a Ship is expected to carry a Starship Trait (Tier 6,
     * non-Epic, non-Fleet) and currently lacks one.
     *
     * @param ship canonical Ship to check
     * @return {@code true} if the Ship should have a Starship Trait and does not
     */
    private static boolean isMissingExpectedStarshipTrait(Ship ship) {
        return ship.getTier() == Tier.Tier6
                && ship.getRarity() != Rarity.Epic
                && !ship.getName().toLowerCase(Locale.ROOT).startsWith("fleet")
                && !ship.hasTrait();
    }

    /**
     * Builds a chained explanation string from an exception and its causes so
     * operational failures preserve underlying context.
     *
     * @param failure exception to describe
     * @return non-blank diagnostic explanation
     */
    private static String explanation(Throwable failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            message = failure.getClass().getSimpleName();
        }
        Throwable cause = failure.getCause();
        return cause == null || cause == failure ? message : message + ": " + explanation(cause);
    }

    /**
     * Identifies one Ship whose expected raw Ship image filename was not present
     * in the validated icons directory.
     *
     * @param shipName     canonical Ship name
     * @param iconFilename expected case-sensitive PNG filename from {@code Ship.getIconName()}
     */
    public record MissingShipImage(String shipName, String iconFilename) {

        /**
         * Rejects null components so missing-image findings stay complete.
         */
        public MissingShipImage {
            Objects.requireNonNull(shipName, "shipName");
            Objects.requireNonNull(iconFilename, "iconFilename");
        }
    }

    /**
     * Immutable structured outcome of validating canonical GameData against a
     * Ship image directory.
     *
     * @param missingShipImages     Ships missing an exact case-sensitive PNG image
     * @param orphanImages          regular lowercase {@code .png} files not expected by any Ship
     * @param missingStarshipTraits eligible Tier 6 Ships lacking a Starship Trait
     */
    public record ValidationReport(
            List<MissingShipImage> missingShipImages,
            List<String> orphanImages,
            List<String> missingStarshipTraits) {

        /**
         * Defensively copies all three finding lists as immutable lists and rejects
         * null lists or null elements.
         */
        public ValidationReport {
            missingShipImages = List.copyOf(Objects.requireNonNull(missingShipImages, "missingShipImages"));
            orphanImages = List.copyOf(Objects.requireNonNull(orphanImages, "orphanImages"));
            missingStarshipTraits = List.copyOf(Objects.requireNonNull(missingStarshipTraits, "missingStarshipTraits"));
        }

        /**
         * Reports whether validation found any missing Ship images, orphan images,
         * or missing Starship Traits.
         *
         * @return {@code true} if at least one finding is present
         */
        public boolean hasFindings() {
            return !missingShipImages.isEmpty()
                    || !orphanImages.isEmpty()
                    || !missingStarshipTraits.isEmpty();
        }
    }

    /**
     * Supplies an {@link AppBootstrap} instance when {@code --data-directory}
     * is omitted on the command line.
     */
    @FunctionalInterface
    interface BootstrapProvider {

        /**
         * Creates or returns the bootstrap coordinating ADR-0001 data-directory
         * resolution and GameData-only loading.
         *
         * @return configured application bootstrap
         * @throws AppBootstrapException if runtime bootstrap locations cannot be resolved
         */
        AppBootstrap create() throws AppBootstrapException;
    }

    /**
     * Reads directory type without swallowing underlying filesystem failures.
     */
    @FunctionalInterface
    interface DirectoryProbe {

        /**
         * Reports whether {@code path} is a directory.
         *
         * @param path candidate filesystem path
         * @return {@code true} if {@code path} is a directory
         * @throws IOException if the path does not exist or its attributes cannot be read
         */
        boolean isDirectory(Path path) throws IOException;
    }

    /**
     * Validated CLI flags and canonicalized explicit directory paths.
     *
     * @param iconsDirectory canonicalized directory containing raw Ship images
     * @param dataDirectory  canonicalized explicit GameData directory, or {@code null} for ADR-0001 bootstrap
     * @param json           whether JSON output mode was requested
     */
    private record Options(Path iconsDirectory, Path dataDirectory, boolean json) {
    }

    /**
     * Classifies each CLI outcome with its process exit code, stable status
     * label, and human-mode output stream routing.
     */
    private enum CliStatus {
        OK(0, "ok", true),
        INVALID_ARGUMENTS(2, "invalid-arguments", false),
        FINDINGS(3, "findings", true),
        OPERATIONAL_FAILURE(4, "operational-failure", false);

        private final int exitCode;
        private final String label;
        private final boolean writesStdoutInHumanMode;

        /**
         * Creates one CLI outcome classification.
         *
         * @param exitCode                process exit code
         * @param label                   stable status label emitted in human and JSON output
         * @param writesStdoutInHumanMode whether human-readable output routes to {@code stdout}
         */
        CliStatus(int exitCode, String label, boolean writesStdoutInHumanMode) {
            this.exitCode = exitCode;
            this.label = label;
            this.writesStdoutInHumanMode = writesStdoutInHumanMode;
        }

        /**
         * Returns the process exit code associated with this outcome.
         *
         * @return process exit code
         */
        private int exitCode() {
            return exitCode;
        }

        /**
         * Returns the stable status label associated with this outcome.
         *
         * @return machine-readable status label
         */
        private String label() {
            return label;
        }

        /**
         * Selects the output stream for this status based on output mode.
         *
         * @param json whether JSON output mode is active
         * @param out  standard output stream
         * @param err  standard error stream
         * @return {@code out} in JSON mode or for stdout-routed human statuses; {@code err} otherwise
         */
        private PrintStream outputStream(boolean json, PrintStream out, PrintStream err) {
            return json || writesStdoutInHumanMode ? out : err;
        }
    }

    /**
     * Structured CLI outcome projected consistently into human-readable text
     * and self-contained JSON.
     */
    private static final class CliReport {

        private static final ValidationReport EMPTY_REPORT = new ValidationReport(List.of(), List.of(), List.of());

        private final CliStatus status;
        private final Path dataDirectory;
        private final Path iconsDirectory;
        private final ValidationReport validation;
        private final String error;

        /**
         * Creates one structured CLI report for human and JSON rendering.
         *
         * @param status         classified CLI outcome
         * @param dataDirectory  resolved GameData directory, or {@code null} when unavailable
         * @param iconsDirectory resolved icons directory, or {@code null} when unavailable
         * @param validation     validation findings (empty on argument or operational failure)
         * @param error          error explanation, or {@code null} when validation completed
         */
        private CliReport(
                CliStatus status,
                Path dataDirectory,
                Path iconsDirectory,
                ValidationReport validation,
                String error) {
            this.status = status;
            this.dataDirectory = dataDirectory;
            this.iconsDirectory = iconsDirectory;
            this.validation = validation;
            this.error = error;
        }

        /**
         * Builds a report for a completed validation run, choosing {@link CliStatus#FINDINGS}
         * or {@link CliStatus#OK} based on {@code validation.hasFindings()}.
         *
         * @param dataDirectory  resolved GameData directory
         * @param iconsDirectory resolved icons directory
         * @param validation     structured validation findings
         * @return completed CLI report
         */
        private static CliReport completed(Path dataDirectory, Path iconsDirectory, ValidationReport validation) {
            CliStatus status = validation.hasFindings() ? CliStatus.FINDINGS : CliStatus.OK;
            return new CliReport(status, dataDirectory, iconsDirectory, validation, null);
        }

        /**
         * Builds a report for invalid CLI arguments or invalid explicit directory inputs.
         *
         * @param error diagnostic explanation including usage instructions
         * @return invalid-arguments CLI report
         */
        private static CliReport invalidArguments(String error) {
            return new CliReport(CliStatus.INVALID_ARGUMENTS, null, null, EMPTY_REPORT, error);
        }

        /**
         * Builds a report for runtime or I/O failures encountered while resolving
         * directories, loading GameData, or scanning Ship images.
         *
         * @param dataDirectory  resolved GameData directory if known, otherwise {@code null}
         * @param iconsDirectory resolved icons directory if known, otherwise {@code null}
         * @param error          chained failure explanation
         * @return operational-failure CLI report
         */
        private static CliReport operationalFailure(Path dataDirectory, Path iconsDirectory, String error) {
            return new CliReport(CliStatus.OPERATIONAL_FAILURE, dataDirectory, iconsDirectory, EMPTY_REPORT, error);
        }

        /**
         * Renders this report in concise human-readable text.
         *
         * @return formatted human-readable report
         */
        private String human() {
            StringBuilder text = new StringBuilder();
            if (dataDirectory != null) {
                text.append("Data directory: ").append(dataDirectory).append('\n');
            }
            if (iconsDirectory != null) {
                text.append("Icons directory: ").append(iconsDirectory).append('\n');
            }
            if (error == null) {
                appendMissingShipImages(text);
                appendStringFindings(text, "Orphan images", validation.orphanImages());
                appendStringFindings(text, "Missing Starship Traits", validation.missingStarshipTraits());
            } else {
                text.append("Error: ").append(error).append('\n');
            }
            text.append("Result: ").append(status.label()).append(" (exit ").append(status.exitCode()).append(')');
            return text.toString();
        }

        /**
         * Appends the missing Ship images section to a human-readable report buffer.
         *
         * @param text destination human-readable report builder
         */
        private void appendMissingShipImages(StringBuilder text) {
            List<MissingShipImage> missing = validation.missingShipImages();
            if (missing.isEmpty()) {
                text.append("Missing Ship images (0): none\n");
                return;
            }
            text.append("Missing Ship images (").append(missing.size()).append("):\n");
            for (MissingShipImage item : missing) {
                text.append("  ").append(item.shipName())
                        .append(" (").append(item.iconFilename()).append(")\n");
            }
        }

        /**
         * Appends a labelled list of string findings to a human-readable report buffer.
         *
         * @param text  destination human-readable report builder
         * @param label section heading label
         * @param items finding strings to render
         */
        private static void appendStringFindings(StringBuilder text, String label, List<String> items) {
            if (items.isEmpty()) {
                text.append(label).append(" (0): none\n");
                return;
            }
            text.append(label).append(" (").append(items.size()).append("):\n");
            for (String item : items) {
                text.append("  ").append(item).append('\n');
            }
        }

        /**
         * Renders this report as a self-contained JSON object without external
         * serialization dependencies.
         *
         * @return hand-escaped JSON representation of this report
         */
        private String json() {
            StringBuilder text = new StringBuilder();
            text.append('{');
            text.append("\"status\":").append(quoted(status.label()));
            text.append(",\"exitCode\":").append(status.exitCode());
            text.append(",\"dataDirectory\":").append(quoted(dataDirectory == null ? null : dataDirectory.toString()));
            text.append(",\"iconsDirectory\":")
                    .append(quoted(iconsDirectory == null ? null : iconsDirectory.toString()));
            text.append(",\"missingShipImages\":[");
            List<MissingShipImage> missing = validation.missingShipImages();
            for (int index = 0; index < missing.size(); index++) {
                if (index > 0) {
                    text.append(',');
                }
                MissingShipImage item = missing.get(index);
                text.append("{\"shipName\":").append(quoted(item.shipName()))
                        .append(",\"iconFilename\":").append(quoted(item.iconFilename())).append('}');
            }
            text.append(']');
            appendJsonStringArray(text, "orphanImages", validation.orphanImages());
            appendJsonStringArray(text, "missingStarshipTraits", validation.missingStarshipTraits());
            text.append(",\"error\":").append(quoted(error));
            return text.append('}').toString();
        }

        /**
         * Appends a JSON string-array field to a JSON object buffer.
         *
         * @param text      destination JSON builder
         * @param fieldName JSON property name
         * @param items     string elements to escape and append
         */
        private static void appendJsonStringArray(StringBuilder text, String fieldName, List<String> items) {
            text.append(",\"").append(fieldName).append("\":[");
            for (int index = 0; index < items.size(); index++) {
                if (index > 0) {
                    text.append(',');
                }
                text.append(quoted(items.get(index)));
            }
            text.append(']');
        }

        /**
         * Encodes a nullable string as a JSON literal, escaping control characters,
         * quotes, and backslashes.
         *
         * @param value string to encode, or {@code null}
         * @return {@code "null"} when {@code value} is {@code null}, otherwise a quoted JSON string
         */
        private static String quoted(String value) {
            if (value == null) {
                return "null";
            }
            StringBuilder text = new StringBuilder("\"");
            for (int index = 0; index < value.length(); index++) {
                char character = value.charAt(index);
                switch (character) {
                    case '\"' -> text.append("\\\"");
                    case '\\' -> text.append("\\\\");
                    case '\b' -> text.append("\\b");
                    case '\f' -> text.append("\\f");
                    case '\n' -> text.append("\\n");
                    case '\r' -> text.append("\\r");
                    case '\t' -> text.append("\\t");
                    default -> {
                        if (character < 0x20) {
                            text.append("\\u").append(String.format(Locale.ROOT, "%04x", (int) character));
                        } else {
                            text.append(character);
                        }
                    }
                }
            }
            return text.append('\"').toString();
        }
    }
}
