/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies single-file atomic replacement, rollback, cleanup, and validation
 * behavior through the public AtomicFileReplacement seam.
 */
class AtomicFileReplacementTest {

    @TempDir
    Path tempDir;

    /**
     * Checks whether a move request included the specified copy option.
     */
    private static boolean hasOption(CopyOption[] options, CopyOption expected) {
        for (CopyOption option : options) {
            if (option == expected) {
                return true;
            }
        }
        return false;
    }

    /**
     * Lists directory entry names in sorted order so tests can verify temporary
     * staging and backup files are cleaned up.
     */
    private static List<String> directoryEntryNames(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    /**
     * Replaces a regular file path with a non-empty directory so subsequent
     * Files.deleteIfExists or Files.copy overwrite attempts fail deterministically
     * with DirectoryNotEmptyException across operating systems.
     */
    private static void replaceWithNonEmptyDirectory(Path path) throws IOException {
        Files.deleteIfExists(path);
        Files.createDirectory(path);
        Files.writeString(path.resolve("blocker.txt"), "non-empty", StandardCharsets.UTF_8);
    }

    /**
     * Action executed while capturing log records from
     * AtomicFileReplacement's logger.
     */
    @FunctionalInterface
    private interface IoAction {
        void run() throws IOException;
    }

    /**
     * Custom checked exception verifying generic checked-exception propagation
     * through ContentWriter without wrapping.
     */
    private static final class CustomWriterException extends Exception {
        private CustomWriterException(String message) {
            super(message);
        }
    }

    /**
     * Runs {@code action} while capturing records logged to
     * {@link AtomicFileReplacement}'s logger and detaching the handler afterward.
     */
    private static List<LogRecord> captureLogRecords(IoAction action) throws IOException {
        List<LogRecord> records = new ArrayList<>();
        Logger logger = Logger.getLogger(AtomicFileReplacement.class.getName());
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        try {
            action.run();
        } finally {
            logger.removeHandler(handler);
        }
        return records;
    }

    /**
     * Verifies at least one captured log record was emitted at WARNING with a
     * thrown cause of {@code expectedCause}.
     */
    private static void assertLoggedWarning(
            List<LogRecord> records,
            Class<? extends Throwable> expectedCause,
            String message) {
        assertTrue(
                records.stream().anyMatch(record -> record.getLevel() == Level.WARNING
                        && expectedCause.isInstance(record.getThrown())),
                message);
    }

    /**
     * Locates the sole sibling staging file created for {@code target} in its
     * parent directory.
     */
    private static Path findSingleStagingFile(Path target) throws IOException {
        Path parent = target.getParent();
        String prefix = "." + target.getFileName() + "-";
        List<String> matches = directoryEntryNames(parent).stream()
                .filter(name -> name.startsWith(prefix) && name.endsWith(".tmp"))
                .toList();
        assertEquals(1, matches.size(), "Expected one sibling staging file for " + target.getFileName());
        return parent.resolve(matches.getFirst());
    }

    /**
     * Throws a scripted IOException, RuntimeException, or Error from a FileMover
     * seam without wrapping.
     */
    private static void throwMoveFailure(Throwable failure) throws IOException {
        switch (failure) {
            case IOException io -> throw io;
            case RuntimeException runtime -> throw runtime;
            case Error error -> throw error;
            default -> throw new IllegalArgumentException("Unsupported FileMover failure: " + failure);
        }
    }

    /**
     * Writes partial bytes, closes the staging stream so the path can be replaced
     * on Windows, obstructs the sibling staging path with a non-empty directory,
     * and throws {@code primary}, verifying the cleanup DirectoryNotEmptyException
     * attaches as suppressed without masking {@code primary} or altering live bytes.
     */
    private <E extends Exception> void assertWriterStagingCleanupSuppressed(
            String fileName,
            Class<E> failureType,
            E primary) throws IOException {
        Path target = Files.writeString(tempDir.resolve(fileName), "original", StandardCharsets.UTF_8);
        AtomicReference<Path> obstructedStaging = new AtomicReference<>();

        E thrown = assertThrows(
                failureType,
                () -> AtomicFileReplacement.<E>replace(target, output -> {
                    output.write("partial".getBytes(StandardCharsets.UTF_8));
                    output.close();
                    Path stagingFile = findSingleStagingFile(target);
                    replaceWithNonEmptyDirectory(stagingFile);
                    obstructedStaging.set(stagingFile);
                    throw primary;
                }));

        assertSame(primary, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertInstanceOf(DirectoryNotEmptyException.class, thrown.getSuppressed()[0]);
        assertEquals("original", Files.readString(target, StandardCharsets.UTF_8));
        assertTrue(Files.isDirectory(obstructedStaging.get()));
    }

    /**
     * Obstructs the staging file during FileMover execution, throws
     * {@code primary}, and verifies {@code primary} propagates unmasked with a
     * suppressed DirectoryNotEmptyException while preserving the live file.
     */
    private <T extends Throwable> void assertMoveStagingCleanupSuppressed(
            String fileName,
            Class<T> failureType,
            T primary) throws IOException {
        Path target = Files.writeString(tempDir.resolve(fileName), "original", StandardCharsets.UTF_8);

        T thrown = assertThrows(
                failureType,
                () -> AtomicFileReplacement.replace(
                        target,
                        output -> output.write("new".getBytes(StandardCharsets.UTF_8)),
                        (source, destination, options) -> {
                            replaceWithNonEmptyDirectory(source);
                            throwMoveFailure(primary);
                        }));

        assertSame(primary, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertInstanceOf(DirectoryNotEmptyException.class, thrown.getSuppressed()[0]);
        assertEquals("original", Files.readString(target, StandardCharsets.UTF_8));
    }

    /**
     * Triggers non-atomic fallback via {@code atomicTrigger}, corrupts the live
     * target before throwing {@code moveFailure}, and verifies prior bytes are
     * restored with all temporary and backup files removed.
     */
    private <T extends Throwable> void assertFallbackMoveFailureRestoresPriorBytes(
            String fileName,
            AtomicFileReplacement.FileMover atomicTrigger,
            Class<T> failureType,
            T moveFailure) throws IOException {
        Path target = Files.writeString(tempDir.resolve(fileName), "known-good", StandardCharsets.UTF_8);

        T thrown = assertThrows(
                failureType,
                () -> AtomicFileReplacement.replace(
                        target,
                        output -> output.write("replacement".getBytes(StandardCharsets.UTF_8)),
                        (source, destination, options) -> {
                            if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                                atomicTrigger.move(source, destination, options);
                            }
                            Files.writeString(destination, "corrupted-partial", StandardCharsets.UTF_8);
                            throwMoveFailure(moveFailure);
                        }));

        assertSame(moveFailure, thrown);
        assertEquals(0, thrown.getSuppressed().length);
        assertEquals("known-good", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of(fileName), directoryEntryNames(tempDir));
    }

    /**
     * Verifies atomic replacement writes exact bytes to a brand-new target file
     * and leaves no sibling staging or backup files behind.
     */
    @Test
    void atomicReplaceCreatesNewTargetAndLeavesNoTemporaryFiles() throws IOException {
        Path target = tempDir.resolve("new-file.dat");
        byte[] expected = "fresh-content".getBytes(StandardCharsets.UTF_8);

        AtomicFileReplacement.replace(target, output -> output.write(expected));

        assertArrayEquals(expected, Files.readAllBytes(target));
        assertEquals(List.of("new-file.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies atomic replacement overwrites an existing target file with exact
     * bytes and leaves no sibling staging or backup files behind.
     */
    @Test
    void atomicReplaceOverwritesExistingTargetAndLeavesNoTemporaryFiles() throws IOException {
        Path target = tempDir.resolve("existing.dat");
        Files.writeString(target, "previous-content", StandardCharsets.UTF_8);
        byte[] expected = "updated-content".getBytes(StandardCharsets.UTF_8);

        AtomicFileReplacement.replace(target, output -> output.write(expected));

        assertArrayEquals(expected, Files.readAllBytes(target));
        assertEquals(List.of("existing.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies the staging OutputStream is closed and complete staged bytes are
     * visible on disk before the FileMover is invoked.
     */
    @Test
    void stagingStreamIsClosedBeforeMoveExecutes() throws IOException {
        Path target = tempDir.resolve("closed-before-move.dat");
        byte[] expected = "complete-staged-payload".getBytes(StandardCharsets.UTF_8);
        AtomicReference<OutputStream> capturedStream = new AtomicReference<>();
        AtomicBoolean moverRan = new AtomicBoolean();

        AtomicFileReplacement.replace(
                target,
                output -> {
                    capturedStream.set(output);
                    output.write(expected);
                },
                (source, destination, options) -> {
                    moverRan.set(true);
                    assertEquals(tempDir, source.getParent());
                    String stagedName = source.getFileName().toString();
                    assertTrue(stagedName.startsWith(".closed-before-move.dat-"));
                    assertTrue(stagedName.endsWith(".tmp"));
                    assertArrayEquals(expected, Files.readAllBytes(source));
                    assertThrows(IOException.class, () -> capturedStream.get().write(0));
                    Files.move(source, destination, options);
                });

        assertTrue(moverRan.get());
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertEquals(List.of("closed-before-move.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies null target, writer, and fileMover arguments are rejected upfront
     * with NullPointerException before touching the filesystem.
     */
    @Test
    void rejectsNullArgumentsWithoutTouchingFilesystem() throws IOException {
        Path existing = Files.writeString(tempDir.resolve("untouched.dat"), "keep", StandardCharsets.UTF_8);
        AtomicBoolean writerCalled = new AtomicBoolean();
        AtomicBoolean moverCalled = new AtomicBoolean();
        AtomicFileReplacement.ContentWriter<RuntimeException> writer = output -> {
            writerCalled.set(true);
            output.write(1);
        };
        AtomicFileReplacement.FileMover mover = (source, destination, options) -> {
            moverCalled.set(true);
            Files.move(source, destination, options);
        };

        assertThrows(NullPointerException.class, () -> AtomicFileReplacement.replace(null, writer));
        assertThrows(NullPointerException.class, () -> AtomicFileReplacement.replace(null, writer, mover));
        assertThrows(NullPointerException.class, () -> AtomicFileReplacement.replace(existing, null));
        assertThrows(NullPointerException.class, () -> AtomicFileReplacement.replace(existing, null, mover));
        assertThrows(NullPointerException.class, () -> AtomicFileReplacement.replace(existing, writer, null));

        assertFalse(writerCalled.get());
        assertFalse(moverCalled.get());
        assertEquals("keep", Files.readString(existing, StandardCharsets.UTF_8));
        assertEquals(List.of("untouched.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies filesystem roots and empty target paths lacking a valid filename or
     * parent directory are rejected upfront with IllegalArgumentException before
     * invoking the writer or mover.
     */
    @Test
    void rejectsFilesystemRootAndEmptyTargetPathsWithoutTouchingFilesystem() {
        Path root = tempDir.toAbsolutePath().getRoot();
        assertNotNull(root);
        Path empty = Path.of("");
        AtomicBoolean writerCalled = new AtomicBoolean();
        AtomicBoolean moverCalled = new AtomicBoolean();
        AtomicFileReplacement.ContentWriter<RuntimeException> writer = output -> {
            writerCalled.set(true);
            output.write(1);
        };
        AtomicFileReplacement.FileMover mover = (source, destination, options) -> {
            moverCalled.set(true);
            Files.move(source, destination, options);
        };

        assertThrows(IllegalArgumentException.class, () -> AtomicFileReplacement.replace(root, writer));
        assertThrows(IllegalArgumentException.class, () -> AtomicFileReplacement.replace(root, writer, mover));
        assertThrows(IllegalArgumentException.class, () -> AtomicFileReplacement.replace(empty, writer));
        assertThrows(IllegalArgumentException.class, () -> AtomicFileReplacement.replace(empty, writer, mover));

        assertFalse(writerCalled.get());
        assertFalse(moverCalled.get());
    }

    /**
     * Verifies single-component relative targets stage in the target's absolute
     * parent directory while preserving the caller's exact target Path for
     * FileMover, and single-character filenames satisfy createTempFile's prefix
     * length minimum.
     */
    @Test
    void resolvesRelativeSingleComponentTargetAndSupportsSingleCharFilename() throws IOException {
        Path relativeTarget = Path.of("atomic-replace-relative-" + UUID.randomUUID() + ".tmp");
        Path expectedParent = relativeTarget.toAbsolutePath().getParent();
        byte[] expected = "relative-bytes".getBytes(StandardCharsets.UTF_8);
        AtomicReference<Path> seenTarget = new AtomicReference<>();
        AtomicReference<Path> seenSourceParent = new AtomicReference<>();
        byte[] installedBytes;

        try {
            AtomicFileReplacement.replace(
                    relativeTarget,
                    output -> output.write(expected),
                    (source, destination, options) -> {
                        seenTarget.set(destination);
                        seenSourceParent.set(source.getParent());
                        Files.move(source, destination, options);
                    });
            installedBytes = Files.readAllBytes(relativeTarget);
        } finally {
            Files.deleteIfExists(relativeTarget);
        }

        assertSame(relativeTarget, seenTarget.get());
        assertEquals(expectedParent, seenSourceParent.get());
        assertArrayEquals(expected, installedBytes);

        Path singleCharTarget = tempDir.resolve("a");
        AtomicFileReplacement.replace(singleCharTarget, output -> output.write(expected));
        assertArrayEquals(expected, Files.readAllBytes(singleCharTarget));
        assertEquals(List.of("a"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies missing parent directories fail fast without being created
     * implicitly.
     */
    @Test
    void failsFastWithoutCreatingMissingParentDirectory() throws IOException {
        Path missingParent = tempDir.resolve("missing-parent");
        Path target = missingParent.resolve("target.dat");
        AtomicBoolean writerCalled = new AtomicBoolean();

        assertThrows(
                NoSuchFileException.class,
                () -> AtomicFileReplacement.replace(target, output -> {
                    writerCalled.set(true);
                    output.write(1);
                }));

        assertFalse(writerCalled.get());
        assertFalse(Files.exists(missingParent));
        assertEquals(List.of(), directoryEntryNames(tempDir));
    }

    /**
     * Verifies a mid-stream IOException from ContentWriter propagates unmasked,
     * preserves existing target bytes, and deletes the staging file.
     */
    @Test
    void writerIoExceptionPreservesTargetAndCleansUpStagingFile() throws IOException {
        Path target = Files.writeString(tempDir.resolve("live.dat"), "original", StandardCharsets.UTF_8);
        IOException writerFailure = new IOException("disk full mid-stream");

        IOException thrown = assertThrows(
                IOException.class,
                () -> AtomicFileReplacement.replace(target, output -> {
                    output.write("partial".getBytes(StandardCharsets.UTF_8));
                    throw writerFailure;
                }));

        assertSame(writerFailure, thrown);
        assertEquals("original", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("live.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies a custom checked exception from ContentWriter propagates directly
     * without wrapping, preserves existing target bytes, and deletes the staging
     * file.
     */
    @Test
    void writerCheckedExceptionPropagatesUnmaskedAndCleansUpStagingFile() throws IOException {
        Path target = Files.writeString(tempDir.resolve("checked.dat"), "original", StandardCharsets.UTF_8);
        CustomWriterException writerFailure = new CustomWriterException("marshal failed");

        CustomWriterException thrown = assertThrows(
                CustomWriterException.class,
                () -> AtomicFileReplacement.replace(target, output -> {
                    output.write("partial".getBytes(StandardCharsets.UTF_8));
                    throw writerFailure;
                }));

        assertSame(writerFailure, thrown);
        assertEquals("original", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("checked.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies a RuntimeException from ContentWriter propagates unmasked,
     * preserves existing target bytes, and deletes the staging file.
     */
    @Test
    void writerRuntimeExceptionPreservesTargetAndCleansUpStagingFile() throws IOException {
        Path target = Files.writeString(tempDir.resolve("runtime.dat"), "original", StandardCharsets.UTF_8);
        IllegalStateException writerFailure = new IllegalStateException("unexpected encoder state");

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> AtomicFileReplacement.replace(target, output -> {
                    output.write("partial".getBytes(StandardCharsets.UTF_8));
                    throw writerFailure;
                }));

        assertSame(writerFailure, thrown);
        assertEquals("original", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("runtime.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies staging cleanup IOException during mid-stream ContentWriter
     * failures (IOException, custom checked E, and RuntimeException) attaches as
     * a suppressed exception without masking the writer's primary exception or
     * altering existing target bytes.
     */
    @Test
    void writerStagingCleanupFailureAttachesAsSuppressedWithoutMaskingPrimaryException() throws IOException {
        assertWriterStagingCleanupSuppressed(
                "writer-suppress-io.dat", IOException.class, new IOException("mid-stream write failure"));
        assertWriterStagingCleanupSuppressed(
                "writer-suppress-checked.dat",
                CustomWriterException.class,
                new CustomWriterException("mid-stream checked failure"));
        assertWriterStagingCleanupSuppressed(
                "writer-suppress-runtime.dat",
                IllegalStateException.class,
                new IllegalStateException("mid-stream runtime failure"));
    }

    /**
     * Verifies staging cleanup IOException is attached as a suppressed exception
     * rather than masking a propagating IOException, RuntimeException, or Error.
     */
    @Test
    void stagingCleanupFailureAttachesAsSuppressedWithoutMaskingPrimaryThrowable() throws IOException {
        assertMoveStagingCleanupSuppressed(
                "suppress-io.dat", IOException.class, new IOException("primary move failure"));
        assertMoveStagingCleanupSuppressed(
                "suppress-runtime.dat",
                IllegalStateException.class,
                new IllegalStateException("primary runtime failure"));
        assertMoveStagingCleanupSuppressed(
                "suppress-error.dat", AssertionError.class, new AssertionError("primary fatal error"));
    }

    /**
     * Verifies a staging cleanup IOException after a successful replacement logs
     * a WARNING via java.util.logging.Logger without failing the replacement.
     */
    @Test
    void postSuccessStagingCleanupFailureLogsWarningAndSucceeds() throws IOException {
        Path target = tempDir.resolve("warn-staging.dat");
        byte[] expected = "installed-bytes".getBytes(StandardCharsets.UTF_8);

        List<LogRecord> records = captureLogRecords(() -> AtomicFileReplacement.replace(
                target,
                output -> output.write(expected),
                (source, destination, options) -> {
                    Files.write(destination, Files.readAllBytes(source));
                    replaceWithNonEmptyDirectory(source);
                }));

        assertArrayEquals(expected, Files.readAllBytes(target));
        assertLoggedWarning(
                records,
                DirectoryNotEmptyException.class,
                "Expected a WARNING log carrying the staging cleanup IOException");
    }

    /**
     * Verifies AtomicMoveNotSupportedException falls back directly to
     * REPLACE_EXISTING without creating a backup when the target does not exist.
     */
    @Test
    void atomicMoveNotSupportedFallsBackDirectlyWhenTargetIsAbsent() throws IOException {
        Path target = tempDir.resolve("absent-atomic.dat");
        byte[] expected = "new-fallback-bytes".getBytes(StandardCharsets.UTF_8);
        AtomicInteger atomicAttempts = new AtomicInteger();
        AtomicInteger fallbackAttempts = new AtomicInteger();
        AtomicBoolean backupSeen = new AtomicBoolean();

        AtomicFileReplacement.replace(
                target,
                output -> output.write(expected),
                (source, destination, options) -> {
                    if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                        atomicAttempts.incrementAndGet();
                        throw new AtomicMoveNotSupportedException(
                                source.toString(), destination.toString(), "unsupported");
                    }
                    fallbackAttempts.incrementAndGet();
                    assertTrue(hasOption(options, StandardCopyOption.REPLACE_EXISTING));
                    backupSeen.set(directoryEntryNames(tempDir).stream().anyMatch(name -> name.endsWith(".bak")));
                    Files.move(source, destination, options);
                });

        assertEquals(1, atomicAttempts.get());
        assertEquals(1, fallbackAttempts.get());
        assertFalse(backupSeen.get());
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertEquals(List.of("absent-atomic.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies FileAlreadyExistsException falls back directly to REPLACE_EXISTING
     * without creating a backup when the target does not exist.
     */
    @Test
    void fileAlreadyExistsFallsBackDirectlyWhenTargetIsAbsent() throws IOException {
        Path target = tempDir.resolve("absent-exists.dat");
        byte[] expected = "new-fallback-bytes".getBytes(StandardCharsets.UTF_8);
        AtomicInteger atomicAttempts = new AtomicInteger();
        AtomicInteger fallbackAttempts = new AtomicInteger();
        AtomicBoolean backupSeen = new AtomicBoolean();

        AtomicFileReplacement.replace(
                target,
                output -> output.write(expected),
                (source, destination, options) -> {
                    if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                        atomicAttempts.incrementAndGet();
                        throw new FileAlreadyExistsException(destination.toString());
                    }
                    fallbackAttempts.incrementAndGet();
                    assertTrue(hasOption(options, StandardCopyOption.REPLACE_EXISTING));
                    backupSeen.set(directoryEntryNames(tempDir).stream().anyMatch(name -> name.endsWith(".bak")));
                    Files.move(source, destination, options);
                });

        assertEquals(1, atomicAttempts.get());
        assertEquals(1, fallbackAttempts.get());
        assertFalse(backupSeen.get());
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertEquals(List.of("absent-exists.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies AtomicMoveNotSupportedException backs up an existing target into a
     * unique sibling .bak file before non-atomic replacement and removes both .tmp
     * and .bak afterward.
     */
    @Test
    void atomicMoveNotSupportedFallsBackWithBackupWhenTargetExists() throws IOException {
        Path target = Files.writeString(tempDir.resolve("existing-atomic.dat"), "old-bytes", StandardCharsets.UTF_8);
        byte[] expected = "replacement-bytes".getBytes(StandardCharsets.UTF_8);
        AtomicReference<String> backupName = new AtomicReference<>();
        AtomicReference<String> backupContents = new AtomicReference<>();

        AtomicFileReplacement.replace(
                target,
                output -> output.write(expected),
                (source, destination, options) -> {
                    if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                        throw new AtomicMoveNotSupportedException(
                                source.toString(), destination.toString(), "unsupported");
                    }
                    List<String> backups = directoryEntryNames(tempDir).stream()
                            .filter(name -> name.endsWith(".bak"))
                            .toList();
                    assertEquals(1, backups.size());
                    backupName.set(backups.getFirst());
                    backupContents.set(Files.readString(tempDir.resolve(backups.getFirst()), StandardCharsets.UTF_8));
                    Files.move(source, destination, options);
                });

        assertNotNull(backupName.get());
        assertTrue(backupName.get().startsWith(".existing-atomic.dat-"));
        assertTrue(backupName.get().endsWith(".bak"));
        assertEquals("old-bytes", backupContents.get());
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertEquals(List.of("existing-atomic.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies FileAlreadyExistsException backs up an existing target into a
     * unique sibling .bak file before non-atomic replacement and cleans up all
     * temporary and backup files afterward.
     */
    @Test
    void fileAlreadyExistsFallsBackWithBackupWhenTargetExists() throws IOException {
        Path target = Files.writeString(tempDir.resolve("existing-exists.dat"), "old-bytes", StandardCharsets.UTF_8);
        byte[] expected = "replacement-bytes".getBytes(StandardCharsets.UTF_8);
        AtomicReference<String> backupContents = new AtomicReference<>();

        AtomicFileReplacement.replace(
                target,
                output -> output.write(expected),
                (source, destination, options) -> {
                    if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                        throw new FileAlreadyExistsException(destination.toString());
                    }
                    List<String> backups = directoryEntryNames(tempDir).stream()
                            .filter(name -> name.endsWith(".bak"))
                            .toList();
                    assertEquals(1, backups.size());
                    backupContents.set(Files.readString(tempDir.resolve(backups.getFirst()), StandardCharsets.UTF_8));
                    Files.move(source, destination, options);
                });

        assertEquals("old-bytes", backupContents.get());
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertEquals(List.of("existing-exists.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies a backup-copy IOException cleans up both the partial sibling .bak
     * file and the .tmp staging file while leaving the existing target untouched.
     */
    @Test
    void backupCopyFailureCleansUpPartialBackupAndStagingFiles() throws IOException {
        Path target = Files.writeString(tempDir.resolve("locked-target.dat"), "original-bytes", StandardCharsets.UTF_8);
        AtomicBoolean fallbackMoveReached = new AtomicBoolean();
        AtomicFileReplacement.FileMover forceFallback = (source, destination, options) -> {
            if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                throw new AtomicMoveNotSupportedException(
                        source.toString(), destination.toString(), "unsupported");
            }
            fallbackMoveReached.set(true);
            Files.move(source, destination, options);
        };

        boolean posix = Files.getFileAttributeView(target, PosixFileAttributeView.class) != null;
        if (posix) {
            Files.setPosixFilePermissions(target, Set.of(PosixFilePermission.OWNER_WRITE));
            try {
                assertThrows(
                        IOException.class,
                        () -> AtomicFileReplacement.replace(
                                target,
                                output -> output.write("replacement".getBytes(StandardCharsets.UTF_8)),
                                forceFallback));
            } finally {
                Files.setPosixFilePermissions(
                        target, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            }
        } else {
            try (FileChannel channel = FileChannel.open(
                    target, StandardOpenOption.READ, StandardOpenOption.WRITE);
                 FileLock ignored = channel.lock()) {
                assertThrows(
                        IOException.class,
                        () -> AtomicFileReplacement.replace(
                                target,
                                output -> output.write("replacement".getBytes(StandardCharsets.UTF_8)),
                                forceFallback));
            }
        }

        assertFalse(fallbackMoveReached.get());
        assertEquals("original-bytes", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("locked-target.dat"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies an IOException during non-atomic fallback replacement restores the
     * prior bytes from backup and cleans up both .tmp and .bak files.
     */
    @Test
    void fallbackMoveIoExceptionRestoresPriorBytesAndCleansUp() throws IOException {
        assertFallbackMoveFailureRestoresPriorBytes(
                "rollback-io.dat",
                (source, destination, options) -> {
                    throw new AtomicMoveNotSupportedException(
                            source.toString(), destination.toString(), "unsupported");
                },
                IOException.class,
                new IOException("non-atomic move failed"));
    }

    /**
     * Verifies a RuntimeException during non-atomic fallback replacement restores
     * the prior bytes from backup and cleans up both .tmp and .bak files.
     */
    @Test
    void fallbackMoveRuntimeExceptionRestoresPriorBytesAndCleansUp() throws IOException {
        assertFallbackMoveFailureRestoresPriorBytes(
                "rollback-runtime.dat",
                (source, destination, options) -> {
                    throw new FileAlreadyExistsException(destination.toString());
                },
                IllegalStateException.class,
                new IllegalStateException("provider runtime failure"));
    }

    /**
     * Verifies an Error during non-atomic fallback replacement still restores the
     * prior bytes from backup and cleans up both .tmp and .bak files.
     */
    @Test
    void fallbackMoveErrorRestoresPriorBytesAndCleansUp() throws IOException {
        assertFallbackMoveFailureRestoresPriorBytes(
                "rollback-error.dat",
                (source, destination, options) -> {
                    throw new AtomicMoveNotSupportedException(
                            source.toString(), destination.toString(), "unsupported");
                },
                AssertionError.class,
                new AssertionError("provider fatal error"));
    }

    /**
     * Verifies a rollback-restoration failure attaches the restoration failure as
     * suppressed on the installation failure, retains the intact sibling .bak file
     * on disk as recovery evidence, and removes the .tmp staging file.
     */
    @Test
    void rollbackRestorationFailureRetainsBackupAndAttachesSuppressedException() throws IOException {
        Path target = Files.writeString(tempDir.resolve("restore-fail.dat"), "recovery-bytes", StandardCharsets.UTF_8);
        IOException installFailure = new IOException("fallback move failed");

        IOException thrown = assertThrows(
                IOException.class,
                () -> AtomicFileReplacement.replace(
                        target,
                        output -> output.write("replacement".getBytes(StandardCharsets.UTF_8)),
                        (source, destination, options) -> {
                            if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                                throw new AtomicMoveNotSupportedException(
                                        source.toString(), destination.toString(), "unsupported");
                            }
                            replaceWithNonEmptyDirectory(destination);
                            throw installFailure;
                        }));

        assertSame(installFailure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertInstanceOf(DirectoryNotEmptyException.class, thrown.getSuppressed()[0]);
        List<String> entries = directoryEntryNames(tempDir);
        assertFalse(entries.stream().anyMatch(name -> name.endsWith(".tmp")));
        List<String> backups = entries.stream().filter(name -> name.endsWith(".bak")).toList();
        assertEquals(1, backups.size());
        assertTrue(backups.getFirst().startsWith(".restore-fail.dat-"));
        assertEquals(
                "recovery-bytes",
                Files.readString(tempDir.resolve(backups.getFirst()), StandardCharsets.UTF_8));
    }

    /**
     * Verifies a post-success .bak deletion failure logs a WARNING via
     * java.util.logging.Logger while succeeding with the newly installed target
     * bytes intact.
     */
    @Test
    void postSuccessBackupDeleteFailureLogsWarningAndSucceeds() throws IOException {
        Path target = Files.writeString(tempDir.resolve("warn-backup.dat"), "old-bytes", StandardCharsets.UTF_8);
        byte[] expected = "new-installed-bytes".getBytes(StandardCharsets.UTF_8);

        List<LogRecord> records = captureLogRecords(() -> AtomicFileReplacement.replace(
                target,
                output -> output.write(expected),
                (source, destination, options) -> {
                    if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                        throw new AtomicMoveNotSupportedException(
                                source.toString(), destination.toString(), "unsupported");
                    }
                    List<String> backups = directoryEntryNames(tempDir).stream()
                            .filter(name -> name.endsWith(".bak"))
                            .toList();
                    assertEquals(1, backups.size());
                    replaceWithNonEmptyDirectory(tempDir.resolve(backups.getFirst()));
                    Files.move(source, destination, options);
                }));

        assertArrayEquals(expected, Files.readAllBytes(target));
        assertFalse(directoryEntryNames(tempDir).stream().anyMatch(name -> name.endsWith(".tmp")));
        assertLoggedWarning(
                records,
                DirectoryNotEmptyException.class,
                "Expected a WARNING log carrying the backup cleanup IOException");
    }

    /**
     * Verifies concurrent atomic and fallback replacements sharing one directory
     * never collide on sibling staging or backup filenames and leave zero
     * temporary files behind.
     */
    @Test
    void concurrentSameDirectoryReplacementsAvoidTempAndBackupCollisions() throws Exception {
        int workerCount = 8;
        int iterations = 20;
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        List<String> expectedFiles = new ArrayList<>(workerCount);
        for (int workerIndex = 0; workerIndex < workerCount; workerIndex++) {
            expectedFiles.add("worker-" + workerIndex + ".dat");
        }
        expectedFiles.sort(String::compareTo);

        try (ExecutorService executor = Executors.newFixedThreadPool(workerCount)) {
            List<Future<?>> futures = new ArrayList<>(workerCount);
            for (int workerIndex = 0; workerIndex < workerCount; workerIndex++) {
                final int workerId = workerIndex;
                final Path workerTarget = tempDir.resolve("worker-" + workerId + ".dat");
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    for (int iteration = 0; iteration < iterations; iteration++) {
                        String payload = "worker-" + workerId + "-iter-" + iteration;
                        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
                        if ((iteration % 2) == 0) {
                            AtomicFileReplacement.replace(workerTarget, output -> output.write(bytes));
                        } else {
                            AtomicFileReplacement.replace(
                                    workerTarget,
                                    output -> output.write(bytes),
                                    (source, destination, options) -> {
                                        if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                                            throw new AtomicMoveNotSupportedException(
                                                    source.toString(), destination.toString(), "fallback");
                                        }
                                        Files.move(source, destination, options);
                                    });
                        }
                        assertEquals(payload, Files.readString(workerTarget, StandardCharsets.UTF_8));
                    }
                    return null;
                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        assertEquals(expectedFiles, directoryEntryNames(tempDir));
    }
}
