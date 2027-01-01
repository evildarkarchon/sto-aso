/*******************************************************************************
 * Copyright (C) 2015, 2019 Dave Kor
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *******************************************************************************/
package com.kor.admiralty.beans;

import com.kor.admiralty.Globals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class CompositeSolution {

    private final AssignmentSolution[] solutions;
    private final double score;
    private final long planningRevision;

    /**
     * Combines one to {@link Globals#MAX_ASSIGNMENTS} Assignment Solutions
     * calculated for the same Admiral planning revision. The child array is copied
     * before validation so later caller edits cannot alter it or bypass structural
     * invariants.
     *
     * @param solutions ordered non-null Assignment Solutions sharing one planning
     *                  revision
     * @throws IllegalArgumentException if {@code solutions.length} is outside
     *                                  {@code 1 .. Globals.MAX_ASSIGNMENTS} or the
     *                                  child Solutions were calculated for
     *                                  different planning revisions
     * @throws NullPointerException     if {@code solutions} or one of its elements
     *                                  is null
     */
    CompositeSolution(AssignmentSolution... solutions) {
        AssignmentSolution[] copiedSolutions = Objects.requireNonNull(solutions, "solutions").clone();
        if (copiedSolutions.length < 1 || copiedSolutions.length > Globals.MAX_ASSIGNMENTS) {
            throw new IllegalArgumentException(
                    "CompositeSolution requires between 1 and "
                            + Globals.MAX_ASSIGNMENTS
                            + " Assignment Solutions: "
                            + copiedSolutions.length);
        }
        long expectedRevision = Objects.requireNonNull(
                copiedSolutions[0],
                "solutions contains null").getPlanningRevision();
        double totalScore = 0d;
        for (AssignmentSolution solution : copiedSolutions) {
            Objects.requireNonNull(solution, "solutions contains null");
            if (solution.getPlanningRevision() != expectedRevision) {
                throw new IllegalArgumentException("Composite Solutions must share one planning revision");
            }
            totalScore += solution.getScore();
        }
        this.solutions = copiedSolutions;
        this.planningRevision = expectedRevision;
        this.score = totalScore;
    }

    public double getScore() {
        return score;
    }

    /**
     * Returns the child Assignment Solutions without exposing structural array
     * mutation.
     *
     * @return a shallow copy in Assignment order
     */
    public AssignmentSolution[] getSolutions() {
        return solutions.clone();
    }

    public AssignmentSolution getSolution(int index) {
        if (index < 0)
            return null;
        if (index >= solutions.length)
            return null;
        return solutions[index];
    }

    /**
     * Returns every exact selected Roster card across the covered Assignments.
     *
     * @return immutable selected-card list in Assignment and slot order
     */
    public List<RosterCard> getRosterCards() {
        List<RosterCard> rosterCards = new ArrayList<RosterCard>();
        for (AssignmentSolution solution : solutions) {
            for (RosterCard rosterCard : solution.getRosterCards()) {
                if (rosterCard != null) {
                    rosterCards.add(rosterCard);
                }
            }
        }
        return Collections.unmodifiableList(rosterCards);
    }

    /**
     * Returns the Admiral planning revision shared by every child Solution.
     *
     * @return captured planning revision
     */
    public long getPlanningRevision() {
        return planningRevision;
    }

    public int size() {
        return solutions.length;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("CompositeSolution[").append(score).append("](\n");
        for (AssignmentSolution solution : solutions) {
            sb.append("\t").append(solution).append("\n");
        }
        sb.append(")");
        return sb.toString();
    }

}
