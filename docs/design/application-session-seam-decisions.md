# Application Session seam — design decisions

Confirmed in the architecture review and grilling session on 2026-12-04 for
Candidate 03 of `docs/reviews/Architecture review for sto-aso 1.html`.
This document is the input for a later implementation session; no production or
test code is changed here.

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Startup ordering, Swing initialization, save-on-close persistence, background
`GameData Refresh` execution, and `Ship Artwork` shutdown are fragmented across
five entry points (`AdmiraltyConsole`, `ShipUsageFrame`, `TraitViewer`,
`ShipFilterDiagnostic`, and `DataValidator`), transitional static globals, and
shallow close-listener glue:

- `com.kor.admiralty.App` remains as a process-wide static holder even though
  `AdmiralPanel` and every sub-panel already use constructor injection; only the
  five entry points, `AdmiraltyConsole`, `ShipUsageFrame`, and test fixtures
  still consult it.
- `AdmiraltyConsole` exposes mutable static fields `CONSOLE` and `STATS_FRAME`,
  owns `candidateExecutableDirectory` and `bootstrapApplication` static helpers
  that other entry points and build probes reach into, retains unused
  `getShipDatabase()`, `getAdmirals()`, and WindowBuilder `Beans.isDesignTime()`
  code, and leaks `Ship Artwork` if EDT frame construction throws.
- `ShipUsageFrame`, `TraitViewer`, and `DataValidator` diverge on Look-and-Feel
  setup (applied after `JFrame` `super()` in two frames and omitted in two),
  combobox mouse-wheel installation (called off-EDT in `TraitViewer`, omitted in
  two, and non-idempotent), `UncaughtExceptionHandler` registration (only
  `AdmiraltyConsole`, and currently constructs `ExceptionDialog` off-EDT when
  called from background threads), and close teardown (`DataValidator` leaks
  `Ship Artwork`; standalone `ShipUsageFrame` allows clearing usage history but
  never persists `Admirals` on close).
- `SwingWorkerExecutor` is a static singleton holding a 3-thread **non-daemon**
  `FixedThreadPool` that is never shut down, and `AppBootstrap` is its sole
  production caller. Even headless CLI `ShipFilterDiagnostic` currently triggers
  `Admirals` loading, `Ship Artwork` opening/prewarming, and `GameData Refresh`
  scheduling on that non-daemon pool.

## Scope and entry points — Q1 and Q8

All five entry points are retained and wired through the consolidated bootstrap
and lifecycle seams:

- **Desktop Swing entry points** (`AdmiraltyConsole` as packaged `Main-Class`
  per ADR-0002, standalone `ShipUsageFrame`, `TraitViewer`, and `DataValidator`)
  open one full `AppSession` via `AppBootstrap` and launch through one shared
  package-private `com.kor.admiralty.ui.DesktopLaunch` coordinator.
  `DataValidator`'s legacy icon-folder validation logic remains unchanged; only
  its `App` dependency and session lifecycle are fixed.
- **Headless CLI entry point** (`ShipFilterDiagnostic`) calls
  `AppBootstrap.loadGameData()`, resolving the data directory through the same
  ADR-0001 rule and loading only `GameData` — avoiding JAXB initialization,
  `Admirals` loading, `Ship Artwork` opening/prewarming, and `GameData Refresh`
  scheduling. Its now-obsolete `run(ShipArtwork, Collection<Ship>, PrintStream)`
  helper is deleted.

## `AppBootstrap` and `AppSession` boundaries — Q2, Q7, Q12, and Q13

`com.kor.admiralty.AppBootstrap` remains the single module owning ADR-0001
data-directory resolution, absorbing `candidateExecutableDirectory` and runtime
directory discovery from `AdmiraltyConsole`:

```java
public final class AppBootstrap {
    public static AppBootstrap forRuntime() throws AppBootstrapException;
    public static Path candidateExecutableDirectory(Path workingDirectory) throws AppBootstrapException;
    public AppBootstrap(Path candidateExecutableDirectory, Path workingDirectory);

    public AppSession openSession() throws AppBootstrapException;
    public AppSession openSessionWithoutRefresh() throws AppBootstrapException;
    public GameData loadGameData() throws AppBootstrapException;
}
```

