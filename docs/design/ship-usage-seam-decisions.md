# Ship usage synchronization seam — design decisions

Confirmed in the Round 2 architecture review on 2027-01-02 for Candidate 07 of
`docs/reviews/Architecture review for sto-aso 2.html` (*Complete live Roster
and usage synchronization in `ShipUsagePanel`*, tracked under spec `#95` and
implementation tickets `#96` and `#97`).

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Players keeping the Ship Statistics window (`ShipUsageFrame` / `ShipUsagePanel`)
open beside the Admiralty Console (`AdmiraltyConsole`) observed stale
deployment counts, stale **Roster** membership, and stale **Ship Artwork**
whenever an **Admiral**'s **Roster** changed, a **Solution** deployed, or usage
history cleared outside that panel:

- `ShipUsagePanel` subscribed to `Admirals` membership and each tracked
  **Admiral**'s `PropertyChangeListener` (synchronizing **Admiral** additions,
  deletions, renames, and faction edits), but never subscribed to
  `RosterChangeListener`. Adding or removing a reusable **Ship**, adding the
  first or consuming the last copy of a **One-Time Ship**, or deploying a
  **Solution** left an open Ship Statistics window out of date until it was
  hidden and reopened.
- `Admiral.clearUsage()` cleared internal usage history silently without
  emitting any notification, so direct programmatic clears or clears initiated
  from another open view never updated an open `ShipUsagePanel`.
- To mask those missed updates, `ShipUsageFrame` attached a `ComponentAdapter`
  whose `componentShown` callback forced a full `ShipUsagePanel.refresh()`
  every time the window became visible (including immediately after initial
  construction), and `ShipUsagePanel` retained a package-private `refresh()`
  entry point solely for that workaround and direct test calls.
- Without a usage-change notification contract on `Admiral`, observers had no
  consistent way to track usage mutations across `clearUsage()` and
  `deploySolution()`, while `AdmiralPanel`'s property-change handler
  unconditionally allocated a new `AdmiralWorkspaceView` and ran all four child
  `render` passes on every `Admiral` property change.

## `Admiral` usage notification contract (`PROP_USAGE`) and `AdmiralPanel` short-circuit

Publish usage-history mutations through `Admiral`'s existing
`PropertyChangeListener` seam rather than introducing a separate usage-listener
interface or registration methods, while keeping `RosterChange` unchanged and
shielding `AdmiralPanel` from redundant workspace projections:

```java
public class Admiral {
    public static final String PROP_USAGE = "usage";

    public Map<String, Integer> getUsageCounts();
    public void clearUsage();
    public DeploymentOutcome deploySolution(CompositeSolution solution);
}
```

- **Immutable before/after map snapshots on `PROP_USAGE`**:
  - Every `PROP_USAGE` `PropertyChangeEvent` delivers strictly immutable
    `Map<String, Integer>` snapshots (`oldUsage`, `newUsage`) created with
    `Map.copyOf` / `Map.of()` so listeners cannot mutate `Admiral` internals or
    observe subsequent mutations through a retained reference.
- **Silent no-op and revision semantics in `Admiral.clearUsage()`**:
  - Clearing already-empty usage history returns immediately without emitting an
    event (matching `setName`, `setFaction`, `setAssignment`, and
    `clearActiveAssignments`).
  - Clearing non-empty usage history — including restored zero-count entries —
    captures `previousUsage = Map.copyOf(usage)`, clears usage, and fires
    `PROP_USAGE` once with `(previousUsage, Map.of())` without modifying the
    **Roster** or advancing `planningRevision`.
- **Atomic ordering and prevalidation in `Admiral.deploySolution(CompositeSolution)`**:
  - All upfront validation, rejection checks (`StaleSolution`,
    `UnavailableCard`, `DuplicateCard`, `InsufficientOneTimeQuantity`), and
    usage-count / `planningRevision` overflow prevalidation complete before any
    state mutation, so rejected, invalid, or overflowing deployments emit
    neither `RosterChange` nor `PROP_USAGE`.
  - On commit, `Admiral` captures immutable `previousUsage` and `nextUsage`
    snapshots before listener delivery (protecting the `PROP_USAGE` payload
    against re-entrant listener mutations), commits **Roster** and usage state,
    publishes `RosterChange` first (advancing `planningRevision` before
    notifying `RosterChangeListener`s), and fires `PROP_USAGE` second. Both
    listener types observe the full committed `getRoster()`,
    `getUsageCounts()`, and incremented `getPlanningRevision()`.
