# GameData Validator seam — design decisions

Confirmed in the Round 2 architecture review on 2027-01-01 for Candidate 08 of
`docs/reviews/Architecture review for sto-aso 2.html` (*Isolate `DataValidator`
from its hardcoded path and heavyweight `AppSession`*, tracked under spec `#99`
and implementation tickets `#100` and `#101`).

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Maintainers validating repository **GameData** against raw **Ship** image files
previously relied on the standalone Swing frame
`com.kor.admiralty.ui.DataValidator`, which coupled lightweight content checks
to machine-local paths, heavyweight desktop startup, and HTML-scraping tests:

- `DataValidator` hardcoded `FOLDERNAME = "D:\\github\\sto-aso\\icons"`, so
  running it on any other checkout threw a `NullPointerException` when
  enumerating icon files.
- Launching `DataValidator.main` routed through `DesktopLaunch.launchReadOnly`,
  opening a full `AppSession` — initializing JAXB, loading or creating
  `Admirals`, opening **Ship Artwork**, and consulting/scheduling
  **GameData Refresh** — only to read **GameData** and discard the other four
  subsystems.
- Validation logic lived inside unused Swing `AbstractAction` subclasses
  (`VerifyShipIconsAction` and `VerifyTraitsAction`) that concatenated raw,
  unescaped `<html><p>...</p></html>` strings into `JLabel`s inside a
  `JTabbedPane`, forcing `DataValidatorTest` to dispatch Swing UI construction
  on the EDT and scrape HTML strings instead of asserting structured findings.
- `VerifyShipIconsAction` checked Ship-image existence via `File.exists()`
  (case-insensitive on Windows NTFS) while checking orphan files against a
  case-sensitive `TreeSet<String>`, hiding casing mismatches that break
  case-sensitive remote GitHub lookups and packaged thin-JAR resource lookups
  (`Risian corvette` shipped `Risian_Corvette.png` instead of
  `Risian_corvette.png` in both `icons/` and
  `src/com/kor/admiralty/ui/resources/`, alongside orphaned
  `icons/Caitian_Atrox_Carrier.png` and `icons/Fekihri_Warship_T6.png`).
  `VerifyTraitsAction` also called default-locale `String.toLowerCase()` when
  excluding `"fleet"` prefixes.
- Existing tools did not cover these checks: `ShipArtworkTool` audits and
  migrates end-user **Icon Cache** archives (`icons.zip` and
  `ship-artwork-v2.zip`), while `GameDataTest` validates CSV ingestion and
  schema integrity rather than raw **Ship** image coverage or Tier 6
  **Starship Trait** completeness.

## Headless validation module and typed seam (`com.kor.admiralty.GameDataValidator`)

Place the replacement validator in the Swing-free application root package
(`com.kor.admiralty`) rather than `com.kor.admiralty.io`, preserving
`com.kor.admiralty.io`'s 13 named public seams and its prohibition against
importing `AppBootstrap` while allowing the CLI to share `AppBootstrap`'s
ADR-0001 data-directory resolution directly:

```java
public final class GameDataValidator {
    public static void main(String[] args);
    public static ValidationReport validate(GameData gameData, Path iconsDirectory) throws IOException;

    public record MissingShipImage(String shipName, String iconFilename) {}
    public record ValidationReport(
            List<MissingShipImage> missingShipImages,
            List<String> orphanImages,
            List<String> missingStarshipTraits) {
        public boolean hasFindings();
    }

    // Package-private CLI and test seams
    static int run(String[] args, PrintStream out, PrintStream err);
    static int run(
            String[] args,
            PrintStream out,
            PrintStream err,
            BootstrapProvider bootstrapProvider,
            DirectoryProbe directoryProbe);
    @FunctionalInterface interface BootstrapProvider { AppBootstrap create() throws AppBootstrapException; }
    @FunctionalInterface interface DirectoryProbe { boolean isDirectory(Path path) throws IOException; }
}
```

