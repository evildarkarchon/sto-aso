/*******************************************************************************
 * Copyright (C) 2026 Dave Kor
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *******************************************************************************/
package com.kor.admiralty.beans;

import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies invariants, factories, predicates, and Ship integration for
 * {@link StarshipTrait}.
 */
class StarshipTraitTest {

    @Test
    void noneReturnsSharedEmptySingleton() {
        StarshipTrait first = StarshipTrait.none();
        StarshipTrait second = StarshipTrait.none();

        assertSame(first, second);
        assertEquals("", first.name());
        assertEquals("", first.attributes());
        assertEquals("", first.description());
        assertFalse(first.isPresent());
        assertFalse(first.hasAttributes());
        assertFalse(first.hasDescription());
    }

    @Test
    void namedTrimsInputAndMapsNullOrBlankToNone() {
        assertSame(StarshipTrait.none(), StarshipTrait.named(null));
        assertSame(StarshipTrait.none(), StarshipTrait.named(""));
        assertSame(StarshipTrait.none(), StarshipTrait.named("   \t\n  "));

        StarshipTrait trait = StarshipTrait.named("  Emergency Weapon Cycle  ");

        assertEquals("Emergency Weapon Cycle", trait.name());
        assertEquals("", trait.attributes());
        assertEquals("", trait.description());
        assertTrue(trait.isPresent());
        assertFalse(trait.hasAttributes());
        assertFalse(trait.hasDescription());
    }

    @Test
    void constructorRejectsNullComponents() {
        assertThrows(NullPointerException.class, () -> new StarshipTrait(null, "", ""));
        assertThrows(NullPointerException.class, () -> new StarshipTrait("Trait", null, ""));
        assertThrows(NullPointerException.class, () -> new StarshipTrait("Trait", "", null));
    }

    @Test
    void constructorTrimsComponentsAndAllowsAllBlank() {
        StarshipTrait blank = new StarshipTrait("  ", " ", "\t");
        assertEquals(StarshipTrait.none(), blank);
        assertFalse(blank.isPresent());

        StarshipTrait full = new StarshipTrait(
                "  Emergency Response  ",
                "  Passive  ",
                "  Reduces hull heal cooldown.\n * -10% Recharge Time  ");

        assertEquals("Emergency Response", full.name());
        assertEquals("Passive", full.attributes());
        assertEquals("Reduces hull heal cooldown.\n * -10% Recharge Time", full.description());
        assertTrue(full.isPresent());
        assertTrue(full.hasAttributes());
        assertTrue(full.hasDescription());
    }

    @Test
    void constructorRejectsBlankNameWhenAttributesOrDescriptionPresent() {
        assertThrows(IllegalArgumentException.class, () -> new StarshipTrait("", "Passive", ""));
        assertThrows(IllegalArgumentException.class, () -> new StarshipTrait("   ", "", "Some description"));
        assertThrows(IllegalArgumentException.class, () -> new StarshipTrait(" ", "Passive", "Some description"));
    }

    @Test
    void predicatesReflectPopulatedFields() {
        StarshipTrait nameOnly = new StarshipTrait("Majority – Minority", "", "");
        assertTrue(nameOnly.isPresent());
        assertFalse(nameOnly.hasAttributes());
        assertFalse(nameOnly.hasDescription());

        StarshipTrait withDescription = new StarshipTrait("Checkmate", "", "Boosts exotic and projectile damage.");
        assertTrue(withDescription.isPresent());
        assertFalse(withDescription.hasAttributes());
        assertTrue(withDescription.hasDescription());

        StarshipTrait withAttributes = new StarshipTrait("Passive Only", "Passive", "");
        assertTrue(withAttributes.isPresent());
        assertTrue(withAttributes.hasAttributes());
        assertFalse(withAttributes.hasDescription());
    }

    @Test
    void structuralEqualityAndHashCodeIgnoreSurroundingWhitespace() {
        StarshipTrait left = new StarshipTrait("All Hands On Deck", "Passive", "Reduces Science recharge.");
        StarshipTrait right = new StarshipTrait("  All Hands On Deck ", " Passive ", " Reduces Science recharge. ");

        assertEquals(left, right);
        assertEquals(left.hashCode(), right.hashCode());
    }

    @Test
    void shipEnforcesNonNullStarshipTraitAndDelegatesHasTrait() {
        assertThrows(NullPointerException.class, () -> new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "U.S.S. Enterprise",
                50,
                50,
                50,
                SpecialAbility.none(),
                null));

        Ship withoutTrait = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "U.S.S. Enterprise",
                50,
                50,
                50,
                SpecialAbility.none(),
                StarshipTrait.none());

        assertSame(StarshipTrait.none(), withoutTrait.getTrait());
        assertFalse(withoutTrait.hasTrait());

        StarshipTrait resolved = new StarshipTrait("Emergency Weapon Cycle", "", "Fires faster.");
        Ship withResolvedTrait = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "U.S.S. Enterprise",
                50,
                50,
                50,
                SpecialAbility.none(),
                resolved);
        assertEquals(resolved, withResolvedTrait.getTrait());
        assertTrue(withResolvedTrait.hasTrait());

        Ship withNamedTrait = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "U.S.S. Defiant",
                50,
                50,
                50,
                SpecialAbility.none(),
                StarshipTrait.named("  Withering Barrage  "));
        assertEquals(StarshipTrait.named("Withering Barrage"), withNamedTrait.getTrait());
        assertTrue(withNamedTrait.hasTrait());
    }
}
