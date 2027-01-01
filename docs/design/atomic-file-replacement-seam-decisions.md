# Atomic File Replacement seam — design decisions

Confirmed in the Round 2 architecture review on 2027-01-01 for Candidate 03 of
`docs/reviews/Architecture review for sto-aso 2.html` (*Unify single-file
atomic replacement across `AdmiralsStore` and `ShipArtworkArchive`*, tracked
under spec `#77` and implementation tickets `#78` and `#79`).

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Single-file durable persistence for saved **Admirals** (`AdmiralsStore` in
`com.kor.admiralty.io`) and locally persisted **Ship Artwork**
(`ShipArtworkArchive` in `com.kor.admiralty.ui.artwork`) previously duplicated
the same staged atomic-move and backup-rollback state machine across two
packages, and the two copies had already drifted apart:

- `AdmiralsStore` staged writes into unique sibling temporary files, cleaned up
  the staging file in a `finally` block (attaching cleanup failures as
  suppressed exceptions when a primary failure was already propagating), and
  deleted any partial backup file if copying the live file to backup failed.
- `ShipArtworkArchive` wrote to fixed sibling filenames
  (`ship-artwork-v2.zip.new` and `ship-artwork-v2.zip.previous`) and omitted
  both `finally` staging cleanup and backup-copy failure cleanup. A mid-write
  encoding failure, failed backup copy, or failed installation could therefore
  leave orphaned staging or partial backup files on disk, and a stale or
  obstructed fixed staging filename could block subsequent **Icon Cache** saves.
- Both stores independently declared near-identical package-private `FileMover`
  functional interfaces differing only in an unused return type (`void` versus
  `Path`), duplicating fault-injection seams and crash-safety test coverage.
- Non-atomic fallback rollback and backup-copy cleanup in both stores caught
  only `IOException`, skipping backup restoration or partial-backup deletion if
  a `RuntimeException` or `Error` occurred while touching the live target.
- Any future fix to single-file crash safety, cleanup, or Windows file-handle
  release had to be applied twice and kept synchronized manually.

## Shared single-file replacement module (`AtomicFileReplacement`)

