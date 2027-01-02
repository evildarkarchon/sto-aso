/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.DeploymentOutcome;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.resources.FxThread;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Consolidated user-intent boundary owned by {@link AdmiralWorkspace} for every
 * interactive workspace child view. Enforces JavaFX Application Thread confinement
 * and {@code !disposed && !projecting} gating while keeping {@link Admiral}
 * encapsulated from child views (ADR-0009).
 */
final class AdmiralWorkspaceActions {

    private final Admiral admiral;
    private final BooleanSupplier acceptsUserIntent;

    AdmiralWorkspaceActions(Admiral admiral, BooleanSupplier acceptsUserIntent) {
        this.admiral = Objects.requireNonNull(admiral, "admiral");
        this.acceptsUserIntent = Objects.requireNonNull(acceptsUserIntent, "acceptsUserIntent");
    }

    void moveReusableCards(List<RosterCard> cards, RosterState destination) {
        runIfAccepted(() -> admiral.moveReusableCards(cards, destination));
    }

    void addReusableShips(List<Ship> ships, RosterState destination) {
        runIfAccepted(() -> admiral.addReusableShips(ships, destination));
    }

    void removeReusableCards(List<RosterCard> cards) {
        runIfAccepted(() -> admiral.removeReusableCards(cards));
    }

    void adjustOneTimeShipQuantities(List<Ship> ships, int adjustmentPerOccurrence) {
        runIfAccepted(() -> admiral.adjustOneTimeShipQuantities(ships, adjustmentPerOccurrence));
    }

    void updateAssignment(int assignmentIndex, Assignment intendedAssignment) {
        runIfAccepted(() -> admiral.setAssignment(assignmentIndex, intendedAssignment));
    }

    void setAssignmentCount(int assignmentCount) {
        runIfAccepted(() -> admiral.setAssignmentCount(assignmentCount));
    }

    List<CompositeSolution> solveAssignments() {
        return acceptsUserIntent() ? admiral.solveAssignments() : List.of();
    }

    void clearAssignments() {
        runIfAccepted(admiral::clearActiveAssignments);
    }

    DeploymentOutcome deploySolution(CompositeSolution solution) {
        if (!acceptsUserIntent()) {
            throw new IllegalStateException("Cannot deploy from a disposed or projecting Admiral workspace");
        }
        return admiral.deploySolution(solution);
    }

    private void runIfAccepted(Runnable intent) {
        if (acceptsUserIntent()) {
            intent.run();
        }
    }

    private boolean acceptsUserIntent() {
        FxThread.requireApplicationThread("handle Admiral workspace interaction");
        return acceptsUserIntent.getAsBoolean();
    }
}
