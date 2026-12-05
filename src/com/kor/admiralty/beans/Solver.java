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

import java.util.*;

final class Solver {

    private static final Comparator<AssignmentCandidate> ASSIGNMENT_COMPARATOR = (left,
                                                                                  right) -> compareAssignmentCandidates(left, right);
    private static final Comparator<CompositeCandidate> COMPOSITE_COMPARATOR = (left,
                                                                                right) -> compareCompositeCandidates(left, right);
    //private static final double WEIGHT_POSITIVE = 1.0d;
    //private static final double WEIGHT_NEGATIVE = 3.0d;

    /**
     * Solves Assignments against exact Roster-card candidates while scoring their
     * canonical Ship facts.
     *
     * @param assignments      ordered current Assignments, up to three
     * @param rosterCards      deployable cards from one immutable Roster view
     * @param numSolutions     maximum number of composite Solutions to retain
     * @param planningRevision Admiral planning revision represented by the inputs
     * @return best composite Solutions with exact selected card identities attached
     * @throws IllegalArgumentException if more than three Assignments are supplied,
     *                                  the revision is negative, or a card identity repeats
     * @throws NullPointerException     if an input list, an Assignment, or one of
     *                                  its cards is null
     */
    static List<CompositeSolution> solve(
            List<Assignment> assignments,
            List<RosterCard> rosterCards,
            int numSolutions,
            long planningRevision) {
        Objects.requireNonNull(assignments, "assignments");
        Objects.requireNonNull(rosterCards, "rosterCards");
        if (assignments.size() > 3) {
            throw new IllegalArgumentException("At most three Assignments can be solved");
        }
        if (planningRevision < 0L) {
            throw new IllegalArgumentException("Planning revision must be non-negative");
        }
        List<Assignment> validatedAssignments = new ArrayList<Assignment>(assignments.size());
        for (Assignment assignment : assignments) {
            validatedAssignments.add(Objects.requireNonNull(assignment, "assignments contains null"));
        }
        List<Ship> ships = new ArrayList<Ship>(rosterCards.size());
        Set<RosterCardId> cardIds = new HashSet<RosterCardId>();
        for (RosterCard rosterCard : rosterCards) {
            Objects.requireNonNull(rosterCard, "rosterCards contains null");
            // Solver uses candidate indexes for collision checks, so each index must
            // represent one unique card.
            if (!cardIds.add(rosterCard.getId())) {
                throw new IllegalArgumentException("Roster-card identity appears more than once");
            }
            ships.add(rosterCard.getShip());
        }
        List<CompositeCandidate> candidates = solveCanonicalShips(
                validatedAssignments,
                ships,
                numSolutions,
                planningRevision);
        List<CompositeSolution> solutions = new ArrayList<CompositeSolution>(candidates.size());
        for (CompositeCandidate candidate : candidates) {
            // Only retained choices resolve indexes; discarded candidates never
            // acquire or expose Roster-card references.
            solutions.add(candidate.toSolution(rosterCards));
        }
        return solutions;
    }

    /**
     * Computes composite candidates from canonical Ship facts and stamps every child
     * with one planning revision.
     *
     * @param assignments      ordered current Assignments, up to three
     * @param ships            canonical Ship facts in candidate order
     * @param numSolutions     maximum number of composite candidates to retain
     * @param planningRevision planning revision represented by the inputs
     * @return best composite candidates, retaining indexes only inside Solver
     */
    private static List<CompositeCandidate> solveCanonicalShips(
            List<Assignment> assignments,
            List<Ship> ships,
            int numSolutions,
            long planningRevision) {
        Assignment assignment1 = assignments.size() > 0 ? assignments.get(0) : null;
        Assignment assignment2 = assignments.size() > 1 ? assignments.get(1) : null;
        Assignment assignment3 = assignments.size() > 2 ? assignments.get(2) : null;
        List<AssignmentCandidate> candidates1 = solveAssignment(assignment1, ships, numSolutions, planningRevision);
        List<AssignmentCandidate> candidates2 = solveAssignment(assignment2, ships, numSolutions, planningRevision);
        List<AssignmentCandidate> candidates3 = solveAssignment(assignment3, ships, numSolutions, planningRevision);

        TreeSet<CompositeCandidate> candidates = new TreeSet<CompositeCandidate>(COMPOSITE_COMPARATOR);
        for (int index1 = 0; index1 < candidates1.size(); index1++) {
            AssignmentCandidate candidate1 = candidates1.get(index1);

            if (candidates2.isEmpty()) {
                CompositeCandidate candidate = new CompositeCandidate(candidate1);
                candidates.add(candidate);
            } else {
                for (int index2 = index1; index2 < candidates2.size(); index2++) {
                    AssignmentCandidate candidate2 = candidates2.get(index2);

                    if (candidates3.isEmpty()) {
                        if (isValid(candidate1, candidate2)) {
                            CompositeCandidate candidate = new CompositeCandidate(candidate1, candidate2);
                            candidates.add(candidate);
                        }
                    } else {
                        for (int index3 = index2; index3 < candidates3.size(); index3++) {
                            AssignmentCandidate candidate3 = candidates3.get(index3);
                            if (isValid(candidate1, candidate2, candidate3)) {
                                CompositeCandidate candidate = new CompositeCandidate(candidate1, candidate2, candidate3);
                                candidates.add(candidate);
                            }
                        }
                    }
                }
            }
        }

        return getTopCandidates(candidates, numSolutions);
    }

