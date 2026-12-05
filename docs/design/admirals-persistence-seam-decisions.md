# Admirals Persistence seam — design decisions

Confirmed in the architecture review and grilling session on 2026-12-04 for
Candidate 04 of `docs/reviews/Architecture review for sto-aso 1.html` (*Split
Roster text-list transfer from `AdmiralsStore` and deepen atomic XML
persistence*). This document captures the settled design contract and
explicitly supersedes Q12 of `docs/design/gamedata-seam-decisions.md`.

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Bundling stateless plain-text `Roster` `Ship`-list import/export onto
JAXB-backed `AdmiralsStore` mixes two unrelated responsibilities behind one
shallow persistence seam and drags XML persistence through the entire workspace
UI:

- `AppSession.admiralsStore()` exposes `AdmiralsStore` to the UI layer solely so
  `AdmiraltyConsole.createWorkspaceHost`, `AdmiralWorkspaceHost` (both
  constructors), `AdmiralPanel` (all four constructors), and
  `ShipRosterPanel.Actions` can reach `exportShipNames` and `importShipNames`,
  even though no UI component ever loads or saves `admirals.xml`. The same
  unused persistence dependency leaks into roughly 23 test instantiations and
  visual baselines.
- `AdmiralsStore.exportShipNames` and `AdmiralsStore.importShipNames` operate on
  legacy `java.io.File` streams (`PrintStream` and `FileReader`), rely on the
  platform default character encoding instead of UTF-8, dump failures via
  `printStackTrace()`, report errors with `boolean` / `-1` sentinels, and
  mutate an `Admiral` directly from inside `com.kor.admiralty.io`.
- `AdmiralsStore` caches shared mutable, non-thread-safe JAXB `Marshaller` and
  `Unmarshaller` instances as fields rather than confining them per operation.
- `AdmiralsStore.save(...)` marshals directly onto the live `admirals.xml` file
  in place (`marshaller.marshal(..., file.toFile())`), leaving the persisted
  `Admiral` file exposed to truncation or corruption if marshalling or writing
  fails partway through.

## Stateless Roster text-list transfer (`RosterTextTransfer`) — Q1, Q4, and Q6

Plain-text `Ship`-list transfer is split out of `AdmiralsStore` into a
dedicated, stateless module `com.kor.admiralty.io.RosterTextTransfer` with zero
JAXB, UI, Swing, or AWT imports:

```java
public final class RosterTextTransfer {
    public static void exportShips(Path file, Collection<? extends Ship> ships) throws IOException;
    public static List<Ship> importShips(Path file, GameData gameData) throws IOException;
}
```

- **Closed utility shape (Q1, Q6)**: `RosterTextTransfer` is `public final` with
  a private constructor (no public constructors) and no mutable state.
- **Explicit UTF-8 over NIO (Q6)**: Both methods accept `java.nio.file.Path`,
  use `StandardCharsets.UTF_8`, and propagate `IOException` cleanly rather than
  swallowing errors with `printStackTrace()` or sentinel return values.
- **Export contract (Q6)**: `exportShips(Path file, Collection<? extends Ship> ships)`
  validates upfront that `file`, `ships`, and every element in `ships` are
  non-null before touching the filesystem, then performs a direct UTF-8
  `Files.write(...)` of one `ship.getDisplayName()` per line in collection
  iteration order.
- **Import contract (Q1, Q6)**: `importShips(Path file, GameData gameData)`
  validates non-null `file` and `gameData`, reads lines as UTF-8, strips an
  optional leading UTF-8 BOM (`\uFEFF`) on the first line, trims each line,
  skips blank and unrecognized lines, resolves each remaining line via
  `gameData.ship(...)` (preserving case-folding and `Renamed Ship` resolution),
  and returns an unmodifiable `List<Ship>` of canonical `Ship` instances in file
  order without mutating any `Admiral` or `Roster`.
- **Import count semantics (Q4)**: Existing recognized-line count semantics are
  preserved. `RosterTextTransfer.importShips` returns every recognized canonical
  `Ship` in file order — including duplicate entries and renamed-plus-current
  pairs — rather than deduplicating or computing a net `Roster` delta. At the UI
  boundary, `ShipRosterPanel` commits non-empty imports via
  `actions.addReusableShips(importedShips, RosterState.ACTIVE)` and reports
  `importedShips.size()` in `MsgImportSuccessful`, or `MsgNoImport` (`NO_OP`)
  when the returned list is empty.

## Workspace UI and `AppSession` confinement — Q2 and Q7

With plain-text transfer extracted into `RosterTextTransfer`, `AdmiralsStore` is
confined completely to startup and session teardown:

- **`AppSession` narrowing (Q2)**: Remove `AppSession.admiralsStore()` so no
  caller outside `com.kor.admiralty` can obtain the XML persistence store.
- **Workspace constructor cleanup (Q2)**: Strip `AdmiralsStore` from
  `AdmiraltyConsole.createWorkspaceHost(JTabbedPane, AppSession)`, both
  constructors of `AdmiralWorkspaceHost`, all four constructors of
  `AdmiralPanel`, and `AdmiralPanel.createRosterActions(...)`, along with all
  corresponding tests and visual baselines.
