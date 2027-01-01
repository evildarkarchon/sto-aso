# Deployment outcome and Solution seam — design decisions

Confirmed in the Round 2 architecture review on 2027-01-01 for Candidate 02 of
`docs/reviews/Architecture review for sto-aso 2.html` (*Seal `DeploymentOutcome`
variants and close `CompositeSolution` invariants*, tracked under spec `#73` and
implementation tickets `#74` and `#75`).

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Deployment outcomes, composite **Solutions**, and **Admiral** identity setters
previously exposed wide, shallow, sentinel-laden seams that pushed defensive
validation onto callers and tests:

- `DeploymentOutcome` was an unsealed marker interface, forcing
  `DeploymentMessageFormatter` to check `instanceof Deployment`, downcast
  unconditionally to `DeploymentRejection`, switch on
  `DeploymentRejectionReason`, and carry a dead `default` throw.
- `DeploymentRejection` packed four conflict shapes into one class with seven
  getters returning `null`, `-1`, or `-1L` sentinels whenever a field was
  irrelevant to that conflict, while presentation tests relied on a
  package-bridging `DeploymentOutcomeTestFixture` to construct rejections.
- `Deployment` did not reject an empty deployed-card list on construction even
  though every committed deployment moves or consumes at least one **Roster**
  card.
- `CompositeSolution` exposed a `public` constructor permitting zero or more
  than three child **Solutions** and incomplete child card slots, while
  `AssignmentSolution` did not enforce slot array length, non-empty contiguous
  prefix occupancy, or non-negative planning revisions upfront. As a result,
  `AssignmentSolution`, `CompositeSolution`, `Admiral.deploySolution`, and
  `AssignmentSelectionPanel` carried redundant late validation
  (`hasCompleteRosterCardSelection()` and empty-card guards), and tests had to
  construct malformed **Solution** fixtures to verify deployment rejected them.
- `Admiral.setName` and `Admiral.setFaction` accepted `null`, contradicting
  `Admiral.restore` and `AdmiralWorkspaceView` and allowing live **Admiral**
  identity to be corrupted before Swing projection threw `NullPointerException`.

## Two-level sealed `DeploymentOutcome` and typed rejection records

Seal `DeploymentOutcome` and `DeploymentRejection` in `com.kor.admiralty.beans`
into a two-level hierarchy, retiring `DeploymentRejectionReason` and
`DeploymentOutcomeTestFixture`:

```java
public sealed interface DeploymentOutcome permits Deployment, DeploymentRejection {
}

public sealed interface DeploymentRejection extends DeploymentOutcome
        permits DeploymentRejection.StaleSolution,
                DeploymentRejection.UnavailableCard,
                DeploymentRejection.DuplicateCard,
                DeploymentRejection.InsufficientOneTimeQuantity {

    public record StaleSolution(long solutionPlanningRevision, long currentPlanningRevision)
            implements DeploymentRejection { ... }

    public record UnavailableCard(RosterCard card)
            implements DeploymentRejection { ... }

    public record DuplicateCard(RosterCard card)
            implements DeploymentRejection { ... }

    public record InsufficientOneTimeQuantity(Ship ship, int requestedQuantity, int availableQuantity)
            implements DeploymentRejection { ... }
}
```

- **Intermediate sealed `DeploymentRejection` seam**: Keeping
  `DeploymentRejection` as a sealed supertype of all four rejection records
  preserves coarse success-versus-rejection checks and keeps `Roster`'s internal
  `DeploymentPlan` typed specifically to rejections, while Java 25
  pattern-matching `switch (outcome)` flattens exhaustively across `Deployment`
  and all four rejection records with zero downcasts and no `default` branch.
- **No enum tag or sentinel getters**: Delete `DeploymentRejectionReason` and
  all seven legacy sentinel getters and package-private static factories on
  `DeploymentRejection`. `Admiral`, `Roster`, and tests construct the nested
  `public record` variants directly, eliminating `DeploymentOutcomeTestFixture`.