    /**
     * Checks whether candidate selections use distinct Roster-card indexes.
     *
     * @param candidates ordered Assignment candidates in one composite choice
     * @return whether no selected index occurs twice
     */
    private static boolean isValid(AssignmentCandidate... candidates) {
        BitSet ships = new BitSet();
        for (AssignmentCandidate candidate : candidates) {
            if (candidate == null)
                continue;

            int[] indexes = candidate.shipIndexes;
            for (int index : indexes) {
                if (index < 0)
                    continue;

                if (ships.get(index)) {
                    // This ship has already been used!
                    return false;
                }
                ships.set(index);
            }
        }
        return true;
    }

    /**
     * Returns the requested prefix of ordered candidates after ranking completes.
     *
     * @param candidates scored candidates in best-first order
     * @param numSolutions maximum number to return
     * @return ordered candidates retained for publication or combination
     */
    private static <S> List<S> getTopCandidates(SortedSet<S> candidates, int numSolutions) {
        int num = Math.min(numSolutions, candidates.size());
        List<S> top = new ArrayList<S>(candidates);
        candidates.clear();
        return top.subList(0, num);
    }

    /**
     * Solves one Assignment and stamps its candidates with the supplied Admiral
     * planning revision. Retains only the requested best candidates during enumeration.
     *
     * @param assignment       current Assignment, or {@code null}
     * @param ships            canonical Ship facts in candidate order
     * @param numSolutions     maximum number of Assignment candidates to retain
     * @param planningRevision planning revision represented by the inputs
     * @return best Assignment candidates, or an empty list for no Assignment
     */
    private static List<AssignmentCandidate> solveAssignment(
            Assignment assignment,
            List<Ship> ships,
            int numSolutions,
            long planningRevision) {
        if (assignment == null)
            return Collections.emptyList();

        int numShips = ships.size();
        TreeSet<AssignmentCandidate> candidates = new TreeSet<AssignmentCandidate>(ASSIGNMENT_COMPARATOR);
        for (int slot3 = -1; slot3 < numShips; slot3++) {
            // Ship ship3 = slot3 < 0 ? null : ships.get(slot3);
            for (int slot2 = -1; slot2 < numShips; slot2++) {
                if ((slot2 <= slot3) && (slot3 != -1))
                    continue;
                // Ship ship2 = slot2 < 0 ? null : ships.get(slot2);
                for (int slot1 = -1; slot1 < numShips; slot1++) {
                    if ((slot1 <= slot2))
                        continue;
                    // Ship ship1 = slot1 < 0 ? null : ships.get(slot1);
                    AssignmentCandidate candidate = computeAssignmentCandidate(
                            assignment,
                            ships,
                            planningRevision,
                            slot1,
                            slot2,
                            slot3);
                    candidates.add(candidate);
                    // Index ties distinguish every card combination, so discard the
                    // worst immediately to keep retained memory bounded by the limit.
                    if (candidates.size() > numSolutions) {
                        candidates.pollLast();
                    }
                }
            }
        }
        return getTopCandidates(candidates, numSolutions);
    }

    /**
     * Orders Assignment candidates by score, then by stable candidate indexes when
     * scores tie.
     * The tie-break retains identity-distinct cards without disturbing natural or
     * priority candidate order.
     *
     * @param left  first candidate
     * @param right second candidate
     * @return comparator result
     */
    private static int compareAssignmentCandidates(AssignmentCandidate left, AssignmentCandidate right) {
        int scoreComparison = compareScores(left.score, right.score);
        if (scoreComparison != 0) {
            return scoreComparison;
        }
        return compareIndexes(left.shipIndexes, right.shipIndexes);
    }

