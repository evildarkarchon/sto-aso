# Canonical reference models seam — design decisions

Confirmed in the architecture review and grilling session on 2026-12-04 for
Candidate 06 of `docs/reviews/Architecture review for sto-aso 1.html` (*Freeze
canonical reference models (`Ship`, `AdmAssignment`, `Event`) and collapse
`Ship`/`ShipImpl`*). This document captures the settled design contract for
implementation and closes the Q3 follow-up debt recorded in
`docs/design/gamedata-seam-decisions.md`, where `GameData` still handed out
mutable `ShipImpl` instances even after per-Admiral **Roster** and usage state
moved off `Ship`.

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Canonical `GameData` reference models remain wide, mutable, and split across
shallow legacy seams:

- Read-only `GameData` reference types (`Ship`/`ShipImpl`, `AdmAssignment`,
  `Event`) still expose 23 mutable setters (10 on `Ship`, 7 on `AdmAssignment`,
  6 on `Event`), leaving `GameData`'s read-only contract merely structural
  rather than deeply enforced at construction.
- `Ship` and `ShipImpl` form a hypothetical single-adapter seam with no second
  implementation, carrying dead `ShipImpl.nullShip()`, `Cloneable`, a
  transitional `String` trait constructor retained from Candidate 5, and a
  redundant `getDisplayName()` alias for `getName()`.
- `ShipImpl.equals`/`hashCode` compare only `(name, eng, tac, sci)` and hash
  only `name`, whereas `ShipImpl.compareTo` orders `(tier, rarity, role, name)`
  and is duplicated verbatim in `ShipComparator` — inconsistent with `equals`
  and unsafe as `TreeSet`/`TreeMap` keys.
- `AdmAssignment` diverges from canonical domain language (shadowing planning
  `Assignment`) and embeds the Swing combo-box placeholder `ASSIGNMENT_NONE`
  (`"~~ Select Assignment ~~"`) alongside `Event.EVENT_NONE`
  (`"~~ Select Event ~~"`), leaking UI presentation sentinels into
  `com.kor.admiralty.beans`.
- `GameData.Builder.build()` mutates caller-supplied `Ship` instances in place
  via `ship.setTrait(...)`, accepts `null` elements silently in `ships(...)`,
  and lacks `assignmentTemplates(...)` and `events(...)` builder methods.
- `ArchitectureTest` does not yet lock `Ship`, `AssignmentTemplate`, or `Event`
  against mutable setters, UI leaks, or the return of `ShipImpl`,
  `ShipComparator`, and `AdmAssignment`.

## Canonical `Ship` value type — Q2, Q4, Q5, and Q8

Collapse the `Ship` interface and `ShipImpl` class into one final immutable
domain value class in `com.kor.admiralty.beans`, deleting `ShipImpl.java`:

```java
public final class Ship implements Comparable<Ship> {

    public Ship(
            ShipFaction faction,
            Tier tier,
            Rarity rarity,
            Role role,
            String name,
            int eng,
            int tac,
            int sci,
            SpecialAbility ability,
            StarshipTrait trait);

    public ShipFaction getFaction();
    public Tier getTier();
    public Rarity getRarity();
    public Role getRole();
    public String getName();
    public String getIconName();
    public int getEng();
    public int getTac();
    public int getSci();
    public SpecialAbility getSpecialAbility();
    public StarshipTrait getTrait();
    public boolean hasTrait();

    @Override public int compareTo(Ship other);
    @Override public String toString();
    @Override public boolean equals(Object other);
    @Override public int hashCode();
}
```

- **Preserved `get*()` accessor surface (Q2)**: Collapsing `Ship` into a
  `public final class` rather than a `record` preserves the existing `get*()`
  accessor names across 426 call sites while delivering identical immutability.
  `toString()` continues returning `name`.
- **Single canonical constructor and trimmed surface (Q8)**:
  - Expose exactly one 10-argument public constructor taking `StarshipTrait`.
  - Delete all 10 setters, the transitional `String trait` constructor overload
    from Candidate 5, dead `ShipImpl.nullShip()`, and `Cloneable`.
  - Do not add a `withTrait(...)` copy helper; `GameData.Builder.build()` calls
    `new Ship(...)` directly when resolving a `StarshipTrait`.
