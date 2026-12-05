# Domain enums and single-caller comparators — design decisions

Confirmed in the architecture review and grilling session on 2026-12-04 for
Candidate 07 of `docs/reviews/Architecture review for sto-aso 1.html` (*Sever
domain-enum dependencies on Swing/UI strings and fold single-caller
comparators*). This document captures the settled design contract for
implementation so `com.kor.admiralty.enums` becomes a pure leaf package and
single-caller comparison seams collapse into their owning modules.

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Domain enumerations and legacy comparison helpers carry inverted dependencies
and shallow single-caller seams:

- Six domain enums (`Rarity`, `Tier`, `Role`, `ShipFaction`, `PlayerFaction`,
  and `ShipPriority`) import `com.kor.admiralty.ui.resources.Strings.Shared`
  purely to resolve their canonical `toString()` labels and `Tier` maintenance
  durations, pulling the UI layer into the lowest-level domain package.
- `Rarity` additionally imports `java.awt.Color` and
  `com.kor.admiralty.ui.resources.Swing` to expose `Rarity.getColor()`, while
  `Swing` exposes six mutable `public static Color` fields
  (`ColorCommon`..`ColorEpic`) whose sole production consumer is
  `BasicShipCellRenderer`.
- `ShipSortOrder` and `ShipUsageSortOrder` in `com.kor.admiralty.enums` import
  `Ship`, `ShipUsageRow`, `MostUsedShipComparator`, and
  `LeastUsedShipComparator` from `com.kor.admiralty.beans`, creating a package
  cycle between `enums` and `beans`. Neither `comparator()` method has any
  caller because `com.kor.admiralty.ui.shipfilter.ShipEntryAdapter` and
  `ShipUsageRowEntryAdapter` already own the real comparators; the three
  `beans/*ShipComparator` classes have no remaining callers.
- Five enums (`Tier`, `Role`, `ShipFaction`, `PlayerFaction`, `ShipPriority`)
  expose dead `fromString(String)` methods with zero callers, while the one
  live parser (`Rarity.fromString(String)`, used by `GameDataIngestion`) throws
  an uninformative `IllegalArgumentException` on both `null` and unknown input.
- `beans/HasScore` and `beans/ScoreComparator` form a shallow single-caller
  abstraction used only inside package-private `Solver` to rank candidates,
  while leaking `implements HasScore` onto public `AssignmentSolution` and
  `CompositeSolution`.
- `ArchitectureTest` does not yet enforce that `com.kor.admiralty.enums` is a
  pure leaf package free of UI, AWT/Swing, `beans`, `io`, and application-root
  dependencies, nor does it guard against the return of the retired types and
  members.

## Pure ordering tokens and breaking the `enums` ↔ `beans` cycle — Q1

Make `com.kor.admiralty.enums` a pure leaf package by turning the sort-order
enums into pure typed ordering tokens and deleting the orphaned comparators:

```java
public enum ShipSortOrder {
    Default;
}

public enum ShipUsageSortOrder {
    Default, MostUsed, LeastUsed;
}
```

- **Delete retired `beans` comparators**: Delete
  `src/com/kor/admiralty/beans/DeploymentCountShipComparator.java`,
  `src/com/kor/admiralty/beans/LeastUsedShipComparator.java`, and
  `src/com/kor/admiralty/beans/MostUsedShipComparator.java`.
- **Remove unused `comparator()` methods**: Remove `comparator()`, the
  `comparator` field and constructor, and all `com.kor.admiralty.beans` and
  `java.util.Comparator` imports from `ShipSortOrder` and `ShipUsageSortOrder`.
  Neither `comparator()` had any production or test caller.
- **Preserve the Ship Filter contract**: `ShipEntryAdapter` and
  `ShipUsageRowEntryAdapter` inside `com.kor.admiralty.ui.shipfilter` remain
  the sole owners of entry comparison, preserving `ShipFilterTypeSafetyTest`
  and the typed ordering seam defined in
  `docs/design/ship-filter-seam-decisions.md`.

## Rarity colors in Swing presentation — Q2

Relocate `Rarity` foreground coloring out of the domain enum and into the Swing
cell renderer that owns Ship-name presentation:

- **Remove `Rarity.getColor()`**: Delete `getColor()` and its private helper
  from `Rarity`, severing all `java.awt` and `com.kor.admiralty.ui.resources.Swing`
  imports from `Rarity`.