- `FreshnessChecks`, `ArtworkOpener`, and the refresh-scheduler seam (formerly
  public `BackgroundJobs`) remain package-private inside `com.kor.admiralty` so
  callers do not depend on internal test seams.
- `openSession()` resolves the data directory, loads `GameData`, creates
  `AdmiralsStore` and loads/creates `Admirals`, opens `Ship Artwork` with
  `admirals.getCurrentRosterShipTypes()`, constructs `AppSession`, and — if
  freshness checks succeed and report due — schedules the single consulted
  `GameDataRefresh` instance through the session. If any failure occurs after
  `Ship Artwork` opens, `AppBootstrap` closes `AppSession` (or `Ship Artwork`
  directly if `AppSession` has not yet been constructed) before propagating the
  failure, attaching any close error as suppressed.
- `openSessionWithoutRefresh()` performs the same startup without consulting or
  scheduling `GameData Refresh` (used by `BuildArtifactBootstrapProbe` and
  deterministic tests).
- `loadGameData()` resolves the data directory and loads only `GameData`,
  wrapping `GameDataLoadException` in `AppBootstrapException`.

`com.kor.admiralty.AppSession` is a `public final class AppSession implements AutoCloseable`
with no public constructors and no static mutable state:

```java
public final class AppSession implements AutoCloseable {
    public Path dataDirectory();
    public GameData gameData();
    public Admirals admirals();
    public AdmiralsStore admiralsStore();
    public ShipArtwork shipArtwork();

    public void saveAndClose() throws AdmiralsStoreException;
    @Override public void close();
}
```

- All five dependency accessors throw `IllegalStateException` once the session
  is closed, failing loudly on post-close use.
- Only `DesktopLaunch` and `AdmiraltyConsole` accept `AppSession`. Child windows
  and hosts (`AdmiralWorkspaceHost`, `ShipUsageFrame`, `TraitViewer`, and
  `DataValidator`) retain narrow domain constructors accepting only the
  dependencies they use (`GameData`, `Admirals`, `ShipArtwork`, etc.), keeping
  headless tests and `ShipFilterVisualBaseline` simple and staying compatible
  with future `AdmiralsStore` narrowing (Candidate 04).

## Teardown, persistence, and `GameData Refresh` ownership — Q3, Q4, and Q10

- **Mutating vs. read-only close**:
  - `saveAndClose()` persists `Admirals` through `AdmiralsStore.save(dataDirectory, admirals)`
    and then closes the refresh executor and `Ship Artwork`. Used by mutating
    roots (`AdmiraltyConsole` and standalone `ShipUsageFrame`, whose Clear Usage
    action mutates `Admirals`).
  - `close()` closes the refresh executor and `Ship Artwork` without writing
    `admirals.xml`. Used by read-only tools (`TraitViewer`, `DataValidator`),
    `try-with-resources`, and failed-launch cleanup so non-mutating sessions
    never create an unwanted `admirals.xml`.
- **Thread-safe idempotency**: `AppSession` guards its closed transition with a
  thread-safe once-only lock. Only the first call to either `saveAndClose()` or
  `close()` runs teardown; subsequent calls to either method are strict no-ops
  (so firing both `windowClosing` and `windowClosed` never double-saves or
  double-closes).
- **Save-failure resilience**: In `saveAndClose()`, resource teardown (refresh
  executor shutdown and `Ship Artwork` close) runs in `finally` even if
  `admiralsStore.save(...)` throws `AdmiralsStoreException`, attaching any
  teardown exception as suppressed on the primary failure. `AdmiralsStoreException`
  propagates from `saveAndClose()` so `AppSession` remains cleanly testable;
  `DesktopLaunch`'s window-close listener catches `AdmiralsStoreException` and
  `RuntimeException`, logs `WARNING`, and never blocks window exit. `close()`
  declares no checked exceptions.
