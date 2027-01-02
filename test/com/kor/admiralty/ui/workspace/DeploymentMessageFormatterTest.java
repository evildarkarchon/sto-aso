/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.workspace;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.Deployment;
import com.kor.admiralty.beans.DeploymentRejection;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies plain-text bulleted deployment outcome and rejection formatting owned
 * by {@link DeploymentMessageFormatter}.
 */
class DeploymentMessageFormatterTest {

    private static Ship ship(String name, int eng, int tac, int sci) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Tac,
                name,
                eng,
                tac,
                sci,
                SpecialAbility.none(),
                StarshipTrait.none());
    }

    @Test
    void formatsReusableOnlyDeploymentAsPlainTextBulletedActiveList() {
        Ship activeAlpha = ship("Active Alpha", 20, 0, 0);
        Ship activeBeta = ship("Active Beta", 0, 20, 0);
        GameData gameData = GameData.builder().ships(List.of(activeAlpha, activeBeta)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(activeAlpha, activeBeta), RosterState.ACTIVE);
        admiral.setAssignmentCount(2);
        admiral.setAssignment(0, Assignment.empty().withRequirements(20, 0, 0, 0));
        admiral.setAssignment(1, Assignment.empty().withRequirements(0, 20, 0, 0));

        CompositeSolution solution = admiral.solveAssignments().getFirst();
        Deployment deployment = assertInstanceOf(Deployment.class, admiral.deploySolution(solution));
        String formatted = DeploymentMessageFormatter.format(deployment);

        assertAll(
                () -> assertEquals(
                        "Active ship(s) assigned:\n"
                                + "\u2022 Active Alpha\n"
                                + "\u2022 Active Beta",
                        formatted),
                () -> assertFalse(formatted.contains("<html")),
                () -> assertFalse(formatted.contains("<li")),
                () -> assertFalse(formatted.contains("One-time ship(s) assigned")));
    }

    @Test
    void formatsOneTimeOnlyDeploymentAsPlainTextBulletedOneTimeList() {
        Ship oneTimeAlpha = ship("One-Time Alpha", 20, 0, 0);
        Ship oneTimeBeta = ship("One-Time Beta", 0, 20, 0);
        GameData gameData = GameData.builder().ships(List.of(oneTimeAlpha, oneTimeBeta)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.adjustOneTimeShipQuantity(oneTimeAlpha, 1);
        admiral.adjustOneTimeShipQuantity(oneTimeBeta, 1);
        admiral.setAssignmentCount(2);
        admiral.setAssignment(0, Assignment.empty().withRequirements(20, 0, 0, 0));
        admiral.setAssignment(1, Assignment.empty().withRequirements(0, 20, 0, 0));

        CompositeSolution solution = admiral.solveAssignments().getFirst();
        Deployment deployment = assertInstanceOf(Deployment.class, admiral.deploySolution(solution));
        String formatted = DeploymentMessageFormatter.format(deployment);

        assertAll(
                () -> assertEquals(
                        "One-time ship(s) assigned:\n"
                                + "\u2022 One-Time Alpha\n"
                                + "\u2022 One-Time Beta",
                        formatted),
                () -> assertFalse(formatted.contains("<html")),
                () -> assertFalse(formatted.contains("Active ship(s) assigned")));
    }

    @Test
    void formatsMixedDeploymentWithBothActiveAndOneTimeSectionsSeparatedByBlankLine() {
        Ship activeShip = ship("U.S.S. Odyssey", 30, 0, 0);
        Ship oneTimeShip = ship("Tactical Escort", 0, 30, 0);
        GameData gameData = GameData.builder().ships(List.of(activeShip, oneTimeShip)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(activeShip), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(oneTimeShip, 2);
        admiral.setAssignmentCount(2);
        admiral.setAssignment(0, Assignment.empty().withRequirements(30, 0, 0, 0));
        admiral.setAssignment(1, Assignment.empty().withRequirements(0, 60, 0, 0));

        CompositeSolution solution = admiral.solveAssignments().getFirst();
        Deployment deployment = assertInstanceOf(Deployment.class, admiral.deploySolution(solution));
        String formatted = DeploymentMessageFormatter.format(deployment);

        assertEquals(
                "Active ship(s) assigned:\n"
                        + "\u2022 U.S.S. Odyssey\n\n"
                        + "One-time ship(s) assigned:\n"
                        + "\u2022 Tactical Escort\n"
                        + "\u2022 Tactical Escort",
                formatted);
    }

    @Test
    void formatsAllFourTypedDeploymentRejectionsAndRejectsNullOutcome() {
        Ship cruiser = ship("Cruiser", 10, 10, 10);
        GameData gameData = GameData.builder().ships(List.of(cruiser)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(cruiser), RosterState.ACTIVE);
        RosterCard card = admiral.getRoster().getActiveCards().getFirst();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> DeploymentMessageFormatter.format(null)),
                () -> assertEquals(
                        "The roster or assignments changed after this solution was planned. Please plan again.",
                        DeploymentMessageFormatter.format(new DeploymentRejection.StaleSolution(1L, 2L))),
                () -> assertEquals(
                        "Cruiser is no longer available. Please plan again.",
                        DeploymentMessageFormatter.format(new DeploymentRejection.UnavailableCard(card))),
                () -> assertEquals(
                        "Cruiser was selected more than once. Please plan again.",
                        DeploymentMessageFormatter.format(new DeploymentRejection.DuplicateCard(card))),
                () -> assertEquals(
                        "Only 1 of 3 requested One-Time Cruiser cards remain. Please plan again.",
                        DeploymentMessageFormatter.format(
                                new DeploymentRejection.InsufficientOneTimeQuantity(cruiser, 3, 1))));
    }
}
