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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies construction invariants, duration math, display formatting, and
 * structural equality for {@link AssignmentTemplate}.
 */
class AssignmentTemplateTest {

    @Test
    void constructorRejectsNullsBlankNameRarityNoneAndNegativeNumbers() {
        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new AssignmentTemplate(null, Rarity.Uncommon, 45, 40, 65, 2, 30)),
                () -> assertThrows(NullPointerException.class,
                        () -> new AssignmentTemplate("Chart the B'Tran Cluster", null, 45, 40, 65, 2, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("", Rarity.Uncommon, 45, 40, 65, 2, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("   \t\n ", Rarity.Uncommon, 45, 40, 65, 2, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("Chart the B'Tran Cluster", Rarity.None, 45, 40, 65, 2, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("Chart the B'Tran Cluster", Rarity.Uncommon, -1, 40, 65, 2, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("Chart the B'Tran Cluster", Rarity.Uncommon, 45, -1, 65, 2, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, -1, 2, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, -1, 30)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssignmentTemplate("Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, -1)));
    }

    @ParameterizedTest
    @EnumSource(value = Rarity.class, names = "None", mode = EnumSource.Mode.EXCLUDE)
    void acceptsEveryClassifiedRarityAndZeroNumericComponents(Rarity rarity) {
        AssignmentTemplate template = new AssignmentTemplate("  Patrol Sector  ", rarity, 0, 0, 0, 0, 0);

        assertAll(
                () -> assertEquals("Patrol Sector", template.name()),
                () -> assertEquals(rarity, template.rarity()),
                () -> assertEquals(0, template.eng()),
                () -> assertEquals(0, template.tac()),
                () -> assertEquals(0, template.sci()),
                () -> assertEquals(0, template.hours()),
                () -> assertEquals(0, template.minutes()),
                () -> assertEquals(0, template.duration()),
                () -> assertEquals("Patrol Sector", template.toString()));
    }

    @Test
    void durationToStringAndStructuralEqualityReflectRecordState() {
        AssignmentTemplate left = new AssignmentTemplate(
                "  Chart the B'Tran Cluster  ", Rarity.Uncommon, 45, 40, 65, 2, 30);
        AssignmentTemplate right = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 30);
        AssignmentTemplate differentMinutes = new AssignmentTemplate(
                "Chart the B'Tran Cluster", Rarity.Uncommon, 45, 40, 65, 2, 45);

        assertAll(
                () -> assertEquals("Chart the B'Tran Cluster", left.name()),
                () -> assertEquals("Chart the B'Tran Cluster", left.toString()),
                () -> assertEquals(150, left.duration()),
                () -> assertEquals(165, differentMinutes.duration()),
                () -> assertEquals(left, right),
                () -> assertEquals(left.hashCode(), right.hashCode()),
                () -> assertNotEquals(left, differentMinutes));
    }
}