- **Compact-constructor invariants**:
  - `StaleSolution(long solutionPlanningRevision, long currentPlanningRevision)`
    enforces `solutionPlanningRevision >= 0`, `currentPlanningRevision >= 0`,
    and `solutionPlanningRevision != currentPlanningRevision`
    (`IllegalArgumentException`). Any unequal non-negative pair is permitted to
    match `Admiral.deploySolution`'s inequality check.
  - `UnavailableCard(RosterCard card)` and `DuplicateCard(RosterCard card)`
    enforce `Objects.requireNonNull(card, "card")` and expose only `card()` (no
    redundant `ship()` forwarding method; callers read `card.getShip()`).
  - `InsufficientOneTimeQuantity(Ship ship, int requestedQuantity, int availableQuantity)`
    enforces `Objects.requireNonNull(ship, "ship")`, `availableQuantity >= 0`,
    and `requestedQuantity > availableQuantity` (`IllegalArgumentException`).
- **Preserved `Deployment` seam with non-empty card invariant**: `Deployment`
  remains a `public final class` implementing `DeploymentOutcome` with a
  package-private constructor and all existing read getters (`getCards`,
  `getReusableCards`, `getOneTimeCards`, `getRosterChange`) unchanged so
  external callers cannot fabricate committed deployments. Its constructor
  additionally rejects an empty `cards` list with `IllegalArgumentException`.

## Closed `AssignmentSolution` and `CompositeSolution` invariants

Make malformed **Solutions** unrepresentable upfront inside
`com.kor.admiralty.beans` without changing existing read getter signatures:

- **`AssignmentSolution`**: Remains a `public final class` with a
  package-private constructor and existing read getters unchanged. Its
  constructor clones `rosterCards` before validating (TOCTOU protection) and
  enforces upfront:
  - `rosterCards` non-null (`NullPointerException`),
  - `planningRevision >= 0` (`IllegalArgumentException`),
  - `rosterCards.length == 3` (`IllegalArgumentException`), and
  - selected cards occupy a non-empty contiguous prefix starting at slot `0`
    (`rosterCards[0] != null` and no non-null slot after a `null` slot,
    throwing `IllegalArgumentException`).
  - Non-finite scores (`NaN`, `Infinity`) and signed statistics remain permitted
    because `Solver` legitimately produces non-finite scores for
    zero-requirement **Assignments** and **Events** can carry negative
    modifiers.
- **`CompositeSolution`**: Remains a `public final class` with its existing read
  getters (`getScore`, `getSolutions`, `getSolution`, `getRosterCards`,
  `getPlanningRevision`, `size`, `toString`) unchanged, and narrows its
  constructor from `public` to package-private. Its constructor clones
  `solutions` before validating and enforces upfront:
  - `solutions` non-null (`NullPointerException`),
  - `1 <= solutions.length <= Globals.MAX_ASSIGNMENTS`
    (`IllegalArgumentException`),
  - every child element non-null (`NullPointerException`), and
  - every child sharing the same `planningRevision`
    (`IllegalArgumentException`).
- **Duplicate-card detection stays in `Roster.prepareDeployment`**: Neither
  `AssignmentSolution` nor `CompositeSolution` rejects repeated `RosterCardId`
  values at construction time, keeping `DeploymentRejection.DuplicateCard` a
  live typed deployment conflict reachable through `Admiral.deploySolution`.
- **Deleted late validation**: Delete `hasCompleteRosterCardSelection()` from
  both `AssignmentSolution` and `CompositeSolution`, remove the obsolete
  `hasCompleteRosterCardSelection()` and empty-selected-cards checks from
  `Admiral.deploySolution` (retaining non-null `solution`, foreign-identity
  rejection via `roster.requireOwnedCardIdentities`, stale-revision detection,
  usage/revision overflow prevalidation, and atomic commit/notification), and
  remove the now-unreachable `solution.getRosterCards().isEmpty()` guard from
  `AssignmentSelectionPanel`'s deploy action while preserving its
  `solutionIndex < 0` (`"No ships to assign."`) dialog path.

## `Admiral` identity setter guards

Align `Admiral.setName` and `Admiral.setFaction` with `Admiral.restore` and
`AdmiralWorkspaceView`:

- Both setters validate `Objects.requireNonNull` before mutating state or firing
  property changes (`NullPointerException`).
- Both return early as silent no-ops when the incoming value equals the current
  value (no field write, no `PropertyChangeEvent`, no `planningRevision`
  change).
- `Admiral.setName("")` remains accepted and fires `PROP_NAME` so live Swing
  text-field editing can clear the field completely while typing a replacement
  name.
- Neither setter advances `planningRevision`, preserving deployability of
  previously calculated **Solutions**.

