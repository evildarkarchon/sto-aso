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

import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies construction invariants and value semantics for {@link Deployment}
 * and the sealed {@link DeploymentRejection} record variants.
 */
class DeploymentOutcomeTest {

    /**
     * Creates canonical Ship facts for deployment-outcome invariant tests.
     *
     * @param name canonical Ship name
     * @return a Ship suitable for builder-created GameData
     */
    private static Ship ship(String name) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Common,
                Role.Eng,
                name,
                10,
                10,
                10,
                SpecialAbility.none(),
                StarshipTrait.none());
    }

    /**
     * Creates one Admiral populated with one Active reusable card and one
     * One-Time card so tests can exercise real owned Roster cards.
     *
     * @param reusableShip reusable Ship to add to the Roster
     * @param oneTimeShip  One-Time Ship to add to the Roster
     * @return initialized Admiral
     */
    private static Admiral admiralWithCards(Ship reusableShip, Ship oneTimeShip) {
        Admiral admiral = new Admiral(GameData.builder().ships(List.of(reusableShip, oneTimeShip)).build());
        admiral.addReusableShips(List.of(reusableShip), RosterState.ACTIVE);
        admiral.adjustOneTimeShipQuantity(oneTimeShip, 1);
        return admiral;
    }

    @Test
    void deploymentRejectsEmptyCardsAndNullArguments() {
        Ship reusableShip = ship("Reusable Invariant Ship");
        Ship oneTimeShip = ship("One-Time Invariant Ship");
        Admiral admiral = admiralWithCards(reusableShip, oneTimeShip);
        RosterCard reusableCard = admiral.getRoster().getActiveCards().getFirst();
        RosterChange rosterChange = new RosterChange(admiral.getRoster(), admiral.getRoster());
        List<RosterCard> cardsWithNull = new ArrayList<RosterCard>();
        cardsWithNull.add(reusableCard);
        cardsWithNull.add(null);

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new Deployment(null, rosterChange)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new Deployment(List.of(), rosterChange)),
                () -> assertThrows(NullPointerException.class,
                        () -> new Deployment(cardsWithNull, rosterChange)),
                () -> assertThrows(NullPointerException.class,
                        () -> new Deployment(List.of(reusableCard), null)));
    }

    @Test
    void deploymentCopiesCardListDefensivelyAndPartitionsReusableAndOneTimeCards() {
        Ship reusableShip = ship("Reusable Partition Ship");
        Ship oneTimeShip = ship("One-Time Partition Ship");
        Admiral admiral = admiralWithCards(reusableShip, oneTimeShip);
        RosterCard reusableCard = admiral.getRoster().getActiveCards().getFirst();
        RosterCard oneTimeCard = admiral.getRoster().getOneTimeCards().getFirst();
        RosterChange rosterChange = new RosterChange(admiral.getRoster(), admiral.getRoster());
        List<RosterCard> sourceCards = new ArrayList<RosterCard>(List.of(reusableCard, oneTimeCard));

        Deployment deployment = new Deployment(sourceCards, rosterChange);
        sourceCards.clear();

        assertAll(
                () -> assertEquals(List.of(reusableCard, oneTimeCard), deployment.getCards()),
                () -> assertEquals(List.of(reusableCard), deployment.getReusableCards()),
                () -> assertEquals(List.of(oneTimeCard), deployment.getOneTimeCards()),
                () -> assertSame(rosterChange, deployment.getRosterChange()),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> deployment.getCards().add(reusableCard)),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> deployment.getReusableCards().add(reusableCard)),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> deployment.getOneTimeCards().add(oneTimeCard)));
    }

    @Test
    void staleSolutionRejectsNegativeOrEqualPlanningRevisions() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.StaleSolution(-1L, 0L)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.StaleSolution(0L, -1L)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.StaleSolution(-2L, -1L)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.StaleSolution(0L, 0L)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.StaleSolution(5L, 5L)));
    }

    @Test
    void staleSolutionAcceptsAnyUnequalNonNegativePlanningRevisionsWithValueEquality() {
        DeploymentRejection.StaleSolution behind = new DeploymentRejection.StaleSolution(0L, 1L);
        DeploymentRejection.StaleSolution behindCopy = new DeploymentRejection.StaleSolution(0L, 1L);
        DeploymentRejection.StaleSolution ahead = new DeploymentRejection.StaleSolution(2L, 1L);

        assertAll(
                () -> assertEquals(0L, behind.solutionPlanningRevision()),
                () -> assertEquals(1L, behind.currentPlanningRevision()),
                () -> assertEquals(2L, ahead.solutionPlanningRevision()),
                () -> assertEquals(1L, ahead.currentPlanningRevision()),
                () -> assertEquals(behind, behindCopy),
                () -> assertEquals(behind.hashCode(), behindCopy.hashCode()),
                () -> assertNotEquals(behind, ahead));
    }

    @Test
    void unavailableCardAndDuplicateCardRejectNullAndExposeOnlyCardIdentity() {
        Ship reusableShip = ship("Card Conflict Ship");
        Ship oneTimeShip = ship("Secondary Conflict Ship");
        Admiral admiral = admiralWithCards(reusableShip, oneTimeShip);
        RosterCard card = admiral.getRoster().getActiveCards().getFirst();
        RosterCard otherCard = admiral.getRoster().getOneTimeCards().getFirst();

        DeploymentRejection.UnavailableCard unavailable = new DeploymentRejection.UnavailableCard(card);
        DeploymentRejection.UnavailableCard unavailableCopy = new DeploymentRejection.UnavailableCard(card);
        DeploymentRejection.UnavailableCard differentUnavailable = new DeploymentRejection.UnavailableCard(otherCard);
        DeploymentRejection.DuplicateCard duplicate = new DeploymentRejection.DuplicateCard(card);
        DeploymentRejection.DuplicateCard duplicateCopy = new DeploymentRejection.DuplicateCard(card);
        DeploymentRejection.DuplicateCard differentDuplicate = new DeploymentRejection.DuplicateCard(otherCard);

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new DeploymentRejection.UnavailableCard(null)),
                () -> assertThrows(NullPointerException.class,
                        () -> new DeploymentRejection.DuplicateCard(null)),
                () -> assertSame(card, unavailable.card()),
                () -> assertEquals(unavailable, unavailableCopy),
                () -> assertEquals(unavailable.hashCode(), unavailableCopy.hashCode()),
                () -> assertNotEquals(unavailable, differentUnavailable),
                () -> assertSame(card, duplicate.card()),
                () -> assertEquals(duplicate, duplicateCopy),
                () -> assertEquals(duplicate.hashCode(), duplicateCopy.hashCode()),
                () -> assertNotEquals(duplicate, differentDuplicate));
    }

    @Test
    void insufficientOneTimeQuantityValidatesShipAndQuantityBounds() {
        Ship oneTimeShip = ship("Shortage Invariant Ship");
        Ship otherShip = ship("Other Shortage Ship");

        DeploymentRejection.InsufficientOneTimeQuantity zeroAvailable =
                new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 1, 0);
        DeploymentRejection.InsufficientOneTimeQuantity partialAvailable =
                new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 3, 1);
        DeploymentRejection.InsufficientOneTimeQuantity partialCopy =
                new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 3, 1);
        DeploymentRejection.InsufficientOneTimeQuantity differentShip =
                new DeploymentRejection.InsufficientOneTimeQuantity(otherShip, 3, 1);

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(null, 2, 1)),
                () -> assertThrows(NullPointerException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(null, 0, 0)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 1, -1)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 0, -1)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 0, 0)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 1, 1)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 0, 1)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, 1, 2)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new DeploymentRejection.InsufficientOneTimeQuantity(oneTimeShip, -1, 0)),
                () -> assertSame(oneTimeShip, zeroAvailable.ship()),
                () -> assertEquals(1, zeroAvailable.requestedQuantity()),
                () -> assertEquals(0, zeroAvailable.availableQuantity()),
                () -> assertSame(oneTimeShip, partialAvailable.ship()),
                () -> assertEquals(3, partialAvailable.requestedQuantity()),
                () -> assertEquals(1, partialAvailable.availableQuantity()),
                () -> assertEquals(partialAvailable, partialCopy),
                () -> assertEquals(partialAvailable.hashCode(), partialCopy.hashCode()),
                () -> assertNotEquals(partialAvailable, differentShip));
    }
}
