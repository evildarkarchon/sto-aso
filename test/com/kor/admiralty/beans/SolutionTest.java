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

import com.kor.admiralty.Globals;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies upfront structural invariants and defensive copying for
 * {@link AssignmentSolution} and {@link CompositeSolution}.
 */
class SolutionTest {

    /**
     * Creates canonical Ship facts for Solution invariant tests.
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
     * Creates an Admiral with the requested number of Active reusable Roster
     * cards.
     *
     * @param count number of distinct Active reusable cards to create
     * @return owned Active Roster cards in Roster order
     */
    private static List<RosterCard> activeCards(int count) {
        List<Ship> ships = IntStream.rangeClosed(1, count)
                .mapToObj(index -> ship("Solution Invariant Ship " + index))
                .toList();
        Admiral admiral = new Admiral(GameData.builder().ships(ships).build());
        admiral.addReusableShips(ships, RosterState.ACTIVE);
        return admiral.getRoster().getActiveCards();
    }

    /**
     * Builds a valid single-card Assignment Solution for composite invariant tests.
     *
     * @param planningRevision non-negative planning revision
     * @param score            captured score
     * @param card             selected Roster card for slot 0
     * @return valid AssignmentSolution
     */
    private static AssignmentSolution singleCardSolution(long planningRevision, double score, RosterCard card) {
        return new AssignmentSolution(0, planningRevision, 10, 10, 10, 0, score, new RosterCard[]{card, null, null});
    }

