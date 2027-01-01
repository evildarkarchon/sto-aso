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
package com.kor.admiralty.beans;

import java.util.Objects;

/**
 * Immutable typed description of an expected deployment conflict that committed
 * no state.
 */
public sealed interface DeploymentRejection extends DeploymentOutcome
        permits DeploymentRejection.StaleSolution,
                DeploymentRejection.UnavailableCard,
                DeploymentRejection.DuplicateCard,
                DeploymentRejection.InsufficientOneTimeQuantity {

    /**
     * Rejection returned when a Solution's captured planning revision no longer
     * matches the Admiral's current planning revision.
     *
     * @param solutionPlanningRevision non-negative revision captured by the Solution
     * @param currentPlanningRevision  non-negative current Admiral planning revision
     * @throws IllegalArgumentException if either revision is negative or both
     *                                  revisions are equal
     */
    public record StaleSolution(long solutionPlanningRevision, long currentPlanningRevision)
            implements DeploymentRejection {

        public StaleSolution {
            if (solutionPlanningRevision < 0L) {
                throw new IllegalArgumentException(
                        "solutionPlanningRevision must not be negative: " + solutionPlanningRevision);
            }
            if (currentPlanningRevision < 0L) {
                throw new IllegalArgumentException(
                        "currentPlanningRevision must not be negative: " + currentPlanningRevision);
            }
            if (solutionPlanningRevision == currentPlanningRevision) {
                throw new IllegalArgumentException(
                        "StaleSolution requires different planning revisions: " + solutionPlanningRevision);
            }
        }
    }

    /**
     * Rejection returned when a selected Roster card is absent or no longer Active.
     *
     * @param card offending selected Roster card
     * @throws NullPointerException if {@code card} is null
     */
    public record UnavailableCard(RosterCard card) implements DeploymentRejection {

        public UnavailableCard {
            Objects.requireNonNull(card, "card");
        }
    }

    /**
     * Rejection returned when the same Roster card identity is selected more than
     * once.
     *
     * @param card repeated selected Roster card
     * @throws NullPointerException if {@code card} is null
     */
    public record DuplicateCard(RosterCard card) implements DeploymentRejection {

        public DuplicateCard {
            Objects.requireNonNull(card, "card");
        }
    }

    /**
     * Rejection returned when a Solution requests more copies of a One-Time Ship
     * than remain available in the Roster.
     *
     * @param ship              canonical One-Time Ship
     * @param requestedQuantity copies requested by the Solution
     * @param availableQuantity copies currently available in the Roster
     * @throws NullPointerException     if {@code ship} is null
     * @throws IllegalArgumentException if {@code availableQuantity} is negative or
     *                                  {@code requestedQuantity <= availableQuantity}
     */
    public record InsufficientOneTimeQuantity(Ship ship, int requestedQuantity, int availableQuantity)
            implements DeploymentRejection {

        public InsufficientOneTimeQuantity {
            Objects.requireNonNull(ship, "ship");
            if (availableQuantity < 0) {
                throw new IllegalArgumentException(
                        "availableQuantity must not be negative: " + availableQuantity);
            }
            if (requestedQuantity <= availableQuantity) {
                throw new IllegalArgumentException(
                        "requestedQuantity (" + requestedQuantity
                                + ") must exceed availableQuantity (" + availableQuantity + ")");
            }
        }
    }
}
