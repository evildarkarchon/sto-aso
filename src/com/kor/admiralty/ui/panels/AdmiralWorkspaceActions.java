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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.ui.panels;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.DeploymentOutcome;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.resources.Swing;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Consolidated user-intent boundary owned by {@link AdmiralPanel} for every
 * interactive workspace child panel.
 * Centralizes Swing event-thread enforcement and workspace lifecycle gating
 * while keeping {@link Admiral} encapsulated from child panels.
 */
final class AdmiralWorkspaceActions {

    private final Admiral admiral;
    private final BooleanSupplier acceptsUserIntent;

    /**
     * Creates one workspace intent boundary backed by a fixed Admiral and
     * root-owned lifecycle gate.
     *
     * @param admiral           fixed Admiral mutated by accepted user intents
     * @param acceptsUserIntent root-owned lifecycle gate evaluated on the Swing event thread
     * @throws NullPointerException if {@code admiral} or {@code acceptsUserIntent} is {@code null}
     */
    AdmiralWorkspaceActions(Admiral admiral, BooleanSupplier acceptsUserIntent) {
        this.admiral = Objects.requireNonNull(admiral, "admiral");
        this.acceptsUserIntent = Objects.requireNonNull(acceptsUserIntent, "acceptsUserIntent");
    }

    /**
     * Moves exact reusable Roster card identities to one destination state.
     *
     * @param cards       exact reusable Roster cards to move
     * @param destination target reusable Roster state
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void moveReusableCards(List<RosterCard> cards, RosterState destination) {
        runIfAccepted(() -> admiral.moveReusableCards(cards, destination));
    }

    /**
     * Adds canonical reusable Ships to one destination state.
     *
     * @param ships       canonical Ships to add
     * @param destination target reusable Roster state
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void addReusableShips(List<Ship> ships, RosterState destination) {
        runIfAccepted(() -> admiral.addReusableShips(ships, destination));
    }

    /**
     * Removes exact reusable Roster card identities.
     *
     * @param cards exact reusable Roster cards to remove
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void removeReusableCards(List<RosterCard> cards) {
        runIfAccepted(() -> admiral.removeReusableCards(cards));
    }

    /**
     * Applies one signed quantity adjustment per supplied One-Time Ship occurrence.
     *
     * @param ships                   One-Time Ship occurrences to adjust
     * @param adjustmentPerOccurrence signed delta applied per occurrence
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void adjustOneTimeShipQuantities(List<Ship> ships, int adjustmentPerOccurrence) {
        runIfAccepted(() -> admiral.adjustOneTimeShipQuantities(ships, adjustmentPerOccurrence));
    }

    /**
     * Applies one complete immutable user-intended Assignment state.
     *
     * @param assignmentIndex    zero-based Assignment slot index
     * @param intendedAssignment complete replacement Assignment state
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void updateAssignment(int assignmentIndex, Assignment intendedAssignment) {
        runIfAccepted(() -> admiral.setAssignment(assignmentIndex, intendedAssignment));
    }

    /**
     * Selects how many Assignment slots actively participate in planning.
     *
     * @param assignmentCount active Assignment slot count
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void setAssignmentCount(int assignmentCount) {
        runIfAccepted(() -> admiral.setAssignmentCount(assignmentCount));
    }

    /**
     * Calculates ordered Solutions for the fixed Admiral's current planning state.
     *
     * @return ordered composite Solutions, or an empty list when user intent is rejected
     * @throws IllegalStateException if called outside the Swing event thread
     */
    List<CompositeSolution> solveAssignments() {
        return acceptsUserIntent() ? admiral.solveAssignments() : List.of();
    }

    /**
     * Clears every currently participating Assignment slot.
     *
     * @throws IllegalStateException if called outside the Swing event thread
     */
    void clearAssignments() {
        runIfAccepted(admiral::clearActiveAssignments);
    }

    /**
     * Deploys one identity-bearing Solution through the fixed Admiral.
     *
     * @param solution composite Solution to deploy
     * @return structured deployment outcome
     * @throws IllegalStateException if called outside the Swing event thread or while user intent is rejected
     */
    DeploymentOutcome deploySolution(CompositeSolution solution) {
        if (!acceptsUserIntent()) {
            throw new IllegalStateException("Cannot deploy from a disposed Admiral workspace");
        }
        return admiral.deploySolution(solution);
    }

    /**
     * Runs one void intent only when the workspace currently accepts user interaction.
     */
    private void runIfAccepted(Runnable intent) {
        if (acceptsUserIntent()) {
            intent.run();
        }
    }

    /**
     * Confirms the call is on the Swing event thread before evaluating whether
     * the workspace currently accepts user interaction.
     */
    private boolean acceptsUserIntent() {
        // Enforce EDT directly inside the intent boundary so callers cannot bypass
        // thread confinement by supplying a gate predicate that skips the check.
        Swing.requireEventDispatchThread("handle Admiral workspace interaction");
        return acceptsUserIntent.getAsBoolean();
    }
}