Extract one Swing-free, JAXB-free deep module into `com.kor.admiralty.io` as a
closed utility class (matching `RosterTextTransfer`'s pattern) exposing two
`replace` overloads and two public functional interfaces:

```java
public final class AtomicFileReplacement {
    public static <E extends Exception> void replace(
            Path target, ContentWriter<E> writer) throws IOException, E;
    public static <E extends Exception> void replace(
            Path target, ContentWriter<E> writer, FileMover fileMover) throws IOException, E;

    @FunctionalInterface
    public interface ContentWriter<E extends Exception> {
        void write(OutputStream output) throws IOException, E;
    }

    @FunctionalInterface
    public interface FileMover {
        void move(Path source, Path target, CopyOption... options) throws IOException;
    }
}
```

- **Closed utility contract without JAXB or UI imports**:
  `AtomicFileReplacement` is `public final` with a `private` constructor,
  declares only the two `public static` `replace` overloads, exposes only
  `ContentWriter` and `FileMover` as public nested functional interfaces, and
  carries zero `javax.xml.bind`, `com.kor.admiralty.ui`, `javax.swing`, or
  `java.awt` imports.
- **Generic checked-exception writer (`ContentWriter<E extends Exception>`)**:
  `AdmiralsStore` passes a JAXB marshalling lambda where `E` infers as
  `JAXBException` and propagates directly into `AdmiralsStoreException` without
  wrapping or buffering XML in memory. `ShipArtworkArchive` passes a
  `ZipOutputStream` lambda throwing only `IOException`, where `E` infers as
  `RuntimeException`.
- **Unified `void`-returning `FileMover` seam**: Accepts `Files::move` directly
  as a method reference and eliminates the unused `Path` return type previously
  declared on `ShipArtworkArchive.FileMover`. The single interface serves
  `AtomicFileReplacement`, `AdmiralsStore`, `ShipArtworkArchive` (both archive
  installation and `quarantine()`), `ShipArtwork`, and `ShipArtworkTool`.
- **Upfront validation and parent-directory ownership**:
  - Rejects `null` `target`, `writer`, or `fileMover` with
    `NullPointerException` before touching the filesystem.
  - Resolves `fileName = target.getFileName()` and
    `parent = target.getParent() != null ? target.getParent() : target.toAbsolutePath().getParent()`,
    rejecting filesystem roots and empty target paths with
    `IllegalArgumentException` before touching disk.
  - Preserves the caller's exact `target` `Path` when invoking
    `fileMover.move(stagingFile, target, ...)` so relative single-component
    targets retain caller path identity.
  - Does not call `Files.createDirectories(parent)`; callers retain ownership
    of parent-directory creation so `AdmiralsStore.save(...)` preserves
    fail-fast read-only first-run behavior while `ShipArtworkArchive.save(...)`
    continues creating missing data directories before persisting the v2
    archive.
- **Unique sibling staging and backup naming**:
  - Creates unique sibling files in `parent` via
    `Files.createTempFile(parent, "." + fileName + "-", ".tmp")` and `".bak"`.
  - Guarantees at least a three-character prefix even for single-character
    filenames, keeps staging and backup files on the same filesystem as
    `target` for `ATOMIC_MOVE`, prevents concurrent cross-thread collisions,
    and eliminates stale fixed-filename obstructions.
- **Unified write, atomic install, rollback, cleanup, and logging state machine**:
  1. Creates the unique `.tmp` sibling file, opens
     `Files.newOutputStream(stagingFile)` in a try-with-resources block,
     invokes `writer.write(output)`, and closes the stream before invoking
     `fileMover` (releasing Windows file handles prior to rename).
  2. Attempts
     `fileMover.move(stagingFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)`.
  3. On `AtomicMoveNotSupportedException | FileAlreadyExistsException`, falls
     back to non-atomic replacement with sibling backup and rollback:
     - If `Files.notExists(target)`, calls
       `fileMover.move(stagingFile, target, StandardCopyOption.REPLACE_EXISTING)`
       directly and returns.
     - Otherwise creates a unique sibling `.bak` file and copies `target` to
       `backup` (`REPLACE_EXISTING`, `COPY_ATTRIBUTES`). If copying throws any
       `Throwable` (`IOException`, `RuntimeException`, or `Error`), best-effort
       deletes `backup` (attaching any cleanup `IOException` as suppressed) and
       rethrows the original throwable.
     - Moves `stagingFile` onto `target` with `REPLACE_EXISTING`. If the move
       throws any `Throwable`, restores `target` by copying `backup` back
       (`REPLACE_EXISTING`, `COPY_ATTRIBUTES`). If restoration throws any
       `Throwable`, attaches it as suppressed on the installation failure,
       retains the intact `.bak` file on disk as recovery evidence, and
       rethrows; if restoration succeeds, best-effort deletes `backup`
       (attaching any delete `IOException` as suppressed) and rethrows.
     - After a successful fallback move, best-effort deletes `backup`; if
       post-success deletion throws `IOException`, logs at `Level.WARNING` via
       `java.util.logging.Logger` and succeeds.
  4. In `replace(...)`'s `finally` block, if a staging file was created,
     performs best-effort `Files.deleteIfExists(stagingFile)`. When any
     `Throwable` is already propagating, attaches any cleanup `IOException` as
     suppressed; otherwise logs at `Level.WARNING` via
     `java.util.logging.Logger`.

## Store and tool cutovers (`AdmiralsStore`, `ShipArtworkArchive`, `ShipArtwork`, `ShipArtworkTool`)

- **`AdmiralsStore`**:
  - Replaces its nested `FileMover` interface and private `installWithRollback`
    method with `AtomicFileReplacement.FileMover` and
    `AtomicFileReplacement.replace(...)`.
  - Preserves upfront null validation, per-call `Marshaller` and
    `PersistedAdmirals` preparation before staging, direct wrapping of
    `JAXBException | IOException` in `AdmiralsStoreException`,
    `java.util.logging.Logger` for first-run read-only fallback, and the
    package-private `AdmiralsStore(AtomicFileReplacement.FileMover)` test seam.
  - Preserves the `admirals.xml` wire format and fail-fast missing-directory
    behavior unchanged; sibling temp/backup filenames normalize from
    `.admirals-*.xml.tmp`/`.xml.bak` to `.admirals.xml-*.tmp`/`.bak`.
- **`ShipArtworkArchive`**:
  - Replaces its nested `Path`-returning `FileMover` interface, private
    `installWithRollback` method, `REPLACEMENT_FILENAME`
    (`ship-artwork-v2.zip.new`), `BACKUP_FILENAME`
    (`ship-artwork-v2.zip.previous`), and precomputed `replacement` / `backup`
    fields with `AtomicFileReplacement.FileMover` and
    `AtomicFileReplacement.replace(...)`.
  - Retains `Files.createDirectories(archive.getParent())`, upfront sorting,
    PNG encoding, source freshness validation, and manifest construction before
    calling `AtomicFileReplacement.replace(...)` with a `ZipOutputStream`
    writer wrapped in try-with-resources so the ZIP central directory trailer
    finalizes before the staging stream closes.
  - Reuses the same `AtomicFileReplacement.FileMover` and `System.Logger` in
    `quarantine()`, preserving the v2 archive schema, manifest format, and
    `ship-artwork-v2.zip.corrupt-<uuid>` quarantine naming unchanged.
- **`ShipArtwork`**:
  - Updates its two package-private test constructors from
    `ShipArtworkArchive.FileMover` to `AtomicFileReplacement.FileMover` without
    changing its public three-method interface (`open`, `forShip`, `close`) or
    `Presentation`.
- **`ShipArtworkTool`**:
  - Adds one narrow package-private `run(...)` overload accepting
    `AtomicFileReplacement.FileMover` alongside its existing `DirectoryProbe`
    and `OnlineArtworkOpener` test seams, keeping `main` and all existing `run`
    overloads defaulting to `Files::move` and CLI arguments, reports, and exit
    codes unchanged.
  - Forwards the injected `FileMover` into offline `ShipArtwork` construction
    during `migrate` so migration write failures are tested deterministically
    across platforms without creating fixed `.new` directories.

## Relationship to prior design decisions, domain docs, and ADRs

- **Fulfills and supersedes per-store rollback mechanics in
  `docs/design/admirals-persistence-seam-decisions.md`**: Supersedes the
  store-local `AdmiralsStore.FileMover`, private `installWithRollback`, and
  `.admirals-*.xml.tmp` / `.xml.bak` details in *Deepening `AdmiralsStore` for
  thread-safe, atomic XML persistence — Q3 and Q8* with
  `com.kor.admiralty.io.AtomicFileReplacement`, while fulfilling that section's
  rollback/cleanup semantics and preserving `AdmiralsStore`'s public surface,
  thread-safe per-call JAXB marshalling, and package-private `FileMover` test
  seam.
- **Updates `docs/design/ship-artwork-seam-decisions.md`**: Supersedes the
  `ShipArtworkArchive`-local `FileMover`, duplicated `installWithRollback`, and
  fixed `.new` / `.previous` replacement paths in *Identity and persistence*
  and *Internal seams and adapters* with `AtomicFileReplacement` and its shared
  `FileMover`, eliminating staging and backup-copy cleanup drift while keeping
  **Ship Artwork**'s external seam, v2 archive format, and quarantine recovery
  behavior unchanged.
- **Updates `docs/design/gamedata-ingestion-seam-decisions.md`**: Widens the
  locked public surface recorded in *Locked `com.kor.admiralty.io` public seam
  — Q5 and Q10* from 10 to 13 public types by adding `AtomicFileReplacement`,
  `AtomicFileReplacement.ContentWriter`, and `AtomicFileReplacement.FileMover`
  alongside the existing 10 seams (`AdmiralsStore`, `AdmiralsStoreException`,
  `GameData`, `GameData.Builder`, `GameDataLoadException`, `GameDataRefresh`,
  `GameDataRefreshOutcome`, `GameDataRefreshOutcome.FailureCategory`,
  `GameDataRefreshOutcome.Status`, and `RosterTextTransfer`).
- **`GLOSSARY.md` and ADRs 0001–0003**: Remain unchanged. This consolidation
  preserves ADRs 0001 (data directory beside executable), 0002 (Gradle Kotlin
  DSL build), and 0003 (stable live `ImageIcon` handles for **Ship Artwork**)
  with no conflicts, and introduces no new domain concept or external
  wire-format lock-in requiring an ADR.

## Scope boundaries

- **Multi-file `GameData Refresh` stays separate**: `GameDataRefresh`,
  `GameDataRefreshOutcome`, `GameDataRefreshReplacement`,
  `FileSystemGameDataRefreshReplacement`, and
  `docs/design/gamedata-refresh-seam-decisions.md` remain completely untouched.
  Multi-file CSV replacement with a `hashes.md5` commit point and retained
  recovery-directory markers is fundamentally distinct from single-file
  replacement.
- **Deliberately out of scope**: Implicit parent-directory creation inside
  `AtomicFileReplacement`; `fsync` / `FileChannel.force` durability extensions;
  general-purpose filesystem abstractions; changes to `admirals.xml`, **Ship
  Artwork** v2 archive schema, or quarantine naming; changes to `ShipArtwork`'s
  public seam or `ShipArtworkTool`'s CLI arguments, reports, or exit codes; and
  other Round 2 architecture review candidates.

## Testing and architecture guardrails

`ArchitectureTest` permanently enforces four invariants for this seam:

1. **Exact 13-type `com.kor.admiralty.io` public seam**
   (`ioModuleExposesOnlyItsThirteenNamedPublicSeams`): `publicTypesUnder` on
   `src/com/kor/admiralty/io` permits only the exact 13 named public types, and
   `GameDataLoadException` remains `final`.
2. **`AtomicFileReplacement` contract lock**
   (`atomicFileReplacementRemainsAFinalUtilityWithoutJaxbOrUiImports`):
   `AtomicFileReplacement` is `public final` with no public or protected
   constructors, declares only the two `public static` `replace` overloads with
   the settled parameter types, exposes only `ContentWriter` and `FileMover` as
   `public` `@FunctionalInterface` nested types with their exact `void`
   signatures, and has zero `javax.xml.bind`, `com.kor.admiralty.ui`,
   `javax.swing`, or `java.awt` imports.
3. **`AdmiralsStore` consolidation guard**
   (`admiralsStoreRemainsFinalWithMinimalXmlPersistenceSurface`): rejects any
   nested `FileMover` type or `installWithRollback` method on `AdmiralsStore`.
4. **`ShipArtworkArchive` consolidation guard**
   (`shipArtworkArchiveDelegatesSingleFileReplacementWithoutLocalDuplication`
   alongside `shipArtworkModuleExposesOnlyItsNamedSeams`): rejects any nested
   `FileMover` type, `installWithRollback` method, `REPLACEMENT_FILENAME`
   field, or `BACKUP_FILENAME` field on `ShipArtworkArchive` while keeping
   `com.kor.admiralty.ui.artwork` restricted to `ShipArtwork`, `Presentation`,
   and `ShipArtworkTool`.

Behavioral test suites covering the full `#77` contract:

- **`AtomicFileReplacementTest`**: atomic creation and overwrite with zero
  leftover sibling files; staging stream closure before move; upfront null,
  filesystem-root, and empty-path rejection; relative single-component path
  resolution and single-character filenames; fail-fast missing parent
  directory; `IOException`, checked-exception `E`, and `RuntimeException`
  writer failures with staging cleanup; suppressed staging cleanup failures and
  post-success staging cleanup `WARNING` logging; `AtomicMoveNotSupportedException`
  and `FileAlreadyExistsException` fallbacks for absent and existing targets;
  backup-copy failure cleanup of partial `.bak` and `.tmp`; `IOException`,
  `RuntimeException`, and `Error` fallback-move rollback and cleanup;
  rollback-restoration failure retaining intact `.bak` recovery evidence with
  suppressed restoration exception; post-success `.bak` deletion `WARNING`
  logging; and concurrent same-directory replacements.
- **`AdmiralsStoreTest`**: XML round-trip, canonicalization, read-only
  first-run fallback, corrupt XML `JAXBException` propagation, fail-fast
  missing-directory save, upfront null `FileMover` rejection, atomic fallback
  and rollback integration via `AdmiralsStore(AtomicFileReplacement.FileMover)`,
  concurrent shared-store saves/loads, and clean directory assertions.
- **`ShipArtworkPersistenceTest`**, **`ShipArtworkRecoveryTest`**, and
  **`ShipArtworkTimingTest`**: migrated to `AtomicFileReplacement.FileMover`,
  replacing fixed-`.new` directory-collision fault injection with `FileMover`
  injection and verifying preserved prior archives, missing data-directory
  creation, stale `.new` directory tolerance, intact recovery backup retention
  on failed rollback restoration, clean directory invariants (zero leftover
  `.tmp` / `.bak` files) across normal saves, fallback saves, failed
  installations, and failed quarantines.
- **`ShipArtworkToolTest`**: `migrationWriteFailureIsOperationalFailure` uses
  `ShipArtworkTool`'s package-private `FileMover` seam, verifying exit code `4`,
  `"status":"operational-failure"`, untouched legacy `icons.zip`, absent v2
  archive, and zero leftover sibling temporary or backup files.

Full verification requires a green `.\gradlew.bat clean build` on the installed
JDK 25.