## Exhaustive presentation formatting

`DeploymentMessageFormatter.format(DeploymentOutcome)` validates non-null
`outcome` and uses one flat exhaustive Java 25 pattern-matching `switch` with
record deconstruction over `Deployment`, `DeploymentRejection.StaleSolution`,
`DeploymentRejection.UnavailableCard`, `DeploymentRejection.DuplicateCard`, and
`DeploymentRejection.InsufficientOneTimeQuantity`, eliminating the unchecked
downcast and dead `default` throw while preserving byte-for-byte identical HTML
(including historical `</br>` list markup) and plain-text messages.

## Scope boundaries, domain docs, and ADRs

- **Out of scope**: Changing existing read getter names or return types on
  `CompositeSolution`, `AssignmentSolution`, or `Deployment`; adding `ship()`
  forwarders to `UnavailableCard` or `DuplicateCard`; rejecting duplicate
  `RosterCardId` values in **Solution** constructors; changing deployment
  confirmation or rejection wording; rejecting empty or blank **Admiral** names;
  modifying `Solver` scoring or `AdmiralsStore` XML persistence; or other Round
  2 architecture review candidates.
- **`GLOSSARY.md` and ADRs 0001–0003**: Remain unchanged. This work preserves
  ADRs 0001 (data directory beside executable), 0002 (Gradle Kotlin DSL build),
  and 0003 (stable live `ImageIcon` handles for **Ship Artwork**) with no
  conflicts, and no new ADR is needed for an in-process domain-seam tightening
  with no external format lock-in.

## Testing and architecture guardrails

`ArchitectureTest` permanently locks two seams:

1. **Sealed deployment outcome seam**: `DeploymentOutcome` is a `public sealed
   interface` permitting exactly `Deployment` and `DeploymentRejection`;
   `DeploymentRejection` is a `public sealed interface` extending
   `DeploymentOutcome` permitting exactly `StaleSolution`, `UnavailableCard`,
   `DuplicateCard`, and `InsufficientOneTimeQuantity`; all four rejection
   variants are `public final` records; `DeploymentRejection` declares no legacy
   sentinel getters or static factories; `UnavailableCard` and `DuplicateCard`
   declare no `ship()` forwarder; `Deployment` is `public final` with no public
   or protected constructors; `DeploymentRejectionReason` is absent as a file
   and declaration across production sources; and none of `DeploymentOutcome`,
   `DeploymentRejection`, or `Deployment` import `com.kor.admiralty.ui`,
   `javax.swing`, or `java.awt`.
2. **Closed Solution seam**: `AssignmentSolution` and `CompositeSolution` are
   `public final` classes with no public or protected constructors, neither
   declares `hasCompleteRosterCardSelection`, and neither imports
   `com.kor.admiralty.ui`, `javax.swing`, or `java.awt`.

Behavioral test suites covering the full `#73` contract:

- `DeploymentOutcomeTest`: direct compact-constructor invariants and value
  semantics for all four `DeploymentRejection` records and `Deployment`
  non-empty defensive-copy invariants.
- `SolutionTest`: construction-time invariants, defensive array cloning,
  non-finite score support, duplicate-card allowance, and read-getter contracts
  for `AssignmentSolution` and `CompositeSolution`.
- `AdmiralDeploymentTest`: end-to-end `Admiral.solveAssignments()` and
  `Admiral.deploySolution(...)` coverage for reusable, **One-Time Ship**, and
  mixed deployments, all four typed `DeploymentRejection` variants (including
  single-Assignment and cross-Assignment `DuplicateCard`), null and
  foreign-identity rejection, usage overflow atomicity, and mixed-revision
  composite rejection with valid non-empty child cards.
- `AdmiralIdentityTest`: `Admiral.setName` and `Admiral.setFaction` null
  rejection without mutation or listener delivery, equal-value silent no-op
  suppression, empty-string name updates, and `planningRevision` preservation.
- `DeploymentMessageFormatterTest` and `AdmiralPanelTest`: exact HTML/plain-text
  formatting directly against the sealed `DeploymentRejection` records (without
  `DeploymentOutcomeTestFixture`), live Swing identity editing, Deploy without a
  selected Solution (`"No ships to assign."`), and deployment dialog flows.

Full verification requires a green `.\gradlew.bat clean build` on the installed
JDK 25.
