# GameData Ingestion seam — design decisions

Confirmed in the architecture review and grilling session on 2026-12-04 for
Candidate 05 of `docs/reviews/Architecture review for sto-aso 1.html` (*Deepen
`GameData` ingestion, move Starship Trait HTML to UI, and lock `io`'s seam*).
This document captures the settled design contract for a subsequent
implementation change and completes Q18 of
`docs/design/gamedata-seam-decisions.md` by removing the remaining `Starship
Trait` presentation formatting from `io` and moving `GameData` filename
definitions out of `Globals`.

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

CSV reference-data ingestion and `Starship Trait` presentation remain split
across shallow public types and leaky seams:

- Five public CSV parsers (`AssignmentsParser`, `EventsParser`,
  `RenamedShipParser`, `ShipDatabaseParser`, `TraitsParser`) expose mutable
  `SortedMap` out-parameters even though `GameData` is their sole caller across
  both production and test sources.
- `TraitsParser` synthesizes Markdown headings (`#Title (Attributes)`) and
  compiles them through `com.github.rjeschke.txtmark.Processor` into Swing
  `"<html>...</html>"` strings baked directly onto `Ship.trait`, leaking HTML
  presentation into `com.kor.admiralty.io` and `com.kor.admiralty.beans`.
- The canonical five-file `GameData` set (`ships.csv`, `renamed.csv`,
  `traits.csv`, `events.csv`, `assignments.csv`) is duplicated across
  `Globals.FILENAME_*`, `GameData.load(...)`, and
  `GameDataRefresh.GAME_DATA_FILENAMES`, while `Globals.FILENAME_HASHES` is
  used only inside `io`.
- Validation and key normalization are inconsistent across the five parsers:
  `ShipDatabaseParser` silently maps `Tier` integers outside `0..6` to
  `Tier.None`, `Rarity.fromString("Unknown")` and `Rarity.valueOf("None")`
  silently admit `Rarity.None`, blank keys and duplicate normalized keys are
  silently accepted/overwritten, and `RenamedShipParser` leaves case-folding to
  a second pass in `GameData`.
- `com.kor.admiralty.io` currently exposes 15 public types (down from 20 at the
  time of the review after Candidates 1–4), with no `ArchitectureTest` lock on
  its public surface and a non-`final` `GameDataLoadException`.

## Canonical `StarshipTrait` domain type — Q1 and Q6

Introduce an immutable domain value record in `com.kor.admiralty.beans` with
zero UI, Swing, AWT, or `txtmark` imports:

```java
public record StarshipTrait(String name, String attributes, String description) {
    public static StarshipTrait none();
    public static StarshipTrait named(String name);

    public boolean isPresent();
    public boolean hasAttributes();
    public boolean hasDescription();
}
```

- **Shared empty sentinel (Q6)**: `StarshipTrait.none()` returns a shared
  singleton `new StarshipTrait("", "", "")` (matching `SpecialAbility.none()`)
  so `Ship.getTrait()` is never `null`.
- **Name-only factory (Q6)**: `StarshipTrait.named(String name)` trims `name`
  (treating `null` or blank as `none()`), returning `new StarshipTrait(trimmed,
  "", "")` for unresolved or description-less `Starship Trait` names.
- **Compact constructor invariants (Q6)**:
  - Rejects `null` components via `Objects.requireNonNull`.
  - Trims `name`, `attributes`, and `description`.
  - Rejects a blank `name` when `attributes` or `description` is non-empty
    (`IllegalArgumentException`).
- **Predicates (Q6)**:
  - `isPresent()` returns `!name.isEmpty()`.
  - `hasAttributes()` returns `!attributes.isEmpty()`.
  - `hasDescription()` returns `!description.isEmpty()`.
- **No CSV or presentation formatting inside `StarshipTrait` (Q1, Q6)**:
  `StarshipTrait` holds canonical domain text only. Converting CSV-encoded `$`
  line breaks to `\n` belongs to `io` CSV ingestion; Markdown heading synthesis
  and HTML rendering belong to `ui`.

## `Ship`, `ShipImpl`, and `GameData.Builder` transition — Q7

Candidate 6 will collapse `Ship`/`ShipImpl` into one final immutable `Ship`
value and remove all setters. To keep Candidate 5 tightly scoped while cleanly
adopting `StarshipTrait`:

- **`Ship` interface (Q7)**:
  - Change `String getTrait()` to `StarshipTrait getTrait()`.
  - Change `void setTrait(String trait)` to `void setTrait(StarshipTrait trait)`
    (rejecting `null`).
  - Keep `boolean hasTrait()`, returning `trait.isPresent()`.
- **`ShipImpl` transitional constructor (Q7)**:
  - Make the primary constructor accept `StarshipTrait trait` (rejecting
    `null`).
  - Retain one narrow transitional constructor overload `ShipImpl(..., String
    trait)` delegating via `StarshipTrait.named(trait)` until Candidate 6
    deletes `ShipImpl`, avoiding churn across 30+ unrelated test fixtures that
    pass `""`.
- **`GameData.Builder` (Q7)**:
  - Replace `traits(Map<String, String>)` with
    `traits(Collection<StarshipTrait> traits)` (rejecting `null` collection,
    `null` elements, or `!trait.isPresent()`), keyed internally by case-folded
    `trait.name()` (`Locale.ROOT`).
  - During `build()`, resolve each `Ship`'s `StarshipTrait` by case-folded
    `ship.getTrait().name()` against the builder's traits when present,
    preserving the `Ship`'s existing `StarshipTrait` when unmatched or already
    resolved.
- **Test updates (Q7)**: Migrate all trait-aware tests (`GameDataTest`,
  `DataValidatorTest`, `TraitViewerTest`, `ShipFilterViewTest`, and
  `ShipArtworkVisualBaseline`) to use `StarshipTrait`.

## Starship Trait HTML rendering in UI — Q1 and Q8

Relocate all `txtmark` Markdown-to-HTML compilation out of `io` into
`com.kor.admiralty.ui.renderers.StarshipTraitCellRenderer`:

- **Empty cells and traitless Ships (Q8)**: When `ship == null` or
  `!ship.getTrait().isPresent()`, set `lblStarshipTrait.setText("")`.
- **HTML synthesis (Q1, Q8)**: For any present `StarshipTrait`:
  - Build `title = trait.hasAttributes() ? trait.name() + " (" +
    trait.attributes() + ")" : trait.name()`.
  - Build Markdown `"#" + title + "\n" + trait.description()` when
    `trait.hasDescription()`, or `"#" + title` when description is empty (so
    unresolved traits such as `"Majority – Minority"` render cleanly in styled
    white `<h1>` text on the dark `BasicShipCellRenderer` background).
  - Compile via `com.github.rjeschke.txtmark.Processor.process(markdown)` and
    wrap `"<html>" + compiled + "</html>"`, rendered with the existing
    `CustomHTMLEditorKit` and `STARSHIP_TRAIT_CSS`.
- **Per-trait HTML caching (Q8)**: Cache compiled HTML strings keyed by
  immutable `StarshipTrait` value inside `StarshipTraitCellRenderer` so Swing
  `JList` repaints do not re-run `txtmark` on every cell render.

## Shared canonical five-file definition and `Globals` cleanup — Q2 and Q9

Give `com.kor.admiralty.io` single ownership of the `GameData` file set and
digest manifest filename:

- **Package-private `GameDataFiles` (Q2)**: Define one package-private source
  of truth inside `com.kor.admiralty.io` holding:
  - the five canonical CSV filenames (`ships.csv`, `renamed.csv`, `traits.csv`,
    `events.csv`, `assignments.csv`) and their stable ordered list and set for
    `GameData` and `GameDataRefresh`;
  - the digest manifest filename (`hashes.md5`) shared by `GameDataRefresh` and
    `GitHubGameDataRefreshSource`.
- **`Globals` cleanup (Q2, Q10)**: Delete the six retired constants from
  `Globals`: `FILENAME_SHIPCACHE`, `FILENAME_EVENTS`, `FILENAME_ASSIGNMENTS`,
  `FILENAME_RENAMED`, `FILENAME_TRAITS`, and `FILENAME_HASHES`. Keep
  `FILENAME_ADMIRALS`, `MAX_ASSIGNMENTS`, `SOLVER_DEPTH`, `URL_UPDATE`, and
  `DEBUG` intact.
- **ADR-0001 marker seam for `AppBootstrap` (Q2, Q9)**: Expose one narrow
  predicate on `GameData`:

```java
public static boolean hasDataDirectoryMarker(Path directory)
```

  which validates `directory != null` and checks
  `Files.isRegularFile(directory.resolve(GameDataFiles.SHIPS))`.
  `AppBootstrap.resolveDataDirectory()` calls
  `GameData.hasDataDirectoryMarker(...)` for its executable-directory, working-
  directory, and `data/` fallback checks, preserving ADR-0001 verbatim without
  exposing `"ships.csv"` on `Globals` or `GameData`.

## Unified CSV ingestion and strict per-file validation — Q3, Q4, Q5, and Q9

Delete all five public CSV parser classes (`AssignmentsParser`, `EventsParser`,
`RenamedShipParser`, `ShipDatabaseParser`, `TraitsParser`) with no deprecated
compatibility shims, and fold all CSV ingestion into one package-private
pipeline behind `GameData`:

- **Shared reading and decoding (Q5)**: Preserve complete-file reading before
  parsing, UTF-8 decoding with legacy Windows-1252 fallback,
  `CSVFormat.EXCEL.withHeader()`, and `GameDataLoadException(Path, Throwable)`
  attribution to the exact failing file path.
- **Single-pass normalization (Q9)**: Fold all lookup keys with `Locale.ROOT`
  directly during parsing (eliminating `GameData.normalizeRenamedShips`).
  Preserve `Ship.Name` smart-apostrophe normalization (`’` → `'`) and
  `Assignment.Name` en-dash normalization (`–` → `-`).
- **Strict per-file validation (Q4, Q9)** — any violation throws
  `GameDataLoadException` naming the offending CSV file:
  - Every required CSV must exist, be readable, declare its required columns,
    and contain at least one record.
  - Blank required key fields are rejected (`Trait`, `Name`, `Old`, `New`,
    `Event`, `Assignment`).
  - Duplicate normalized keys (`Locale.ROOT`) within any CSV are rejected
    rather than silently overwriting earlier rows.
  - `traits.csv`: `Description` must be non-blank; CSV-encoded `$` line breaks
    are normalized to `\n`; optional `Attributes` is trimmed.
  - `ships.csv`: `Tier` must be an integer in `0..6` (`SmallCraft`..`Tier6`;
    out-of-range integers no longer silently become `Tier.None`); `Rarity` must
    not be `Rarity.None`; `Eng`, `Tac`, and `Sci` must be `>= 0`.
  - `assignments.csv`: `Rarity` must not be `Rarity.None`; `Eng`, `Tac`, `Sci`,
    `Hours`, and `Minutes` must be `>= 0`.
  - `events.csv`: `Event` non-blank, valid `EventReward`, signed `Eng`, `Tac`,
    `Sci`, and `Crit` remain allowed (bundled `data/events.csv` includes `-20`).
  - `renamed.csv`: `Old` and `New` non-blank, both case-folded with
    `Locale.ROOT` in one pass; cross-file verification that `New` exists in
    `ships.csv` remains non-fatal so single-file test overrides stay ergonomic.
- **Preserved lenient semantics and untouched bundled data (Q3, Q4)**:
  - `SpecialAbility.parse(...)` remains lenient because bundled `data/ships.csv`
    intentionally carries 8 `UNRECOGNIZED` Special Ability texts covered by
    `SpecialAbilityTest`.
  - Unresolved `Ship` trait names do not fail load and fall back to
    `StarshipTrait.named(trait)` (preserving bundled `data/ships.csv`'s three
    `"Majority – Minority"` entries without modifying `data/*.csv` or
    `data/hashes.md5`).

## Locked `com.kor.admiralty.io` public seam — Q5 and Q10

- **`GameDataLoadException` closed (Q5)**: Change `GameDataLoadException` to
  `public final` (matching `AdmiralsStoreException`).
- **Exact 10-type public surface in `com.kor.admiralty.io` (Q5, Q10)**:
  1. `AdmiralsStore`
  2. `AdmiralsStoreException`
  3. `GameData`
  4. `GameData.Builder`
  5. `GameDataLoadException`
  6. `GameDataRefresh`
  7. `GameDataRefreshOutcome`
  8. `GameDataRefreshOutcome.FailureCategory`
  9. `GameDataRefreshOutcome.Status`
  10. `RosterTextTransfer`

  All CSV ingestion helpers, filename definitions, and refresh source /
  replacement adapters remain package-private.

## Domain docs and ADRs — Q10

- `GLOSSARY.md` is unchanged: **GameData**, **GameData Refresh**, **Ship**,
  **Renamed Ship**, **Starship Trait**, **Special Ability**, **Assignment**, and
  **Event** are already defined accurately without implementation details.
- ADRs 0001, 0002, and 0003 remain intact with no modifications.
- No new ADR is created: collapsing shallow CSV parsers, moving HTML rendering
  to UI, sharing the five-file definition inside `io`, and locking `io`'s
  public seam are standard deepening practices with no hard-to-reverse lock-in.
- Completes Q18 of `docs/design/gamedata-seam-decisions.md`.

## Testing and architecture guardrails — Q10

`ArchitectureTest` locks four invariants for this seam:

1. **Exact `io` public seam lock**: `publicTypesUnder` on
   `src/com/kor/admiralty/io` permits only the exact 10 public types listed
   above, and `GameDataLoadException` is `final`.
2. **Retired CSV parsers absent**: None of `AssignmentsParser`, `EventsParser`,
   `RenamedShipParser`, `ShipDatabaseParser`, or `TraitsParser` exist as files
   or type declarations anywhere under `src/com/kor/admiralty`.
3. **`txtmark` confinement and pure `StarshipTrait` domain record**:
   `com.github.rjeschke.txtmark` is imported exclusively by
   `src/com/kor/admiralty/ui/renderers/StarshipTraitCellRenderer.java`
   (`assertOnlyFileImports`), and `com.kor.admiralty.beans.StarshipTrait` is a
   `final` record with no `com.kor.admiralty.ui`, `javax.swing`, `java.awt`, or
   `com.github.rjeschke.txtmark` imports.
4. **Retired `Globals` filename constants absent**: `Globals` no longer
   declares `FILENAME_SHIPCACHE`, `FILENAME_EVENTS`, `FILENAME_ASSIGNMENTS`,
   `FILENAME_RENAMED`, `FILENAME_TRAITS`, or `FILENAME_HASHES`.

Behavioral test additions and updates:

- **New `StarshipTraitTest`**: `none()` singleton semantics, `named(String)`
  trimming/blank handling, null rejection, unnamed-with-attributes/description
  rejection, predicates (`isPresent`, `hasAttributes`, `hasDescription`), and
  structural equality.
- **Expanded `GameDataTest`**:
  - Resolved `StarshipTrait` fields (`name`, `attributes`, `\n`-normalized
    `description`) contain no `<html>` tags; unresolved trait names (including
    bundled `"Majority – Minority"`) produce `StarshipTrait.named(...)`.
  - Strict per-file rejection attributed to the exact CSV `Path`: out-of-range
    `Tier` (`-1`, `7`), `Rarity.None` (`"Unknown"` in `ships.csv`, `"None"` in
    `assignments.csv`), blank required keys in each CSV, duplicate normalized
    keys in each CSV, negative Ship/Assignment stats and Assignment durations,
    and empty `Description` in `traits.csv`.
  - `GameData.hasDataDirectoryMarker(Path)` returns `true` only when
    `ships.csv` exists as a regular file, and rejects `null`.
  - `GameData.Builder.traits(Collection<StarshipTrait>)` matches directory-
    loaded resolution, preserves unmatched/already-resolved traits, and rejects
    `null` or empty traits.
- **New `StarshipTraitCellRendererTest`**: empty cell / traitless `Ship`
  clears HTML text; resolved traits with and without `attributes` compile
  Markdown (`#Title`, `##`, bullets, bold/italic, multiline paragraphs) into
  `<html>...</html>`; description-less/unresolved traits render as styled
  `<html><h1>...</h1></html>`; repeated renders reuse cached HTML cleanly.
- **Updated trait-aware tests**: `DataValidatorTest`, `TraitViewerTest`,
  `ShipFilterViewTest`, and `ShipArtworkVisualBaseline` migrated to
  `StarshipTrait`.

Implementation verification requires a green `.\gradlew.bat clean build` on the
installed JDK 25.
