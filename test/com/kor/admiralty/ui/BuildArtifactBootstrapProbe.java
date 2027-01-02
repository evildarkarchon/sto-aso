/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.AppSession;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.scene.image.Image;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Two-phase child-JVM probe verifying real code-source resolution, pre-FX
 * {@link AppSession} bootstrap, and OpenJFX 27 Headless Glass
 * {@link ShipArtwork#forShip(Ship, ShipArtwork.Presentation)} delivery.
 */
public final class BuildArtifactBootstrapProbe {

    private BuildArtifactBootstrapProbe() {
    }

    /**
     * Executes Phase 1 (pre-FX directory resolution and {@link AppSession} open
     * without background refresh) followed by Phase 2 (Headless Glass startup,
     * FX-thread {@code forShip(ship, GENERIC)} verifying a 64x64 {@link Image},
     * idempotent session close, and clean {@link Platform#exit()}).
     *
     * @param args expected executable directory followed by expected GameData directory
     * @throws Exception if paths cannot be resolved, bootstrap fails, or FX verification fails
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException(
                    "Expected executable-directory and GameData-directory arguments.");
        }

        // Phase 1: pre-FX path resolution and headless AppSession bootstrap.
        Path workingDirectory = Path.of(System.getProperty("user.dir")).toRealPath();
        Path expectedExecutableDirectory = Path.of(args[0]).toRealPath();
        Path expectedDataDirectory = Path.of(args[1]).toRealPath();
        Path executableDirectory = AppBootstrap
                .candidateExecutableDirectory(workingDirectory)
                .toRealPath();

        if (!expectedExecutableDirectory.equals(executableDirectory)) {
            throw new AssertionError(
                    "Expected executable directory " + expectedExecutableDirectory
                            + " but resolved " + executableDirectory + ".");
        }

        try (AppSession session = new AppBootstrap(executableDirectory, workingDirectory)
                .openSessionWithoutRefresh()) {
            Path dataDirectory = session.dataDirectory().toRealPath();
            if (!expectedDataDirectory.equals(dataDirectory)) {
                throw new AssertionError(
                        "Expected GameData directory " + expectedDataDirectory
                                + " but resolved " + dataDirectory + ".");
            }
            Ship ship = session.gameData().ships().iterator().next();

            // Phase 2: Headless Glass startup and FX-thread ShipArtwork verification.
            CountDownLatch completed = new CountDownLatch(1);
            AtomicReference<Throwable> fxFailure = new AtomicReference<>();
            Platform.startup(() -> {
                try {
                    ReadOnlyObjectProperty<Image> property =
                            session.shipArtwork().forShip(ship, ShipArtwork.Presentation.GENERIC);
                    if (property == null) {
                        throw new AssertionError("Bootstrapped Ship Artwork returned no generic property.");
                    }
                    Image image = property.get();
                    if (image == null) {
                        throw new AssertionError("Bootstrapped Ship Artwork property contained no Image.");
                    }
                    if (image.getWidth() != 64.0 || image.getHeight() != 64.0) {
                        throw new AssertionError(
                                "Expected 64x64 Ship Artwork image but got "
                                        + image.getWidth() + "x" + image.getHeight());
                    }
                } catch (Throwable failure) {
                    fxFailure.set(failure);
                } finally {
                    completed.countDown();
                }
            });
            try {
                if (!completed.await(15, TimeUnit.SECONDS)) {
                    throw new AssertionError("Timed out awaiting Headless Glass Ship Artwork verification.");
                }
                if (fxFailure.get() != null) {
                    Throwable cause = fxFailure.get();
                    if (cause instanceof Error error) {
                        throw error;
                    }
                    if (cause instanceof Exception exception) {
                        throw exception;
                    }
                    throw new AssertionError(cause);
                }
                // Exercise idempotent close before try-with-resources closes the session again.
                session.close();
            } finally {
                Platform.exit();
            }
        }
    }
}
