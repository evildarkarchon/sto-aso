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
package com.kor.admiralty.ui.panels;

import com.kor.admiralty.beans.Deployment;
import com.kor.admiralty.beans.DeploymentOutcome;
import com.kor.admiralty.beans.DeploymentRejection;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.Ship;

import java.util.List;
import java.util.Objects;

/**
 * Owns Swing-facing text for structured Admiral deployment outcomes.
 */
final class DeploymentMessageFormatter {

    private DeploymentMessageFormatter() {
    }

    /**
     * Formats either one committed deployment or one expected rejection without
     * leaking presentation into Admiral.
     *
     * @param outcome structured outcome returned by Admiral
     * @return dialog-ready plain text or HTML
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

    /**
     * Formats a committed deployment into the historical Swing HTML markup.
     *
     * @param deployment committed deployment outcome
     * @return HTML summary of reusable and One-Time cards in deployment order
     */
    private static String formatDeployment(Deployment deployment) {
        String reusable = cardList(deployment.getReusableCards());
        String oneTime = cardList(deployment.getOneTimeCards());
        StringBuilder message = new StringBuilder("<html>");
        if (!reusable.isEmpty()) {
            message.append("Active ship(s) assigned:</br><ul class=\"info\">")
                    .append(reusable)
                    .append("</ul>");
        }
        if (!oneTime.isEmpty()) {
            message.append("One-time ship(s) assigned:</br><ul class=\"info\">")
                    .append(oneTime)
                    .append("</ul>");
        }
        return message.append("</html>").toString();
    }

    /**
     * Formats deployed card names using the historical Swing list markup.
     *
     * @param cards cards in deployment order
     * @return concatenated list-item markup
     */
    private static String cardList(List<RosterCard> cards) {
        StringBuilder items = new StringBuilder();
        for (RosterCard card : cards) {
            items.append("<li>").append(card.getShip().getName()).append("</li>");
        }
        return items.toString();
    }
}
