/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppSession;
import com.kor.admiralty.ui.resources.FxThread;
import com.kor.admiralty.ui.resources.Strings;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Minimal Phase 2A JavaFX console shell skeleton directly constructible on the
 * FX Application Thread for Headless Glass tests (expanded to the full Variant A
 * Fluent HeaderBar/Sidebar shell in Phase 2E).
 */
final class ConsoleShell {

    private final BorderPane root;
    private final AtomicBoolean disposed = new AtomicBoolean();

    /**
     * Constructs the console shell from an opened {@link AppSession} on the
     * JavaFX Application Thread.
     *
     * @param session opened application session owning GameData, Admirals, and Ship Artwork
     * @throws NullPointerException  if {@code session} is null
     * @throws IllegalStateException if invoked off the FX Application Thread or if {@code session} is closed
     */
    ConsoleShell(AppSession session) {
        FxThread.requireApplicationThread("construct ConsoleShell");
        Objects.requireNonNull(session, "session");
        // Fail fast if the session is already closed before building scene nodes.
        session.gameData();
        session.admirals();
        session.shipArtwork();

        Label title = new Label(Strings.AdmiraltyConsole.Title);
        title.getStyleClass().add("aso-section-title");
        StackPane center = new StackPane(title);
        center.setAlignment(Pos.CENTER);

        this.root = new BorderPane(center);
        this.root.getStyleClass().add("aso-shell-root");
    }

    /** Returns the root scene-graph node for mounting inside a {@link javafx.scene.Scene}. */
    Parent root() {
        return root;
    }

    /** Idempotently releases listeners and child workspaces held by this shell. */
    void dispose() {
        disposed.compareAndSet(false, true);
    }
}
