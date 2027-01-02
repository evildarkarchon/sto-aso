# JavaFX 27 Fluent UI Migration Verification

This record captures the automated cutover verification evidence for the ASO
JavaFX 27 + AtlantaFX 3.0.0 Fluent UI modernization (GitHub Issue `#128`,
[JavaFX Modernization Blueprint](../design/javafx-modernization-blueprint.md)
§5.2 and §6.2). All automated build, visual, native-Glass smoke, `jpackage`
bundle, v1.x data migration, portable-mode, and CLI drills passed on Windows.
The human interactive desktop walkthrough (`nativeUiSmoke --args="--interactive"`),
the merge of `feat/javafx-fluent-ui` into `master`, and the deletion of
`prototype/fluent-ui` remain **pending human cutover** and are listed explicitly
at the end of this record.

## Verification context

- **Date:** 2027-01-02 (`UTC-08:00`)
- **Host OS:** Windows (`Microsoft Windows NT 10.0.26300.0`, x64)
- **JDK:** Eclipse Temurin OpenJDK `25.0.4.1+1-LTS` (`JAVA_HOME=C:\OpenJDK\jdk-25`)
- **Gradle Wrapper:** Gradle `9.7.1` (Configuration Cache enabled on all gates)
- **Branch:** `assignment-ux-fix` branched off integration branch `feat/javafx-fluent-ui` (`d2014fe6ebb18d68ced05dd7eca596da22fb4f54`)
- **Bundle under test:** `STO-ASO-2.0.0-SNAPSHOT-windows-x64.zip` (`47,936,645` bytes, SHA-256 `5DB2F494F3377667B069038FECD32D9AC8DACD2FEF90AAE26456A15EC5E8C676`)

All Windows bundle, v1.x compatibility, portable-mode, and CLI drills ran inside
an isolated temporary folder under `%TEMP%` outside the repository and removed
the temporary folder on completion. No user profile directory or personal
`admirals.xml` was modified.

## Gate 1: Automated Build, Test Suite, and Architecture Guard

Exact command:

```powershell
.\gradlew.bat clean build --configuration-cache --console=plain
```

Observed outcome:

- **Result:** `BUILD SUCCESSFUL` (13 tasks executed, Gradle Configuration Cache stored/reused).
- **JUnit 5 dual-headless suite** (`java.awt.headless=true`, `glass.platform=headless`, `prism.order=sw`): **734 tests across 77 suites — 0 failures, 0 errors, 0 skipped** (summed from `build/test-results/test/TEST-*.xml`).
- **Bootstrap and artifact probes:** `verifyAppJar`, `verifyExplodedBootstrap`, and `verifyPackagedBootstrap` all passed.
- **Native-access & JavaFX warnings:** Zero JEP 472 restricted-method warnings and zero unsupported-JavaFX configuration warnings.
- **`ArchitectureTest` (43 tests across 6 `@Nested` groups — 0 failures):**

| `@Nested` contract group | Tests | Outcome |
| --- | ---: | --- |
| `DomainBoundaries` | 17 | Pass |
| `JavaFxUiModules` | 6 | Pass |
| `PersistenceAndLifecycle` | 12 | Pass |
| `RetiredSwingAndLegacyTypes` | 3 | Pass |
| `ShipArtworkModule` | 3 | Pass |
| `ShipFilterModule` | 2 | Pass |

## Gate 2: Visual Gallery & Native Glass Verification

### Automated Headless Glass Visual Gallery (`captureUiVisualBaselines`)

Exact commands:

```powershell
.\gradlew.bat captureUiVisualBaselines --configuration-cache --console=plain
.\gradlew.bat captureUiVisualBaselines --args="build/ui-visual-compare-check --compare build/ui-visual-baselines" --configuration-cache --console=plain
```

Observed outcome:

