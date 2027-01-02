/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.Deployment;
import com.kor.admiralty.beans.DeploymentOutcome;
import com.kor.admiralty.beans.DeploymentRejection;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;

import java.util.List;
import java.util.Objects;

/**
 * Formats structured Admiral deployment outcomes into plain-text bulleted
 * summaries and rejection messages without leaking presentation into domain types.
 */
final class DeploymentMessageFormatter {

    private DeploymentMessageFormatter() {
    }

    /**
     * Formats one committed deployment or typed rejection into plain text ready
     * for JavaFX alerts.
     *
     * @param outcome structured outcome returned by {@code Admiral.deploySolution}
     * @return plain-text summary or rejection message
     * @throws NullPointerException if {@code outcome} is null
     */
    static String format(DeploymentOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        return switch (outcome) {
            case Deployment deployment -> formatDeployment(deployment);
            case DeploymentRejection.StaleSolution(long _, long _) ->
                    "The roster or assignments changed after this solution was planned. Please plan again.";
            case DeploymentRejection.UnavailableCard(RosterCard card) ->
                    String.format(
                            "%s is no longer available. Please plan again.",
                            card.getShip().getName());
            case DeploymentRejection.DuplicateCard(RosterCard card) ->
                    String.format(
                            "%s was selected more than once. Please plan again.",
                            card.getShip().getName());
            case DeploymentRejection.InsufficientOneTimeQuantity(
                    Ship ship,
                    int requestedQuantity,
                    int availableQuantity) ->
                    String.format(
                            "Only %d of %d requested One-Time %s cards remain. Please plan again.",
                            availableQuantity,
                            requestedQuantity,
                            ship.getName());
        };
    }

    private static String formatDeployment(Deployment deployment) {
        List<RosterCard> reusable = deployment.getReusableCards();
        List<RosterCard> oneTime = deployment.getOneTimeCards();
        StringBuilder message = new StringBuilder();
        if (!reusable.isEmpty()) {
            appendSection(message, "Active ship(s) assigned:", reusable);
        }
        if (!oneTime.isEmpty()) {
            if (!message.isEmpty()) {
                message.append("\n\n");
            }
            appendSection(message, "One-time ship(s) assigned:", oneTime);
        }
        return message.toString();
    }

    private static void appendSection(StringBuilder message, String heading, List<RosterCard> cards) {
        message.append(heading);
        for (RosterCard card : cards) {
            message.append("\n\u2022 ").append(card.getShip().getName());
        }
    }
}