- **Strict encapsulation and dependency isolation**: `GameDataValidator` is
  `public final` with a `private` constructor, zero exposed fields, zero
  mutable static fields, and zero imports or references to
  `com.kor.admiralty.ui`, `javax.swing`, `java.awt`, `AppSession`,
  `AdmiralsStore`, `ShipArtwork`, or `GameDataRefresh`.
- **Exact case-sensitive Ship-image scanning**:
  - `validate(GameData, Path)` rejects `null` arguments with
    `NullPointerException` and inspects `iconsDirectory` via
    `Files.readAttributes(iconsDirectory, BasicFileAttributes.class)`
    (propagating `NoSuchFileException`, `NotDirectoryException`, or
    `IOException`).
  - Direct directory entries are enumerated with `Files.list`, retaining only
    direct regular files (`Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)`)
    whose filename ends with lowercase `.png`; subdirectories, symlinks,
    uppercase `.PNG` files, and non-`.png` files are ignored.
  - Every canonical **Ship**'s `Ship.getIconName()` is checked by exact
    case-sensitive set membership against the discovered PNG filenames, catching
    casing mismatches even on case-insensitive Windows filesystems.
  - Missing **Ship** images are recorded as
    `MissingShipImage(ship.getName(), ship.getIconName())` sorted by `shipName`
    then `iconFilename`; orphan lowercase `.png` files are sorted
    lexicographically.
- **Locale-stable Tier 6 Starship Trait validation**:
  - Reports every canonical **Ship** where `tier == Tier.Tier6`,
    `rarity != Rarity.Epic`,
    `!ship.getName().toLowerCase(Locale.ROOT).startsWith("fleet")`, and
    `!ship.hasTrait()`, sorted lexicographically by `ship.getName()`.
- **Immutable value records**: `MissingShipImage` rejects `null` components;
  `ValidationReport` defensively copies all three finding lists with
  `List.copyOf(...)` (rejecting `null` lists and `null` elements) and exposes
  `hasFindings()`.

## CLI contract, ADR-0001 resolution, and Gradle task

Align CLI ergonomics and exit statuses with `ShipArtworkTool` while honoring
ADR-0001 without widening `AppBootstrap`'s public API:

- **`AppBootstrap` collaboration**: `AppBootstrap`'s public API remains
  unchanged. Making `AppBootstrap.resolveDataDirectory()` package-private
  inside `com.kor.admiralty` lets `GameDataValidator` load **GameData** only
  via `AppBootstrap.loadGameData()` when `--data-directory` is omitted (never
  loading or creating `admirals.xml`, opening **Ship Artwork**, or scheduling
  **GameData Refresh**) while still reporting the exact resolved data
  directory in both human and JSON output.
- **Explicit arguments and probing**:
  - `--icons-directory <dir>` (required, single non-blank value, canonicalized
    via `toRealPath()`).
  - `--data-directory <dir>` (optional, single non-blank value, canonicalized
    via `toRealPath()` and loaded directly via `GameData.load(...)` without
    consulting `AppBootstrap`).
  - `--json` (optional, single occurrence).
  - `DirectoryProbe` reads `BasicFileAttributes` so missing paths
    (`NoSuchFileException`) and non-directories map cleanly to exit `2`
    (`invalid-arguments`), whereas unreadable directories
    (`AccessDeniedException`, `IOException`, `SecurityException`) map to exit
    `4` (`operational-failure`) rather than being conflated with non-directories.
- **Exit codes, formatting, and stream routing**:
  - `0` (`ok`): validation completed with zero findings.
  - `2` (`invalid-arguments`): unknown or repeated flags, missing/blank option
    values, missing `--icons-directory`, unexpected positional arguments, or
    missing/non-directory path arguments (includes usage line).
  - `3` (`findings`): validation completed with one or more missing images,
    orphan images, or missing **Starship Traits**.
  - `4` (`operational-failure`): `IOException`, `SecurityException`,
    `GameDataLoadException`, or `AppBootstrapException` (with chained cause
    explanations).
  - Default human-readable mode reports resolved directories, per-category
    counts, deterministic finding lists, and final result status; `--json`
    emits a self-contained, hand-escaped JSON object (zero added dependencies)
    containing `status`, `exitCode`, `dataDirectory`, `iconsDirectory`,
    `missingShipImages` (`shipName`, `iconFilename`), `orphanImages`,
    `missingStarshipTraits`, and `error`.
  - Stream routing: `--json` always writes to `stdout` across all exit codes so
    scripts always parse valid JSON; human-readable output writes `0` and `3`
    to `stdout` and `2` and `4` to `stderr`.
