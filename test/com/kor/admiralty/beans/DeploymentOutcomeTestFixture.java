/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.beans;

/**
 * Exposes package-owned deployment-rejection factories to formatter tests
 * without widening the production domain API.
 */
public final class DeploymentOutcomeTestFixture {

    private DeploymentOutcomeTestFixture() {
    }

    /**
     * Creates a stale-Solution rejection for a caller test.
     *
     * @param solutionPlanningRevision revision captured by the rejected Solution
     * @param currentPlanningRevision  current Admiral planning revision
     * @return structured stale rejection
     */
    public static DeploymentRejection stale(long solutionPlanningRevision, long currentPlanningRevision) {
        return DeploymentRejection.stale(solutionPlanningRevision, currentPlanningRevision);
    }

    /**
     * Creates an unavailable-card rejection for a caller test.
     *
     * @param card offending Roster card
     * @return structured unavailable rejection
     */
    public static DeploymentRejection unavailable(RosterCard card) {
        return DeploymentRejection.unavailable(card);
    }

    /**
     * Creates a duplicate-card rejection for a caller test.
     *
     * @param card repeated Roster card
     * @return structured duplicate rejection
     */
    public static DeploymentRejection duplicate(RosterCard card) {
        return DeploymentRejection.duplicate(card);
    }

    /**
     * Creates an insufficient-One-Time-quantity rejection for a caller test.
     *
     * @param ship              canonical One-Time Ship
     * @param requestedQuantity requested copies
     * @param availableQuantity remaining available copies
     * @return structured insufficient-quantity rejection
     */
    public static DeploymentRejection insufficientOneTimeQuantity(
            Ship ship,
            int requestedQuantity,
            int availableQuantity) {
        return DeploymentRejection.insufficientOneTimeQuantity(ship, requestedQuantity, availableQuantity);
    }
}
