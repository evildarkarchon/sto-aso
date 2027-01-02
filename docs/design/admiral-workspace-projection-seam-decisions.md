# Admiral workspace projection seam — design decisions

Confirmed in the Round 2 architecture review on 2027-01-02 for Candidate 05 of
`docs/reviews/Architecture review for sto-aso 2.html` (*Deepen `ui.panels`
projection, collapse single-adapter actions, and replace `TextFileFilter`*,
tracked under spec `#85` and implementation tickets `#86`, `#87`, and `#88`).

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

The **Admiral** workspace in `com.kor.admiralty.ui.panels` carried redundant
projection churn, a directory-hiding file chooser filter, unsynchronized
**Assignment** count toggle buttons, unnecessary internal adapter boilerplate,
and incomplete projection invariants:

- Every **Admiral** property change — including each keystroke in the
  **Admiral** name field, faction selection, **Ship** priority change, or
  single-slot **Assignment** edit — triggered a full workspace projection that
  unconditionally called `setSelectedItem` on both header combo boxes (emitting
  spurious Swing `ActionEvent`s), re-sorted and republished all four **Ship
  Filter** views (Active, Maintenance, **One-Time Ship**, and **Starship
  Trait** lists), and re-projected all three **Assignment** editors.
  **Roster** mutations restricted to **One-Time Ships** re-sorted all reusable
  and **Starship Trait** lists, and single-slot **Assignment** edits
  re-projected unaffected sibling editors (including unslotted `clearSolutions()`
  resets across all three editors).
- `ShipRosterPanel`'s Export and Import file choosers relied on
  `com.kor.admiralty.ui.util.TextFileFilter`, a single-caller custom
  `FileFilter` whose `accept(File)` checked only for a `.txt` extension without
  accepting directories. Subdirectories were therefore hidden inside the file
  chooser, blocking folder navigation. `TextFileFilter` was also the sole
  remaining file in `com.kor.admiralty.ui.util` and carried an unused
  `CURRENT_FOLDER` constant with zero automated test coverage.
- `AssignmentSelectionPanel` hardcoded toggle button `1` as selected during
  construction, dropped references to the three 1 / 2 / 3 `JToggleButton`s,
  and never synchronized toggle state during workspace projection. Starting on
  an **Admiral** with 2 or 3 active **Assignments** or changing
  `assignmentCount` programmatically left the selected toggle out of sync with
  the visible **Assignment** editors.
- Nine user-intent operations across the three interactive child panels bounced
  through three single-implementation nested `Actions` interfaces
  (`ShipRosterPanel.Actions`, `OneTimeShipPanel.Actions`, and
  `AssignmentSelectionPanel.Actions`), forcing `AdmiralPanel` to maintain three
  anonymous-class factory methods that repeated the same event-thread and
  lifecycle-gate checks nine times. `AssignmentSelectionPanel` also retained a
  dead `rosterView` field written on every render and never read in production,
  while `AdmiralWorkspaceView` validated neither active **Assignment** count
  bounds nor fixed slot list length at construction.

## Slice-guarded workspace projection and invariants

Keep `AdmiralPanel` as the sole model subscriber and publisher of one
internally coherent immutable `AdmiralWorkspaceView` across all four child
panels, while tightening projection invariants and moving fine-grained slice
guards into the workspace root and each child panel:

- **`AdmiralWorkspaceView` construction invariants**:
  Package-private record
  `AdmiralWorkspaceView(String name, PlayerFaction faction, boolean prioritizeActive, int assignmentCount, List<Assignment> assignments, RosterView roster)`
  validates non-null `name`, `faction`, `assignments` (and elements via
  `List.copyOf`), and `roster` (`NullPointerException`), and enforces
  `1 <= assignmentCount <= Globals.MAX_ASSIGNMENTS` and
  `assignments.size() == Globals.MAX_ASSIGNMENTS` (`IllegalArgumentException`)
  in its compact constructor. Because `List.copyOf` returns an already
  unmodifiable `List.copyOf` instance unchanged, `Admiral.getAssignments()`
  preserves reference identity (`==`) across non-**Assignment** projections.
- **`AdmiralPanel` root header guards**:
  Inside `projectWorkspace(AdmiralWorkspaceView)` while `projecting` is
  `true`, `cbxFaction` and `cbxShipPriority` check `!Objects.equals(...)`
  against their current selected item (matching `txtName`) before calling
  `setSelectedItem`, suppressing spurious Swing `ActionEvent`s on unchanged
  header controls.
