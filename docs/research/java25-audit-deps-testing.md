# Java 25+ Modernization, Dependency Upgrades, Markdown Rendering, and JavaFX Testing Research

- **Ticket:** Wayfinder #106 (Map #103)
- **Repository:** `evildarkarchon/sto-aso`
- **Constraints:** Java 25 LTS minimum; GPL-3.0-or-later compatible open-source dependencies only; preserve `admirals.xml`, **GameData**, and **Icon Cache** compatibility.
- **Domain terminology:** Canonical terms follow `GLOSSARY.md` (**GameData**, **GameData Refresh**, **Ship**, **Ship Filter**, **One-Time Ship**, **Renamed Ship**, **Starship Trait**, **Special Ability**, **Assignment**, **Assignment Template**, **Event**, **Solution**, **Roster**, **Admiral**, **Ship Artwork**, **Icon Cache**).
- **ADR check:** No recommendation below contradicts ADR-0001 (`docs/adr/0001-data-dir-beside-executable.md`), ADR-0002 (`docs/adr/0002-gradle-kotlin-dsl-build.md`), or ADR-0003 (`docs/adr/0003-stable-live-ship-artwork-handles.md`). Note that ADR-0002 explicitly deferred dependency upgrades to separate work (keeping Maven's inactive `commons-codec:1.17.2` constraint only for migration parity), and ADR-0003 explicitly acknowledged that moving presentation away from Swing requires a new **Ship Artwork** seam.

---

## Executive Summary

| Area | Finding | Recommendation |
| --- | --- | --- |
| **Java 25+ codebase & OpenRewrite** | `.\gradlew.bat rewriteDryRun` fails on a JDK 27 daemon (`Unable to construct Java25Parser`), but succeeds cleanly with `-Dorg.gradle.java.home` set to JDK 25. Only **8 production files** (6 non-UI, 2 UI) and **24 test files** have OpenRewrite findings; non-UI code still has **94 redundant explicit diamond type arguments**, **22 legacy `Collections.*` / `Collectors.toList()` calls**, a **6-vs-3 `java.util.logging` vs `System.Logger` split**, and 1 legacy `switch` (`EventReward`, where `Maintenance50`/`Maintenance100` silently fall through to `"None"`). Most domain value types are already records or sealed hierarchies. | Apply OpenRewrite selectively (accept `getFirst()`, `case null`, `inflater.close()`, `@Serial`, extra semicolon removal; review `RedundantUtf8Charset` and `ReplaceSystemOutWithIOPrint`). Do a targeted non-UI Java 25 polish pass (diamond operator, `List.of`/`copyOf`, `HexFormat`, `EventReward` switch expression) while respecting `ArchitectureTest` locks that intentionally keep `Ship`, `RosterCard`, `RosterChange`, `Deployment`, `AssignmentSolution`, and `CompositeSolution` as concrete final classes. |
| **Jakarta JAXB 4.x (`AdmiralsStore`)** | Latest stable Jakarta XML Binding 4.0 line is `jakarta.xml.bind:jakarta.xml.bind-api:4.0.6` + `org.glassfish.jaxb:jaxb-runtime:4.0.10` (fixes CVE-2026-92877 & CVE-2026-148633, enables secure XML processing by default). Every JAR in the runtime closure is **EDL 1.0 (`BSD-3-Clause`)**, fully compatible with GPL-3.0-or-later. `SingleMapNodeProperty` preserves `<usage><entry><key>...</key><value>...</value></entry></usage>` identically. **JPMS/`jlink` caveat:** `org.glassfish.jaxb.runtime` requires `java.desktop` and `org.glassfish.jaxb.core` requires `java.compiler`. | Migrate `AdmiralsStore` to `implementation("jakarta.xml.bind:jakarta.xml.bind-api:4.0.6")` + `runtimeOnly("org.glassfish.jaxb:jaxb-runtime:4.0.10")`, update `AdmiralsStoreTest` and 4 `ArchitectureTest` checks. In future `module-info.java`, add `requires jakarta.xml.bind;` + `opens com.kor.admiralty.io to jakarta.xml.bind;`. Optionally evaluate replacing JAXB with JDK's built-in `java.xml` (StAX) later if stripping `java.desktop`/`java.compiler` from `jlink` images matters. |
| **Apache Commons CSV** | Latest stable release is `org.apache.commons:commons-csv:1.14.1` (**Apache-2.0**, GPL-3.0-or-later compatible). `CSVFormat.EXCEL.withHeader()` is deprecated since 1.9.0, and `CSVFormat.Builder.build()` is deprecated since 1.13.0. **New transitives:** `1.14.1` adds runtime dependencies on `commons-io:2.20.0` and `commons-codec:1.19.0` (both Apache-2.0, `Automatic-Module-Name` only). | Upgrade to `org.apache.commons:commons-csv:1.14.1`, replace `CSVFormat.EXCEL.withHeader()` in `GameDataIngestion.java:283` with a cached `CSVFormat.EXCEL.builder().setHeader().setSkipHeaderRecord(true).get()`, and delete the obsolete `commons-codec:1.17.2` constraint in `build.gradle.kts:49-51`. |
| **Markdown (`txtmark` replacement)** | `txtmark:0.13` (unmaintained since 2015) is confined strictly to `StarshipTraitCellRenderer.java`. Across all 130 rows of `data/traits.csv`, only headings (`#`/`##`), paragraphs, 1–2 level `* ` bullet lists, `**bold**`, and `*italic*` appear—plus **13 traits with literal `_` stat placeholders** and **1 critical CommonMark trap:** `Enhanced Power Condensers` (`data/traits.csv:34`) uses `##Applies Enhanced Power Condensers:` with **no space after `##`**, which CommonMark 0.31.2 §4.2 treats as plain text rather than `<h2>`. | Replace `txtmark:0.13` with **`org.commonmark:commonmark:0.33.0`** (**BSD-2-Clause**, zero transitive dependencies, explicit JPMS `module org.commonmark`), normalize ATX headings (`(?m)^(#{1,6})(?=[^#\s])` → `$1 `) before parsing, and render the AST directly into native JavaFX `VBox`/`TextFlow`/`Text` nodes via a ~80-line visitor—avoiding `javafx-web` (`WebView`) completely. |
| **SwingX & `commons-codec`** | `org.swinglabs.swingx:swingx-all:1.6.4` (LGPL-2.1, last released 2012) has **exactly one production caller**: `JXTaskPane` in `src/com/kor/admiralty/ui/shipfilter/ShipFilterView.java:25`. The `commons-codec:1.17.2` constraint has **zero** callers or transitive consumers in `runtimeClasspath` or `testRuntimeClasspath`. | Drop `swingx-all` during the JavaFX migration (replace `JXTaskPane` with JavaFX `TitledPane`). Delete the inactive `commons-codec:1.17.2` constraint immediately. |
| **JavaFX 25+ Headless Testing** | `org.testfx:openjfx-monocle` stopped at **`21.0.2`** (Feb 2024)—**no JavaFX 25+ build exists**. `TestFX` (`4.0.18`, Feb 2024) is in minimal maintenance. OpenJFX's built-in pure-Java Headless Glass platform (`JDK-8324941`, `-Dglass.platform=headless -Dprism.order=sw`) landed in **JavaFX 26** and is **NOT backported to JavaFX 25 LTS (`jfx25u`)**—however, both **JavaFX 26** (`--release 24`) and **JavaFX 27** (`--release 25`) run on **JDK 25 LTS**. | Do **not** adopt Monocle or TestFX. Use a 3-tier test strategy matching ASO's fast `.\gradlew.bat test` culture: **(1)** pure headless ViewModel/presentation-state tests (zero FX toolkit), **(2)** thin FX control/binding/rendering tests via a ~40-line repo-owned JUnit 5 `Platform.startup` extension (`Platform.setImplicitExit(false)`) using `-Dglass.platform=headless -Dprism.order=sw` on JavaFX 26/27 (or `xvfb-run` on Linux CI if pinning JavaFX 25 LTS), and **(3)** opt-in `JavaExec` visual/native baseline tasks. |

---

## 1. Java 25+ Codebase Audit

### 1.1 OpenRewrite `UpgradeToJava25` Dry-Run Findings

#### Tooling Finding: Gradle Daemon JVM Sensitivity
Running `.\gradlew.bat rewriteDryRun` when the current JVM is OpenJDK 27 (`27.0.1.1`) fails inside `:rewriteDryRun` even though `build.gradle.kts` configures a Java 25 toolchain:

```text
java.lang.IllegalStateException: Unable to construct Java25Parser. java.version: 27.0.1.1
```

Because `org.openrewrite.rewrite:7.39.0` executes in the Gradle daemon JVM rather than the `JavaCompile` toolchain JVM, invoking OpenRewrite requires running the Gradle daemon on JDK 25 (e.g., `.\gradlew.bat rewriteDryRun "-Dorg.gradle.java.home=C:\OpenJDK\jdk-25"`). With Temurin JDK 25 (`25.0.4.1+1-LTS`), `:rewriteDryRun` succeeds in 35s and generates `build/reports/rewrite/rewrite.patch` (1,469 lines touching **32 files**: 6 non-UI production files, 2 UI production files, and 24 test files).

#### Production Files in `rewrite.patch` (8 files total)

| Scope | File | OpenRewrite Recipe | Proposed Change | Assessment |
| --- | --- | --- | --- | --- |
| Non-UI | `src/com/kor/admiralty/beans/Solver.java:101` | `util.ListFirstAndLast` | `assignments.get(0)` → `assignments.getFirst()` | **Accept** (pair manually with `!assignments.isEmpty()`). |
| Non-UI | `src/com/kor/admiralty/enums/ShipSortOrder.java:24` | `staticanalysis.RemoveExtraSemicolons` | `Default;` → `Default` | **Accept** (trivial cleanup). |
| Non-UI | `src/com/kor/admiralty/enums/ShipUsageSortOrder.java:26` | `staticanalysis.RemoveExtraSemicolons` | `LeastUsed;` → `LeastUsed` | **Accept** (trivial cleanup). |
| Non-UI | `src/com/kor/admiralty/GameDataValidator.java:265-269` | `lang.NullCheckAsSwitchCase` | Fold preceding `if (arg == null)` into `case null ->` inside `switch (arg)` | **Accept** (idiomatic Java 21+ pattern switch). |
| Non-UI | `src/com/kor/admiralty/io/GameDataRefresh.java:453,777,819-821` | `nio.file.RedundantUtf8Charset` | Drop explicit `StandardCharsets.UTF_8` from `Files.newBufferedReader` / `newBufferedWriter` (default UTF-8 since Java 18 / JEP 400 and NIO `Files` methods always defaulted to UTF-8) | **Optional / Accept** (NIO `Files.newBufferedReader(Path)` / `newBufferedWriter(Path)` have always specified UTF-8 in their Javadoc since JDK 8; keeping or dropping is stylistic). |
| Non-UI | `src/com/kor/admiralty/io/RosterTextTransfer.java:58,79` | `nio.file.RedundantUtf8Charset` | Drop explicit `StandardCharsets.UTF_8` from `Files.write(Path, Iterable)` and `Files.newBufferedReader(Path)` | **Optional / Accept** (same NIO UTF-8 guarantee; note `docs/design/admirals-persistence-seam-decisions.md` calls out explicit UTF-8 over NIO). |
| UI | `src/com/kor/admiralty/ui/artwork/ArtworkHandle.java:23` | `AddSerialAnnotationToSerialVersionUID` | Add `@Serial` to `serialVersionUID` | **Accept** (will be retired anyway when Swing `ImageIcon` moves to JavaFX). |
| UI | `src/com/kor/admiralty/ui/artwork/ArtworkPng.java:42` | `util.MigrateInflaterDeflaterToClose` | `inflater.end()` → `inflater.close()` (Java 25 `Inflater implements AutoCloseable` — JDK-8225763; better yet, convert `Inflater` to `try-with-resources`) | **Accept** (genuine Java 25 API modernization; `ArtworkPng` is UI-independent PNG logic that can survive into JavaFX). |

#### Test Files in `rewrite.patch` (24 files total)

- **`util.ListFirstAndLast` (19 test files):** `AppBootstrapTest`, `AppSessionTest`, `AdmiralDeploymentTest`, `AdmiralIdentityTest`, `AdmiralScoringBaselineTest`, `AdmiralSolverTest`, `SolutionTest`, `SolverTest`, `RosterTextTransferTest`, `ShipArtworkAcquisitionTest`, `ShipArtworkMigrationTest`, `ShipArtworkTimingTest`, `AssignmentPanelTest`, `DesktopLaunchTest`, `AdmiralPanelTest`, `ShipFilterTest`, `ShipFilterViewTest`, `ShipFilterVisualBaseline`, `ShipUsagePanelTest` — mechanical `.get(0)` → `.getFirst()`.
- **`nio.file.RedundantUtf8Charset` (6 test files):** `GameDataValidatorTest`, `AtomicFileReplacementTest`, `GameDataRefreshTest`, `RosterTextTransferTest`, `ShipArtworkPersistenceTest`, `ShipFilterDiagnosticTest`.
- **`staticanalysis.UseTryWithResources` (1 test file):** `AppSessionTest.java:767,813,903,938` — folds `session.close()` in `finally` into `try (session)`.
- **`lang.UseTextBlocks` (2 test files):** `ShipArtworkRecoveryTest.java:131`, `StarshipTraitCellRendererTest.java:240` — converts multi-line concatenated string literals to text blocks.
- **`lang.IfElseIfConstructToSwitch` (2 test files):** `AssignmentPanelTest.java:283`, `ShipFilterViewTest.java:83` — converts `instanceof` chains to pattern-matching `switch`.
- **`lang.MigrateProcessWaitForDuration` (1 test file):** `SolverTest.java:125` — `process.waitFor(60, TimeUnit.SECONDS)` → `process.waitFor(Duration.ofMinutes(1))` (Java 24+ API!).
- **`io.ReplaceSystemOutWithIOPrint` (2 test files):** `SolverTest.java:163` (`SmallHeapProbe`), `ShipFilterVisualBaseline.java:410,483,501,552,624` — replaces `System.out.println(...)` with Java 25 `IO.println(...)` (JEP 512). **Review before accepting:** `IO` is primarily aimed at compact source files/beginners; keeping `System.out.println` is completely idiomatic in normal classes and avoids subtle differences if stdout redirection is ever used.

---

### 1.2 Pre-Java-25 Idioms Remaining in Non-UI Production Packages

A full manual and scripted audit of every non-UI production file (`src/com/kor/admiralty/*.java`, `beans/*`, `enums/*`, `io/*` — 48 files) identified the following idioms that `UpgradeToJava25` does **not** rewrite:

#### A. Redundant Explicit Type Arguments (Diamond Operator — 94 sites across 13 files)
Despite targeting Java 25, 94 constructor calls still repeat generic type arguments (Java 7+ diamond `<>`):

| File | Count | Representative Lines |
| --- | ---: | --- |
| `src/com/kor/admiralty/beans/Roster.java` | 23 | Lines 169–171, 196, 279, 336, 374–375, 420, 585, 606, 627, 632, 709, 726, 756, 791–794, 805–811 |
| `src/com/kor/admiralty/io/AdmiralsStore.java` | 13 | Lines 95, 99, 128 (×2), 141, 164, 187, 196, 214, 299, 335–338 |
| `src/com/kor/admiralty/io/GameData.java` | 10 | Lines 110, 162–167, 181, 237, 257, 275 |
| `src/com/kor/admiralty/beans/Admirals.java` | 9 | Lines 42, 78, 91, 116, 158–161, 182, 184 |
| `src/com/kor/admiralty/beans/Admiral.java` | 7 | Lines 119, 181, 353, 407, 515, 544, 583 |
| `src/com/kor/admiralty/beans/RosterView.java` | 7 | Lines 77, 83, 89, 94, 99, 105, 114 |
| `src/com/kor/admiralty/beans/Solver.java` | 7 | Lines 57, 61–62, 77, 108, 176, 200 |
| `src/com/kor/admiralty/io/GameDataRefresh.java` | 7 | Lines 120, 175, 318 (`CompletableFuture`), 578, 616, 814, 841 |
| `src/com/kor/admiralty/io/GameDataIngestion.java` | 5 | Lines 143, 169, 201, 221, 246 |
| `src/com/kor/admiralty/io/RosterTextTransfer.java` | 2 | Lines 54, 78 |
| `src/com/kor/admiralty/beans/CompositeSolution.java` | 1 | Line 100 |
| `src/com/kor/admiralty/beans/Deployment.java` | 1 | Line 46 |
| `src/com/kor/admiralty/beans/SpecialAbility.java` | 1 | Line 396 |
| `src/com/kor/admiralty/io/GameDataRefreshOutcome.java` | 1 | Line 102 |

*(Total: 94 sites across 14 files; note `GameDataValidator.java` already uses `<>` cleanly.)*

#### B. Legacy `Collections.*` & `Collectors.toList()` vs Java 9–16 Unmodifiable Factories (23 sites)
- **`Collections.emptyList()` / `emptyMap()` → `List.of()` / `Map.of()` (6 sites):**
  - `src/com/kor/admiralty/beans/Admiral.java:69-72` (3× `emptyList()`, 1× `emptyMap()`)
  - `src/com/kor/admiralty/beans/Roster.java:267` (`Collections.emptyList()`)
  - `src/com/kor/admiralty/beans/Solver.java:197` (`return Collections.emptyList();`)
- **`Collections.unmodifiableList/Map(...)` → `List.copyOf(...)` / `Map.copyOf(...)` (14 safe drop-in sites, 2 sorted-order sites to KEEP):**
  - Safe drop-ins (all elements/keys/values are already guaranteed non-null):
    - `Admiral.java:407`: `Collections.unmodifiableMap(new HashMap<>(usage))` → `Map.copyOf(usage)` (already used in `Admiral.java:420,594-595`!)
    - `Admirals.java:91`: `Collections.unmodifiableList(new ArrayList<>(admirals))` → `List.copyOf(admirals)`
    - `Admirals.java:192`: `Collections.unmodifiableList(rows)` → `List.copyOf(rows)`
    - `CompositeSolution.java:108`: `Collections.unmodifiableList(rosterCards)` → `List.copyOf(rosterCards)`
    - `Deployment.java:53`: `List.copyOf(copiedCards)` (or direct `List.copyOf(cards)` which already validates non-null elements!)
    - `Deployment.java:67-69`: `Collections.unmodifiableList(cards.stream().filter(...).collect(Collectors.toList()))` → `cards.stream().filter(...).toList()` (Java 16 `Stream.toList()`!)
    - `Roster.java:228`: `Collections.unmodifiableList(selectedCards)` → `List.copyOf(selectedCards)`
    - `RosterView.java:81,87,92,97,103,110,114`: 5× `unmodifiableList` → `List.copyOf(...)`, 2× `unmodifiableMap` → `Map.copyOf(...)` (note: `RosterView.immutableCopy` at line 114 already wraps non-null `RosterCard` lists; `List.copyOf` also rejects null elements upfront as promised by the constructor Javadoc).
  - **DO NOT convert to `Set.copyOf` / `Map.copyOf` (preserves sorted iteration order!):**
    - `Admirals.java:122`: `return Collections.unmodifiableSet(shipTypes);` — `shipTypes` is a `TreeSet<Ship>` explicitly documented as "an unmodifiable naturally ordered snapshot". `Set.copyOf` destroys `TreeSet` ordering! (Keep `Collections.unmodifiableSet` or use `Collections.unmodifiableSequencedSet` if exposing `SequencedSet`).
    - `GameData.java:110`: `return Collections.unmodifiableSortedMap(new TreeMap<>(values));` — must remain `SortedMap` to preserve case-insensitive sorted `.values()` order.

#### C. Logging API Split: `java.util.logging.Logger` vs `System.Logger`
The repository currently mixes two JDK logging APIs across 9 production files:

- **`java.util.logging.Logger` (6 production files):**
  - Non-UI (4): `AppBootstrap.java:37-38,48`, `AppSession.java:32-33,43`, `io/AdmiralsStore.java:35-36,44`, `io/AtomicFileReplacement.java:28-29,39`
  - UI (2): `ui/DesktopLaunch.java:38-39`, `ui/panels/ShipRosterPanel.java:47-48`
- **`System.Logger` / `System.getLogger(...)` (3 production files, all in `ui/artwork/`):**
  - `ui/artwork/LegacyArtworkMigration.java:155`
  - `ui/artwork/ShipArtwork.java:184,191,227,420,587`
  - `ui/artwork/ShipArtworkArchive.java:48,216`

**Test & JPMS coupling note:** Five non-artwork tests (`AppBootstrapTest`, `AppSessionTest`, `AtomicFileReplacementTest`, `DesktopLaunchTest`) and even two artwork tests (`ShipArtworkFreshnessTest:155`, `ShipArtworkRecoveryTest:93`) attach custom `java.util.logging.Handler` instances via `java.util.logging.Logger.getLogger(...)` to assert emitted log records (which works for `System.Logger` only because the JDK's default `System.LoggerFinder` delegates to `java.util.logging` when `java.logging` is present). If ASO standardizes on `System.Logger` (Java 9+, no `java.logging` compile dependency in domain/`io`), existing `java.util.logging.Handler` tests continue to work identically when `java.logging` is on the test module path; conversely, standardizing on `java.util.logging` is acceptable only if `java.logging` stays required (note JAXB 4.x currently requires `java.logging`). Standardizing on `System.Logger` across all production packages is the cleaner Java 25+ direction.

#### D. Legacy `switch`, Manual Utilities, and Minor Non-UI Modernization Opportunities
- **`src/com/kor/admiralty/enums/EventReward.java:33-61` (Legacy `switch` + latent enum gap):** The **only** remaining legacy colon-case `switch` statement in non-UI production code. Notably, `EventReward` declares `Maintenance50` and `Maintenance100` on line 24, which currently fall silently into `case None: default: return "None";`. Converting `toString()` to an exhaustive arrow `switch (this)` expression (removing the redundant `private static String toString(EventReward)` helper) makes handling of `Maintenance50` and `Maintenance100` explicit (preserve `"None"` if intentional, or verify game behavior).
- **`src/com/kor/admiralty/io/GameDataRefresh.java:36,246-256` (`LOWER_HEX_DIGITS` loop):** Hand-rolled hexadecimal encoding loop can be replaced with Java 17's `HexFormat.of().formatHex(digest.digest(Files.readAllBytes(file)))` (`java.util.HexFormat`).
- **`src/com/kor/admiralty/beans/SpecialAbility.java`:**
  - Already modern in its sealed `Clause` hierarchy and `switch` expressions (`lines 235, 344, 531, 557`).
  - Line 414: `if (joinedDescription.length() > 0)` → `if (!joinedDescription.isEmpty())` (Java 15 `CharSequence.isEmpty()`).
  - Lines 345–350: `case PerAnyShipClause ignored -> 0;` can use Java 22 unnamed pattern variables `case PerAnyShipClause _ -> 0;` (JEP 456).
  - Lines 466–496: Phase 1 `if (slot == 0) ... else if (slot == 1) ...` and `if (clause instanceof ...)` can use a pattern `switch (clause)` matching Phases 2 & 3.
  - Lines 629–785, 818–831: Repeated `equalsIgnoreCase("eng")` / `"tac"` / `"sci"` `if`/`else if` ladders in `parseSingleClause`, `buildCriticalRatingClause`, `buildWhenAloneClause`, `buildPerShipClause`, and `parseRole` can be simplified with `switch (value.toLowerCase(Locale.ROOT))`.
- **`src/com/kor/admiralty/beans/Solver.java:24-27` & `Roster.java:743,757`:** Trivial lambdas `(left, right) -> compareAssignmentCandidates(left, right)` → `Solver::compareAssignmentCandidates`, and `(left, right) -> left.getShip().compareTo(right.getShip())` → `Comparator.comparing(RosterCard::getShip)`. Also `Solver.java:101`: `assignments.size() > 0` → `!assignments.isEmpty()`.
- **`src/com/kor/admiralty/Globals.java:20-36`:** Non-`final` class with implicit public constructor and `public static boolean DEBUG` initialized in a `static` block catching `Throwable` (`System.getenv("USERDOMAIN").equals("ENTERPRISE")` throws `NullPointerException` whenever `USERDOMAIN` is unset). Replacing with `public static final boolean DEBUG = "ENTERPRISE".equals(System.getenv("USERDOMAIN"));` (if `DEBUG` is never mutated; verify callers) and making `Globals` `final` with a private constructor removes exception-driven control flow.
- **`src/com/kor/admiralty/AppBootstrapException.java:23`:** Currently `public class` (non-`final`), unlike `AdmiralsStoreException` and `GameDataLoadException` which are both `public final`.
- **`src/com/kor/admiralty/beans/ShipUsageRow.java:46-100`:** Already a `record`, but manually re-declares four identical `@Override` accessors (`ship()`, `deploymentCount()`, `inCurrentRoster()`, `inReusableRoster()`) and a custom `equals(Object)` using a record pattern that is semantically identical to the compiler-generated `equals`. Those redundant overrides can be trimmed while keeping Javadoc on the record header `@param` tags and keeping the custom `toString()`.
- **`src/com/kor/admiralty/beans/Roster.java:819-829`:** `CanonicalOneTimeQuantities` has an empty compact constructor `private CanonicalOneTimeQuantities {}` that can be removed.
- **`src/com/kor/admiralty/io/GitHubGameDataRefreshSource.java:31`:** Uses `URI.create(remoteUrl).toURL().openStream()` with no explicit connect/read timeouts. Moving to `java.net.http.HttpClient` is a clean Java 11+ modernization for explicit timeouts and redirect handling, **with one `jlink` trade-off:** `java.net.http` adds a JDK module to custom runtime images (alternatively, `URLConnection` with `setConnectTimeout`/`setReadTimeout` stays inside `java.base`).

---

### 1.3 Records & Sealed Types: Completed Work vs Candidates vs `ArchitectureTest.java` Locks

**Already modernized (do NOT duplicate):**
- **Public records (11):** `beans.Assignment`, `beans.AssignmentTemplate`, `beans.Event`, `beans.ShipUsageRow`, `beans.StarshipTrait`, `beans.DeploymentRejection.{StaleSolution, UnavailableCard, DuplicateCard, InsufficientOneTimeQuantity}`, `GameDataValidator.{MissingShipImage, ValidationReport}`.
- **Package-private / private records (9):** `io.GameDataIngestion.LoadedGameData`, `GameDataValidator.Options`, `beans.Roster.CanonicalOneTimeQuantities`, `beans.SpecialAbility.{Effects, PerAnyShipClause, PerShipCategoryClause, WhenAloneClause, IgnoreEventsClause, CriticalRatingClause, MaintenanceClause}`.
- **Sealed hierarchies (3 non-UI + 1 UI):** `beans.DeploymentOutcome` (permits `Deployment`, `DeploymentRejection`), `beans.DeploymentRejection` (permits 4 rejection records), `beans.SpecialAbility.Clause` (permits 6 clause records), plus `ui.renderers.BasicShipCellRenderer`.

**Remaining non-UI immutable/carrier classes evaluated against `ArchitectureTest.java`:**

| Class | Record / Sealed Candidate? | Locked by `ArchitectureTest.java` or Semantic Blocker? | Verdict |
| --- | --- | --- | --- |
| `beans.RosterChange` | Value holder (`before`, `after`) | **LOCKED** (`ArchitectureTest.java:152-163`): must have **no public constructors** and expose only `getBefore`/`getAfter`. A `public record` must have a `public` canonical constructor. | **Keep as `public final class`.** |
| `beans.Deployment` | Implements sealed `DeploymentOutcome` | **LOCKED** (`ArchitectureTest.java:2959-2960`): must have **no public constructors**. Also precomputes `reusableCards`/`oneTimeCards`. | **Keep as `public final class`.** |
| `beans.AssignmentSolution`, `beans.CompositeSolution` | Immutable scored values | **LOCKED** (`ArchitectureTest.java:2994-2997`): must have **no public constructors**. Also encapsulate defensive `.clone()` over internal `RosterCard[]` / `AssignmentSolution[]` arrays (records do not clone array components on access). | **Keep as `public final class`.** |
| `beans.Ship` | Immutable domain value | **LOCKED** (`ArchitectureTest.java:2335-2369`): tested as a concrete `public final` class; exposes `get*()` API across dozens of callers; `record` would change accessor names (`getName()` → `name()`) or force duplicate boilerplate. | **Keep as `public final class`.** |
| `beans.RosterCard`, `beans.RosterCardId`, `beans.RosterView` | Immutable runtime snapshots/identities | Package-private constructors prevent external forgery; `RosterCardId` deliberately keeps `owner` UUID hidden (not exposed via accessor); `RosterView` caches 12 derived views. | **Keep as `public final class`.** |
| `io.GameDataRefreshOutcome` | Tagged union (`CURRENT`, `REFRESHED`, `FAILED`) | **LOCKED** (`ArchitectureTest.java:2024-2046`): `io` public types locked to exact 13 names (including `Status` and `FailureCategory`). Converting to a `sealed interface` (`Current` / `Refreshed` / `Failed`) would change the settled public seam. | **Keep as-is** unless explicitly reopening the `io` seam. |
| `beans.Roster.DeploymentPlan` | Package-private tagged union (`updatedState` vs `rejection`) | Package-private internal type; NOT locked by `ArchitectureTest`. | **Good optional candidate** for a package-private `sealed interface DeploymentPlan permits Ready, Rejected` (2 records) to eliminate nullable mutually-exclusive fields. |
| `GameDataValidator.CliReport` | `private static final` value carrier | Private nested class; NOT locked by `ArchitectureTest`. | **Safe optional candidate** for a `private record CliReport(...)`. |
| `beans.Solver.AssignmentCandidate`, `CompositeCandidate` | `private static final` internal carriers | Private nested classes; NOT locked by `ArchitectureTest`. Hold raw `int[]` / `AssignmentCandidate[]` arrays (never escape `Solver`). | **Low priority** (records with array fields have broken default `equals`/`hashCode`; keeping private `final` classes is clearer). |

---

## 2. Jakarta JAXB 4.x Migration (`AdmiralsStore`)

### 2.1 Verified Coordinates, Transitive Runtime Closure, and License Compatibility

Current `build.gradle.kts:43-44` pins the legacy Jakarta EE 8 (`javax.xml.bind.*`) coordinates:
- `jakarta.xml.bind:jakarta.xml.bind-api:2.3.3`
- `org.glassfish.jaxb:jaxb-runtime:2.3.9`

The latest stable **Jakarta XML Binding 4.0** (Jakarta EE 10, `jakarta.xml.bind.*`, requires Java SE 11+) releases verified on GitHub and Maven Central are:

- **Compile/API (`implementation`):** `jakarta.xml.bind:jakarta.xml.bind-api:4.0.6` (released 2026-12-07; [jakartaee/jaxb-api release 4.0.6](https://github.com/jakartaee/jaxb-api/releases/tag/4.0.6))
- **Runtime (`runtimeOnly`):** `org.glassfish.jaxb:jaxb-runtime:4.0.10` (released 2026-12-10; [eclipse-ee4j/jaxb-ri release 4.0.10-RI](https://github.com/eclipse-ee4j/jaxb-ri/releases/tag/4.0.10-RI), [Maven Central `org.glassfish.jaxb:jaxb-runtime:4.0.10`](https://central.sonatype.com/artifact/org.glassfish.jaxb/jaxb-runtime/4.0.10))

*(Note: `4.1.0-M1`/`M2` pre-release milestones exist for future Jakarta EE 12 / Java 17+; do not use milestone pre-releases in production. Note also that `jaxb-runtime:4.0.10` includes critical security fixes for **CVE-2026-92877** and **CVE-2026-148633** and enables secure XML processing / disables DOCTYPE & external entities by default.)*

Using `runtimeOnly("org.glassfish.jaxb:jaxb-runtime:4.0.10")` (instead of `implementation`) enforces at compile time that ASO never leaks GlassFish RI internal classes outside `jakarta.xml.bind.*`.

#### Complete Transitive Runtime Dependency & License Audit
Verified from [`jaxb-ri/boms/bom/pom.xml` (4.0.10-RI)](https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/boms/bom/pom.xml), [`jaxb-ri/runtime/impl/pom.xml`](https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/runtime/impl/pom.xml), and [`jaxb-ri/core/pom.xml`](https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/core/pom.xml):

| Artifact | Version (in 4.0.10) | Scope | JPMS Module Name | License (Primary Source) | GPL-3.0-or-later Compatible? |
| --- | --- | --- | --- | --- | --- |
| `jakarta.xml.bind:jakarta.xml.bind-api` | `4.0.6` | compile/runtime | `jakarta.xml.bind` | **EDL 1.0** (`BSD-3-Clause`) | **Yes** |
| `org.glassfish.jaxb:jaxb-runtime` | `4.0.10` | runtime | `org.glassfish.jaxb.runtime` | **EDL 1.0** (`BSD-3-Clause`) | **Yes** |
| `org.glassfish.jaxb:jaxb-core` | `4.0.10` | transitive | `org.glassfish.jaxb.core` | **EDL 1.0** (`BSD-3-Clause`) | **Yes** |
| `org.glassfish.jaxb:txw2` | `4.0.10` | transitive | `com.sun.xml.txw2` | **EDL 1.0** (`BSD-3-Clause`) | **Yes** |
| `com.sun.istack:istack-commons-runtime` | `4.1.3` | transitive | `com.sun.istack.runtime` | **EDL 1.0** (`BSD-3-Clause`) | **Yes** |
| `jakarta.activation:jakarta.activation-api` | `2.1.4` | transitive | `jakarta.activation` | **EDL 1.0** (`BSD-3-Clause`) | **Yes** |
| `org.eclipse.angus:angus-activation` | `2.0.3` | transitive (runtime) | `org.eclipse.angus.activation` / `com.sun.activation.registries` | **EDL 1.0** (`BSD-3-Clause`) | **Yes** |

*(`com.sun.xml.fastinfoset:FastInfoset` and `org.jvnet.staxex:stax-ex` are declared `<optional>true</optional>` in `jaxb-runtime`'s POM and are NOT pulled in transitively.)*

**License compatibility proof:**
1. The Eclipse Foundation's official [Eclipse Distribution License v. 1.0](https://www.eclipse.org/org/documents/edl-v10.php) is textually the 3-clause New/Modified BSD License (`SPDX-License-Identifier: BSD-3-Clause` in every upstream header, e.g., [`jakartaee/jaxb-api` README](https://github.com/jakartaee/jaxb-api), [`eclipse-ee4j/jaxb-ri/NOTICE.md`](https://github.com/eclipse-ee4j/jaxb-ri/blob/master/NOTICE.md), [`jakartaee/jaf-api/LICENSE.md`](https://raw.githubusercontent.com/jakartaee/jaf-api/master/LICENSE.md), [`eclipse-ee4j/angus-activation/LICENSE.md`](https://raw.githubusercontent.com/eclipse-ee4j/angus-activation/master/LICENSE.md), and [`eclipse-ee4j/jaxb-istack-commons/LICENSE.md`](https://raw.githubusercontent.com/eclipse-ee4j/jaxb-istack-commons/master/LICENSE.md)).
2. The Free Software Foundation's [GNU License List](https://www.gnu.org/licenses/license-list.html#ModifiedBSD) explicitly classifies the **Modified BSD License (3-clause BSD)** as a permissive, non-copyleft free software license **compatible with the GNU GPL (both GPLv2 and GPLv3, hence GPL-3.0-or-later)**. *(Note: the EPL-2.0 / GPL-2.0-with-CPE license mentioned in `jakartaee/jaxb-api` applies only to the `spec/` specification prose, not to the published API/RI JARs.)*

---

### 2.2 Java 25, JPMS (`module-info.java`), and `jlink` Requirements

1. **Named modules everywhere:** Every JAR in the JAXB 4.0.6 / 4.0.10 runtime closure ships a real `module-info.class` (verified in [`jaxb-api/module-info.java`](https://raw.githubusercontent.com/jakartaee/jaxb-api/4.0.6/api/src/main/java/module-info.java), [`jaxb-ri/runtime/impl/module-info.java`](https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/runtime/impl/src/main/java/module-info.java), and [`jaxb-ri/core/module-info.java`](https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/core/src/main/java/module-info.java)).
2. **Opening `AdmiralsStore`'s private wire types to `jakarta.xml.bind`:** `AdmiralsStore` defines `private static final class PersistedAdmirals` (`@XmlRootElement(name = "admirals")`) and `private static final class PersistedAdmiral` (`@XmlType(propOrder = ...)`) inside `com.kor.admiralty.io`, referencing `com.kor.admiralty.enums.PlayerFaction`. Per the official [Eclipse JAXB RI JPMS documentation](https://eclipse-ee4j.github.io/jaxb-ri/4.0.5/docs/release-documentation.html) and verified directly in [`jakarta.xml.bind.ModuleUtil.delegateAddOpensToImplModule`](https://raw.githubusercontent.com/jakartaee/jaxb-api/4.0.6/api/src/main/java/jakarta/xml/bind/ModuleUtil.java), when running on the module path, `ModuleUtil` verifies `classModule.isOpen(packageName, jaxbModule)` and automatically calls `classModule.addOpens(packageName, implModule)` to delegate reflective access to `org.glassfish.jaxb.runtime`. Therefore, a modular ASO `module-info.java` needs:
   ```java
   requires jakarta.xml.bind;
   opens com.kor.admiralty.io to jakarta.xml.bind;
   // Also export or open com.kor.admiralty.enums to jakarta.xml.bind for PlayerFaction binding:
   opens com.kor.admiralty.enums to jakarta.xml.bind;
   ```
   *(Classpath execution continues to work with zero `--add-opens` flags.)*
3. **ServiceLoader & `jlink` bundling:** `jakarta.xml.bind` declares `uses jakarta.xml.bind.JAXBContextFactory;` and `org.glassfish.jaxb.runtime` declares `provides jakarta.xml.bind.JAXBContextFactory with org.glassfish.jaxb.runtime.v2.JAXBContextFactory;`. When building a custom runtime image with `jlink`, `jlink` does **not** bind service providers automatically unless `--bind-services` is passed or `org.glassfish.jaxb.runtime` and `org.eclipse.angus.activation` are added explicitly via `--add-modules`.
4. **CRITICAL `jlink` Footprint Warning (`java.desktop` & `java.compiler`):** Inspecting the actual 4.0.10 `module-info.java` files reveals:
   - `org.glassfish.jaxb.runtime` declares `requires java.desktop;`, `requires java.logging;`, `requires transitive java.xml;`
   - `org.glassfish.jaxb.core` declares `requires java.compiler;`, `requires java.logging;`, `requires transitive java.xml;`
   **Implication:** Even after Swing is completely removed in favor of JavaFX, keeping JAXB RI forces `jlink` to bundle both `java.desktop` (~15+ MB) and `java.compiler` into any packaged runtime image! Because `admirals.xml` has only 11 fixed element names and 1 attribute, **upgrading to Jakarta JAXB 4.x now is the low-risk, zero-regression path**, while replacing JAXB with JDK's built-in `java.xml` (`javax.xml.stream` StAX `XMLStreamReader`/`XMLStreamWriter`) remains a clean optional follow-up if minimizing `jlink`/`jpackage` installer size becomes a priority.

---

### 2.3 `admirals.xml` Compatibility & Test/Architecture Contract Verification

Inspecting `src/com/kor/admiralty/io/AdmiralsStore.java`, `test/resources/admirals/historical-compatibility-matrix.xml`, `test/com/kor/admiralty/io/AdmiralsStoreTest.java`, `test/com/kor/admiralty/io/AdmiralsXmlCompatibilityTest.java`, and `test/com/kor/admiralty/ArchitectureTest.java` confirms every contract detail:

| Wire Detail | `AdmiralsStore.java` Contract | Compatibility in Jakarta JAXB 4.0.6 / 4.0.10 |
| --- | --- | --- |
| Root & repeated element | `@XmlRootElement(name = "admirals")` on `PersistedAdmirals`; `@XmlElement(name = "admiral")` on `setAdmirals` (lines 287–311) | Identical annotation semantics in `jakarta.xml.bind.annotation.*`; empty namespace preserved (`AdmiralsXmlCompatibilityTest.assertElementsHaveNoNamespace`). |
| Attribute | `@XmlAttribute(name = "prioritizeActive")` on `PersistedAdmiral.setPrioritizeActive` (line 400) | Identical (`<admiral prioritizeActive="false">`). |
| Child order (`propOrder`) | `@XmlType(propOrder = {"name", "faction", "active", "maintenance", "oneTime", "usage"})` (line 318) | Identical; note `oneTime` refers to the Java property name while `@XmlElement(name = "onetime")` (line 378) emits `<onetime>`. |
| Enum binding | `PlayerFaction faction` with `@XmlElement(name = "faction", required = true)` (line 354) | Identical (`Federation`, `Klingon`, `RomulanFed`, `RomulanKDF`, `JemHadarFed`, `JemHadarKDF`). |
| **`Map<String, Integer> usage` marshalling** | `@XmlElement(name = "usage")` on `Map<String, Integer> usage` (line 387) → `<usage><entry><key>...</key><value>...</value></entry></usage>` | **Verified unchanged in primary source:** [`SingleMapNodeProperty.java` (4.0.10-RI)](https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/runtime/impl/src/main/java/org/glassfish/jaxb/runtime/v2/runtime/property/SingleMapNodeProperty.java) still creates namespace-free `entry`, `key`, and `value` element names (`createElementName("", "entry")`, `("", "key")`, `("", "value")`) and binds `HashMap` identically. |
| XML declaration & formatting | `Marshaller.JAXB_FORMATTED_OUTPUT = true` (line 277) → `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>` | Identical. |
| 4.0.10 XXE / DOCTYPE hardening | `historical-compatibility-matrix.xml` and saved `admirals.xml` contain no `DOCTYPE` or external entities | Safe security upgrade; zero compatibility regression. |
| Provider failure test | `AdmiralsStoreTest.java:685`: `System.setProperty(JAXBContext.JAXB_CONTEXT_FACTORY, "com.kor.admiralty.test.MissingJaxbContextFactory")` | **Verified unchanged:** [`jakarta.xml.bind.JAXBContext`](https://raw.githubusercontent.com/jakartaee/jaxb-api/4.0.6/api/src/main/java/jakarta/xml/bind/JAXBContext.java) retains `JAXB_CONTEXT_FACTORY` (value `"jakarta.xml.bind.JAXBContextFactory"`), and `ContextFinder` still checks `System.getProperty(JAXB_CONTEXT_FACTORY)` first, throwing `jakarta.xml.bind.JAXBException` when the class is missing. |

**Exact files requiring `javax.xml.bind` → `jakarta.xml.bind` updates:**
1. `build.gradle.kts:43-44`
2. `src/com/kor/admiralty/io/AdmiralsStore.java:22-29`
3. `test/com/kor/admiralty/io/AdmiralsStoreTest.java:26-27`
4. `test/com/kor/admiralty/ArchitectureTest.java:1396-1397, 1429, 1830-1831, 1882, 1956` (4 test methods hard-coding `javax.xml.bind`)

---

## 3. Other Dependency Upgrades, Replacements, and Removals

### 3.1 `org.apache.commons:commons-csv`: `1.3` → `1.14.1`

- **Latest stable release:** `org.apache.commons:commons-csv:1.14.1` (released 2025-07-27; [Apache Commons CSV Release Notes](https://commons.apache.org/proper/commons-csv/changes.html), [`apache/commons-csv` tag `rel/commons-csv-1.14.1`](https://github.com/apache/commons-csv/tags)).
- **License:** **Apache License, Version 2.0** (`Apache-2.0`), explicitly classified as **compatible with GPLv3 (GPL-3.0-or-later)** by the [FSF GNU License List](https://www.gnu.org/licenses/license-list.html#apache2).
- **Important transitive dependency change:** Unlike `commons-csv:1.3` (which had zero runtime dependencies), [`commons-csv:1.14.1`'s `pom.xml`](https://raw.githubusercontent.com/apache/commons-csv/rel/commons-csv-1.14.1/pom.xml) introduces two compile/runtime dependencies:
  - `commons-io:commons-io:2.20.0` (Apache-2.0)
  - `commons-codec:commons-codec:1.19.0` (Apache-2.0)
- **JPMS / `jlink` note:** `commons-csv:1.14.1` declares `<commons.module.name>org.apache.commons.csv</commons.module.name>` as a manifest `Automatic-Module-Name` (added in 1.10.0 via [CSV-292](https://github.com/apache/commons-csv/pull/191)) rather than a compiled `module-info.class` (same for `commons-io` and `commons-codec`). They work cleanly on the module path for compilation/runtime, but strict `jlink` requires a plugin such as `badass-jlink-plugin` or Moditect (or replacing CSV parsing if ever targeting pure modular `jlink` with zero automatic modules).

#### Line-by-Line Audit of `GameDataIngestion.java`

Every Apache Commons CSV API call in the entire repository lives inside `src/com/kor/admiralty/io/GameDataIngestion.java`:

| Line(s) | Current Call | Status in `1.14.1` (Primary Source) | Required Change |
| --- | --- | --- | --- |
| `283` | `CSVFormat.EXCEL.withHeader().parse(new StringReader(csvContent))` | `CSVFormat.withHeader(String...)` was **deprecated in 1.9.0** ([`CSVFormat` Javadoc](https://commons.apache.org/proper/commons-csv/apidocs/org/apache/commons/csv/CSVFormat.html)); `CSVFormat.Builder.build()` was **deprecated in 1.13.0** in favor of `.get()` ([`CSVFormat.Builder` Javadoc](https://commons.apache.org/proper/commons-csv/apidocs/org/apache/commons/csv/CSVFormat.Builder.html)). | Extract a `private static final CSVFormat GAME_DATA_CSV_FORMAT = CSVFormat.EXCEL.builder().setHeader().setSkipHeaderRecord(true).get();` and call `GAME_DATA_CSV_FORMAT.parse(new StringReader(csvContent))`. |
| `284–292` | `parser.getHeaderMap()` | **Not deprecated.** Verified in [`CSVParser.java`](https://github.com/apache/commons-csv/blob/master/src/main/java/org/apache/commons/csv/CSVParser.java): when `setHeader()` (empty `String[]`) is used, `createHeaders()` consumes the first record as headers (even before iteration) and returns a non-null `LinkedHashMap` (empty if input is empty, which still trips `Missing required CSV column`). | None (keep existing `headerMap == null` guard defensively). Note: `1.14.1` also rejects blank or duplicate header column names by default with `IllegalArgumentException`, matching ASO's strict ingestion contract. |
| `293`, `145–256` | `for (CSVRecord record : parser)` and `record.get("...")` | **Not deprecated.** Identical semantics (`CSVRecord.get(String)` throws `IllegalArgumentException` if unmapped or inconsistent). | None. |

---

### 3.2 Replacing `com.github.rjeschke:txtmark:0.13` for Starship Trait Markdown Rendering

`com.github.rjeschke:txtmark:0.13` (Apache-2.0, compiled for Java 6, unmaintained since 2015 — [`rjeschke/txtmark/pom.xml`](https://raw.githubusercontent.com/rjeschke/txtmark/master/pom.xml)) is imported exclusively by `src/com/kor/admiralty/ui/renderers/StarshipTraitCellRenderer.java:19` (enforced by `ArchitectureTest.onlyStarshipTraitCellRendererImportsTxtmark` at `ArchitectureTest.java:2084`).

#### Exhaustive Markdown Syntax Inventory (`data/traits.csv` & `test/resources/gamedata/traits.csv`)

Scanning all **130 rows** of `data/traits.csv` (and the 1 plain-text row of `test/resources/gamedata/traits.csv`), plus the heading synthesis in `StarshipTraitCellRenderer.java:130-134`, yields the **complete** set of Markdown constructs actually present in shipped **GameData**:

| Construct | Observed Count | Exact Examples / File Lines | Parser Compatibility Notes |
| --- | ---: | --- | --- |
| Synthesized `#` H1 heading | 130 (all present traits) | `StarshipTraitCellRenderer.java:132-134`: `"#" + title` (4 traits have `Attributes = Passive`, e.g. `Emergency Response (Passive)`) | **No space after `#`!** In JavaFX `TextFlow`, render the title directly from `StarshipTrait.name()` / `attributes()` rather than synthesizing `#Title` Markdown at all. |
| In-description `##` H2 heading | **1** | `data/traits.csv:34` (`Enhanced Power Condensers`): `##Applies Enhanced Power Condensers:` | **CRITICAL COMMONMARK TRAP:** No space after `##`! Under [CommonMark 0.31.2 §4.2 ATX headings](https://spec.commonmark.org/0.31.2/#atx-headings), at least one space or tab is **required** after `#` (`##Applies...` parses as a literal `<p>##Applies...</p>` instead of `<h2>`!). Must normalize `(?m)^(#{1,6})(?=[^#\s])` → `$1 ` before CommonMark parsing! |
| Paragraph breaks (`$$` → `\n\n`, `$$$$` → `\n\n\n\n`) | 73 (`$$`), 5 (`$$$$`) | `1.21 Terrawatts`, `Emitter Synergy`, `Out of Time`, `Tachyon Dispersal`, `Withering Barrage` | Standard Markdown paragraph separation (extra blank lines collapse cleanly in AST). |
| Tight single-line breaks (`$` → `\n`) | 3 | `Enhanced Power Condensers`, `Load Viral Torpedo`, `Streak Breaker` | Used exclusively between tight bullet items (`$ * ...`). |
| Unordered bullet lists (` * `) | **62** | 1 leading space + `*` + 1 space (zero `* ` at column 0, zero `- ` bullets) | Standard CommonMark `BulletList`. Note 4 traits (`1.21 Terrawatts`, `All Hands On Deck`, `Emergency Response`, `Peak Efficiency`) begin with `-Recharge` / `-Hull` (no space after `-`) — valid plain text, NOT bullets. |
| Nested bullet lists (`   * `) | **1** | `data/traits.csv:23` (`Delphic Phasing`): 3 leading spaces + `*` + space under a ` * ` item | **Verified in [CommonMark 0.31.2 §5.2 List items](https://spec.commonmark.org/0.31.2/#list-items):** ` * ` has width `1 (leading space) + 1 (*) + 1 (space) = 3`, so 3 leading spaces (`   * `) is the exact minimum indentation required for a nested sublist in CommonMark! |
| Bold (`**...**`) | **5** | `Delphic Phasing`, `Delphic Shockwave`, `Directed Energy Flux`, `Out of Time`, `Scavenger Beam` | Standard `StrongEmphasis`. |
| Italic (`*...*`) | **2** | `Potentiality` (`*Potentiality*`), `Super Charged Weapons` (`*Super Charged*`) | Standard `Emphasis`. |
| Literal single `_` placeholders | **13** | `Delphic Shockwave` (`level _`), `Desperate Repairs` (`+_`), `Frontal Assault` (`_%`), `Restorative Support` (`-_`), etc. | Used for level-scaled numbers; never two `_` on the same line/paragraph, never `__`, never intended as emphasis. Safe under CommonMark (unmatched `_` stays literal text). |
| Non-ASCII punctuation | **2** | `Evasion Specialist`, `Obedience is Victory` (U+2019 `'`) | Pass-through UTF-8 text. |
| Links, code spans, blockquotes, ordered lists, HTML, tables | **0** | None present anywhere in `data/traits.csv` or test fixtures | — |

#### Comparison of GPL-3.0-Compatible Replacements for JavaFX `TextFlow` (Without `javafx-web`)

| Criterion | `org.commonmark:commonmark:0.33.0` (**Recommended**) | `com.vladsch.flexmark:flexmark:0.64.8` | Small Repo-Owned Parser (~120 LOC) |
| --- | --- | --- | --- |
| **License & GPL-3.0 compat** | **BSD-2-Clause** ([`LICENSE.txt`](https://github.com/commonmark/commonmark-java/blob/main/LICENSE.txt)) — GPL-3.0-or-later compatible | **BSD-2-Clause** ([`LICENSE.txt`](https://github.com/vsch/flexmark-java/blob/HEAD/LICENSE.txt)) — GPL-3.0-or-later compatible | GPL-3.0-or-later (repo-owned) |
| **Maintenance** | Active (`v0.33.0`, Nov 2026; [releases](https://github.com/commonmark/commonmark-java/releases)) | Infrequent releases (`0.64.8`, 2023; [README](https://github.com/vsch/flexmark-java/)) | Repo-maintained |
| **Runtime transitive deps** | **0** ([`commonmark/pom.xml`](https://raw.githubusercontent.com/commonmark/commonmark-java/commonmark-parent-0.33.0/commonmark/pom.xml)) | **10+ JARs** (`flexmark-util-*` × 10 + `org.jetbrains:annotations`; [`flexmark/pom.xml`](https://raw.githubusercontent.com/vsch/flexmark-java/master/flexmark/pom.xml)) | **0** |
| **JPMS / `jlink` readiness** | **First-class:** explicit `module org.commonmark` ([`module-info.java`](https://raw.githubusercontent.com/commonmark/commonmark-java/commonmark-parent-0.33.0/commonmark/src/main/java/module-info.java)) | **Poor:** no `module-info.java` ([flexmark-java#571](https://github.com/vsch/flexmark-java/issues/571)) | Perfect (inside ASO module) |
| **Handles `##Applies...` trap** | With 1-line pre-pass: `desc.replaceAll("(?m)^(#{1,6})(?=[^#\\s])", "$1 ")` | Built-in via `ParserEmulationProfile.MARKDOWN`, or pre-pass | Handled natively |
| **Future `traits.csv` resilience** | Full CommonMark 0.31.2 AST (handles future escapes, ordered lists, nested emphasis safely) | Full CommonMark 0.28 + extensions | Must extend manually if upstream GitHub `traits.csv` adds syntax |
| **JavaFX `TextFlow` fit** | Walk `Node` via `AbstractVisitor` → emit `VBox` of `TextFlow` (paragraphs/headings) & indented bullet `HBox(bullet, TextFlow)` with `Text` runs styled by CSS classes (`.trait-h1`, `.trait-h2`, `.trait-bold`, `.trait-italic`). Cache an immutable rich-text IR per `StarshipTrait` (reusable in headless tests!). | Same visitor pattern, heavier AST API | Directly emits the same immutable rich-text IR |

**Recommendation:** Adopt **`org.commonmark:commonmark:0.33.0`** behind a narrow UI-layer `StarshipTraitRichText` (or `StarshipTraitFormatter`) module that normalizes legacy space-less ATX headings, parses `StarshipTrait.description()` into a tiny immutable rich-text AST/IR (testable completely headlessly without JavaFX!), and renders that IR into native JavaFX `VBox` + `TextFlow` + `Text` nodes. Do **not** pull in `javafx-web` (`WebView`), which adds WebKit native binaries (~50+ MB) and heavy per-cell overhead in virtualized `ListView`s. Update `ArchitectureTest.java:2084-2089, 2325` to confine `org.commonmark` to the trait presentation module and keep `beans.StarshipTrait` free of it.

*(If minimizing third-party JARs ever outweighs spec compliance, a ~120-line repo-owned parser behind the exact same `StarshipTraitRichText` IR boundary is a clean fallback—and because the IR seam isolates the parser, switching either way touches one file.)*

---

### 3.3 `org.swinglabs.swingx:swingx-all:1.6.4` and `commons-codec:1.17.2` Audit

1. **`org.swinglabs.swingx:swingx-all:1.6.4`:**
   - Codebase grep across `src/` and `test/` confirms **exactly one production caller**: `src/com/kor/admiralty/ui/shipfilter/ShipFilterView.java:25` (`import org.jdesktop.swingx.JXTaskPane;`), used solely for the collapsible filter drawer. Only two test files reference it (`test/com/kor/admiralty/ui/shipfilter/ShipUsageViewTest.java:26`, `test/com/kor/admiralty/ui/ShipFilterVisualBaseline.java:33`).
   - Gradle `dependencies --configuration runtimeClasspath` confirms `swingx-all:1.6.4` has **zero** transitive dependencies.
   - **Action:** Keep only until the Swing UI is replaced by JavaFX; replace `JXTaskPane` with standard `javafx.scene.control.TitledPane` and delete `swingx-all` completely.
2. **`commons-codec:commons-codec:1.17.2` constraint (`build.gradle.kts:49-51`):**
   - Codebase grep across `src/` and `test/` confirms **zero** source references.
   - Running `.\gradlew.bat dependencyInsight --dependency commons-codec --configuration runtimeClasspath` and `--configuration testRuntimeClasspath` confirms **zero** selected dependencies in either configuration (it was preserved only as an inactive carry-over from Maven `<dependencyManagement>` per ADR-0002 and `docs/verification/gradle-migration.md:74-77`).
   - Once `commons-csv` is upgraded to `1.14.1`, `commons-csv` brings in `commons-codec:1.19.0`, rendering the `1.17.2` floor obsolete anyway.
   - **Action:** Remove the `constraints { implementation("commons-codec:commons-codec:1.17.2") }` block from `build.gradle.kts`.

---

## 4. JavaFX 25+ Headless Testing Landscape

### 4.1 Status of TestFX and OpenJFX Monocle

- **OpenJFX Monocle (`org.testfx:openjfx-monocle`):** **Dead end for JavaFX 25+.**
  - Verified on [Maven Central (`org.testfx:openjfx-monocle`)](https://central.sonatype.com/artifact/org.testfx/openjfx-monocle) and [`TestFX/Monocle`](https://github.com/TestFX/Monocle): the latest published artifact is **`21.0.2`** (published Feb 2024, targeting OpenJFX 21 LTS; only `jdk-8`, `jdk-11`, `jdk-17`, and `jdk-21` branches exist).
  - Because Monocle hooks internal `com.sun.glass.ui.*` SPIs inside `javafx.graphics`, a JavaFX 21 Monocle JAR is binary-incompatible with JavaFX 25+. No JavaFX 25 build exists or is expected because OpenJFX replaced Monocle-Headless with a built-in Headless Glass platform.
- **TestFX (`org.testfx:testfx-core`, `org.testfx:testfx-junit5`):**
  - Latest release is **`4.0.18`** (released 2024-02-11; [`TestFX/TestFX` commits](https://github.com/TestFX/TestFX/commits), [`CHANGES.md`](https://github.com/TestFX/TestFX/blob/master/CHANGES.md)), which added `Automatic-Module-Name` and JUnit 5 support (`@ExtendWith(ApplicationExtension.class)`).
  - Maintenance activity has stalled ("basically on minimal life support" — [`TestFX/TestFX#819`](https://github.com/TestFX/TestFX/issues/819)). While basic scene-graph assertions can run on JavaFX 26's built-in headless platform by swapping system properties, TestFX's mouse `Robot` and pixel capture still hit `UnsupportedOperationException` on the Headless platform ([`TestFX/TestFX#819`](https://github.com/TestFX/TestFX/issues/819)).
  - **Verdict:** Do **not** take a dependency on TestFX or Monocle.

---

### 4.2 OpenJFX Built-In Headless Platform vs Xvfb & Prism Software Pipeline

A crucial version distinction verified directly against OpenJFX repositories and JDK issues:

1. **JavaFX 25 LTS (`openjdk/jfx25u`) does NOT have the built-in Headless platform:**
   - [JDK-8324941 ("POC for Headless platform for JavaFX")](https://bugs.openjdk.org/browse/JDK-8324941) ([`openjdk/jfx#1836`](https://github.com/openjdk/jfx/pull/1836)) and [JDK-8364687 ("Enable headless with `-Dglass.platform=headless`")](https://bugs.openjdk.org/browse/JDK-8364687) were integrated with **`Fix Version/s: jfx26`** (builds b02 and b04).
   - Direct inspection of [`openjdk/jfx25u`'s `com/sun/glass/ui/Platform.java`](https://raw.githubusercontent.com/openjdk/jfx25u/master/modules/javafx.graphics/src/main/java/com/sun/glass/ui/Platform.java) and backport PR [`openjdk/jfx25u#30`](https://github.com/openjdk/jfx25u/pull/30/files) confirms `com.sun.glass.ui.headless` was **never backported** to `jfx25u` (`Platform.java` recognizes only `Mac`, `Win`, `Gtk`, `Ios`).
2. **JavaFX 26 and JavaFX 27 DO include the built-in Headless platform — AND both run on JDK 25 LTS!**
   - **JavaFX 26** ([`release-notes-26.md`](https://github.com/openjdk/jfx/blob/jfx26/doc-files/release-notes-26.md), [JavaFX 26 Highlights](https://openjfx.io/highlights/26/)) is compiled with `--release 24` (**requires JDK 24+**, so runs natively on **JDK 25 LTS**) and ships the pure-Java Headless Glass platform inside `javafx.graphics` (`-Dglass.platform=headless`, plus `JDK-8369306` fixing `invokeAndWait` and clean `Platform.exit()` shutdown — [`openjdk/jfx#1934`](https://github.com/openjdk/jfx/pull/1934/files)).
   - **JavaFX 27** ([`release-notes-27.md`](https://raw.githubusercontent.com/openjdk/jfx/jfx27/doc-files/release-notes-27.md)) is compiled with `--release 25` (`JDK-8376601`, **requires JDK 25+**, also runs natively on **JDK 25 LTS**!) and also includes the Headless platform.
3. **Always pair `-Dglass.platform=headless` with `-Dprism.order=sw`:**
   - OpenJFX's own headless test runner (`openjdk/jfx` `build.gradle` and `HeadlessApplication1Test` in [`openjdk/jfx#1934`](https://github.com/openjdk/jfx/pull/1934/files)) sets both `-Dglass.platform=headless` and `-Dprism.order=sw`.
   - As documented in [JDK-8382148](https://bugs.openjdk.org/browse/JDK-8382148) and review comments on [`openjdk/jfx#1836`](https://github.com/openjdk/jfx/pull/1836), without `-Dprism.order=sw`, Prism tries the OS hardware pipeline (`d3d` on Windows, `es2` on Linux, `mtl` on macOS — Metal became default on macOS in JavaFX 27 via `JDK-8373091`), producing spurious native backbuffer errors or failing pixel-rendering/`Node.snapshot()` operations in headless CI.
4. **Known limitations of JavaFX 26/27 Headless Platform:**
   - Still labeled an experimental/prototype testing feature (`JDK-8324941`).
   - Screen dimensions are hardcoded to `1000×1000` until [JDK-8364201](https://bugs.openjdk.org/browse/JDK-8364201) (open) adds configuration support.
   - Some `Robot` operations (pixel capture / certain mouse actions) and multi-window focus edge cases (`JDK-8364209`, `JDK-8364211`) remain incomplete.
   - Note: For unit/component tests of layout, CSS, cell factories, bindings, event handlers, and `Node.snapshot()` within a `Stage`/`Scene`, these limitations rarely bite; keep pixel/window-manager tests in opt-in native harnesses.

#### Platform & Version Matrix for Headless Gradle `test`

| Target JavaFX Version (on JDK 25 LTS) | Linux CI (no display) | Windows / macOS Local & CI | Notes |
| --- | --- | --- | --- |
| **JavaFX 25 LTS** (no built-in Headless platform) | Requires **Xvfb** (`xvfb-run -a ./gradlew test`) + `-Dprism.order=sw` + GTK 3.20+ (`JDK-8359396`, [`release-notes-25.md`](https://raw.githubusercontent.com/openjdk/jfx/jfx25/doc-files/release-notes-25.md)) | Uses native Glass (`Win`/`Mac`) + `-Dprism.order=sw`; showing a `Stage` pops real windows unless tests avoid showing stages or run off-screen | Choose if commercial/community LTS pinning outweighs pure headless DX; note pure headless Windows sessions cannot init Win Glass. |
| **JavaFX 26 / 27** (built-in Headless platform, runs on JDK 25 LTS) | **Pure headless:** `-Dglass.platform=headless -Dprism.order=sw` — **no Xvfb, no GTK3 display needed** | **Pure headless:** `-Dglass.platform=headless -Dprism.order=sw` — **no popup windows, works in headless CI/SSH** | Strong ergonomic win for ASO's `.\gradlew.bat test` workflow (mirrors today's `-Djava.awt.headless=true` in `build.gradle.kts:85` and `BuildHarnessTest`). |

---

### 4.3 `Platform.startup` Rules and Gradle Module-Path Requirements

Verified directly from [`javafx.application.Platform.java`](https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/javafx/application/Platform.java) and [`javafx.graphics` module summary](https://openjfx.io/javadoc/27/javafx.graphics/module-summary.html):

1. **Named modules required:** JavaFX classes **must** be loaded from named `javafx.*` modules on the module path (`--module-path` + `--add-modules javafx.controls,javafx.graphics,...`); classpath loading is explicitly unsupported and emits a runtime warning. Gradle's `Test` task must configure JavaFX on the module path (e.g., via `org.openjfx.javafxplugin` or explicit JVM `--module-path`/`--add-modules` args).
2. **Single startup per JVM:** `Platform.startup(Runnable)` may only be invoked **once** per JVM process—a second call throws `IllegalStateException`, and once `Platform.exit()` terminates the toolkit, it **cannot** be restarted in the same JVM!
   - Therefore, tests sharing Gradle's default test-worker JVM must initialize the toolkit **once** via a shared JUnit 5 extension (`BeforeAllCallback` + `AtomicBoolean`), immediately call `Platform.setImplicitExit(false)` so closing a test `Stage` never kills the FX Application Thread, and let the JVM shut down cleanly at the end of the test run (avoiding per-test `Platform.exit()`).
3. **Pure `javafx.base` works WITHOUT `Platform.startup`:** `SimpleStringProperty`, `ObservableList`, `FXCollections`, `Bindings`, and domain/ViewModel classes depending only on `javafx.base` (or zero JavaFX!) execute directly on the JUnit thread with zero toolkit startup cost.

---

### 4.4 Recommended 3-Tier Testing Architecture for ASO

ASO already enjoys a fast, headless `.\gradlew.bat test` suite (~300 JUnit 5 tests in seconds, enforced by `BuildHarnessTest.testsRunHeadlessly` and `ArchitectureTest` package-boundary checks—notably `ArchitectureTest.headlessShipFilterImplementationStaysInsideItsModule`, which keeps `ui/shipfilter/ShipFilter` and `ShipFilters` completely free of Swing/AWT). The JavaFX migration should preserve and deepen that exact architecture:

1. **Tier 1 — Pure JVM Presentation / ViewModel Seam Tests (70–80% of UI logic; zero FX toolkit startup):**
   - Keep **Ship Filter** (`ShipFilter`/`ShipFilters`), **Starship Trait** Markdown→IR parsing (`StarshipTraitRichText`), workspace state/actions (`AdmiralWorkspaceActions`, dialog/confirmation decisions, deployment message formatting), and **Assignment** editing ViewModels in pure Java (or `javafx.base` observable properties only—zero `javafx.scene`/`javafx.stage` imports, enforced by `ArchitectureTest`!).
   - Run directly on JUnit threads in milliseconds with zero display or Glass dependencies.
2. **Tier 2 — Thin JavaFX Control, Binding, and Rendering Tests (shared JUnit 5 `FxToolkitExtension`, zero TestFX/Monocle):**
   - Mirror today's Swing component tests (`AssignmentPanelTest`, `ShipFilterViewTest`, `StarshipTraitCellRendererTest`, `AdmiralPanelTest`) using a ~40-line repo-owned JUnit 5 extension:
     - Starts the FX toolkit once per worker JVM via `Platform.startup(...)` + `Platform.setImplicitExit(false)` (guarded by a `CountDownLatch`).
     - Exposes `fxRunAndWait(ThrowingRunnable)` / `fxCall(Callable<T>)` (wrapping `Platform.runLater` + `CompletableFuture.get(timeout)` to propagate `AssertionError` cleanly back to JUnit—the exact JavaFX equivalent of `SwingUtilities.invokeAndWait`).
   - Run in standard `.\gradlew.bat test` with `-Dglass.platform=headless -Dprism.order=sw` (on JavaFX 26/27 + JDK 25 LTS) or `xvfb-run` on Linux CI (if pinned to JavaFX 25 LTS).
   - Tests construct real `Scene`/`VBox`/`ListView`/`TextFlow`/cell factories, invoke `root.applyCss(); root.layout();`, mutate controls/selections programmatically, and assert rendered text, style classes, visibility, and model synchronization—without flaky OS mouse synthesis.
3. **Tier 3 — Opt-In Visual & Native Window Verification Tasks (`JavaExec`):**
   - Mirror today's `shipFilterVisualBaseline`, `shipArtworkCompositionBaseline`, and `shipArtworkVisualBaseline` Gradle `JavaExec` tasks in `build.gradle.kts:91-131` for off-screen `Node.snapshot()` baselines, HiDPI scaling verification, and native `FileChooser`/window-close smoke tests—kept separate from default `.\gradlew.bat test` so developer and CI feedback stays fast and deterministic.

---

## 5. Primary Sources Index

- **Jakarta XML Binding & Eclipse JAXB RI:**
  - `jakartaee/jaxb-api` README & license: https://github.com/jakartaee/jaxb-api
  - `jakartaee/jaxb-api` 4.0.6 release: https://github.com/jakartaee/jaxb-api/releases/tag/4.0.6
  - `jakartaee/jaxb-api` 4.0.0 breaking changes: https://github.com/jakartaee/jaxb-api/releases/tag/4.0.0
  - `jakartaee/jaxb-api` `module-info.java` (4.0.6): https://raw.githubusercontent.com/jakartaee/jaxb-api/4.0.6/api/src/main/java/module-info.java
  - `jakartaee/jaxb-api` `JAXBContext.java` (4.0.6): https://raw.githubusercontent.com/jakartaee/jaxb-api/4.0.6/api/src/main/java/jakarta/xml/bind/JAXBContext.java
  - `jakartaee/jaxb-api` `ContextFinder.java` (4.0.6): https://raw.githubusercontent.com/jakartaee/jaxb-api/4.0.6/api/src/main/java/jakarta/xml/bind/ContextFinder.java
  - `jakartaee/jaxb-api` `ModuleUtil.java` (4.0.6): https://raw.githubusercontent.com/jakartaee/jaxb-api/4.0.6/api/src/main/java/jakarta/xml/bind/ModuleUtil.java
  - `eclipse-ee4j/jaxb-ri` 4.0.10-RI release: https://github.com/eclipse-ee4j/jaxb-ri/releases/tag/4.0.10-RI
  - Maven Central `org.glassfish.jaxb:jaxb-runtime:4.0.10`: https://central.sonatype.com/artifact/org.glassfish.jaxb/jaxb-runtime/4.0.10
  - `eclipse-ee4j/jaxb-ri` BOM, runtime & core POMs and `module-info.java` (4.0.10-RI):
    - https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/boms/bom/pom.xml
    - https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/runtime/impl/pom.xml
    - https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/runtime/impl/src/main/java/module-info.java
    - https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/core/pom.xml
    - https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/core/src/main/java/module-info.java
  - `eclipse-ee4j/jaxb-ri` Map marshalling (`SingleMapNodeProperty.java`, 4.0.10-RI): https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/4.0.10-RI/jaxb-ri/runtime/impl/src/main/java/org/glassfish/jaxb/runtime/v2/runtime/property/SingleMapNodeProperty.java
  - Eclipse JAXB RI JPMS guide: https://eclipse-ee4j.github.io/jaxb-ri/4.0.5/docs/release-documentation.html
  - Transitive licenses:
    - https://www.eclipse.org/org/documents/edl-v10.php
    - https://github.com/eclipse-ee4j/jaxb-ri/blob/master/NOTICE.md
    - https://raw.githubusercontent.com/jakartaee/jaf-api/master/LICENSE.md
    - https://raw.githubusercontent.com/eclipse-ee4j/angus-activation/master/LICENSE.md
    - https://raw.githubusercontent.com/eclipse-ee4j/jaxb-istack-commons/master/LICENSE.md
    - https://www.gnu.org/licenses/license-list.html
- **Apache Commons CSV:**
  - Release history: https://commons.apache.org/proper/commons-csv/changes.html
  - `rel/commons-csv-1.14.1` POM: https://raw.githubusercontent.com/apache/commons-csv/rel/commons-csv-1.14.1/pom.xml
  - `CSVFormat` Javadoc: https://commons.apache.org/proper/commons-csv/apidocs/org/apache/commons/csv/CSVFormat.html
  - `CSVFormat.Builder` Javadoc: https://commons.apache.org/proper/commons-csv/apidocs/org/apache/commons/csv/CSVFormat.Builder.html
  - `CSVParser.java` source: https://github.com/apache/commons-csv/blob/master/src/main/java/org/apache/commons/csv/CSVParser.java
  - `Automatic-Module-Name` (CSV-292): https://github.com/apache/commons-csv/pull/191
- **Markdown Parsers & CommonMark Spec:**
  - CommonMark Spec 0.31.2 (§4.2 ATX headings, §5.2 List items): https://spec.commonmark.org/0.31.2/
  - `commonmark-java` releases, POM, `module-info.java`, license:
    - https://github.com/commonmark/commonmark-java/releases
    - https://raw.githubusercontent.com/commonmark/commonmark-java/commonmark-parent-0.33.0/commonmark/pom.xml
    - https://raw.githubusercontent.com/commonmark/commonmark-java/commonmark-parent-0.33.0/commonmark/src/main/java/module-info.java
    - https://github.com/commonmark/commonmark-java/blob/main/LICENSE.txt
  - `flexmark-java` README, POM, license, JPMS status:
    - https://github.com/vsch/flexmark-java/
    - https://raw.githubusercontent.com/vsch/flexmark-java/master/flexmark/pom.xml
    - https://github.com/vsch/flexmark-java/blob/HEAD/LICENSE.txt
    - https://github.com/vsch/flexmark-java/issues/571
  - `txtmark` POM: https://raw.githubusercontent.com/rjeschke/txtmark/master/pom.xml
- **JavaFX 25+ & Headless Testing:**
  - `TestFX/Monocle` README & Maven Central (`21.0.2`): https://github.com/TestFX/Monocle, https://central.sonatype.com/artifact/org.testfx/openjfx-monocle
  - `TestFX/TestFX` changelog, commits, and Headless platform issue: https://github.com/TestFX/TestFX/blob/master/CHANGES.md, https://github.com/TestFX/TestFX/commits, https://github.com/TestFX/TestFX/issues/819
  - OpenJFX Headless Glass Platform:
    - https://bugs.openjdk.org/browse/JDK-8324941
    - https://github.com/openjdk/jfx/pull/1836
    - https://bugs.openjdk.org/browse/JDK-8364687
    - https://github.com/openjdk/jfx/pull/1934/files
    - https://bugs.openjdk.org/browse/JDK-8364201
    - https://bugs.openjdk.org/browse/JDK-8382148
    - https://gluonhq.com/news/introducing-the-headless-platform-for-javafx/
  - OpenJFX 25 LTS vs 26 vs 27 release notes & `Platform.java`:
    - https://raw.githubusercontent.com/openjdk/jfx/jfx25/doc-files/release-notes-25.md
    - https://raw.githubusercontent.com/openjdk/jfx25u/master/modules/javafx.graphics/src/main/java/com/sun/glass/ui/Platform.java
    - https://github.com/openjdk/jfx25u/pull/30/files
    - https://github.com/openjdk/jfx/blob/jfx26/doc-files/release-notes-26.md
    - https://openjfx.io/highlights/26/
    - https://raw.githubusercontent.com/openjdk/jfx/jfx27/doc-files/release-notes-27.md
    - https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/javafx/application/Platform.java
    - https://openjfx.io/javadoc/27/javafx.graphics/module-summary.html