- **Gradle `validateGameData` task**:
  - Registered as a headless `JavaExec` task in the `"verification"` group
    configured with the JDK 25 toolchain, `java.awt.headless=true`, main
    runtime classpath, and `mainClass = "com.kor.admiralty.GameDataValidator"`.
  - Passes no implicit target directory itself (mirroring `shipArtworkTool`);
    callers pass explicit flags via `--args='--icons-directory icons'` (plus
    optional `--data-directory` and `--json`). No standalone launcher
    distribution bundle (`CreateStartScripts` / `Sync`) is added.

## Legacy `ui.DataValidator` retirement and repository Ship-image cleanup

- **Complete retirement**: Deleted `src/com/kor/admiralty/ui/DataValidator.java`
  and `test/com/kor/admiralty/ui/DataValidatorTest.java` with no deprecated
  forwarding shim.
- **`DesktopLaunch.launchReadOnly` preserved**: `TraitViewer` remains an active
  read-only desktop Swing entry point, so `DesktopLaunch.launchReadOnly` stays
  intact.
- **Repository Ship-image discrepancies resolved**:
  - Performed case-safe two-step `git mv` renames of `Risian_Corvette.png` to
    `Risian_corvette.png` in both `icons/` and
    `src/com/kor/admiralty/ui/resources/`, aligning both remote GitHub lookups
    and case-sensitive packaged thin-JAR resource lookups with
    `Ship.getIconName()` for `Risian corvette`.
  - Removed orphaned `icons/Caitian_Atrox_Carrier.png` (byte-identical
    duplicate of `icons/Caitan_Atrox_Carrier.png`, which matches
    `data/ships.csv`) and `icons/Fekihri_Warship_T6.png` (no matching **Ship**
    in `data/ships.csv`).
  - Left all `data/*.csv` files and `data/hashes.md5` completely untouched.

## Relationship to prior design decisions, domain docs, and ADRs

- **Supersedes Round 1 deferral in
  `docs/design/application-session-seam-decisions.md`**: Appends a dated
  follow-up section superseding the Round 1 retention of `ui.DataValidator`
  under `DesktopLaunch.launchReadOnly` (matching the Candidate 01
  `UpdateDataFiles` follow-up pattern).
- **`GLOSSARY.md` unchanged**: No new Star Trek Online Admiralty domain terms
  are introduced; code, CLI output, and design documentation use canonical
  **GameData**, **Ship**, **Starship Trait**, **Ship Artwork**, **Ship
  image**, and **Icon Cache** terminology.
- **ADRs 0001–0003 preserved without modification and no new ADR**:
  - ADR-0001: `AppBootstrap` remains the single owner of data-directory
    resolution.
  - ADR-0002: Gradle Kotlin DSL, JDK 25, thin JAR manifest (`Main-Class:
    com.kor.admiralty.ui.AdmiraltyConsole`), and packaged `src/com/**`
    resources remain intact (`verifyThinJar` verifies the renamed bundled
    `Risian_corvette.png` resource automatically).
  - ADR-0003: Aligning `Risian_corvette.png` casing in both `icons/` and
    `src/com/kor/admiralty/ui/resources/` fixes case-sensitive bundled and
    remote **Ship image** resolution without altering `ShipArtwork`'s stable
    live handle design.

## Scope boundaries

Deliberately out of scope for `#99` / `#100` / `#101`:

- Adding unresolved **Starship Trait** reference checks against `traits.csv`,
  `hashes.md5` digest verification, or dangling `renamed.csv` target checks.
- Modifying any **GameData** CSV files or `hashes.md5`.
- Retaining a Swing validation window or adding a UI menu item for
  **GameData** validation.