    @Test
    void assignmentSolutionRejectsNegativeRevisionNullArrayWrongLengthEmptyAndHoleySlots() {
        List<RosterCard> cards = activeCards(2);
        RosterCard first = cards.get(0);
        RosterCard second = cards.get(1);

        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, -1L, 0, 0, 0, 0, 0d,
                                new RosterCard[]{first, null, null})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, Long.MIN_VALUE, 0, 0, 0, 0, 0d,
                                new RosterCard[]{first, null, null})),
                () -> assertThrows(NullPointerException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d, new RosterCard[0])),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d, new RosterCard[]{first})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d, new RosterCard[]{first, second})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d,
                                new RosterCard[]{first, second, null, null})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d, new RosterCard[3])),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d,
                                new RosterCard[]{null, first, null})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d,
                                new RosterCard[]{null, null, first})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d,
                                new RosterCard[]{null, first, second})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentSolution(0, 0L, 0, 0, 0, 0, 0d,
                                new RosterCard[]{first, null, second})));
    }

    @Test
    void assignmentSolutionAcceptsContiguousPrefixesNonFiniteScoresAndClonesDefensively() {
        List<RosterCard> cards = activeCards(3);
        RosterCard first = cards.get(0);
        RosterCard second = cards.get(1);
        RosterCard third = cards.get(2);
        RosterCard[] sourceSlots = new RosterCard[]{first, second, null};

        AssignmentSolution twoCards = new AssignmentSolution(
                5, 0L, -10, 20, 30, 15, Double.NaN, sourceSlots);
        sourceSlots[0] = third;
        sourceSlots[2] = third;
        RosterCard[] returned = twoCards.getRosterCards();
        returned[1] = null;

        AssignmentSolution oneCard = new AssignmentSolution(
                0, 4L, 1, 2, 3, 4, Double.POSITIVE_INFINITY,
                new RosterCard[]{first, null, null});
        AssignmentSolution threeCards = new AssignmentSolution(
                -2, 7L, 10, 20, 30, -1, Double.NEGATIVE_INFINITY,
                new RosterCard[]{first, second, third});
        AssignmentSolution duplicateSlotCards = new AssignmentSolution(
                0, 1L, 0, 0, 0, 0, 1.5d,
                new RosterCard[]{first, first, null});

        assertAll(
                () -> assertEquals(5, twoCards.getEventCritRate()),
                () -> assertEquals(0L, twoCards.getPlanningRevision()),
                () -> assertEquals(-10, twoCards.getEng()),
                () -> assertEquals(20, twoCards.getTac()),
                () -> assertEquals(30, twoCards.getSci()),
                () -> assertEquals(15, twoCards.getCritRate()),
                () -> assertTrue(Double.isNaN(twoCards.getScore())),
                () -> assertArrayEquals(new RosterCard[]{first, second, null}, twoCards.getRosterCards()),
                () -> assertEquals(Double.POSITIVE_INFINITY, oneCard.getScore()),
                () -> assertArrayEquals(new RosterCard[]{first, null, null}, oneCard.getRosterCards()),
                () -> assertEquals(Double.NEGATIVE_INFINITY, threeCards.getScore()),
                () -> assertArrayEquals(new RosterCard[]{first, second, third}, threeCards.getRosterCards()),
                () -> assertArrayEquals(new RosterCard[]{first, first, null}, duplicateSlotCards.getRosterCards()),
                () -> assertTrue(duplicateSlotCards.toString().startsWith("Solution[")));
    }

    @Test
    void compositeSolutionRejectsNullInvalidCountNullElementsAndMixedRevisions() {
        List<RosterCard> cards = activeCards(Globals.MAX_ASSIGNMENTS + 1);
        AssignmentSolution first = singleCardSolution(1L, 1.0d, cards.get(0));
        AssignmentSolution second = singleCardSolution(1L, 2.0d, cards.get(1));
        AssignmentSolution third = singleCardSolution(1L, 3.0d, cards.get(2));
        AssignmentSolution fourth = singleCardSolution(1L, 4.0d, cards.get(3));
        AssignmentSolution differentRevision = singleCardSolution(2L, 1.0d, cards.get(1));

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new CompositeSolution((AssignmentSolution[]) null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new CompositeSolution()),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new CompositeSolution(first, second, third, fourth)),
                () -> assertThrows(NullPointerException.class,
                        () -> new CompositeSolution(new AssignmentSolution[]{null})),
                () -> assertThrows(NullPointerException.class,
                        () -> new CompositeSolution(first, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new CompositeSolution(first, differentRevision)));
    }

    @Test
    void compositeSolutionAcceptsOneToMaxMatchingChildrenAllowsDuplicateCardsAndClonesDefensively() {
        List<RosterCard> cards = activeCards(3);
        RosterCard firstCard = cards.get(0);
        RosterCard secondCard = cards.get(1);
        RosterCard thirdCard = cards.get(2);
        AssignmentSolution first = new AssignmentSolution(
                0, 3L, 10, 10, 10, 0, 1.25d, new RosterCard[]{firstCard, secondCard, null});
        AssignmentSolution second = singleCardSolution(3L, 2.5d, thirdCard);
        AssignmentSolution third = singleCardSolution(3L, 0.25d, firstCard);
        AssignmentSolution[] sourceChildren = new AssignmentSolution[]{first, second, third};

        CompositeSolution threeChildren = new CompositeSolution(sourceChildren);
        sourceChildren[0] = third;
        AssignmentSolution[] returned = threeChildren.getSolutions();
        returned[1] = first;

        CompositeSolution oneChild = new CompositeSolution(singleCardSolution(0L, Double.NaN, firstCard));
        CompositeSolution twoChildren = new CompositeSolution(first, second);

        assertAll(
                () -> assertEquals(3, threeChildren.size()),
                () -> assertEquals(3L, threeChildren.getPlanningRevision()),
                () -> assertEquals(4.0d, threeChildren.getScore()),
                () -> assertSame(first, threeChildren.getSolution(0)),
                () -> assertSame(second, threeChildren.getSolution(1)),
                () -> assertSame(third, threeChildren.getSolution(2)),
                () -> assertNull(threeChildren.getSolution(-1)),
                () -> assertNull(threeChildren.getSolution(3)),
                () -> assertArrayEquals(new AssignmentSolution[]{first, second, third}, threeChildren.getSolutions()),
                () -> assertEquals(List.of(firstCard, secondCard, thirdCard, firstCard),
                        threeChildren.getRosterCards()),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> threeChildren.getRosterCards().clear()),
                () -> assertTrue(threeChildren.toString().startsWith("CompositeSolution[4.0](")),
                () -> assertEquals(1, oneChild.size()),
                () -> assertEquals(0L, oneChild.getPlanningRevision()),
                () -> assertTrue(Double.isNaN(oneChild.getScore())),
                () -> assertEquals(2, twoChildren.size()),
                () -> assertEquals(3.75d, twoChildren.getScore()));
    }
}
