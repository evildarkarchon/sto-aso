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

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Replaces a single file by staging complete content into a unique sibling
 * temporary file, closing the staging stream before moving, and installing the
 * staged file atomically with backup-and-rollback fallback when atomic moves
 * are unavailable.
 */
public final class AtomicFileReplacement {

    private static final Logger LOGGER = Logger.getLogger(AtomicFileReplacement.class.getName());

    private AtomicFileReplacement() {
    }

    /**
     * Stages and replaces {@code target} using {@link Files#move}.
     *
     * @param target destination file path to create or replace
     * @param writer content writer invoked against the staging stream
     * @param <E>    additional checked exception type thrown by {@code writer}
     * @throws IOException              if staging, moving, or rollback fails
     * @throws E                        if {@code writer} throws its checked exception
     * @throws NullPointerException     if {@code target} or {@code writer} is null
     * @throws IllegalArgumentException if {@code target} does not name a file in a
     *                                  parent directory
     */
    public static <E extends Exception> void replace(Path target, ContentWriter<E> writer) throws IOException, E {
        replace(target, writer, Files::move);
    }

    /**
     * Stages and replaces {@code target} using the supplied move operation.
     *
     * @param target    destination file path to create or replace
     * @param writer    content writer invoked against the staging stream
     * @param fileMover filesystem move operation used to install the staged file
     * @param <E>       additional checked exception type thrown by {@code writer}
     * @throws IOException              if staging, moving, or rollback fails
     * @throws E                        if {@code writer} throws its checked exception
     * @throws NullPointerException     if {@code target}, {@code writer}, or
     *                                  {@code fileMover} is null
     * @throws IllegalArgumentException if {@code target} does not name a file in a
     *                                  parent directory
     */
    public static <E extends Exception> void replace(Path target, ContentWriter<E> writer, FileMover fileMover)
            throws IOException, E {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(fileMover, "fileMover");

        Path fileName = target.getFileName();
        Path parent = target.getParent() != null ? target.getParent() : target.toAbsolutePath().getParent();
        if (fileName == null || fileName.toString().isEmpty() || parent == null) {
            throw new IllegalArgumentException("Target path must name a file in a parent directory: " + target);
        }

        String prefix = "." + fileName + "-";
        Path stagingFile = null;
        Throwable failure = null;
        try {
            stagingFile = Files.createTempFile(parent, prefix, ".tmp");
            try (OutputStream output = Files.newOutputStream(stagingFile)) {
                writer.write(output);
            }
            try {
                fileMover.move(
                        stagingFile,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException unsupported) {
                installWithRollback(parent, prefix, stagingFile, target, fileMover);
            }
        } catch (Throwable cause) {
            failure = cause;
            throw cause;
        } finally {
            if (stagingFile != null) {
                try {
                    Files.deleteIfExists(stagingFile);
                } catch (IOException cleanupFailure) {
                    if (failure != null) {
                        failure.addSuppressed(cleanupFailure);
                    } else {
                        LOGGER.log(Level.WARNING,
                                "Cannot remove staging file: " + stagingFile,
                                cleanupFailure);
                    }
                }
            }
        }
    }

    /**
     * Installs the completed staging file non-atomically while retaining a
     * restorable sibling backup whenever an existing target file is present. If
     * restoration itself fails, the prior bytes remain at the sibling backup path.
     *
     * @param parent      parent directory receiving sibling backup files
     * @param prefix      sibling temporary filename prefix derived from {@code target}
     * @param stagingFile completed staged replacement file
     * @param target      destination path passed to {@code fileMover}
     * @param fileMover   filesystem move operation
     * @throws IOException if installing the replacement fails
     */
    private static void installWithRollback(
            Path parent,
            String prefix,
            Path stagingFile,
            Path target,
            FileMover fileMover) throws IOException {
        if (Files.notExists(target)) {
            fileMover.move(stagingFile, target, StandardCopyOption.REPLACE_EXISTING);
            return;
        }

        Path backup = Files.createTempFile(parent, prefix, ".bak");
        try {
            // Finish the backup before allowing a non-atomic provider to touch the live file.
            Files.copy(target, backup,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        } catch (Throwable backupFailure) {
            try {
                Files.deleteIfExists(backup);
            } catch (IOException cleanupFailure) {
                backupFailure.addSuppressed(cleanupFailure);
            }
            throw backupFailure;
        }

        try {
            fileMover.move(stagingFile, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable installationFailure) {
            try {
                Files.copy(backup, target,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            } catch (Throwable restorationFailure) {
                // Retain the sibling backup when even restoring known-good bytes is unavailable.
                installationFailure.addSuppressed(restorationFailure);
                throw installationFailure;
            }
            try {
                Files.deleteIfExists(backup);
            } catch (IOException cleanupFailure) {
                // A redundant backup is safer than obscuring the original installation failure.
                installationFailure.addSuppressed(cleanupFailure);
            }
            throw installationFailure;
        }

        try {
            Files.deleteIfExists(backup);
        } catch (IOException cleanupFailure) {
            // The newly installed file is valid; leftover rollback evidence is nonfatal.
            LOGGER.log(Level.WARNING,
                    "Cannot remove backup file: " + backup,
                    cleanupFailure);
        }
    }

    /**
     * Writes complete replacement bytes to a module-owned staging stream.
     *
     * @param <E> checked exception type propagated directly from the writer
     */
    @FunctionalInterface
    public interface ContentWriter<E extends Exception> {
        /**
         * Writes complete replacement bytes to {@code output}.
         *
         * @param output staging stream owned and closed by
         *               {@link AtomicFileReplacement}
         * @throws IOException if writing to {@code output} fails
         * @throws E           if encoding or marshalling fails
         */
        void write(OutputStream output) throws IOException, E;
    }

    /**
     * Moves a file using filesystem-provider copy options.
     */
    @FunctionalInterface
    public interface FileMover {
        /**
         * Moves {@code source} to {@code target} with the requested copy options.
         *
         * @param source  source file path
         * @param target  destination file path
         * @param options provider move options
         * @throws IOException if the move fails
         */
        void move(Path source, Path target, CopyOption... options) throws IOException;
    }
}