- **Construction invariants (Q5)**:
  - Reject `null` for `faction`, `tier`, `rarity`, `role`, `name`, `ability`,
    and `trait` via `Objects.requireNonNull`.
  - Trim `name` and reject empty/blank values with `IllegalArgumentException`.
  - Reject negative stats (`eng < 0`, `tac < 0`, `sci < 0`) with
    `IllegalArgumentException`.
  - Keep rejecting `Tier.None` and `Rarity.None` inside `GameDataIngestion`
    (CSV ingestion) rather than `Ship`'s constructor so **Ship Filter**'s
    unclassified/historical enum passthrough (`Tier.None`, `ShipFaction.None`)
    remains directly testable without weakening CSV validation.
- **`getIconName()` preserved, `getDisplayName()` deleted (Q4)**:
  - Retain `Ship.getIconName()` on `Ship` with byte-for-byte identical output
    (`getName().replaceAll("[ \\-]", "_").replaceAll("^Fleet\\s", "").replaceAll("[\\.\\(\\)\\[\\]'\uFFFD]", "") + ".png"`),
    preserving ADR-0003 `ShipArtworkArchive` and `DataValidator` filename
    compatibility without widening `com.kor.admiralty.ui.artwork`'s locked seam.
  - Delete redundant `Ship.getDisplayName()` and migrate all callers
    (`RosterTextTransfer`, `DataValidator`, `DeploymentMessageFormatter`,
    `BasicShipCellRenderer`, `RosterCardPresentation`, and tests) to
    `Ship.getName()`.

## `Ship` structural equality, natural ordering, and comparator cleanup — Q3 and Q11

Make `Ship` a sound value key across `Set`, `Map`, `TreeSet`, `TreeMap`, and
**Solution** snapshots, and delete the duplicate `ShipComparator`:

- **Full 10-field `equals` and `hashCode` (Q3)**: Compare and hash all 10
  canonical fields (`faction`, `tier`, `rarity`, `role`, `name`, `eng`, `tac`,
  `sci`, `ability`, `trait`).
- **Consistent deterministic `compareTo` (Q3, Q11)**:
  - Reject `null` via `Objects.requireNonNull(other, "other")`.
  - Preserve the canonical primary sort order `(tier, rarity, role, name)`.
  - Follow with deterministic tie-breakers over `(faction, eng, tac, sci,
    ability, trait)` so `a.compareTo(b) == 0` holds if and only if
    `a.equals(b)`.
  - Compare `SpecialAbility` through a new package-private deterministic helper
    on `SpecialAbility` (consistent with `SpecialAbility.equals`, ordering by
    `parseStatus`, `description`, and `clauses`), keeping `SpecialAbility`
    non-`Comparable` and leaving its public API unchanged.
  - Compare `StarshipTrait` deterministically by `(name, attributes,
    description)`.
- **Comparator cleanup and `ShipFilter` boundary (Q3, Q11)**:
  - Delete `com.kor.admiralty.beans.ShipComparator`.
  - Switch `ShipSortOrder.Default` to `Comparator.naturalOrder()`.
  - Switch `DeploymentCountShipComparator` to delegate tie-breaking directly to
    `Ship::compareTo` (`left.ship().compareTo(right.ship())`).
  - Keep `ShipEntryAdapter.CANONICAL_ORDER` (`(tier, rarity, role, name)`)
    unchanged inside `com.kor.admiralty.ui.shipfilter` so **Ship Filter**'s
    deduplication semantics remain untouched.

## Immutable `AssignmentTemplate` and `Event` records — Q1, Q2, Q5, Q6, and Q9

Replace mutable `AdmAssignment` and `Event` classes with immutable domain
records in `com.kor.admiralty.beans` and delete `AdmAssignment.java`:

```java
public record AssignmentTemplate(
        String name,
        Rarity rarity,
        int eng,
        int tac,
        int sci,
        int hours,
        int minutes) {

    public int duration();

    @Override
    public String toString();
}

public record Event(
        String name,
        int eng,
        int tac,
        int sci,
        int critRate,
        EventReward reward) {

    @Override
    public String toString();
}
```

- **Canonical terminology (Q1)**: Rename `AdmAssignment` to
  `AssignmentTemplate`, matching the **Assignment Template** term in
  `GLOSSARY.md` and cleanly distinguishing read-only `GameData` templates from
  a planning **Assignment**.