- **Child-owned **Roster** slice guards (`ShipRosterPanel`, `OneTimeShipPanel`,
  `StarshipTraitsPanel`)**:
  - `ShipRosterPanel.render(AdmiralWorkspaceView)` refreshes lightweight
    `admiralName` and `faction` first, then returns in O(1) when
    `view.roster() == rosterView`. Thus renaming an **Admiral** or changing
    faction updates Export/Import suggested `.txt` filenames and Add Active
    **Ships** dialog faction defaults with zero **Ship Filter** re-sorts or
    `ListDataEvent`s. When `RosterView` changes, `rosterView` updates to the
    new snapshot and `activeCards` and `maintenanceCards` are compared
    independently against the prior `RosterView` (treating the initial `null`
    prior view as changed so empty **Rosters** still format `(0 ships)` HTML
    labels). `activeView` / `lblActive` and `maintenanceView` / `lblMaintenance`
    re-project only when their respective card list changed.
  - `OneTimeShipPanel.render(AdmiralWorkspaceView)` refreshes lightweight
    `faction` first, returns in O(1) when `view.roster() == rosterView`, and on
    **Roster** changes re-presents `oneTimeView` and updates `lblOnetimeShips`
    only when `oneTimeCards` changed (or the initial prior view is `null`).
  - `StarshipTraitsPanel.render(AdmiralWorkspaceView)` returns in O(1) when
    `view.roster() == rosterView`, and on **Roster** changes re-presents
    `traitsView` only when `reusableCards` changed (or the initial prior view
    is `null`), leaving **Starship Trait** (`hasTrait()`) filtering owned solely
    by `ShipFilterView`.
  - **Exactness of `List.equals` on `RosterCard` snapshots**: `RosterCard` is a
    `final` identity-equality type and `Roster` preserves identical
    `RosterCard` instances for unchanged cards while allocating new instances on
    Active/Maintenance state moves. `List.equals` therefore detects exact card
    additions, removals, and state transitions without scanning or rebuilding
    unchanged **Ship Filter** views.
- **`AssignmentSelectionPanel` slice guards, toggle synchronization, and
  cleanup**:
  - Deletes the dead `rosterView` field.
  - Pre-allocates the three per-slot `Consumer<Assignment>` callbacks wired to
    `AdmiralWorkspaceActions.updateAssignment` once during construction instead
    of allocating new lambdas per render.
  - Tracks previously projected `assignments` (`List.of()` initially) and
    `projectedAssignmentCount` (`-1` initially). During
    `render(AdmiralWorkspaceView)`, skips **Assignment** editor projection in
    O(1) when all editors are already bound (`allEditorsBound()`) and
    `view.assignments() == assignments`; otherwise updates `assignments` and
    calls `pnlAssignments[i].setAssignment(...)` only for slots that are
    unbound, have no prior projection, or differ by
    `!nextAssignment.equals(previousAssignments.get(i))`.
  - Short-circuits `clearSolutions()` when `solutions.isEmpty() && solutionIndex == -1`
    so unslotted single-slot **Assignment** edits and partial active Clears do
    not blast redundant `setAssignmentSolution(null)` resets across unchanged
    sibling editors, while preserving full **Solution** invalidation whenever a
    **Solution** is displayed.
  - Retains the three 1 / 2 / 3 `JToggleButton`s created during initialization.
    Only when `view.assignmentCount() != projectedAssignmentCount`, updates
    `projectedAssignmentCount`, updates `setVisible(i < count)` and
    `setEnabled(i < count)` across all three `AssignmentPanel` editors, and
    selects the matching toggle via `buttonGroup.setSelected(toggle.getModel(), true)`
    when `!toggle.isSelected()`. Updating `ToggleButtonModel` through
    `ButtonGroup.setSelected` synchronizes startup and programmatic count
    changes silently without firing `ActionEvent` or duplicate
    `PROP_ASSIGNMENTCOUNT` updates.
  - During `dispose()`, clears **Solutions**, unbinds all three
    `AssignmentPanel` editors (`setAssignment(null, null)`), and resets
    `assignments = List.of()` and `projectedAssignmentCount = -1`.

## Consolidated user-intent seam (`AdmiralWorkspaceActions`)

Replace `ShipRosterPanel.Actions`, `OneTimeShipPanel.Actions`,
`AssignmentSelectionPanel.Actions`, and `AdmiralPanel`'s three
`create*Actions()` factory methods with one package-private `final` concrete
class in `com.kor.admiralty.ui.panels`:

