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
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies construction invariants, icon-name compatibility, structural
 * equality, and deterministic natural ordering for immutable {@link Ship}.
 */
class ShipTest {

    private static Ship baseShip() {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "U.S.S. Enterprise",
                50,
                40,
                30,
                SpecialAbility.none(),
                StarshipTrait.none());
    }

    @Test
    void constructorRejectsNullReferencesBlankNameAndNegativeStats() {
        assertAll(
                () -> assertThrows(NullPointerException.class, () -> new Ship(
                        null, Tier.Tier6, Rarity.Epic, Role.Eng, "Ship", 10, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(NullPointerException.class, () -> new Ship(
                        ShipFaction.Federation, null, Rarity.Epic, Role.Eng, "Ship", 10, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(NullPointerException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, null, Role.Eng, "Ship", 10, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(NullPointerException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, null, "Ship", 10, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(NullPointerException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, null, 10, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(NullPointerException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Ship", 10, 10, 10,
                        null, StarshipTrait.none())),
                () -> assertThrows(NullPointerException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Ship", 10, 10, 10,
                        SpecialAbility.none(), null)),
                () -> assertThrows(IllegalArgumentException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "", 10, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(IllegalArgumentException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "   \t\n ", 10, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(IllegalArgumentException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Ship", -1, 10, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(IllegalArgumentException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Ship", 10, -1, 10,
                        SpecialAbility.none(), StarshipTrait.none())),
                () -> assertThrows(IllegalArgumentException.class, () -> new Ship(
                        ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Ship", 10, 10, -1,
                        SpecialAbility.none(), StarshipTrait.none())));
    }

    @Test
    void constructorTrimsNameAllowsZeroStatsAndUnclassifiedNoneEnums() {
        StarshipTrait trait = new StarshipTrait("Emergency Weapon Cycle", "Passive", "Reduces weapon power cost.");
        SpecialAbility ability = SpecialAbility.parseStrict("+10 ENG per EngShip");

        Ship ship = new Ship(
                ShipFaction.None,
                Tier.None,
                Rarity.None,
                Role.None,
                "  U.S.S. Unclassified  ",
                0,
                0,
                0,
                ability,
                trait);

        assertAll(
                () -> assertEquals(ShipFaction.None, ship.getFaction()),
                () -> assertEquals(Tier.None, ship.getTier()),
                () -> assertEquals(Rarity.None, ship.getRarity()),
                () -> assertEquals(Role.None, ship.getRole()),
                () -> assertEquals("U.S.S. Unclassified", ship.getName()),
                () -> assertEquals("U.S.S. Unclassified", ship.toString()),
                () -> assertEquals(0, ship.getEng()),
                () -> assertEquals(0, ship.getTac()),
                () -> assertEquals(0, ship.getSci()),
                () -> assertEquals(ability, ship.getSpecialAbility()),
                () -> assertEquals(trait, ship.getTrait()),
                () -> assertTrue(ship.hasTrait()));

        assertFalse(baseShip().hasTrait());
    }

    @Test
    void getIconNamePreservesHistoricalNormalizationRules() {
        assertAll(
                () -> assertEquals("USS_Enterprise.png", shipWithName("U.S.S. Enterprise").getIconName()),
                () -> assertEquals("Class_F_Shuttle.png", shipWithName("Class F Shuttle").getIconName()),
                () -> assertEquals("JemHadar_Light_Battlecruiser_T6.png",
                        shipWithName("Jem'Hadar Light Battlecruiser [T6]").getIconName()),
                () -> assertEquals("Tellarite_Pralim_Flight_Deck_Assault_Cruiser_T6.png",
                        shipWithName("Tellarite Pralim Flight-Deck Assault Cruiser (T6)").getIconName()),
                () -> assertEquals("Fleet_Arbiter_Battlecruiser.png",
                        shipWithName("Fleet Arbiter Battlecruiser").getIconName()),
                () -> assertEquals("Stripped_Replacement.png",
                        shipWithName("Stripped\uFFFD Replacement").getIconName()));
    }

    @Test
    void equalsAndHashCodeCoverAllTenCanonicalFields() {
        Ship base = baseShip();
        Ship equalCopy = new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                "  U.S.S. Enterprise  ",
                50,
                40,
                30,
                SpecialAbility.none(),
                StarshipTrait.none());

        assertEquals(base, base);
        assertEquals(base, equalCopy);
        assertEquals(base.hashCode(), equalCopy.hashCode());
        assertNotEquals(base, null);
        assertNotEquals(base, "U.S.S. Enterprise");

        List<Ship> singleFieldVariants = List.of(
                new Ship(ShipFaction.Klingon, Tier.Tier6, Rarity.Epic, Role.Eng, "U.S.S. Enterprise",
                        50, 40, 30, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier5, Rarity.Epic, Role.Eng, "U.S.S. Enterprise",
                        50, 40, 30, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.UltraRare, Role.Eng, "U.S.S. Enterprise",
                        50, 40, 30, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Tac, "U.S.S. Enterprise",
                        50, 40, 30, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "U.S.S. Defiant",
                        50, 40, 30, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "U.S.S. Enterprise",
                        51, 40, 30, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "U.S.S. Enterprise",
                        50, 41, 30, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "U.S.S. Enterprise",
                        50, 40, 31, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "U.S.S. Enterprise",
                        50, 40, 30, SpecialAbility.parseStrict("+10 ENG per EngShip"), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "U.S.S. Enterprise",
                        50, 40, 30, SpecialAbility.none(), StarshipTrait.named("Emergency Weapon Cycle")));

        for (Ship variant : singleFieldVariants) {
            assertNotEquals(base, variant, () -> "Expected inequality for variant differing from base: " + variant);
            assertNotEquals(variant, base);
        }
    }

    @Test
    void compareToUsesPrimaryTierRarityRoleNameOrder() {
        Ship tier1 = new Ship(ShipFaction.Universal, Tier.Tier1, Rarity.Epic, Role.Tac, "Zulu",
                99, 99, 99, SpecialAbility.none(), StarshipTrait.none());
        Ship common = new Ship(ShipFaction.Universal, Tier.Tier6, Rarity.Common, Role.Tac, "Zulu",
                99, 99, 99, SpecialAbility.none(), StarshipTrait.none());
        Ship engAlpha = new Ship(ShipFaction.Universal, Tier.Tier6, Rarity.Rare, Role.Eng, "Alpha",
                99, 99, 99, SpecialAbility.none(), StarshipTrait.none());
        Ship engZulu = new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Rare, Role.Eng, "Zulu",
                1, 1, 1, SpecialAbility.none(), StarshipTrait.none());
        Ship sciAlpha = new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Rare, Role.Sci, "Alpha",
                1, 1, 1, SpecialAbility.none(), StarshipTrait.none());

        List<Ship> expected = List.of(tier1, common, engAlpha, engZulu, sciAlpha);
        List<Ship> sorted = List.of(sciAlpha, engZulu, common, tier1, engAlpha).stream().sorted().toList();

        assertEquals(expected, sorted);
        assertThrows(NullPointerException.class, () -> tier1.compareTo(null));
    }

    @Test
    void compareToBreaksTiesDeterministicallyAndIsConsistentWithEqualsInSortedCollections() {
        SpecialAbility parsedA = SpecialAbility.parseStrict("+10 ENG per EngShip");
        SpecialAbility parsedB = SpecialAbility.parseStrict("+10 TAC per TacShip");
        SpecialAbility inert = SpecialAbility.parseStrict("-10% Maintenance per EngShip");
        SpecialAbility unrecognized = SpecialAbility.parse("Unrecognized custom bonus");
        assertEquals(SpecialAbility.ParseStatus.INERT, inert.parseStatus());
        assertEquals(SpecialAbility.ParseStatus.UNRECOGNIZED, unrecognized.parseStatus());
        StarshipTrait traitNamed = StarshipTrait.named("Alpha Trait");
        StarshipTrait traitAttrA = new StarshipTrait("Alpha Trait", "Active", "Desc A");
        StarshipTrait traitAttrB = new StarshipTrait("Alpha Trait", "Passive", "Desc A");
        StarshipTrait traitDescB = new StarshipTrait("Alpha Trait", "Passive", "Desc B");

        List<Ship> samePrimaryKeyVariants = List.of(
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Klingon, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        20, 10, 10, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 20, 10, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 20, SpecialAbility.none(), StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, parsedA, StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, parsedB, StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, inert, StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, unrecognized, StarshipTrait.none()),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, SpecialAbility.none(), traitNamed),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, SpecialAbility.none(), traitAttrA),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, SpecialAbility.none(), traitAttrB),
                new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Epic, Role.Eng, "Shared",
                        10, 10, 10, SpecialAbility.none(), traitDescB));

        TreeSet<Ship> sortedSet = new TreeSet<>(samePrimaryKeyVariants);
        TreeMap<Ship, Integer> sortedMap = new TreeMap<>();
        for (int index = 0; index < samePrimaryKeyVariants.size(); index++) {
            sortedMap.put(samePrimaryKeyVariants.get(index), index);
        }

        assertEquals(samePrimaryKeyVariants.size(), sortedSet.size(),
                "TreeSet must retain every non-equal Ship without coalescing ties");
        assertEquals(samePrimaryKeyVariants.size(), sortedMap.size(),
                "TreeMap must retain every non-equal Ship without overwriting keys");

        for (int i = 0; i < samePrimaryKeyVariants.size(); i++) {
            Ship left = samePrimaryKeyVariants.get(i);
            assertEquals(0, left.compareTo(left));
            for (int j = 0; j < samePrimaryKeyVariants.size(); j++) {
                Ship right = samePrimaryKeyVariants.get(j);
                int forward = left.compareTo(right);
                int reverse = right.compareTo(left);
                assertEquals(Integer.signum(forward), -Integer.signum(reverse),
                        "compareTo must be antisymmetric");
                assertEquals(left.equals(right), forward == 0,
                        "compareTo == 0 must match equals()");
            }
        }
    }

    private static Ship shipWithName(String name) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                name,
                10,
                10,
                10,
                SpecialAbility.none(),
                StarshipTrait.none());
    }
}