- **`RosterFileDialog` seam preserved (Q7)**: `ShipRosterPanel.RosterFileDialog`
  continues returning `File` at the `JFileChooser` boundary so the native
  chooser adapter stays idiomatic to Swing.
- **Direct `RosterTextTransfer` wiring in `ShipRosterPanel` (Q2, Q7)**:
  - `ShipRosterPanel` converts at the boundary (`file.toPath()`) and calls
    `RosterTextTransfer.exportShips(file.toPath(), ships)` and
    `RosterTextTransfer.importShips(file.toPath(), gameData)` directly.
  - On `IOException`, `ShipRosterPanel` logs at `Level.WARNING` (removing
    `printStackTrace()`) and maps every success, empty import, and I/O failure
    to the exact existing `RosterFileOutcome` types and messages
    (`MsgExportSuccessful`, `MsgExportFailed`, `MsgImportSuccessful`,
    `MsgNoImport`, `MsgImportFailed`).
  - When `importShips` returns a non-empty list, `ShipRosterPanel` commits once
    through `actions.addReusableShips(importedShips, RosterState.ACTIVE)`.
  - Delete `exportShipNames(File, Collection<Ship>)` and `importShipNames(File)`
    from `ShipRosterPanel.Actions`, shrinking that interface to three pure
    `Roster`-mutation methods: `moveReusableCards`, `addReusableShips`, and
    `removeReusableCards`.

## Deepening `AdmiralsStore` for thread-safe, atomic XML persistence — Q3 and Q8

`AdmiralsStore` becomes a deeper, single-purpose XML persistence module with a
closed type hierarchy, thread-safe JAXB usage, and atomic-first writes:

```java
public final class AdmiralsStore {
    public AdmiralsStore() throws AdmiralsStoreException;

    public Admirals loadOrCreate(Path directory, GameData gameData) throws AdmiralsStoreException;
    public void save(Path directory, Admirals admirals) throws AdmiralsStoreException;
}
```

- **Closed types and minimal public interface (Q3)**: Both `AdmiralsStore` and
  `AdmiralsStoreException` become `public final`. `AdmiralsStore` exposes only
  `loadOrCreate(Path, GameData)` and `save(Path, Admirals)`. The private JAXB
  wire classes (`PersistedAdmirals`, `PersistedAdmiral`), the historical
  `admirals.xml` wire format, canonical `Roster` and usage restoration, and the
  first-run read-only fallback (logging `WARNING` and returning an in-memory
  default `Admiral` when initial creation cannot write) remain unchanged.
- **Thread-safe JAXB per-call marshalling (Q3)**: Eagerly construct and cache
  only the thread-safe `JAXBContext` in the constructor (preserving fail-fast
  `AdmiralsStoreException` on JAXB configuration failures). Remove the shared
  mutable `Marshaller` and `Unmarshaller` fields. Create a fresh `Marshaller`
  (with `Marshaller.JAXB_FORMATTED_OUTPUT = true`) and a fresh `Unmarshaller`
  per call, reading and writing through NIO streams (`Files.newInputStream` and
  `Files.newOutputStream`) rather than `File`.
- **Atomic staging, fallback with rollback, and cleanup in `save(...)` (Q8)**:
  1. Marshal the complete XML document into a sibling staging temp file in
     `directory` (`Files.createTempFile(directory, ".admirals-", ".xml.tmp")`)
     and close the output stream before touching `admirals.xml`. Any marshalling
     or write failure leaves the existing `admirals.xml` untouched.
  2. Install the completed temp file onto `admirals.xml` through a
     package-private `@FunctionalInterface interface FileMover` seam
     (`void move(Path source, Path target, CopyOption... options) throws IOException`),
     attempting `StandardCopyOption.ATOMIC_MOVE` with
     `StandardCopyOption.REPLACE_EXISTING` first.
  3. On `AtomicMoveNotSupportedException | FileAlreadyExistsException`, fall
     back to non-atomic replacement with sibling backup and rollback (matching
     `ShipArtworkArchive`):
     - If `admirals.xml` does not yet exist, move the staging temp file into
       place with `REPLACE_EXISTING`.
     - If `admirals.xml` already exists, copy the live file to a sibling backup
       first (`REPLACE_EXISTING`, `COPY_ATTRIBUTES`), then move the staging temp
       file with `REPLACE_EXISTING`.
     - If replacement throws, restore `admirals.xml` from the sibling backup
       (attaching any restoration failure as suppressed and retaining the backup
       when restoration fails), then remove the backup (attaching cleanup
       failure as suppressed) before propagating the installation failure.
     - After a successful fallback replacement, delete the sibling backup; if
       deleting that post-success backup fails, log at `Level.WARNING` only and
       succeed (matching `ShipArtworkArchive`).
  4. In `finally`, perform best-effort `Files.deleteIfExists` on the staging
     temp file; if an exception is already propagating, attach any cleanup
     `IOException` as suppressed rather than masking the primary failure, and
     otherwise log at `Level.WARNING`.