- **Own the mapping in `BasicShipCellRenderer`**: Replace
  `Rarity.Common.getColor()` and `ship.getRarity().getColor()` in
  `BasicShipCellRenderer` with a private static helper (`rarityColor(Rarity)`)
  backed by `private static final Color` constants preserving the exact RGB
  values:
  - `Rarity.Common` and `Rarity.None` (and the `ship == null` fallback):
    `new Color(255, 255, 255)`
  - `Rarity.Uncommon`: `new Color(0, 204, 0)`
  - `Rarity.Rare`: `new Color(0, 153, 255)`
  - `Rarity.VeryRare`: `new Color(162, 69, 185)`
  - `Rarity.UltraRare`: `new Color(109, 101, 188)`
  - `Rarity.Epic`: `new Color(255, 165, 0)`
- **Delete mutable fields on `Swing`**: Remove the six mutable
  `public static Color` fields (`ColorCommon`, `ColorUncommon`, `ColorRare`,
  `ColorVeryRare`, `ColorUltraRare`, `ColorEpic`) from
  `com.kor.admiralty.ui.resources.Swing`.

## Inline canonical labels, `Tier.getMaintenanceTime()`, and retiring `Strings.Shared` — Q3, Q4, Q5, and Q9

Keep canonical domain labels and `Tier` maintenance durations co-located with
their owning enums as immutable `private final String` fields, retiring
`ui.resources.Strings.Shared` and unused parsers:

- **Inline `toString()` labels byte-for-byte (Q3)**: Store each constant's
  exact existing display text in a `private final String` field returned by
  `toString()`, removing every `ui.resources.Strings.Shared` import and
  deleting the nested `Strings.Shared` class from
  `src/com/kor/admiralty/ui/resources/Strings.java`:
  - `Rarity`: `None("Rarity")`, `Common("Common")`, `Uncommon("Uncommon")`,
    `Rare("Rare")`, `VeryRare("Very Rare")`, `UltraRare("Ultra Rare")`,
    `Epic("Epic")`.
  - `Tier`: `None("Unknown Tier")`, `SmallCraft("Small Craft")`,
    `Tier1("Tier 1")`, `Tier2("Tier 2")`, `Tier3("Tier 3")`, `Tier4("Tier 4")`,
    `Tier5("Tier 5")`, `Tier6("Tier 6")`.
  - `Role`: `None("None")`, `Eng("Engineering Ship")`,
    `Sci("Science Ship")`, `Tac("Tactical Ship")`, `Smc("Small Craft")`.
  - `ShipFaction`: `None("Faction")`, `Federation("Federation")`,
    `Klingon("Klingon")`, `Romulan("Romulan")`, `JemHadar("JemHadar")`,
    `Universal("Universal")`.
  - `PlayerFaction`: `Federation("Federation")`, `Klingon("Klingon")`,
    `RomulanFed("Romulan (Fed)")`, `RomulanKDF("Romulan (KDF)")`,
    `JemHadarFed("Jem'Hadar (Fed)")`, `JemHadarKDF("Jem'Hadar (KDF)")`.
  - `ShipPriority`: `Active("Active Ships")`, `OneTime("One-Time Ships")`.
- **Keep `Tier.getMaintenanceTime()` inline (Q5)**: Retain
  `public String getMaintenanceTime()` on `Tier`, backed by an inline
  `private final String` field per constant preserving exact existing strings:
  `SmallCraft` → `"5m"`, `Tier1` → `"30m"`, `Tier2` → `"2h"`,
  `Tier3` → `"4h 30m"`, `Tier4` → `"8h"`, `Tier5` → `"12h 30m"`,
  `Tier6` → `"18h"`, and `None` → `"--"`. `ShipDetailsPanel` remains unchanged.
- **Keep `Rarity.fromString(String)` only and tighten error semantics (Q4, Q9)**:
  - Retain `public static Rarity fromString(String value)` on `Rarity`
    (consumed by `GameDataIngestion` when parsing `data/ships.csv`).
  - Reject `null` explicitly via `Objects.requireNonNull(value, "rarity")`.
  - Preserve case-insensitive matching across all `Rarity` labels (including
    `"Rarity"` → `Rarity.None`, while `GameDataIngestion` continues to reject
    `Rarity.None` during CSV ingestion).
  - Throw `new IllegalArgumentException("Unknown Rarity: " + value)` for any
    unrecognized token.
  - Delete the five unused `fromString(String)` methods from `Tier`, `Role`,
    `ShipFaction`, `PlayerFaction`, and `ShipPriority`.

## Internalized `Solver` score comparison — Q6

Collapse the single-caller `HasScore`/`ScoreComparator` seam directly into
package-private `com.kor.admiralty.beans.Solver`:

- **Delete retired scoring seam types**: Delete
  `src/com/kor/admiralty/beans/HasScore.java` and
  `src/com/kor/admiralty/beans/ScoreComparator.java`.
- **Preserve public Solution APIs without `HasScore`**: Remove
  `implements HasScore` (and `@Override` on `getScore()`) from
  `AssignmentSolution` and `CompositeSolution`, retaining their public
  `getScore()` methods unchanged. Also drop `implements HasScore` from
  `Solver`'s private `AssignmentCandidate` and `CompositeCandidate` types.
- **Simplify `Solver.getTopCandidates` and inline score comparison**:
  - Remove the `<S extends HasScore>` upper bound from
    `Solver.getTopCandidates`, changing its type parameter to `<S>`.
  - Remove `COMPARATOR = new ScoreComparator()` and inline a
    `private static int compareScores(double left, double right)` helper on
    `Solver` called from `compareAssignmentCandidates` and
    `compareCompositeCandidates`.
  - Preserve the exact `<` / `>` / `0` comparison semantics from
    `ScoreComparator` (deliberately not `Double.compare`), documenting that
    treating `NaN` as a tie (`0`) allows index tie-breaking to preserve the
    `NaN`-before-`Infinity` ranking pinned by
    `AdmiralScoringBaselineTest.zeroTotalRequirementsRetainNanInfinityAndIndexRanking()`.

## Scope boundaries — Q7

- **`EventReward` untouched**: `com.kor.admiralty.enums.EventReward` already
  carries no UI, AWT/Swing, or `beans` imports; its constants and `toString()`
  behavior remain untouched.
- **`AdmAssignmentRenderer` untouched**: Orphaned
  `com.kor.admiralty.ui.renderers.AdmAssignmentRenderer` is outside Candidate
  07 and remains scheduled for Candidate 09.

## Domain docs and ADRs — Q11

- `GLOSSARY.md` requires no changes: domain vocabulary for **Ship**,
  **Ship Filter**, **GameData**, **Assignment**, **Event**, and **Solution**
  is unaffected.
- ADRs 0001, 0002, and 0003 remain intact with no modifications.
- No new ADR is created: severing UI leaks from domain enums and retiring
  single-caller comparator and scoring abstractions does not meet the
  three-part ADR bar (hard-to-reverse lock-in, surprising without context,
  genuine architectural trade-off).

## Testing and architecture guardrails — Q8 and Q10

`ArchitectureTest` locks three invariants for the domain-enum and comparator
seam:

1. **Pure leaf `enums/` package**: No source file under
   `src/com/kor/admiralty/enums` imports `com.kor.admiralty.ui`,
   `javax.swing`, `java.awt`, `com.kor.admiralty.beans`,
   `com.kor.admiralty.io`, `com.kor.admiralty.AppBootstrap`, or
   `com.kor.admiralty.AppSession`, nor references `AppBootstrap` or
   `AppSession`.
2. **Retired types remain absent**: None of `DeploymentCountShipComparator`,
   `LeastUsedShipComparator`, `MostUsedShipComparator`, `HasScore`, or
   `ScoreComparator` exist as files or type declarations anywhere under
   `src/com/kor/admiralty`, and `Strings.class.getDeclaredClasses()` contains
   no `Shared` class.
3. **Retired members remain absent**: `Rarity` declares no `getColor` method,
   `Swing` declares no `ColorCommon`, `ColorUncommon`, `ColorRare`,
   `ColorVeryRare`, `ColorUltraRare`, or `ColorEpic` fields, and
   `ShipSortOrder` and `ShipUsageSortOrder` declare no `comparator` method.

Behavioral test additions:

- **New `test/com/kor/admiralty/enums/DomainEnumsTest.java`**: verifies every
  constant's `toString()` label across all six refactored enums (`Rarity`,
  `Tier`, `Role`, `ShipFaction`, `PlayerFaction`, `ShipPriority`), every
  `Tier.getMaintenanceTime()` value, `Rarity.fromString(String)` across all
  seven labels with mixed-case input, `null` rejection via
  `NullPointerException`, unknown-token rejection via
  `IllegalArgumentException` containing the offending token, and the pure
  ordering token sets on `ShipSortOrder` and `ShipUsageSortOrder`.
- **New `test/com/kor/admiralty/ui/renderers/BasicShipCellRendererTest.java`**:
  exercises `BasicShipCellRenderer` on the headless EDT to verify that the
  Ship-name label receives the exact expected RGB foreground color for all
  seven `Rarity` constants (including `Rarity.None` → `(255, 255, 255)`) and
  for `ship == null`.

Implementation verification requires a green `.\gradlew.bat clean build` on the
installed JDK 25.