```java
final class AdmiralWorkspaceActions {
    AdmiralWorkspaceActions(Admiral admiral, BooleanSupplier acceptsUserIntent);

    void moveReusableCards(List<RosterCard> cards, RosterState destination);
    void addReusableShips(List<Ship> ships, RosterState destination);
    void removeReusableCards(List<RosterCard> cards);
    void adjustOneTimeShipQuantities(List<Ship> ships, int adjustmentPerOccurrence);
    void updateAssignment(int assignmentIndex, Assignment intendedAssignment);
    void setAssignmentCount(int assignmentCount);
    List<CompositeSolution> solveAssignments();
    void clearAssignments();
    DeploymentOutcome deploySolution(CompositeSolution solution);
}
```

- **Closed concrete seam**: Constructed once by `AdmiralPanel` with
  `(this.admiral, this::acceptsUserIntent)` (validating non-null dependencies)
  and shared with `ShipRosterPanel`, `OneTimeShipPanel`, and
  `AssignmentSelectionPanel`. Child panels never hold an `Admiral` reference
  and declare no nested `Actions` interfaces.
- **Standardized child-panel constructor parameter order**: All three
  interactive child panels accept `AdmiralWorkspaceDialogs` as their
  penultimate parameter and `AdmiralWorkspaceActions` as their final parameter.
- **Centralized event-thread and lifecycle gating**: Every operation enforces
  `Swing.requireEventDispatchThread("handle Admiral workspace interaction")`
  directly inside `AdmiralWorkspaceActions` before evaluating
  `acceptsUserIntent` (`!disposed && !projecting`). Preserves exact runtime
  semantics:
  - The seven `void` intents route through one private helper and silently
    no-op when user intent is rejected.
  - `solveAssignments()` returns `List.of()` when user intent is rejected.
  - `deploySolution(CompositeSolution)` throws
    `IllegalStateException("Cannot deploy from a disposed Admiral workspace")`
    when user intent is rejected, and otherwise delegates to
    `admiral.deploySolution(solution)`.
- **Unchanged external boundary**: `AdmiralPanel` remains the sole public type
  in `com.kor.admiralty.ui.panels` (`public final`, four-argument public
  constructor, five-argument package-private constructor accepting
  `AdmiralWorkspaceDialogs`, and `dispose()` as sole declared public method).

## `TextFileFilter` replacement and `com.kor.admiralty.ui.util` retirement

- Replace `TextFileFilter.SINGLETON` in `ShipRosterPanel.createRosterFileChooser`
  with a shared `private static final FileFilter` backed by
  `new FileNameExtensionFilter("Text files", "txt")`.
- JDK's `FileNameExtensionFilter` accepts directories (restoring folder
  navigation in Export and Import choosers) and matches `.txt` files
  case-insensitively (`.txt`, `.TXT`) while filtering non-text files (`.xml`,
  `.csv`, extensionless files). Swing's default
  `isAcceptAllFileFilterUsed() == true` remains intact so `"All Files"` stays
  selectable.
- Delete `src/com/kor/admiralty/ui/util/TextFileFilter.java` and remove the
  now-empty `src/com/kor/admiralty/ui/util/` package directory.

## Relationship to prior design decisions, domain docs, and ADRs

- **Supersedes the temporary `TextFileFilter` retention note in
  `docs/design/assignment-editor-seam-decisions.md`**: During the Round 2
  `AssignmentPanel` / `ComboBoxAutoCompletion` pass (Issues `#81`–`#83`), that
  document noted that `com.kor.admiralty.ui.util.TextFileFilter` temporarily
  remained in `ui.util` for **Roster** file import/export (under *Round 2
  deepening* and *Test surface*). Replacing `TextFileFilter` with
  `FileNameExtensionFilter("Text files", "txt")` and deleting
  `com.kor.admiralty.ui.util` permanently supersedes that temporary retention
  note.
- **Supersedes child `Actions` interface references in
  `docs/design/admirals-persistence-seam-decisions.md`**: `ShipRosterPanel`'s
  three **Roster**-mutation actions previously named on
  `ShipRosterPanel.Actions` are now owned by `AdmiralWorkspaceActions`.
- **Extends `docs/design/admiral-workspace-dialogs-seam-decisions.md`**: Keeps
  `AdmiralPanel`'s public API and `AdmiralWorkspaceDialogs`'s six-method seam
  unchanged while deepening internal workspace projection and collapsing child
  intent adapters.
