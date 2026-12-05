/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.ui.panels;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.Deployment;
import com.kor.admiralty.beans.DeploymentOutcomeTestFixture;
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
 * Verifies Swing deployment outcome HTML and rejection formatting owned by
 * {@link DeploymentMessageFormatter}.
 */
class DeploymentMessageFormatterTest {

    /**
     * Creates canonical Ship facts with explicit stats for deterministic Solver
     * coverage.
     *
     * @param name canonical Ship name
     * @param eng  engineering rating
     * @param tac  tactical rating
     * @param sci  science rating
     * @return Ship fixture for builder-created GameData
     */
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

    /**
     * Verifies a Deployment containing only reusable cards formats exact Active
     * HTML markup and omits the One-Time section.
     */
    @Test
    void formatsReusableOnlyDeploymentAsActiveShipHtmlList() {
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
                        "<html>Active ship(s) assigned:</br><ul class=\"info\">"
                                + "<li>Active Alpha</li><li>Active Beta</li></ul></html>",
                        formatted),
                () -> assertFalse(formatted.contains("One-time ship(s) assigned")));
    }

    /**
     * Verifies a Deployment containing only One-Time cards formats exact One-Time
     * HTML markup and omits the Active section.
     */
    @Test
    void formatsOneTimeOnlyDeploymentAsOneTimeShipHtmlList() {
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
                        "<html>One-time ship(s) assigned:</br><ul class=\"info\">"
                                + "<li>One-Time Alpha</li><li>One-Time Beta</li></ul></html>",
                        formatted),
                () -> assertFalse(formatted.contains("Active ship(s) assigned")));
    }

    /**
     * Verifies a mixed Deployment formats both Active and One-Time sections in
     * exact deployed card order.
     */
    @Test
    void formatsMixedDeploymentWithActiveAndOneTimeSectionsInCardOrder() {
        Ship activeAlpha = ship("Active Alpha", 50, 0, 0);
        Ship oneTimeAlpha = ship("One-Time Alpha", 0, 50, 0);
        Ship activeBeta = ship("Active Beta", 0, 0, 50);
        Ship oneTimeBeta = ship("One-Time Beta", 0, 0, 20);
        GameData gameData = GameData.builder()
                .ships(List.of(activeAlpha, activeBeta, oneTimeAlpha, oneTimeBeta))
                .build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(activeAlpha, activeBeta), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(oneTimeAlpha, 1);
        admiral.adjustOneTimeShipQuantity(oneTimeBeta, 1);
        admiral.setAssignmentCount(2);
        admiral.setAssignment(0, Assignment.empty().withRequirements(50, 50, 0, 0));
        admiral.setAssignment(1, Assignment.empty().withRequirements(0, 0, 70, 0));

        CompositeSolution solution = admiral.solveAssignments().getFirst();
        Deployment deployment = assertInstanceOf(Deployment.class, admiral.deploySolution(solution));
        String formatted = DeploymentMessageFormatter.format(deployment);

        assertAll(
                () -> assertEquals(
                        List.of("Active Alpha", "Active Beta"),
                        deployment.getReusableCards().stream()
                                .map(card -> card.getShip().getName())
                                .toList()),
                () -> assertEquals(
                        List.of("One-Time Alpha", "One-Time Beta"),
                        deployment.getOneTimeCards().stream()
                                .map(card -> card.getShip().getName())
                                .toList()),
                () -> assertEquals(
                        "<html>Active ship(s) assigned:</br><ul class=\"info\">"
                                + "<li>Active Alpha</li><li>Active Beta</li></ul>"
                                + "One-time ship(s) assigned:</br><ul class=\"info\">"
                                + "<li>One-Time Alpha</li><li>One-Time Beta</li></ul></html>",
                        formatted));
    }

    /**
     * Verifies all four typed deployment rejection reasons format their exact
     * user-facing messages.
     */
    @Test
    void formatsAllFourDeploymentRejectionReasons() {
        Ship enterprise = ship("U.S.S. Enterprise", 10, 10, 10);
        Ship defiant = ship("U.S.S. Defiant", 10, 10, 10);
        Ship voyager = ship("U.S.S. Voyager", 10, 10, 10);
        GameData gameData = GameData.builder().ships(List.of(enterprise, defiant, voyager)).build();
        Admiral admiral = new Admiral(gameData);
        admiral.addReusableShips(List.of(enterprise, defiant), RosterState.ACTIVE);
        RosterCard enterpriseCard = admiral.getRoster().getActiveCards().stream()
                .filter(card -> card.getShip() == enterprise)
                .findFirst()
                .orElseThrow();
        RosterCard defiantCard = admiral.getRoster().getActiveCards().stream()
                .filter(card -> card.getShip() == defiant)
                .findFirst()
                .orElseThrow();

        DeploymentRejection stale = DeploymentOutcomeTestFixture.stale(1L, 2L);
        DeploymentRejection unavailable = DeploymentOutcomeTestFixture.unavailable(enterpriseCard);
        DeploymentRejection duplicate = DeploymentOutcomeTestFixture.duplicate(defiantCard);
        DeploymentRejection insufficient = DeploymentOutcomeTestFixture.insufficientOneTimeQuantity(voyager, 3, 1);

        assertAll(
                () -> assertEquals(
                        "The roster or assignments changed after this solution was planned. Please plan again.",
                        DeploymentMessageFormatter.format(stale)),
                () -> assertEquals(
                        "U.S.S. Enterprise is no longer available. Please plan again.",
                        DeploymentMessageFormatter.format(unavailable)),
                () -> assertEquals(
                        "U.S.S. Defiant was selected more than once. Please plan again.",
                        DeploymentMessageFormatter.format(duplicate)),
                () -> assertEquals(
                        "Only 1 of 3 requested One-Time U.S.S. Voyager cards remain. Please plan again.",
                        DeploymentMessageFormatter.format(insufficient)));
    }

    /**
     * Verifies formatting rejects a null deployment outcome with
     * NullPointerException.
     */
    @Test
    void rejectsNullDeploymentOutcome() {
        assertThrows(NullPointerException.class, () -> DeploymentMessageFormatter.format(null));
    }
}
