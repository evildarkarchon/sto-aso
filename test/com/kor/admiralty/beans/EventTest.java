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

import com.kor.admiralty.enums.EventReward;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies construction invariants, signed-modifier support, display
 * formatting, and structural equality for {@link Event}.
 */
class EventTest {

    @Test
    void constructorRejectsNullFieldsAndBlankName() {
        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new Event(null, 0, 0, 0, 0, EventReward.None)),
                () -> assertThrows(NullPointerException.class,
                        () -> new Event("Ion Storm", 0, 0, 0, 0, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new Event("", 0, 0, 0, 0, EventReward.None)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new Event("   \t\n ", 0, 0, 0, 0, EventReward.None)));
    }

    @Test
    void allowsSignedStatsCritRateAndNoneOrClassifiedRewards() {
        Event signedWithNone = new Event("  Ion Storm  ", -20, -10, 15, -5, EventReward.None);
        Event positiveWithReward = new Event("First Contact Day", 0, 10, 25, 5, EventReward.DilithiumL);

        assertAll(
                () -> assertEquals("Ion Storm", signedWithNone.name()),
                () -> assertEquals("Ion Storm", signedWithNone.toString()),
                () -> assertEquals(-20, signedWithNone.eng()),
                () -> assertEquals(-10, signedWithNone.tac()),
                () -> assertEquals(15, signedWithNone.sci()),
                () -> assertEquals(-5, signedWithNone.critRate()),
                () -> assertEquals(EventReward.None, signedWithNone.reward()),
                () -> assertEquals("First Contact Day", positiveWithReward.name()),
                () -> assertEquals("First Contact Day", positiveWithReward.toString()),
                () -> assertEquals(EventReward.DilithiumL, positiveWithReward.reward()));
    }

    @Test
    void structuralEqualityAndHashCodeCoverAllComponents() {
        Event left = new Event("  Ion Storm  ", -20, -10, 15, -5, EventReward.None);
        Event right = new Event("Ion Storm", -20, -10, 15, -5, EventReward.None);
        Event differentCrit = new Event("Ion Storm", -20, -10, 15, 0, EventReward.None);
        Event differentReward = new Event("Ion Storm", -20, -10, 15, -5, EventReward.EcM);

        assertAll(
                () -> assertEquals(left, right),
                () -> assertEquals(left.hashCode(), right.hashCode()),
                () -> assertNotEquals(left, differentCrit),
                () -> assertNotEquals(left, differentReward));
    }
}