- **`RosterChange` unchanged**: `RosterChange` remains `public final` exposing
  only `getBefore()` and `getAfter()` without an `Admiral` source accessor.
- **`AdmiralPanel` short-circuit on `PROP_USAGE`**:
  - Inside `AdmiralPanel.handlePropertyChange`, EDT enforcement
    (`Swing.requireEventDispatchThread(...)`) and the `disposed` guard run
    first, followed by an immediate return when
    `Admiral.PROP_USAGE.equals(property)`.
  - Usage clears and the second event of a deployment therefore emit zero
    workspace re-projections, zero **Ship Filter** `ListDataEvent`s, and zero
    spurious header `ActionEvent`s, while keeping displayed **Solutions**
    visible and deployable after `clearUsage()`.

## Unified live subscription and row-diffed publication in `ShipUsagePanel`

Keep `reconcileScopes` and `dispose()` as the single owners of all per-**Admiral**
subscriptions, and gate live **Roster** and usage updates through active scope
membership and `List<ShipUsageRow>` equality:

- **Paired per-**Admiral** subscription ownership**:
  - `ShipUsagePanel` tracks each live **Admiral** by reference identity in an
    `IdentityHashMap<Admiral, TrackedAdmiral>` pairing its `AdmiralScope` with
    its per-**Admiral** `RosterChangeListener` (`change -> handleRosterChange(live, change)`).
  - `reconcileScopes` attaches both `PropertyChangeListener` and
    `RosterChangeListener` whenever an **Admiral** is tracked (at construction
    or on live `Admirals` addition) and detaches both immediately on **Admiral**
    removal.
  - `dispose()` marks `disposed = true` first, detaches `admiralsListener`, and
    detaches both `PropertyChangeListener` and `RosterChangeListener` across
    every tracked **Admiral** (initial and dynamically added) before clearing
    tracked state.
  - `ShipUsagePanel` keeps all listeners private and does not implement
    `PropertyChangeListener` or `RosterChangeListener`.