- **Record `toString()` contract (Q2)**: Both records override `toString()` to
  return `name`, preserving display-name formatting for `JComboBox` /
  `AutoCompletion` and readable diagnostics.
- **`AssignmentTemplate` invariants and `duration()` (Q5, Q9)**:
  - Compact constructor rejects `null` `name` or `rarity` via
    `Objects.requireNonNull`, trims `name` and rejects blank with
    `IllegalArgumentException`, rejects `rarity == Rarity.None` with
    `IllegalArgumentException`, and rejects negative `eng`, `tac`, `sci`,
    `hours`, or `minutes` with `IllegalArgumentException`.
  - Expose `public int duration()` returning `hours * 60 + minutes` (replacing
    `getDuration()`).
- **`Event` invariants (Q5, Q9)**:
  - Compact constructor rejects `null` `name` or `reward` via
    `Objects.requireNonNull`, trims `name` and rejects blank with
    `IllegalArgumentException`.
  - Keep allowing signed `eng`, `tac`, `sci`, and `critRate` (bundled
    `data/events.csv` includes negative values such as `-20`) and keep
    allowing `EventReward.None`.
- **UI sentinels removed from domain types (Q6)**: Delete
  `AdmAssignment.ASSIGNMENT_NONE` and `Event.EVENT_NONE`.

## Combo-box placeholders in `AssignmentPanel` — Q6 and Q10

Keep UI placeholder labels localized inside `com.kor.admiralty.ui.AssignmentPanel`:

- **Private option wrappers (Q6, Q10)**: Replace `JComboBox<AdmAssignment>` and
  `JComboBox<Event>` with private combo-box option records wrapping a display
  `label` and a nullable domain value (`AssignmentTemplate` / `Event`),
  overriding `toString()` to return `label`.
- **Placeholder entries and selection behavior (Q10)**: Populate item `0` with
  `"~~ Select Assignment ~~"` (`template == null`) and `"~~ Select Event ~~"`
  (`event == null`), followed by one option per entry from
  `gameData.assignmentTemplates()` and `gameData.events()`. Preserve exact
  placeholder labels, `AutoCompletion` matching, and selection behavior:
  selecting the placeholder (`null` domain value) reports all-zero
  requirements/duration (`0, 0, 0, 0`) or all-zero Event modifiers
  (`0, 0, 0, 0`), while selecting a populated **Assignment Template** uses
  `template.duration()`.

## Immutable `GameData` API and non-mutating `GameData.Builder` — Q7 and Q9

Align `com.kor.admiralty.io.GameData` and its builder with immutable reference
values without changing `com.kor.admiralty.io`'s locked 10-type public seam:

- **Renamed accessor (Q9)**: Rename `GameData.assignments()` to
  `GameData.assignmentTemplates()` (returning `Collection<AssignmentTemplate>`
  in case-insensitive name order).
- **Non-mutating `GameData.Builder.build()` (Q7)**:
  - Never mutate caller-supplied `Ship` instances.
  - Resolve each `Ship`'s `StarshipTrait` via
    `GameDataIngestion.resolveStarshipTrait(ship.getTrait(), traits)`.
  - When `resolved.equals(ship.getTrait())`, retain the exact supplied `Ship`
    reference (preserving identity for absent, unmatched, or already-resolved
    traits).
  - Only when a name-only `StarshipTrait` resolves to a different canonical
    `StarshipTrait` in `builder.traits(...)` does `build()` construct a new
    `Ship(...)` copy carrying the resolved trait.
- **Complete builder coverage and eager validation (Q9)**:
  - Add `public Builder assignmentTemplates(Collection<AssignmentTemplate> assignmentTemplates)`
    and `public Builder events(Collection<Event> events)`, passing both maps
    into `new GameData(...)` on `build()`.
  - Eagerly reject `null` collections and `null` elements across `ships(...)`,
    `assignmentTemplates(...)`, and `events(...)` (matching `traits(...)`).
  - Store `assignmentTemplates(...)` and `events(...)` under `Locale.ROOT`
    case-folded `name()` keys (`GameDataIngestion.normalizeKey(...)`) with
    last-wins semantics matching existing builder methods.
- **Clean Javadocs**: Remove stale comments describing `GameData` as holding
  mutable `Ship` objects.

## Domain docs and ADRs — Q1 and Q12

