# Repository Guidelines

## Project Structure & Module Organization

ASO is a Java 25 LTS + OpenJFX 27 (AtlantaFX 3.0.0 Fluent UI) desktop application. Production code lives under `src/com/kor/admiralty`: domain models and scoring live in `beans` and `enums`, persistence and CSV parsers in `io`, application lifecycle in `AppBootstrap`/`AppSession`, and JavaFX desktop presentation under `ui` (`ui` shell/preferences/top-level views, `ui.artwork` headless core + live JavaFX `ShipArtwork`, `ui.cards` Always-Dark STO cards + CommonMark `StarshipTraitMarkdown`, `ui.shipfilter`, `ui.workspace`, and `ui.resources`). Bundled PNGs, `fluent-overrides.css`, and generated `version.properties` live under `src/com/kor/admiralty/ui/resources`. Native `jpackage` icons live in `packaging/icons/`. Runtime reference CSVs and their digest manifest are in `data/`. Tests and verification harnesses mirror production packages under `test/com/kor/admiralty`, with fixtures in `test/resources`. Architecture notes, ADRs (`0004`–`0009`), verification records, and contributor-facing agent references live in `docs/`. Gradle output belongs in `build/`.

## Build, Test, and Development Commands

Use an installed JDK 25 LTS and the committed Gradle 9.7.1 Wrapper from PowerShell.
On first use, the wrapper downloads the full Gradle distribution. Run `.\gradlew.bat` with network access (`sandbox_permissions: "require_escalated"`) when that distribution or Gluon OpenJFX 27 JMODs are not cached.

- `.\gradlew.bat clean build` — rebuild from scratch and run the full Tier-1 Gradle lifecycle (all pure-JVM and `@FxTest` Headless Glass tests, `ArchitectureTest`, `verifyAppJar`, `verifyExplodedBootstrap`, and `verifyPackagedBootstrap`).
- `.\gradlew.bat test` — run the complete JUnit 5 suite in dual-headless mode (`java.awt.headless=true`, `glass.platform=headless`, `prism.order=sw`). Filter JavaFX tests with `-DexcludeTags=fx` or `-DincludeTags=fx`.
- `.\gradlew.bat test --tests "com.kor.admiralty.io.GameDataTest"` — run one test class during iteration.
- `.\gradlew.bat test --tests "com.kor.admiralty.BuildHarnessTest.testsRunHeadlessly"` — run one test method.
- `.\gradlew.bat run` — launch the JavaFX desktop application from Gradle.
- `.\gradlew.bat jar` — create the non-shaded application JAR in `build/libs/`.
- `.\gradlew.bat captureUiVisualBaselines` — capture Light and Dark Variant A `1280×800` Headless Glass PNGs, modal dialog panes, and live artwork swap pair under `build/ui-visual-baselines/` (untracked; supports optional `--args="<outputDir>"` and `--args="--compare <baselineDir>"`).
- `.\gradlew.bat nativeUiSmoke --args="--smoke"` — run opt-in non-headless native OS Glass window, modal `showAndWait()`, and `"Open Data Folder"` verification.
- `.\gradlew.bat nativeUiSmoke --args="--interactive"` — launch the deterministic fixture in a live native OS window for manual walkthrough.
- `.\gradlew.bat packageAppImage packagePortableArchive verifyAppImage` — build and verify the self-contained `jlink`/`jpackage` `STO-ASO` portable `app-image` archive (requires Gluon OpenJFX 27 JMODs or `-Pjavafx.jmods.dir` / `PATH_TO_FX_MODS`).
- `.\gradlew.bat shipArtworkTool --args='inspect --data-directory C:\path\to\data'` — run the headless **Ship Artwork** CLI against an explicit target directory (see `docs/ship-artwork-tool.md`).
- `.\gradlew.bat validateGameData --args="--icons-directory icons"` — validate canonical **GameData** CSVs against an explicit Ship image directory.
- `.\gradlew.bat shipFilterDiagnostic` — run the headless **Ship Filter** diagnostic against resolved **GameData**.
- `.\gradlew.bat shipArtworkCompositionBaseline` — capture headless **Ship Artwork** composition characterization atlases under `build/ship-artwork-composition/`.

## Coding Style & Naming Conventions

Follow the surrounding Java style: four-space indentation, braces on the declaration line, and one public top-level type per file. Use `PascalCase` for classes and records, `camelCase` for methods and variables, and `UPPER_SNAKE_CASE` for constants. Keep package names lowercase beneath `com.kor.admiralty`. No formatter or linter is configured, so preserve local import ordering and layout. Preserve accurate comments; document non-obvious reasoning, and add concise Javadoc to new or substantially rewritten methods. Enforce JavaFX Application Thread confinement via `FxThread.requireApplicationThread(...)` on all JavaFX UI entry points, and keep pure-Java programmatic construction (zero FXML, zero Swing, zero AWT GUI types).

## Testing Guidelines

Tests use JUnit 5 through Gradle's single `test` task in dual-headless mode (pure-JVM + OpenJFX 27 Headless Glass `@FxTest`). Name classes `*Test.java` and test methods after observable behavior, such as `readingBeforeBootstrapThrows`. Add regression tests beside the affected package and prefer the small fixtures in `test/resources` over network or user-state dependencies. `ArchitectureTest` enforces six `@Nested` architectural contract groups (`DomainBoundaries`, `PersistenceAndLifecycle`, `ShipArtworkModule`, `ShipFilterModule`, `JavaFxUiModules`, and `RetiredSwingAndLegacyTypes`). There is no configured coverage threshold; meaningful behavioral coverage and a green `.\gradlew.bat clean build` are required.

## Commit & Pull Request Guidelines

Recent history favors imperative Conventional Commit subjects: `feat(ui): ...`, `fix(data): ...`, `refactor(build): ...`, and `test: ...`. Keep each commit focused. Pull requests should explain what changed and why, link the relevant issue, list verification commands and results, and include before/after Light and Dark screenshots for visible JavaFX UI changes (keep `build/ui-visual-baselines/` untracked). Call out data-format, XML compatibility, packaging, or architecture-boundary effects explicitly.

## Repository Context

Use the canonical domain terms in `GLOSSARY.md`; `docs/agents/domain.md` explains when that glossary applies. Before creating, reading, updating, or closing issues, read `docs/agents/issue-tracker.md`; use `docs/agents/triage-labels.md` when assigning triage labels. Preserve LF endings for `data/*.csv`, `data/hashes.md5`, and `test/resources/gamedata/*.csv` as required by `.gitattributes`.
