# Admiral workspace dialogs seam — design decisions

Confirmed in the architecture review and grilling session on 2026-12-04 for
Candidate 09 of `docs/reviews/Architecture review for sto-aso 1.html`
(*Consolidate `AdmiralPanel` workspace modal adapters and retire orphaned UI
helpers*). This document captures the settled design contract for collapsing
`AdmiralPanel`'s three workspace modal adapters into one package-private seam,
tightening `com.kor.admiralty.ui.panels` encapsulation, and retiring orphaned
UI helpers.

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

`AdmiralPanel` and its child panels carried three shallow, single-caller modal
adapters, overly wide package visibility, and dead UI scaffolding:

- Modal interactions were split across `ShipRosterPanel.RosterFileDialog`,
  `AssignmentSelectionPanel.MessageDialog`, and `RosterSelectionDialog`,
  forcing `AdmiralPanel` to carry four constructors (plus multiple constructors
  on child panels) and re-pass `ShipArtwork` into selection calls even though
  a workspace already owns a single `ShipArtwork` instance.
- `AdmiralPanel` exposed `PropertyChangeListener` and `RosterChangeListener`
  on its public class signature, retained `protected` Swing fields, and shared
  package `com.kor.admiralty.ui.panels` with four `public` non-final child
  panels (`ShipRosterPanel`, `OneTimeShipPanel`, `AssignmentSelectionPanel`,
  `StarshipTraitsPanel`) that have no callers outside the package.
- `AdmiralPanel` and `AssignmentSelectionPanel` still contained legacy
  WindowBuilder `Beans.isDesignTime()` branches, and `AdmiralPanel`'s header
  `GridBagLayout` had copy-paste constraint typos on `lblShipPriority` and
  `cbxShipPriority` (mutating `gbc_lblFaction`/`gbc_cbxFaction` instead of
  their own constraints) alongside undersized column arrays.
- Single-caller helpers `ui.RosterCardSelections` and `ui.DeploymentMessageFormatter`
  lived one package above their callers in `ui.panels`, while three UI classes
  (`AdmAssignmentRenderer`, `EnumCellRenderer`, and `CustomFocusTraversalPolicy`)
  had zero production callers.

## Consolidated workspace modal seam (`AdmiralWorkspaceDialogs`)

Replace `ShipRosterPanel.RosterFileDialog`,
`AssignmentSelectionPanel.MessageDialog`, and `RosterSelectionDialog` with one
package-private interface in `com.kor.admiralty.ui.panels`:

```java
interface AdmiralWorkspaceDialogs {
    File chooseFile(Window owner, JFileChooser chooser, String approveLabel);
    void showRosterFileOutcome(Window owner, RosterFileOutcome outcome);
    void showMessage(Window owner, Object message);
    List<Ship> chooseReusableShips(Window owner, PlayerFaction faction, Collection<Ship> candidates);
    List<Ship> chooseOneTimeShips(Window owner, PlayerFaction faction, Collection<Ship> candidates);
    List<RosterCard> chooseRosterCards(Window owner, List<RosterCard> candidates, String title);

    static AdmiralWorkspaceDialogs swing(ShipArtwork shipArtwork) { ... }

    record RosterFileOutcome(Type type, String message, String title) { ... }
}
```

- **Minimal abstract surface**: `AdmiralWorkspaceDialogs` declares exactly
  these six abstract methods (no default methods) and nests the package-private
  `RosterFileOutcome` record (moved verbatim from `ShipRosterPanel`, retaining
  its null checks, `Type` enum `SUCCESS`/`NO_OP`/`FAILURE`, and `messageType()`).
- **Single `ShipArtwork` binding**: `AdmiralWorkspaceDialogs.swing(ShipArtwork)`
  validates non-null `shipArtwork` via `Objects.requireNonNull` and binds
  `ShipArtwork` (through `ShipFilterViews`) once inside the production Swing
  implementation. Existing dialog titles (`TitleAddActiveShips`,
  `TitleAddOneTimeShips`, and caller-supplied titles), approve labels,
  `JOptionPane` message types, and cancel/null return semantics remain
  unchanged.
- **Collapsed constructors**:
  - `AdmiralPanel` collapses from four constructors to two: one public
    production constructor
    `public AdmiralPanel(Admiral, GameData, Path, ShipArtwork)` delegating via
    `AdmiralWorkspaceDialogs.swing(...)`, and one package-private test seam
    `AdmiralPanel(Admiral, GameData, Path, ShipArtwork, AdmiralWorkspaceDialogs)`.
  - Each child panel (`ShipRosterPanel`, `OneTimeShipPanel`,
    `AssignmentSelectionPanel`, `StarshipTraitsPanel`) exposes a single
    package-private constructor. `ShipRosterPanel` and `OneTimeShipPanel` no
    longer retain `ShipArtwork` fields once their `ShipFilterViews` panels are
    constructed.
- **Retired adapter**: Delete
  `src/com/kor/admiralty/ui/panels/RosterSelectionDialog.java`.

## `ui.panels` encapsulation and layout cleanup

Make `AdmiralPanel` the sole public entry point of `com.kor.admiralty.ui.panels`
and close internal workspace presentation types:

- **Narrow `AdmiralPanel` public seam**: `AdmiralPanel` is `public final` and
  is the only public type in `com.kor.admiralty.ui.panels`. Its public API is
  strictly its four-argument constructor and `public void dispose()`.
  `PropertyChangeListener` and `RosterChangeListener` are removed from the
  class's `implements` list and moved to private listener fields registered
  during initialization and removed idempotently in `dispose()` (preserving EDT
  assertions, `disposed` guards, and `PROP_ASSIGNMENTS` `Solution` clearing).
  Former `protected` fields (`txtName`, `cbxFaction`, `cbxShipPriority`) become
  package-private.