- `GLOSSARY.md`: Verified updated with **Assignment Template** under
  `### Assignments` and **Assignment Templates** listed in **GameData**'s
  definition, using canonical domain vocabulary throughout.
- ADRs 0001, 0002, and 0003 remain intact with no modifications. Keeping
  `Ship.getIconName()` byte-for-byte identical preserves ADR-0003
  `ShipArtworkArchive` compatibility without changing `ui.artwork`.
- No new ADR is created: freezing canonical reference models, collapsing a
  single-adapter interface, and relocating UI combo-box placeholders into
  `AssignmentPanel` are standard value-object deepening with no hard-to-reverse
  lock-in.
- Explicitly closes the Q3 follow-up debt from
  `docs/design/gamedata-seam-decisions.md`.

## Testing and architecture guardrails — Q5 and Q12

`ArchitectureTest` locks three invariants for the canonical reference-model
seam:

1. **Immutable `Ship` contract**: `com.kor.admiralty.beans.Ship` is a
   `public final class` (not an interface, does not implement `Cloneable`), has
   no `com.kor.admiralty.ui`, `javax.swing`, or `java.awt` imports, declares no
   `set*` methods, and does not declare `getDisplayName`, `nullShip`, or
   `withTrait`.
2. **Immutable `AssignmentTemplate` and `Event` records**:
   `com.kor.admiralty.beans.AssignmentTemplate` and
   `com.kor.admiralty.beans.Event` are `public final` records with no
   `com.kor.admiralty.ui`, `javax.swing`, or `java.awt` imports and no
   `ASSIGNMENT_NONE` or `EVENT_NONE` constants.
3. **Retired legacy types absent**: None of `ShipImpl`, `ShipComparator`, or
   `AdmAssignment` exist as files or type declarations anywhere under
   `src/com/kor/admiralty`.

Behavioral test additions and migrations:

- **New `ShipTest`**: constructor validation (`null` rejection, blank/trimmed
  `name`, negative stats rejected, `*.None` enums allowed for **Ship Filter**
  passthrough), full 10-field `equals`/`hashCode`, `compareTo` primary order
  `(tier, rarity, role, name)` plus deterministic tie-breakers consistent with
  `equals` (including `SpecialAbility` and `StarshipTrait` differences and
  `TreeSet`/`TreeMap` safety), `getIconName()` compatibility cases,
  `toString()`, and `hasTrait()`.
- **New `AssignmentTemplateTest`**: record invariants (`null` rejection,
  blank/trimmed `name`, `Rarity.None` rejected, negative stats/hours/minutes
  rejected), `duration()`, `toString()`, and structural equality.
- **New `EventTest`**: record invariants (`null` rejection, blank/trimmed
  `name`, signed stats/`critRate` allowed, `EventReward.None` allowed),
  `toString()`, and structural equality.
- **Expanded `GameDataTest`**: verifies `GameData.Builder.build()` does not
  mutate input `Ship` instances, preserves exact reference identity when a
  trait is unchanged, returns a new `Ship` copy with the resolved trait when
  resolved against `builder.traits(...)`, and covers `Builder.events(...)`,
  `Builder.assignmentTemplates(...)`, `GameData.assignmentTemplates()`, and
  eager `null`-element rejection on `ships(...)`, `events(...)`, and
  `assignmentTemplates(...)`.
- **Expanded `AssignmentPanelTest`**: covers `cbxAssignment` and `cbxEvent`
  placeholder item `0` (`"~~ Select Assignment ~~"`, `"~~ Select Event ~~"`),
  selecting a real `AssignmentTemplate` and `Event` built via
  `GameData.builder()`, and selecting back to the placeholder to emit all-zero
  requirements and Event modifiers.
- **Migrated existing tests**: replace `ShipImpl`, `AdmAssignment`,
  `getDisplayName()`, `gameData.assignments()`, and old `Event`/`AdmAssignment`
  getters across the test suite; drop the now-impossible setter-based
  null-field cases from `ShipFilterTest.nullArgumentsAndCanonicalFactsAreRejected()`
  while keeping all other null-argument and unclassified-enum passthrough
  assertions intact (Q5); construct `Ship` directly with `StarshipTrait` in
  `ShipFilterViewTest` and update `StarshipTraitTest` for immutable `Ship`
  construction.

Implementation verification requires a green `.\gradlew.bat clean build` on the
installed JDK 25.
