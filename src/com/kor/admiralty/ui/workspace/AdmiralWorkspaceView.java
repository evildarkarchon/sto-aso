/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.Globals;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.enums.PlayerFaction;

import java.util.List;
import java.util.Objects;

/**
 * Immutable, internally coherent display projection for one fixed Admiral
 * workspace revision (ADR-0009).
 */
record AdmiralWorkspaceView(
        String name,
        PlayerFaction faction,
        boolean prioritizeActive,
        int assignmentCount,
        List<Assignment> assignments,
        RosterView roster) {

    /**
     * Validates reference values, snapshots the immutable Assignment list, and
     * enforces active Assignment count bounds and fixed slot list length.
     *
     * @throws NullPointerException     if a reference or Assignment element is {@code null}
     * @throws IllegalArgumentException if {@code assignmentCount} is outside
     *                                  {@code 1 .. Globals.MAX_ASSIGNMENTS} or
     *                                  {@code assignments.size() != Globals.MAX_ASSIGNMENTS}
     */
    AdmiralWorkspaceView {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(faction, "faction");
        assignments = List.copyOf(Objects.requireNonNull(assignments, "assignments"));
        Objects.requireNonNull(roster, "roster");
        if (assignmentCount < 1 || assignmentCount > Globals.MAX_ASSIGNMENTS) {
            throw new IllegalArgumentException(
                    "assignmentCount must be between 1 and " + Globals.MAX_ASSIGNMENTS + ": " + assignmentCount);
        }
        if (assignments.size() != Globals.MAX_ASSIGNMENTS) {
            throw new IllegalArgumentException(
                    "Expected " + Globals.MAX_ASSIGNMENTS + " Assignment slots, got " + assignments.size());
        }
    }
}