- **Closed child panels**: `ShipRosterPanel`, `OneTimeShipPanel`,
  `AssignmentSelectionPanel`, and `StarshipTraitsPanel` become package-private
  `final` with zero `public` or `protected` constructors, methods, fields, or
  nested types.
- **Remove design-time dead code**: Delete `Beans.isDesignTime()` branches,
  `java.beans.Beans` imports, and `initDesignTime()` from `AdmiralPanel` and
  `AssignmentSelectionPanel`.
- **Fix header `GridBagLayout` typos**: Expand `pnlAdmiral`'s `columnWidths`
  and `columnWeights` arrays to six columns (`{0, 0, 0, 0, 0, 0}` and
  `{0.0, 1.0, 0.0, 0.0, 0.0, 0.0}`) and apply the `lblShipPriority` and
  `cbxShipPriority` constraints to their own `GridBagConstraints` instances at
  `gridx = 4` and `gridx = 5`, `gridy = 0`, with `Insets(5, 5, 5, 5)`.

## Localized helpers and retired orphans

- **Inline `RosterCardSelections`**: Delete
  `src/com/kor/admiralty/ui/RosterCardSelections.java` and inline its
  `RosterCard::getShip` mapping and `oneTimeShipTypes(RosterView)` helper
  directly in `ShipRosterPanel` and `OneTimeShipPanel`.
- **Localize `DeploymentMessageFormatter`**: Move
  `DeploymentMessageFormatter` from `com.kor.admiralty.ui` into
  `com.kor.admiralty.ui.panels` as a package-private `final` class with
  package-private `static String format(DeploymentOutcome)`. This preserves
  exact HTML and plain-text deployment feedback while keeping `Admiral` and
  `DeploymentOutcome` decoupled from Swing HTML markup.
- **Delete orphaned UI classes**: Remove the three unreferenced classes
  `src/com/kor/admiralty/ui/renderers/AdmAssignmentRenderer.java`,
  `src/com/kor/admiralty/ui/renderers/EnumCellRenderer.java`, and
  `src/com/kor/admiralty/ui/util/CustomFocusTraversalPolicy.java`.

## Scope boundaries, domain docs, and ADRs

- **Untouched neighboring seams**: `AssignmentPanel`'s narrow immutable
  `Assignment` seam (see `docs/design/assignment-editor-seam-decisions.md`) and
  `AdmiralWorkspaceHost`'s sole `AdmiralPanel` workspace guard remain
  untouched.
- **No glossary or ADR changes**: `GLOSSARY.md` requires no changes because
  canonical domain terms (`Admiral`, `Roster`, `Ship`, `One-Time Ship`,
  `Assignment`, `Solution`, `Ship Filter`, `Ship Artwork`, `GameData`,
  `Starship Trait`) are unaffected. ADRs 0001, 0002, and 0003 remain intact,
  and no new ADR is needed because consolidating package-internal Swing modal
  adapters and deleting unused UI helpers introduces no hard-to-reverse
  architectural lock-in.

## Guardrails and verification

`ArchitectureTest` locks the refactored `ui.panels` seam and retirements:

1. **Legacy `Ship Filter` panel ban across `ui.panels`**:
   `rosterSelectionAdapterDoesNotReferenceLegacyPanels()` scans every Java file
   under `src/com/kor/admiralty/ui/panels/` for `ShipSelectionPanel` and
   `ShipListPanel`.
2. **`ui.panels` public seam and finality**: `AdmiralPanel` is the sole public
   type in `com.kor.admiralty.ui.panels`; it is `public final`, does not
   implement `PropertyChangeListener` or `RosterChangeListener`, declares only
   one `public` constructor and one package-private constructor accepting
   `AdmiralWorkspaceDialogs`, exposes only `dispose` as a declared `public`
   method, and declares no `protected` fields or methods. `ShipRosterPanel`,
   `OneTimeShipPanel`, `AssignmentSelectionPanel`, and `StarshipTraitsPanel`
   remain package-private `final` with zero `public` or `protected` members or
   nested types, and `AdmiralWorkspaceDialogs` remains package-private.
3. **No design-time remnants**: No file under `src/com/kor/admiralty/ui/panels/`
   imports `java.beans.Beans` or references `isDesignTime(`.
4. **Retired types stay absent**: `RosterSelectionDialog`,
   `RosterCardSelections`, `AdmAssignmentRenderer`, `EnumCellRenderer`, and
   `CustomFocusTraversalPolicy` remain absent across `src/com/kor/admiralty/`,
   and `DeploymentMessageFormatter` remains absent from `com.kor.admiralty.ui`.

Behavioral test coverage:

- **`AdmiralPanelTest`**: Replaces the three per-dialog test adapters with a
  fail-fast `AdmiralWorkspaceDialogs` base stub, routes default-dialog tests
  through the public four-argument `AdmiralPanel` constructor, verifies
  `AdmiralWorkspaceDialogs.swing(null)` throws `NullPointerException`, and adds
  a headless regression test for `pnlAdmiral`'s six-column `GridBagLayout` and
  `lblShipPriority`/`cbxShipPriority` constraints.
- **`DeploymentMessageFormatterTest`**: Unit-tests package-private
  `DeploymentMessageFormatter.format(DeploymentOutcome)` for reusable-only,
  One-Time-Ship-only, and mixed deployments as well as all four
  `DeploymentRejectionReason` cases.

Implementation verification requires a green `.\gradlew.bat clean build` on the
installed JDK 25.