- **Scoped and row-diffed live publication (`lastPresentedRows`)**:
  - `lastPresentedRows` (`List<ShipUsageRow>`) is initialized from the
    construction-time rows supplied to `ShipFilterView` and updated on every
    presentation.
  - `handleRosterChange(Admiral, RosterChange)` returns immediately if disposed,
    enforces the Swing EDT, ignores any untracked **Admiral**, checks
    `selectedScope().includes(admiral)`, and delegates to
    `presentScopeIfChanged(activeScope)`.
  - `handleAdmiralChange(PropertyChangeEvent)` handles `Admiral.PROP_USAGE`
    when `!clearingUsage`, checking `selectedScope().includes(admiral)` and
    delegating to `presentScopeIfChanged(activeScope)`.
  - `presentScopeIfChanged(UsageScope)` projects
    `admirals.getShipUsageRows(scope.resolve(admirals))` and calls
    `pnlShips.present(rows)` (updating `lastPresentedRows`) only when
    `!rows.equals(lastPresentedRows)`.
  - Because `ShipUsageRow.equals` compares canonical **Ship**, aggregate
    `deploymentCount`, `inCurrentRoster`, and `inReusableRoster` (which drives
    `UsageCountCellRenderer`'s `SPECIFIC` vs. `GENERIC` **Ship Artwork** choice):
    - Deploying a **Solution** publishes **strictly once**: `handleRosterChange`
      reads the post-commit **Roster** and incremented usage count and publishes
      the final rows, updating `lastPresentedRows`; the immediately following
      `PROP_USAGE` callback observes equal rows and short-circuits.
    - Adding/removing a reusable **Ship** updates row membership and upgrades or
      downgrades specific vs. generic **Ship Artwork** live in one publication
      (skipping redundant publications in multi-**Admiral** scopes when another
      included **Admiral** still holds a reusable copy).
    - **One-Time Ship** quantity transitions publish once on `0 <-> 1`
      membership boundaries (using generic **Ship Artwork** when no reusable
      copy is held) and emit zero publications on `1 -> 2` / `2 -> 1` tweaks.
    - Active <-> Maintenance moves, empty `clearUsage()` calls, restored
      zero-count clears on already-owned **Ships**, and edits on out-of-scope
      **Admirals** emit zero publications.
    - Active **Ship Filter** checkboxes and sort order (`Default`, `Most Used`,
      `Least Used`) are preserved across every live publication.
- **Unconditional structural/explicit updates preserved**:
  - `presentScope(UsageScope)` remains unconditional (while updating
    `lastPresentedRows`) for explicit scope selector changes, `Admirals`
    additions/removals affecting the active scope, faction-group `PROP_FACTION`
    updates, and `ClearUsageDataAction`, preserving established single-publication
    behavior for empty groups and mid-prompt deletions.
- **Multi-**Admiral** `ClearUsageDataAction` batching**:
  - `ClearUsageDataAction` wraps its `for (Admiral admiral : targetedScope.resolve(admirals)) { admiral.clearUsage(); }`
    loop in a `clearingUsage = true` / `finally { clearingUsage = false; }`
    guard (mirroring `suppressingSelectionEvents`) and checks `if (disposed) return;`
    before reconciling scopes and calling `presentScope(activeScope)` once.
  - Clearing `All Admirals` or a faction group therefore emits strictly one
    local publication with the final post-clear rows (never flickering through
    intermediate per-**Admiral** totals), tolerates re-entrant disposal safely,
    and still delivers live `PROP_USAGE` updates to any other open
    `ShipUsagePanel` on an overlapping scope.

## `ShipUsagePanel.refresh()` retirement and `ShipUsageFrame` hidden-window lifecycle

Retire the stale-window refresh workaround once `ShipUsagePanel` stays
continuously synchronized across all domain changes:

```java
// ShipUsagePanel (package-private final class extends JPanel)
ShipUsagePanel(Admirals admirals, ShipArtwork shipArtwork);
ShipUsagePanel(Admirals admirals, ShipArtwork shipArtwork, ClearUsageConfirmation clearUsageConfirmation);
void dispose();
@FunctionalInterface interface ClearUsageConfirmation { boolean confirm(String scopeLabel); }

// ShipUsageFrame (public final class extends JFrame)
ShipUsageFrame(Admirals admirals, ShipArtwork artwork);
public void toggleVisibility();
@Override public void dispose();
```

- **Retired `ShipUsagePanel.refresh()`**: Package-private `refresh()` is
  deleted, and `ShipViewAction.actionPerformed` calls
  `presentScope(selectedScope())` directly after checking
  `!disposed && !suppressingSelectionEvents`. `ShipUsagePanel` retains zero
  public or protected members.
- **Continuous subscription without `componentShown` workaround in `ShipUsageFrame`**:
  - `ShipUsageFrame` removes its `ComponentAdapter` (`componentShown` invoking
    `content.refresh()`) and unused `java.awt.event.ComponentAdapter` /
    `ComponentEvent` imports.
  - `ShipUsagePanel` stays continuously synchronized while `ShipUsageFrame` is
    hidden until `dispose()` is called — matching its existing handling of
    **Admiral** membership, renames, and faction edits, avoiding redundant
    refreshes on initial show or toggle, and keeping headless `ShipUsagePanel`
    usage live without a frame.
  - `HIDE_ON_CLOSE`, `toggleVisibility()`, `dispose()` delegating to
    `content.dispose()`, and standalone `DesktopLaunch.launchMutating(...)`
    persistence on window close remain intact.

## Relationship to prior design decisions, domain docs, and ADRs

- **Updates `docs/design/application-session-seam-decisions.md`**:
  `ShipUsageFrame` drops its `componentShown` refresh listener while keeping
  `HIDE_ON_CLOSE`, `toggleVisibility()`, `dispose()`, and standalone
  `DesktopLaunch.launchMutating(...)` close persistence intact.
- **Extends `docs/design/admiral-workspace-projection-seam-decisions.md`**:
  `AdmiralPanel` short-circuits `Admiral.PROP_USAGE` before workspace
  projection, and this work resolves the Candidate 07 `ShipUsagePanel` live
  synchronization scope explicitly deferred out of `#85`.
- **Aligns with `docs/design/admiral-assignment-seam-decisions.md`**:
  Reuses `Admiral`'s existing `PropertyChangeListener` seam with immutable
  snapshots (`PROP_USAGE`) and silent no-ops rather than adding a separate
  listener interface.
- **`GLOSSARY.md` and ADRs 0001–0003**: Remain unchanged. This work preserves
  ADRs 0001 (data directory beside executable), 0002 (Gradle Kotlin DSL build),
  and 0003 (stable live `ImageIcon` handles for **Ship Artwork**, seamlessly
  switching `UsageCountCellRenderer` between `SPECIFIC` and `GENERIC` handles
  as `ShipUsageRow.inReusableRoster()` changes live) with no conflicts and no
  new ADR required.

## Scope boundaries

Deliberately out of scope for `#95` / `#96` / `#97`:

- Changing `RosterChange`'s shape or adding an `Admiral` source reference to
  `RosterChange`.
- Adding a separate `UsageChangeListener` interface or listener registration
  methods on `Admiral`.
- Changing `ShipUsageRow`, `Admirals.getShipUsageRows(...)`,
  `UsageCountCellRenderer`, `ShipFilter`, or `ShipFilterView`'s public
  interface or layout.
- Changing existing publication semantics for `Admirals` additions/removals
  (`handleAdmiralsChange`), `PROP_FACTION` updates, or empty-group
  `ClearUsageDataAction` confirmations.
- Adding a bulk clear-usage operation on `Admirals`.
- Suspending or deferring `ShipUsagePanel` updates while `ShipUsageFrame` is
  hidden.
- Addressing other Round 2 architecture review candidates (such as
  `DataValidator`).
- Modifying `GLOSSARY.md` or creating/reopening ADRs.

## Testing, architecture guardrails, and live Swing verification

`ArchitectureTest` permanently enforces the settled Candidate 07 boundaries:

1. **`Admiral.PROP_USAGE` and `RosterChange` purity**
   (`admiralPublishesPropUsageThroughPropertyChangeSeamWithoutUsageListenerOrUiImports`):
   locks `Admiral.PROP_USAGE` as `public static final String` equal to `"usage"`,
   locks `Admiral`'s exact four listener methods without any usage-listener file
   or declaration, keeps `Admiral` and `RosterChange` free of UI/Swing/AWT
   imports, and locks `RosterChange` as `public final` exposing only
   `getBefore()` and `getAfter()`.
2. **`ShipUsagePanel` encapsulation and `refresh()` retirement**
   (`admiralsAndShipUsagePanelExcludeRetiredHelpersAndKeepUsageSeamsInternal`):
   enforces `ShipUsagePanel` as package-private `final` with zero public or
   protected members, package-private `ClearUsageConfirmation`, non-implementation
   of `PropertyChangeListener` and `RosterChangeListener`, and permanent absence
   of `refresh()` alongside retired forwarding methods.
3. **`ShipUsageFrame` narrow public surface and workaround removal**
   (`shipUsageFrameExposesOnlyToggleVisibilityAndDisposeWithoutComponentShownWorkaround`):
   locks `ShipUsageFrame` as `public final` with one package-private domain
   constructor, `dispose()` and `toggleVisibility()` as its sole declared public
   methods, zero protected methods or exposed fields/nested types, and zero
   `ComponentListener`, `ComponentAdapter`, `addComponentListener`, or
   `componentShown` usage.

Headless JUnit behavioral coverage exercises every settled seam without
production test hooks:

- `AdmiralRosterTest` and `AdmiralDeploymentTest` verify `PROP_USAGE` immutable
  snapshots on non-empty and restored zero-count `clearUsage()`, silent no-op
  on empty `clearUsage()`, `planningRevision` preservation on `clearUsage()`,
  `RosterChange`-first / `PROP_USAGE`-second delivery with full committed state
  on `deploySolution()`, and zero events on every rejected, invalid, or
  overflowing deployment.
- `AdmiralPanelTest` verifies `clearUsage()` emits zero **Ship Filter**
  `ListDataEvent`s across all four lists and zero spurious header `ActionEvent`s,
  keeps displayed **Solutions** visible and deployable, and enforces EDT
  confinement.
- `ShipUsagePanelTest` covers reusable **Ship** add/remove (row membership and
  specific vs. generic **Ship Artwork** icons), zero-publication Active <->
  Maintenance moves, **One-Time Ship** `0 <-> 1` publications vs. `1 <-> 2`
  no-ops, strictly single-publication `deploySolution()`, direct `clearUsage()`
  preserving filter/sort order (plus empty-history and restored zero-count
  cases), scope isolation across `All Admirals` / faction groups / individual
  **Admirals**, multi-**Admiral** `ClearUsageDataAction` batching plus live
  cross-panel sync and re-entrant disposal safety, dynamic **Admiral**
  add/remove, EDT enforcement on live callbacks, and full post-`dispose()`
  detachment of both listeners.
- `ShipUsageFrameTest` verifies standalone mutating `DesktopLaunch` updates the
  open `ShipUsagePanel` live on `clearUsage()` (without calling retired
  `refresh()`), persists cleared usage to `admirals.xml` on window close, and
  declares no `ComponentAdapter` / `componentShown` workaround.

Live non-headless Swing side-by-side verification (`-Djava.awt.headless=false`
on JDK 25, opening `AdmiraltyConsole` and `ShipUsageFrame` side-by-side against
isolated scratch data; before/after captures against `master` `66811d2` saved
under `docs/verification/issue-95/`) confirmed without hiding or reopening
`ShipUsageFrame`:

- **Live Solution deployment** (`live-deployment-before.png` vs.
  `live-deployment-after.png`): deploying a **Solution** for `Advanced Heavy
  Cruiser` left `ShipUsageFrame` stale at `3` on `master` (`0` publications),
  and incremented it immediately to `4` in `1` publication on `ticket/97`.
- **Live Roster edits & Ship Artwork transitions**
  (`live-roster-artwork-before.png` vs. `live-roster-artwork-after.png`):
  moving `Advanced Heavy Cruiser` Maintenance -> Active (`0` publications),
  adding reusable `Bajoran Interceptor [T6]` (`1` publication, upgrading from
  generic Lobi artwork to specific ship artwork), adding reusable `Bortas Battle
  Cruiser` (`1` publication, specific artwork), adding **One-Time Ship**
  `Aeon Timeship` `0 -> 1` (`1` publication, generic Federation artwork) then
  tweaking `1 -> 2 -> 1` (`0` publications), and removing unused reusable
  `Captain's Yacht` (`1` publication) all left `ShipUsageFrame` completely
  stale on `master` and synchronized immediately on `ticket/97`.
- **Live usage clear, artwork downgrade, and toggle visibility**
  (`live-clear-usage-before.png` vs. `live-clear-usage-after.png`): removing
  reusable `Bajoran Interceptor [T6]` downgraded its artwork back to generic
  (`1` publication), direct `clearUsage()` removed historical-only `Bajoran
  Interceptor [T6]` and zeroed remaining **Roster**-backed rows (`1`
  publication; repeated empty clear `0` publications), hiding and reopening
  `ShipUsageFrame` via the `Statistics` toolbar button remained synchronized
  with `0` redundant publications, and consuming the last **One-Time Ship**
  copy (`1 -> 0`) removed `Aeon Timeship` in `1` publication.