- **Deterministic test seam (Q8)**: Provide a package-private constructor
  `AdmiralsStore(FileMover fileMover)` (with `public AdmiralsStore()` delegating
  to `Files::move`) so fault-injection tests can deterministically exercise
  atomic-move fallback, rollback, and cleanup behavior.

## `AppSession` save seam for testing — Q9

Making `AdmiralsStore` `final` prevents tests from subclassing it to count saves
or inject persistence failures. `AppSession` introduces one narrow
package-private functional seam:

```java
@FunctionalInterface
interface AdmiralsSaver {
    void save(Path dataDirectory, Admirals admirals) throws AdmiralsStoreException;
}
```

- Production `AppSession` construction wires `admiralsStore::save` into
  `AdmiralsSaver` while keeping `AppSession` free of any `admiralsStore()`
  getter and preserving its non-public constructors.
- Package-private test construction accepts `AdmiralsSaver` directly so
  `AppSessionTest` can verify once-only save counts, concurrent close races, and
  save-failure teardown without subclassing `AdmiralsStore`.

## Domain docs and ADRs — Q5

- `GLOSSARY.md` is unchanged: `RosterTextTransfer` and atomic XML persistence
  are implementation mechanisms over existing domain terms (`GameData`, `Ship`,
  `Renamed Ship`, `Roster`, `Admiral`) rather than new domain concepts.
- ADRs 0001, 0002, and 0003 remain intact with no modifications.
- No new ADR is created: separating plain-text `Roster` list transfer from XML
  persistence and writing XML via sibling staging and atomic rename are standard
  deepening practices with no hard-to-reverse lock-in.
- **Supersedes prior design decision**: This document explicitly supersedes
  **Q12** of `docs/design/gamedata-seam-decisions.md`, which previously placed
  `exportShipNames` and `importShipNames` on `io.AdmiralsStore`.

## Testing and architecture guardrails — Q10

`ArchitectureTest` locks four invariants for this seam:

1. **Zero UI references to `AdmiralsStore`**: No file under
   `src/com/kor/admiralty/ui/` imports or references `AdmiralsStore` in code
   tokens (`AdmiralsStoreException` remains a distinct checked-exception type
   handled at the `DesktopLaunch` close boundary).
2. **`AdmiralsStore` contract lock**: `AdmiralsStore` and
   `AdmiralsStoreException` remain `final`; `AdmiralsStore` exposes only
   `loadOrCreate` and `save` as declared public methods (rejecting any return of
   `exportShipNames` or `importShipNames`), declares no `Marshaller` or
   `Unmarshaller` fields (retaining thread-safe `JAXBContext` state), and
   remains the sole production owner of `javax.xml.bind` imports.
3. **`RosterTextTransfer` contract lock**: `RosterTextTransfer` remains `final`
   with no public constructors, exposes only `exportShips` and `importShips` as
   declared public methods, and has zero `javax.xml.bind`,
   `com.kor.admiralty.ui`, `javax.swing`, or `java.awt` imports.
4. **`AppSession` seam lock**: `AppSession` remains `final` with no public
   constructors or mutable static fields, exposes no `admiralsStore()` method,
   and keeps `AdmiralsSaver` package-private.

Test suite additions and cleanup:

- **New `RosterTextTransferTest`**: UTF-8 round-trip (including non-ASCII `Ship`
  display names), upfront null validation for `file`, `ships`, and null elements
  before writing, optional leading UTF-8 BOM (`\uFEFF`) stripping on the first
  line, trimming, blank and unrecognized line skipping, case-folding and
  `Renamed Ship` resolution, preservation of duplicates and renamed-plus-current
  pairs in file order, unmodifiable returned `List<Ship>`, and `IOException`
  propagation on missing, unreadable, or unwritable paths.
- **Expanded `AdmiralsStoreTest`**: Remove migrated `exportShipNames` /
  `importShipNames` tests; add coverage for atomic round-trip installation with
  clean staging removal, failed move preserving prior `admirals.xml` bytes with
  temp and backup cleanup, `AtomicMoveNotSupportedException` and
  `FileAlreadyExistsException` fallbacks with sibling backup and cleanup,
  non-atomic fallback move failure restoring prior `admirals.xml` with cleanup,
  and concurrent `loadOrCreate`/`save` execution on one shared `AdmiralsStore`
  verifying thread-safe per-call JAXB marshalling.
- **Cleaned-up tests and baselines**: Update `AppSessionTest` (using
  `AdmiralsSaver` instead of subclassing `AdmiralsStore`, and removing
  `admiralsStore()` checks), `AdmiralPanelTest`, `AdmiralWorkspaceHostTest`, and
  `ShipFilterVisualBaseline` to remove `AdmiralsStore` constructor threading.

Implementation verification requires a green `.\gradlew.bat clean build` on the
installed JDK 25.