- **Background `GameData Refresh` lifecycle**: `SwingWorkerExecutor` is retired
  and deleted. When `openSession()` schedules a due `GameDataRefresh`,
  `AppSession` lazily creates a single-thread **daemon** `ExecutorService` and
  submits `new UpdateDataFiles(refresh)` (preserving `UpdateDataFiles` and its
  EDT outcome logging). On `close()` / `saveAndClose()`, `AppSession` calls
  `shutdownNow()` on that executor if created — never `SwingWorker.cancel(true)`,
  because `UpdateDataFiles.done()` calls `get()` without catching
  `CancellationException`. With `shutdownNow()`, a queued refresh is dropped
  before starting (so `done()` never fires), while an in-flight refresh is
  interrupted safely through `GameDataRefresh`'s interruption contract (which
  returns a normal outcome before installation or completes commit/rollback once
  installation has started), and daemon threads never hang JVM exit.

## Shared desktop launch and frame cleanup — Q5, Q9, Q11, and Q14

One package-private `com.kor.admiralty.ui.DesktopLaunch` coordinator replaces
duplicated launch and close glue across `AdmiraltyConsole`, `ShipUsageFrame`,
`TraitViewer`, and `DataValidator`:

1. Opens `AppSession` off-EDT via `AppBootstrap.forRuntime().openSession()`,
   catching `AppBootstrapException` and showing `ExceptionDialog` on the EDT.
2. On the EDT, applies `Swing.setLookAndFeel()` and idempotent
   `Swing.overrideComboBoxMouseWheel()` *before* constructing the root frame.
   (`Swing.overrideComboBoxMouseWheel()` guards registration so repeated calls
   attach its `AWTEventListener` at most once.)
3. Constructs the root `JFrame` from the `AppSession` and sets
   `JFrame.EXIT_ON_CLOSE` on that launched root frame.
4. Installs an **EDT-safe** default `Thread.UncaughtExceptionHandler` targeting
   the launched frame (dispatching `ExceptionDialog` via `EventQueue.invokeLater`
   when uncaught exceptions arrive off the EDT).
5. Attaches one window listener handling both `windowClosing` and `windowClosed`
   to call `session.saveAndClose()` (mutating roots) or `session.close()`
   (read-only roots), catching and logging `WARNING` on save/close errors so
   exit is never blocked.
6. Displays the frame (`setVisible(true)`, `toFront()`, `repaint()`).
7. If a `RuntimeException` occurs during EDT setup or frame construction,
   immediately calls `session.close()` (attaching any close failure as
   suppressed, never writing `admirals.xml`) and reports the failure via
   `ExceptionDialog`; if an `Error` occurs, calls `session.close()` (attaching
   any close failure as suppressed) and rethrows it.

Frame and global retirements (clean cutover, no deprecated shims):

- Delete `com.kor.admiralty.App`, `AppTestFixture`, `SwingWorkerExecutor`, and
  `StandaloneArtworkCloseListener`.
- On `AdmiraltyConsole`: remove `CONSOLE`, `STATS_FRAME`,
  `bootstrapApplication`, `candidateExecutableDirectory`, `getShipDatabase()`,
  `getAdmirals()`, `Beans.isDesignTime()`, `implements Runnable`, and
  `implements UncaughtExceptionHandler`. Replace `CONSOLE` references with
  `this`, accept `AppSession` while enforcing `Swing.requireEventDispatchThread`
  at construction, keep `createWorkspaceHost(JTabbedPane, AppSession)`
  package-private for headless host tests, default to `DISPOSE_ON_CLOSE` in the
  constructor, and own a private **lazily constructed** `ShipUsageFrame` child
  (created on first "Ship Stats" click, toggled directly on the EDT via
  `toggleVisibility()`, and disposed when `AdmiraltyConsole` closes/disposes).
- On `ShipUsageFrame`: remove the no-arg `App`-reading constructor, keep
  `ShipUsageFrame(Admirals, ShipArtwork)` package-private (all callers live in
  `com.kor.admiralty.ui`), drop `implements Runnable`, remove
  `Beans.isDesignTime()`, keep `HIDE_ON_CLOSE` in its constructor, and add an
  explicit `toggleVisibility()` method.
- On `TraitViewer`: drop `implements Runnable` and remove `Swing.setLookAndFeel()`
  from its constructor.
- On `DataValidator`: inject `GameData` through its constructor rather than
  reading `App.gameData()`.

## Domain docs and ADRs — Q6

- `GLOSSARY.md` is unchanged: `AppSession` is an architectural/runtime lifecycle
  module rather than a Star Trek Online Admiralty domain concept.