- **`GLOSSARY.md` and ADRs 0001–0003**: Remain unchanged. This work preserves
  ADRs 0001 (data directory beside executable), 0002 (Gradle Kotlin DSL build),
  and 0003 (stable live `ImageIcon` handles for **Ship Artwork**) with no
  conflicts, and introduces no new domain concept or hard-to-reverse
  architectural lock-in requiring an ADR.

## Scope boundaries

Deliberately out of scope for `#85`:

- Changing `AdmiralPanel`'s public API or `AdmiralWorkspaceDialogs`'s
  six-method seam.
- Changing `AssignmentPanel`'s locked four-operation public interface or
  `ComboBoxAutoCompletion`.
- Changing **Solution** invalidation rules (for example, displayed **Solutions**
  remain visible across **Roster**, header, and `assignmentCount` updates so
  stale-**Solution** deployment rejection stays intact).
- Modifying `ShipFilter`, `ShipFilterView`, `Roster`, `Admiral`, XML
  persistence, or `RosterTextTransfer`.
- Addressing other Round 2 architecture review candidates (`ShipUsagePanel`,
  `ShipDetailsPanel`, `DataValidator`).
- Modifying `GLOSSARY.md` or creating/reopening ADRs.

## Testing and architecture guardrails

`ArchitectureTest` permanently enforces the settled boundaries:

1. **Permanent `com.kor.admiralty.ui.util` retirement**
   (`comboBoxAutoCompletionIsInternalizedAndUiUtilPackageIsRetired`): verifies
   `ui/util/TextFileFilter.java` and `ui/util` directory absence, zero
   `TextFileFilter` files, declarations, or references across production
   sources, and zero `com.kor.admiralty.ui.util` imports across all production
   sources (alongside existing `AutoCompletion` retirement and
   `ComboBoxAutoCompletion` lock).
2. **Closed `ui.panels` seam and `AdmiralWorkspaceActions` lock**
   (`uiPanelsExposesOnlyAdmiralPanelAndRetiresOrphanedUiTypes`): verifies
   `AdmiralPanel` remains the sole public type in `com.kor.admiralty.ui.panels`,
   `AdmiralWorkspaceActions` is a package-private `final` concrete class with
   zero `public` or `protected` constructors, methods, fields, or nested types,
   interactive child panels declare no nested `Actions` type and accept
   `(..., AdmiralWorkspaceDialogs, AdmiralWorkspaceActions)`, and existing
   child-panel and retired-UI guards hold.

Behavioral coverage in `AdmiralPanelTest` exercises the production
`AdmiralPanel` root on the Swing event thread without production test hooks:

- Header edits (name, faction, **Ship** priority) emit zero `ListDataEvent`s
  across all four **Ship Filter** lists and zero spurious header combo
  `ActionEvent`s, leave unslotted **Assignment** slots and displayed
  **Solutions** untouched, and still feed fresh name/faction values to
  Export/Import and Add **Ship** dialogs.
- Initial empty-**Roster** projection formats all zero-count HTML headers, and
  subsequent **Roster** mutations isolate re-projection strictly to affected
  **Ship Filter** slices (**One-Time**, Active, Maintenance, and **Starship
  Traits**) with exact post-commit `RosterCard` identities.
- Single-slot **Assignment** edits and partial active Clears re-project only
  changed slots while leaving sibling editors and all four **Ship Filter**
  lists untouched; `AssignmentSelectionPanel` declares no `rosterView` field.
- 1 / 2 / 3 **Assignment** count toggle buttons synchronize at startup (for
  counts 2 and 3) and on programmatic `setAssignmentCount(...)` transitions
  without emitting duplicate `PROP_ASSIGNMENTCOUNT` events, toggle
  `ActionEvent`s, **Ship Filter** events, or **Assignment** editor
  re-projections.
- Export/Import file choosers configure `FileNameExtensionFilter("Text files",
  "txt")` with `"All Files"` enabled, accepting real subdirectories and
  case-insensitive `.txt` files while rejecting non-text files.
- Direct package-private defensive checks cover `AdmiralWorkspaceActions`
  (null dependencies, rejected lifecycle gate across all nine operations, and
  off-EDT enforcement) and `AdmiralWorkspaceView` (null inputs, out-of-bounds
  `assignmentCount`, wrong slot list length, and defensive copying).

Completion requires a green `.\gradlew.bat clean build` on the installed JDK 25
and live non-headless Swing verification of Export/Import folder navigation and
1 / 2 / 3 toggle synchronization.