- Adding a live-repository `icons/` cleanliness assertion inside the JUnit
  `test` suite (new **Ships** added ahead of their PNG icons must not fail unit
  tests).
- Adding a standalone launcher distribution bundle (`CreateStartScripts` /
  `Sync`) or a separate standalone usage guide outside this document.
- Removing or modifying `DesktopLaunch.launchReadOnly` (still required by
  `TraitViewer`).
- Modifying `GLOSSARY.md` or creating/reopening ADRs 0001–0003.

## Testing, architecture guardrails, and live verification

`ArchitectureTest` permanently enforces the Candidate 08 boundaries:

1. **`GameDataValidator` seam and `ui.DataValidator` retirement**
   (`gameDataValidatorLocksHeadlessSeamAndRetiresLegacyUiDataValidator`):
   rejects any return of `ui/DataValidator.java`, any `DataValidator.java` file
   or `DataValidator` type declaration across production sources, any import or
   code-token reference to `DataValidator`, and runtime loading of
   `com.kor.admiralty.ui.DataValidator`; locks `GameDataValidator` as
   `public final` with a sole `private` constructor, zero exposed or mutable
   static fields, exact public surface (`main`, `validate`, `MissingShipImage`,
   `ValidationReport` with `hasFindings()`), package-private `BootstrapProvider`
   and `DirectoryProbe` seams, and zero imports or references to
   `com.kor.admiralty.ui`, `javax.swing`, `java.awt`, `AppSession`,
   `AdmiralsStore`, `ShipArtwork`, or `GameDataRefresh`.
2. **Existing lower-layer and bootstrap locks preserved**:
   `appBootstrapExposesNoLegacyBootstrapOrPublicInternalSeams` and
   `ioModuleExposesOnlyItsThirteenNamedPublicSeams` remain intact and green.

Headless JUnit behavioral coverage (`GameDataValidatorTest`) exercises every
settled seam over isolated synthetic `@TempDir` fixtures without depending on
live repository `icons/` cleanliness:

- `GameDataValidator.validate`: clean immutable reports, defensive list copies
  and null rejection on `MissingShipImage` and `ValidationReport`, exact
  case-sensitive Ship-image matching (explicitly verifying differing-case
  `Risian_Corvette.png` vs. `Risian_corvette.png` fails on Windows), direct
  regular lowercase `.png` filtering (ignoring `.txt`, uppercase `.PNG`,
  subdirectories including `.png`-suffixed directories, and symlinks where
  supported), Tier 6 non-Epic non-`Fleet` **Starship Trait** eligibility under
  both default and Turkish (`tr-TR`) locales, deterministic sorting, null
  argument guards, and `NoSuchFileException` / `NotDirectoryException`
  propagation.
- `GameDataValidator.run`: clean (`0`) and findings (`3`) outcomes in human and
  `--json` modes (including JSON escaping), explicit `--data-directory`
  override bypassing `AppBootstrap`, ADR-0001 `AppBootstrap` fallback proving
  zero `admirals.xml` creation / corrupt `admirals.xml` tolerance / zero
  **Ship Artwork** opens / zero **GameData Refresh** thread startup /
  `AppBootstrapException` exit `4`, exhaustive invalid-argument cases (`2`),
  malformed **GameData** and scripted `DirectoryProbe` operational failures
  (`4`), and exact `stdout`/`stderr` stream routing.

End-to-end verification on JDK 25 confirmed:

- `.\gradlew.bat clean build` passes green, including `test`, `verifyThinJar`
  (confirming `com/kor/admiralty/ui/resources/Risian_corvette.png` in the
  packaged thin JAR), `verifyExplodedBootstrap`, and `verifyPackagedBootstrap`.
- Live `.\gradlew.bat validateGameData --args='--icons-directory icons'` and
  `.\gradlew.bat validateGameData --args='--icons-directory icons --json'` both
  exit with code `0` (`ok`) and zero missing images, orphan images, or missing
  **Starship Traits** (resolving the baseline 1 missing image and 3 orphan
  images reported before cleanup).