- ADRs 0001, 0002, and 0003 are preserved without modification (`AppBootstrap`
  owns ADR-0001 data-directory resolution, `AdmiraltyConsole` remains
  `Main-Class` per ADR-0002, and `Ship Artwork` remains application-owned per
  ADR-0003).
- No new ADR is created: consolidating transitional static globals into an
  injected `AutoCloseable` session is standard lifecycle cleanup with no
  surprising or hard-to-reverse lock-in.

## Testing and architecture guardrails — Q15

Test suite cutover:

- Replace `AppTest` with `AppSessionTest`: post-close `IllegalStateException` on
  every accessor, idempotent `close()` and `saveAndClose()` (including mixed
  ordering), save failure still closing `Ship Artwork` and refresh executor
  (with suppressed-exception preservation), and daemon refresh executor shutdown
  on close.
- Replace `StandaloneArtworkCloseListenerTest` and `StandaloneEntryPointTest`
  with headless `DesktopLaunchTest` (startup failure reporting without invoking
  the UI factory, failed EDT construction closing the session without saving,
  once-only `saveAndClose()` / `close()` across both `windowClosing` and
  `windowClosed`, non-blocking `WARNING` logging on save failure, and idempotent
  `Swing.overrideComboBoxMouseWheel()`) plus expanded `AppBootstrapTest`
  (`openSession`, `openSessionWithoutRefresh`, `loadGameData`, and partial-open
  `Ship Artwork` cleanup).
- Migrate `AdmiralWorkspaceHostTest` (`createWorkspaceHost(tabs, session)`),
  `BuildArtifactBootstrapProbe` (`AppBootstrap.candidateExecutableDirectory` +
  `openSessionWithoutRefresh()`), `ShipFilterDiagnosticTest` (replacing
  `printingClosesTheOwnedArtworkModule` with a `loadGameData()` test proving
  headless diagnostics succeed without `admirals.xml` or `Ship Artwork`), and
  `ShipFilterVisualBaseline` (retaining `Admirals` on `Fixture`, constructing
  `new ShipUsageFrame(fixture.admirals(), fixture.artwork())`, and replacing
  `StandaloneArtworkCloseListener` with a local window listener calling
  `fixture.close()` without `AppTestFixture`).

`ArchitectureTest` updates:

1. Reject any return of `App`, `SwingWorkerExecutor`,
   `StandaloneArtworkCloseListener`, or `FileDownloader` in production sources.
2. Reject `CONSOLE`, `STATS_FRAME`, `bootstrapApplication`, `getShipDatabase`,
   `getAdmirals`, and `Beans.isDesignTime()` on `AdmiraltyConsole`.
3. Enforce that `AppSession` remains `final` with no public constructors and no
   public static mutable fields.
4. Preserve the `GameData Refresh` ownership assertion that production refresh
   scheduling passes the exact consulted `GameDataRefresh` into
   `new UpdateDataFiles(refresh)` without reconstructing another instance.
5. Enforce that `beans/` and `io/` do not import `AppBootstrap` or `AppSession`
   (in addition to `ui`, Swing, and AWT).

Implementation verification requires a green `.\gradlew.bat clean build` on the
installed JDK 25 (including `verifyThinJar`, `verifyExplodedBootstrap`, and
`verifyPackagedBootstrap`).

## January 1, 2027 `UpdateDataFiles` retirement follow-up