- Captured **38 deterministic PNGs** under untracked `build/ui-visual-baselines/` using explicit `1280×800` `Scene` sizing (avoiding `JDK-8364201`'s headless `1000×1000` clip) and offline deterministic `GameData` + **Ship Artwork** fixtures (`UiVerificationFixture` / `OfflineAppSessionFixture`):
  - **Light & Dark Variant A full-window `1280×800` gallery (20 PNGs):** Primary Ships, Primary Ships with expanded **Ship Filter**, One-Time Ships, Assignments (`1`-slot solved with default-expanded compact 2-row numeric editor), Assignments (`3`-slot solved mixing reusable and **One-Time Ship** cards), Assignments pre-Plan selection with default-expanded inline numeric editor, Roster **Starship Traits**, **GameData** **Starship Traits** (`Enhanced Power Condensers` `##` ATX heading + `Delphic Phasing` 2-level nested bullets), **Ship Usage** (`Most Used`), and zero-**Admiral** empty state.
  - **Light & Dark modal dialog content panes (16 PNGs):** `Add Active Ships`, `Add One-Time Ships`, `Remove Roster Cards`, `AboutDialog`, `ErrorDialog` (collapsed and expanded), Delete **Admiral** confirmation, and Clear **Ship Usage** confirmation.
  - **Live Ship Artwork swap pair (2 PNGs):** `live/live-before.png` and `live/live-after.png` verifying in-place fallback-to-specific replacement strictly inside the `64×64` **Ship Artwork** slot bounds.
- `--compare` self-verification reported: `Visual comparison passed: 38 PNG(s) matched exactly.` (the temporary comparison directory was removed immediately afterward).
- Zero `CssStyleHelper` warnings in capture logs.
- **Visual inspection summary and polish fixes applied during Phase 2F:**
  - Direct inspection of rendered `1280×800` Light and Dark PNGs caught and resolved four UI polish issues, each re-verified with fresh captures and unit tests:
    1. **CSS `ClassCastException` on card metadata pills:** Replaced indirect `-aso-card-stat-pill-bg` lookup on `.aso-ship-meta-tag` and `.aso-ship-stat-pill` in `fluent-overrides.css` with direct Always-Dark invariant `rgba(255, 255, 255, 0.10)`.
    2. **Accent button foreground polarity:** Updated `FluentThemeController` (`MIN_WHITE_ON_ACCENT_CONTRAST = 3.5`) so saturated blue accent buttons (`#157EFB`, `#0078D4`, `#0067C0`) render crisp white (`#FFFFFF`) text/icons while bright pastel Dark accents (`#60CDFF`) retain dark `#111111` text (regression-tested in `FluentThemeControllerTest`).
    3. **Narrow split-pane Ship Filter wrapping:** Replaced the rigid 4-column `GridPane` in `ShipFilterView` with a responsive `FlowPane` of 4 column groups (`minWidth = USE_PREF_SIZE`), preserving 4 horizontal columns on wide surfaces and wrapping cleanly into 2×2 in narrow split panes without ellipsis clipping.
    4. **Wrapped dialog & detail label truncation:** Added `setMinHeight(Region.USE_PREF_SIZE)` to wrapped `Label` nodes in `AboutDialog`, `ErrorDialog`, `AdmiralWorkspaceHost`, `ShipUsageView`, and `ShipDetailsView` so multiline text never clips vertically.
  - Final re-inspection confirmed clean Light/Dark contrast, crisp Always-Dark STO cards, readable CommonMark **Starship Trait** headings and nested bullets, and zero layout overlap or clipping.

### Automated Native OS Glass Smoke (`nativeUiSmoke --args="--smoke"`)

Exact command:

```powershell
.\gradlew.bat nativeUiSmoke --args="--smoke" --configuration-cache --console=plain
```

Observed outcome:

- Ran against the real non-headless Windows Glass toolkit (`java.awt.headless=false`, Configuration Cache enabled) with all **6 programmatic checks passing**:
  1. `StageStyle.EXTENDED` + `HeaderBar` live show, resize (`1280×800` → `1120×720`), `alwaysOnTop` pin toggle, and Light/Dark/System theme cycling (`style=EXTENDED`, `headerBar=1264x44`).
  2. Linux CSD `HeaderButtonGroup` install/uninstall and `StageStyle.DECORATED` fallback verification.
  3. Real modal `showAndWait()` accept, cancel, and window-close flows on `ShipFilterViews` selection dialogs.
  4. Real modal Delete **Admiral** confirmation verifying Cancel-by-default semantics.
  5. Real modal `AboutDialog` verifying non-null `Strings.Version()` (`2.0.0-SNAPSHOT`) and `"Open Data Folder"` callback invocation.
  6. Clean `Application` teardown with zero CSS or JavaFX warnings.

### Human Interactive Desktop Walkthrough (`nativeUiSmoke --args="--interactive"`)

- **Status:** **PENDING HUMAN CUTOVER** (see [Pending Human Cutover Actions](#pending-human-cutover-actions) below).

## Gate 3: Packaged `jpackage` App-Image & Portable Archive

Exact command:

```powershell
.\gradlew.bat packageAppImage packagePortableArchive verifyAppImage --configuration-cache --console=plain
```

Observed outcome:

- **Result:** `BUILD SUCCESSFUL` (Configuration Cache enabled).
- Produced self-contained Windows `app-image` and portable ZIP archive:
  - `build/distributions/STO-ASO-2.0.0-SNAPSHOT-windows-x64.zip` (`47,936,645` bytes, SHA-256 `5DB2F494F3377667B069038FECD32D9AC8DACD2FEF90AAE26456A15EC5E8C676`).
- `verifyAppImage` confirmed bundled `STO-ASO.exe`, console launcher `ship-artwork-tool.exe`, custom `jlink` runtime, `app/data/` seed payload, and clean runtime probes.

## Gate 4: Live Windows Bundle, v1.x Data, Portable Mode, and CLI Drills

The portable archive from Gate 3 was extracted into an isolated temporary
directory outside the repository (`%TEMP%\aso-gate4-drill-*`, verified removed
with `exists=False` after the run). Every drill invoked the real native
`STO-ASO.exe` or `ship-artwork-tool.exe` launchers and verified files on disk:

| Drill | Target & Conditions | Observed Result |
| --- | --- | --- |
| **4A: Fresh empty `ASO_DATA_DIR`** | Native `STO-ASO.exe` launched with empty `ASO_DATA_DIR`, closed via `CloseMainWindow()`, then relaunched 3 times with `LIGHT`/`DARK`/`SYSTEM` + `window.stayOnTop` toggled in `preferences.properties` | **PASS** — exit `0`, window title `'STO Admiralty System Optimizer'`; seeded `ships.csv`, `assignments.csv`, `events.csv`, `traits.csv`, `hashes.md5`, `.bundled-seed.md5` (SHA-256 `575352B1C43852D404B445CFF0AAB7D662E9E21CCD5C3284BFD797681878215F` matching `$APPDIR/data/hashes.md5`), `admirals.xml`, and `preferences.properties`; all 3 theme/pin relaunches exited `0` and preserved `preferences.properties` |
| **4B: Real v1.x `admirals.xml` + `ship-artwork-v2.zip` round-trip** | `test/resources/admirals/historical-compatibility-matrix.xml` + verified `ship-artwork-v2.zip` loaded via bundled `app/*` against production **GameData**, planned & deployed a 1-slot **Assignment**, saved, reopened, then launched in real native `STO-ASO.exe` | **PASS** — `Strings.Version()=2.0.0-SNAPSHOT`; restored `'Historical Admiral'` (`active 2→1`, `maintenance 1→2`, `oneTime 2→0`, `deployed=3`, `usage={Danube Runabout=5, Type 10 Shuttle=2, Class F Shuttle=4}`); reopened identically with namespace-free `<admirals>` / `<admiral>` XML intact; native `STO-ASO.exe` exited `0`, `ship-artwork-tool.exe verify` confirmed `v2.status=valid`, `staleEntries=2`, identical `ship-artwork-v2.zip` SHA-256 (`shaSame=True`, zero **Icon Cache** rebuild), and `0` quarantine files |
| **4C-1: Opt-in `portable.marker`** | Empty `$ROOTDIR\portable.marker` beside `STO-ASO.exe` with `ASO_DATA_DIR` unset | **PASS** — native `STO-ASO.exe` exited `0`; seeded `GameData` and persisted `admirals.xml` + `preferences.properties` inside `$ROOTDIR\data` |
| **4C-2: Legacy `$ROOTDIR\ships.csv`** | Production `GameData` CSVs placed beside `STO-ASO.exe` with no `portable.marker` and `ASO_DATA_DIR` unset | **PASS** — native `STO-ASO.exe` exited `0`; resolved directly to `$ROOTDIR` and persisted `admirals.xml` + `preferences.properties` beside `STO-ASO.exe` (not in `$ROOTDIR\data`) |
| **4D-CLI: Bundled `ship-artwork-tool.exe`** | Production CSVs + legacy `test/resources/ship-artwork/legacy/recognizable.zip` (`icons.zip`) | **PASS** — `inspect --json` exit `0` (`v2=absent`, `legacy.matched=2`, read-only confirmed); `migrate --json` exit `0` (`migrated=2`, `icons.zip` SHA-256 unchanged `8B1907B3105768F99EF82488AE9E13545DDA8FE9E0250AAC96A23F002627669C`); `verify --json` exit `0` (`v2=valid`, `staleEntries=2`, `ship-artwork-v2.zip` SHA-256 `D2A7E4B9C58E9282FCF884E0055DDA49FB7ED1E343890146E8DF593D2E5A6879`) |

### Gradle Data & Filter Diagnostics

Exact commands:

```powershell
.\gradlew.bat validateGameData --args="--icons-directory icons" --configuration-cache --console=plain
.\gradlew.bat shipFilterDiagnostic --configuration-cache --console=plain
```

Observed outcomes:

- `validateGameData`: `Missing Ship images (0): none`, `Orphan images (0): none`, `Missing Starship Traits (0): none`, `Result: ok (exit 0)` (`BUILD SUCCESSFUL`, Configuration Cache stored).
- `shipFilterDiagnostic`: `558/558 ships.` (`BUILD SUCCESSFUL`, Configuration Cache stored).

## Gate 5: Completed Retirements & Documentation Updates

The following build, ADR, and documentation cleanups are complete on `phase-2f`:

- **Build retirement (`build.gradle.kts`):** Removed `org.openrewrite.rewrite`, its `rewrite { ... }` block, and `rewrite("org.openrewrite.recipe:rewrite-migrate-java:3.42.1")`; registered configuration-cache-safe `captureUiVisualBaselines` and `nativeUiSmoke` tasks.
- **Deleted superseded ADRs (3):**
  - `docs/adr/0001-data-dir-beside-executable.md` (superseded by ADR-0006)
  - `docs/adr/0002-gradle-kotlin-dsl-build.md` (superseded by ADR-0007)
  - `docs/adr/0003-stable-live-ship-artwork-handles.md` (superseded by ADR-0008)
  - Retained active ADRs `0004`–`0009`.
- **Deleted Swing-only design notes (6):**
  - `docs/design/admiral-workspace-dialogs-seam-decisions.md`
  - `docs/design/admiral-workspace-projection-seam-decisions.md`
  - `docs/design/assignment-editor-seam-decisions.md`
  - `docs/design/ship-filter-retirement-verification.md`
  - `docs/design/ship-usage-seam-decisions.md`
  - `docs/design/ui-helpers-renderers-seam-decisions.md`
  - Preserved all 13 non-Swing domain/IO/lifecycle/**Ship Artwork**/**Ship Filter** design docs, `docs/design/javafx-modernization-blueprint.md`, archival `docs/visual-baselines/`, and `docs/verification/`.
- **Updated docs:** `AGENTS.md`, `README.md` (including per-user data directories and v1.x data migration copy instructions), `docs/ship-artwork-tool.md` (bundled `jpackage` native CLI launcher & per-user paths), and `docs/design/javafx-modernization-blueprint.md` status header.

## Pending Human Cutover Actions

Per explicit cutover boundary instructions, the following manual actions were
intentionally **not** executed during automated verification and remain pending
human review and execution:

1. **Gate 2 interactive desktop walkthrough:** Launch the live deterministic fixture and perform a manual desktop walkthrough across Light/Dark/System themes, window chrome/pinning, dialogs, **Ship Filter**, **Assignments** planning/deployment, and **Starship Trait** rendering:
   ```powershell
   .\gradlew.bat nativeUiSmoke --args="--interactive"
   ```
2. **Merge integration branch to `master`:** After human walkthrough sign-off, merge `feat/javafx-fluent-ui` into `master` with a standard merge commit (preserving phase history).
3. **Delete throwaway prototype branch:** After merge to `master`, delete branch `prototype/fluent-ui` (keeping archival `research/*` branches intact).
