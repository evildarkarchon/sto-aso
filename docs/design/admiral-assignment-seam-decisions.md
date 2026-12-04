# Admiral Assignment seam — design decisions

Confirmed in the architecture review and grilling session on 2026-12-04 for
Candidate 02 of `docs/reviews/Architecture review for sto-aso 1.html`.

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

`Admiral` previously exposed mutable `Assignment` JavaBeans wired through a
per-slot `PropertyChangeListener` bridge (`planningAssignmentListener`), while
`AssignmentView` duplicated the immutable field projection and target
critical-rate calculation for the UI seam. As a result:

- A single Assignment edit in `AdmiralPanel` called `assignment.apply(view)`,
  firing up to 9 sequential field setters, 9 `planningRevision` bumps, and 9
  synchronous workspace re-projections (exposing transient mixed states).
- Clearing active Assignments looped over `0 .. assignmentCount - 1` calling
  `assignment.clear()`, firing up to 27 `PROP_ASSIGNMENTS` events and 27 full
  workspace re-projections.
- `Admiral.setAssignments(List<Assignment>)` had zero production or test
  callers and allowed arbitrary list sizes that could break fixed-slot UI
  rendering and solving.
- Critical-rate math was duplicated in `Assignment.getTargetCritRate()` and
  `AssignmentView.critRate()`.

## Converged immutable value — Q1 and Q6

`Assignment` becomes the sole immutable `public record`:

```java
public record Assignment(
        int requiredEng,
        int requiredTac,
        int requiredSci,
        int eventEng,
        int eventTac,
        int eventSci,
        int eventCritRate,
        int targetCritChance,
        int duration)
```

- Retire and delete `AssignmentView` completely. Unlike `Roster` (an internal
  mutable state machine with card identities behind `RosterView`), an Assignment
  is pure value data and needs only one canonical domain type.
- Provide `Assignment.empty()` returning a cached all-zero instance.
- Provide one authoritative implementation of derived values: `eng()`, `tac()`,
  `sci()`, and `critRate()` (retiring the redundant `getTargetCritRate()` alias
  and all legacy mutable `get*`/`set*`/`PROP_*` members and
  `PropertyChangeSupport`).
- Provide the complete immutable wither set: `withRequirements`, `withEvent`,
  `withRequiredEng`, `withRequiredTac`, `withRequiredSci`, `withEventEng`,
  `withEventTac`, `withEventSci`, `withEventCritRate`, `withTargetCritChance`,
  and `withDuration`.
- Keep `Assignment`'s numeric `int` fields permissive (`data/events.csv`
  contains legitimate negative Event modifiers, and numeric range validation
  remains outside this change).

## Atomic Admiral ownership and slot invariants — Q2, Q3, and Q4

`Admiral` owns a fixed `Globals.MAX_ASSIGNMENTS` (3) immutable `Assignment` slot
list initialized to `Assignment.empty()`, with caller-thread confinement
matching the `Roster` seam:

- `getAssignments()` returns an unmodifiable list of all 3 immutable
  `Assignment` slots.
- `getAssignment(int index)` validates `0 <= index < Globals.MAX_ASSIGNMENTS`
  (throwing `IndexOutOfBoundsException` out of range instead of returning
  `null`) and returns that slot's immutable `Assignment`.
- `setAssignment(int index, Assignment assignment)` validates the slot index
  (`IndexOutOfBoundsException`) and non-null `assignment`
  (`NullPointerException`) before mutating. If the slot already holds an equal
  `Assignment`, it is a silent no-op (no revision bump, no event). Otherwise it
  prevalidates `Math.incrementExact(planningRevision)`, commits the new
  immutable list and incremented revision, and fires `PROP_ASSIGNMENTS` once
  with immutable `(oldAssignments, newAssignments)` lists.
- `clearActiveAssignments()` replaces slots `0 .. assignmentCount - 1` with
  `Assignment.empty()` in one atomic commit while leaving inactive slots
  untouched (preserving existing user-visible behavior). If every active slot is
  already empty, it is a silent no-op (no revision bump, no event;
  `ClearAssignmentsAction` still clears local displayed Solutions). Otherwise it
  prevalidates revision overflow, commits once, and fires `PROP_ASSIGNMENTS`
  once with immutable `(oldAssignments, newAssignments)` lists.
- `setAssignmentCount(int numAssignments)` validates
  `1 <= numAssignments <= Globals.MAX_ASSIGNMENTS` (throwing
  `IllegalArgumentException` outside that range), prevalidates revision overflow
  on change, and fires `PROP_ASSIGNMENTCOUNT`.
- Retire `Admiral.setAssignments(List<Assignment>)` and the internal
  `planningAssignmentListener` bridge completely.
- Keep `PROP_ASSIGNMENTS` on `Admiral`'s existing `PropertyChangeListener` seam
  rather than adding a separate `AssignmentChangeListener`.

## Solver and UI seams — Q5 and Q6

- `Solver.solve(List<Assignment>, List<RosterCard>, int, long)` reads immutable
  `Assignment` record accessors and derived `eng()`/`tac()`/`sci()`/`critRate()`
  directly, and rejects `null` elements inside `assignments` with
  `NullPointerException` (matching its existing `rosterCards` validation).
- `AdmiralPanel` passes `admiral.getAssignments()` directly into
  `AdmiralWorkspaceView` without projection mapping, routes editor edits to
  `admiral.setAssignment(assignmentIndex, intendedAssignment)`, and routes Clear
  to `admiral.clearActiveAssignments()`.
- `AssignmentPanel` renames `setAssignmentView` / `hasAssignmentView` to
  `setAssignment(Assignment, Consumer<Assignment>)` and `hasAssignment()` while
  preserving its synchronous EDT, reversible unbind, and disposal contracts in
  `docs/design/assignment-editor-seam-decisions.md`.

## Architecture guardrails and verification — Q7 and Q8

`ArchitectureTest` enforces:

1. `Assignment` is a `final` `record` with no UI, Swing, or AWT imports, and
   `AssignmentView` is absent from production sources.
2. `Admiral` does not declare `setAssignments(List)` or hold a
   `PropertyChangeListener` field bridging mutable Assignments.
3. `AssignmentPanel` remains `final`, does not implement
   `PropertyChangeListener`, and exposes only its one public constructor and
   three declared public methods (`hasAssignment`, `setAssignment`,
   `setAssignmentSolution`).

No new ADR is created because this is an in-process value-object convergence
with no persistence or external format lock-in and follows the established
immutable-snapshot pattern without surprising trade-offs.

Focused behavioral tests cover atomic updates, active-only atomic clears,
single `PROP_ASSIGNMENTS` delivery with immutable old/new snapshots, no-op
suppression, overflow atomicity, slot/count bounds validation, `Solver`
null-element rejection, and `AdmiralPanel` synchronous multi-field and clear
flows, verified with `.\gradlew.bat clean build`.