Confirmed for Candidate 01 of `docs/reviews/Architecture review for sto-aso 2.html`
(issues #70 and #71), this follow-up supersedes the prior `UpdateDataFiles`
retention and deferral notes in both:

- `docs/design/application-session-seam-decisions.md` (`Teardown, persistence,
  and GameData Refresh ownership — Q3, Q4, and Q10` and `Testing and
  architecture guardrails — Q15`, guardrail 4), and
- `docs/design/gamedata-refresh-seam-decisions.md` (`Application wiring` and
  `Tests`).

`ui.workers.UpdateDataFiles`, `UpdateDataFilesTest`, and the one-file
`com.kor.admiralty.ui.workers` package are retired and deleted with no
deprecated forwarding adapter. Background `GameData Refresh` execution and
immutable `GameDataRefreshOutcome` logging now live directly inside
`AppSession`:

- `AppSession` retains its unchanged public surface (`public final`, no public
  constructors, no mutable static fields, and no public refresh-scheduling
  methods) while importing neither `com.kor.admiralty.ui.workers`,
  `javax.swing`, nor `java.awt`.
- Package-private `scheduleGameDataRefresh(GameDataRefresh)` validates a
  non-null `GameDataRefresh` before checking closed state and delegates via
  `refresh::refresh` to package-private
  `scheduleGameDataRefresh(Supplier<GameDataRefreshOutcome>)` without
  reconstructing `GameDataRefresh`.
- `AppSession` dispatches refresh work on its lazily created single-thread
  daemon executor (`aso-gamedata-refresh`) via `refreshExecutor.execute(...)`
  rather than `submit(...)`, eliminating `SwingWorker`, double-`FutureTask`
  wrapping, unnecessary Swing event-dispatch-thread hops, and the
  `SwingWorker.cancel(true)` hazard.
- `AppSession` logs `CURRENT`, `REFRESHED` (with `changedFiles()` and restart
  guidance), `FAILED` (with `FailureCategory`, optional retained recovery
  directory, and optional diagnostic cause), and each non-fatal cleanup
  diagnostic directly on the daemon thread through `AppSession`'s own
  `java.util.logging.Logger`, uniformly even when an in-flight refresh finishes
  after `close()` or `saveAndClose()`.
- Unexpected programming failures (`RuntimeException` or a `null` returned
  outcome) are logged at `Level.SEVERE` (`"GameData Refresh execution failure."`
  with cause) without propagating or opening a modal dialog; fatal `Error`
  instances are logged at `Level.SEVERE` with cause and rethrown out of
  `execute(...)`.
- Behavioral outcome-logging, failure-handling, and interrupted in-flight
  `GameDataRefresh` tests now live in `AppSessionTest` (retaining
  `GameDataRefreshOutcomeTestFixture`), and `ArchitectureTest` permanently
  rejects `UpdateDataFiles` and the retired `ui.workers` package while enforcing
  `AppSession`'s Swing-free `execute(...)` delegation seam.

This follow-up leaves `GLOSSARY.md` and ADRs 0001–0003 unchanged and does not
create a new ADR.

## January 1, 2027 `DataValidator` retirement follow-up

Confirmed for Candidate 08 of `docs/reviews/Architecture review for sto-aso 2.html`
(spec `#99`, implementation tickets `#100` and `#101`), this follow-up
supersedes the prior `DataValidator` retention and scoping deferral notes in
`docs/design/application-session-seam-decisions.md` (`Scope and entry points —
Q1 and Q8`, `AppBootstrap and AppSession boundaries — Q2, Q7, Q12, and Q13`,
`Teardown, persistence, and GameData Refresh ownership — Q3, Q4, and Q10`, and
`Shared desktop launch and frame cleanup — Q5, Q9, Q11, and Q14`):

- `com.kor.admiralty.ui.DataValidator` and its HTML-scraping
  `DataValidatorTest` are permanently retired and deleted with no deprecated
  forwarding shim.
- `DesktopLaunch.launchReadOnly` remains intact for `TraitViewer`, which is now
  the sole read-only desktop Swing entry point alongside mutating roots
  `AdmiraltyConsole` and standalone `ShipUsageFrame`.
- Repository **GameData** and raw **Ship** image validation moves to the
  Swing-free, `AppSession`-free `com.kor.admiralty.GameDataValidator` module
  and CLI (wired to the headless `validateGameData` Gradle `JavaExec` task).
  When `--data-directory` is omitted, `GameDataValidator` resolves **GameData**
  per ADR-0001 via package-private `AppBootstrap.resolveDataDirectory()` and
  `AppBootstrap.loadGameData()` without initializing JAXB/`Admirals`, opening
  **Ship Artwork**, or scheduling **GameData Refresh**.
- `AppBootstrap`'s public API and `com.kor.admiralty.io`'s 13 named public
  seams remain unchanged; `ArchitectureTest` permanently rejects
  `DataValidator` and locks `GameDataValidator`'s headless contract. Full
  details live in `docs/design/gamedata-validator-seam-decisions.md`.

This follow-up leaves `GLOSSARY.md` and ADRs 0001–0003 unchanged and does not
create a new ADR.
