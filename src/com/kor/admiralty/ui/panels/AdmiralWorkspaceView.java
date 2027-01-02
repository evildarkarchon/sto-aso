/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui.panels;

import com.kor.admiralty.Globals;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.RosterView;
import com.kor.admiralty.enums.PlayerFaction;

import java.util.List;
import java.util.Objects;

/**
 * Immutable, internally coherent display projection for one fixed Admiral
 * workspace revision.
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
        assignments = List.copyOf(assignments);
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