    /**
     * Orders composite candidates by score, then by their child candidate indexes
     * when scores tie.
     *
     * @param left  first composite candidate
     * @param right second composite candidate
     * @return comparator result
     */
    private static int compareCompositeCandidates(CompositeCandidate left, CompositeCandidate right) {
        int scoreComparison = compareScores(left.score, right.score);
        if (scoreComparison != 0) {
            return scoreComparison;
        }
        int sizeComparison = Integer.compare(left.size(), right.size());
        if (sizeComparison != 0) {
            return sizeComparison;
        }
        for (int index = 0; index < left.size(); index++) {
            int selectionComparison = compareIndexes(
                    left.getCandidate(index).shipIndexes,
                    right.getCandidate(index).shipIndexes);
            if (selectionComparison != 0) {
                return selectionComparison;
            }
        }
        return 0;
    }

    /**
     * Compares two candidate scores using legacy floating-point ordering.
     *
     * @param left  first candidate score
     * @param right second candidate score
     * @return {@code -1}, {@code 1}, or {@code 0} for ties and {@code NaN} comparisons
     */
    private static int compareScores(double left, double right) {
        // Deliberately treat NaN as a tie (0) rather than using Double.compare so index
        // tie-breaking preserves the NaN-before-Infinity ranking verified by
        // AdmiralScoringBaselineTest.zeroTotalRequirementsRetainNanInfinityAndIndexRanking().
        if (left < right) {
            return -1;
        }
        if (left > right) {
            return 1;
        }
        return 0;
    }

    /**
     * Compares two fixed-size candidate-index selections lexicographically.
     *
     * @param left  first candidate indexes
     * @param right second candidate indexes
     * @return comparator result
     */
    private static int compareIndexes(int[] left, int[] right) {
        int lengthComparison = Integer.compare(left.length, right.length);
        if (lengthComparison != 0) {
            return lengthComparison;
        }
        for (int index = 0; index < left.length; index++) {
            int valueComparison = Integer.compare(left[index], right[index]);
            if (valueComparison != 0) {
                return valueComparison;
            }
        }
        return 0;
    }

    /**
     * Computes one scored Assignment candidate from canonical Ship facts for a
     * planning revision.
     *
     * @param assignment       Assignment whose requirements determine the score
     * @param ships            canonical Ship facts in candidate order
     * @param planningRevision planning revision represented by the inputs
     * @param index1           first selected candidate index, or {@code -1}
     * @param index2           second selected candidate index, or {@code -1}
     * @param index3           third selected candidate index, or {@code -1}
     * @return scored candidate retaining the selected indexes inside Solver
     */
    private static AssignmentCandidate computeAssignmentCandidate(
            Assignment assignment,
            List<Ship> ships,
            long planningRevision,
            int index1,
            int index2,
            int index3) {
        Ship ship1 = index1 >= 0 ? ships.get(index1) : null;
        Ship ship2 = index2 >= 0 ? ships.get(index2) : null;
        Ship ship3 = index3 >= 0 ? ships.get(index3) : null;

        SpecialAbility.Effects effects = SpecialAbility.evaluate(ship1, ship2, ship3);
        int eng = effects.bonusEng();
        int tac = effects.bonusTac();
        int sci = effects.bonusSci();
        if (ship1 != null) {
            eng += ship1.getEng();
            tac += ship1.getTac();
            sci += ship1.getSci();
        }
        if (ship2 != null) {
            eng += ship2.getEng();
            tac += ship2.getTac();
            sci += ship2.getSci();
        }
        if (ship3 != null) {
            eng += ship3.getEng();
            tac += ship3.getTac();
            sci += ship3.getSci();
        }

        int eventCritRate = assignment.eventCritRate();
        int assignmentEng = effects.ignoreEventEng() ? assignment.requiredEng() : assignment.eng();
        int assignmentTac = effects.ignoreEventTac() ? assignment.requiredTac() : assignment.tac();
        int assignmentSci = effects.ignoreEventSci() ? assignment.requiredSci() : assignment.sci();
        int assignmentCritRate = assignment.critRate();
        int engDifference = eng - assignmentEng;
        int tacDifference = tac - assignmentTac;
        int sciDifference = sci - assignmentSci;
        // Preserve the single final round and int cast used by displayed ratings.
        int critRate = (int) Math.round(eventCritRate * effects.eventCritMultiplier()
                + (engDifference > 0 ? engDifference : 0) * effects.engCritMultiplier()
                + (tacDifference > 0 ? tacDifference : 0) * effects.tacCritMultiplier()
                + (sciDifference > 0 ? sciDifference : 0) * effects.sciCritMultiplier());
        int critDifference = critRate - assignmentCritRate;

        int absEng = Math.abs(engDifference);
        int absTac = Math.abs(tacDifference);
        int absSci = Math.abs(sciDifference);

        double scoreEng = absEng * (engDifference > 0 ? 0d : 10d);
        double scoreTac = absTac * (tacDifference > 0 ? 0d : 10d);
        double scoreSci = absSci * (sciDifference > 0 ? 0d : 10d);
        double scoreCritRate = Math.abs(critDifference);
        // A zero requirement total deliberately retains NaN or Infinity.
        double score = (scoreEng + scoreTac + scoreSci + scoreCritRate)
                / (assignmentEng + assignmentTac + assignmentSci);
        return new AssignmentCandidate(eventCritRate, planningRevision, eng, tac, sci,
                critRate, score, index1, index2, index3);
    }

    /** Scored selection whose candidate indexes never leave Solver. */
    private static final class AssignmentCandidate {
        private final int eventCritRate;
        private final long planningRevision;
        private final int eng;
        private final int tac;
        private final int sci;
        private final int critRate;
        private final double score;
        private final int[] shipIndexes;

        /**
         * Keeps calculated values and Solver-owned slot indexes for ranking.
         *
         * @param eventCritRate Event critical rate before multiplier effects
         * @param planningRevision Admiral revision captured for this choice
         * @param eng final engineering total
         * @param tac final tactical total
         * @param sci final science total
         * @param critRate final rounded critical rating
         * @param score final score, including NaN or Infinity for zero requirements
         * @param shipIndexes selected candidate indexes in slot order; owned by Solver
         */
        private AssignmentCandidate(int eventCritRate, long planningRevision, int eng, int tac,
                                    int sci, int critRate, double score, int... shipIndexes) {
            this.eventCritRate = eventCritRate;
            this.planningRevision = planningRevision;
            this.eng = eng;
            this.tac = tac;
            this.sci = sci;
            this.critRate = critRate;
            this.score = score;
            // Each calculation creates this varargs array; it stays inside Solver.
            this.shipIndexes = shipIndexes;
        }

        public double getScore() {
            return score;
        }

        /**
         * Resolves a retained candidate to original Roster-card objects.
         *
         * @param rosterCards cards in the same order used during candidate enumeration
         * @return immutable scored Solution with exact selected references
         */
        private AssignmentSolution toSolution(List<RosterCard> rosterCards) {
            RosterCard[] selectedCards = new RosterCard[shipIndexes.length];
            for (int slot = 0; slot < shipIndexes.length; slot++) {
                if (shipIndexes[slot] >= 0) {
                    selectedCards[slot] = rosterCards.get(shipIndexes[slot]);
                }
            }
            return new AssignmentSolution(eventCritRate, planningRevision, eng, tac, sci,
                    critRate, score, selectedCards);
        }
    }

    /** Ordered Assignment candidates and their score before public publication. */
    private static final class CompositeCandidate {
        private final AssignmentCandidate[] candidates;
        private final double score;

        /**
         * Sums child scores in their existing Assignment order.
         *
         * @param candidates ordered Assignment candidates for this combination
         */
        private CompositeCandidate(AssignmentCandidate... candidates) {
            // Combination calls supply a fresh varargs array that never leaves Solver.
            this.candidates = candidates;
            double total = 0d;
            for (AssignmentCandidate candidate : candidates) {
                total += candidate.getScore();
            }
            score = total;
        }

        public double getScore() {
            return score;
        }

        /** Returns the number of ordered Assignment candidates. */
        private int size() {
            return candidates.length;
        }

        /** Returns the candidate at an Assignment position. */
        private AssignmentCandidate getCandidate(int index) {
            return candidates[index];
        }

        /**
         * Publishes retained children using exact cards from the input Roster.
         *
         * @param rosterCards cards in the same order used during candidate enumeration
         * @return composite Solution with frozen per-Assignment children
         */
        private CompositeSolution toSolution(List<RosterCard> rosterCards) {
            AssignmentSolution[] published = new AssignmentSolution[candidates.length];
            for (int index = 0; index < candidates.length; index++) {
                published[index] = candidates[index].toSolution(rosterCards);
            }
            return new CompositeSolution(published);
        }
    }

}
