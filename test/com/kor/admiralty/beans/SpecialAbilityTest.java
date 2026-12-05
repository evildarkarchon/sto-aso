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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.beans;

import com.kor.admiralty.beans.SpecialAbility.Effects;
import com.kor.admiralty.beans.SpecialAbility.ParseStatus;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies SpecialAbility parsing, value semantics, production data coverage,
 * and direct three-slot scoring evaluation.
 */
class SpecialAbilityTest {

    private static final Effects EXPECTED_IDENTITY = new Effects(
            0, 0, 0,
            false, false, false,
            1.0d, 1.0d, 1.0d, 1.0d);

    /** Creates a minimal Ship with the supplied role and Special Ability. */
    private static Ship ship(String name, Role role, SpecialAbility ability) {
        return new Ship(ShipFaction.Federation, Tier.Tier6, Rarity.Common, role,
                name, 0, 0, 0, ability, StarshipTrait.none());
    }

    /**
     * Loads the real production Ship database and verifies exact status counts,
     * distinct descriptions, compound abilities, trimming, and isolated
     * UNRECOGNIZED descriptions.
     */
    @Test
    void productionShipDatabaseParsesWithExpectedStatusesAndIsolatedDescriptions() throws Exception {
        GameData data = GameData.load(Path.of("data"));

        assertEquals(558, data.ships().size());

        Map<ParseStatus, Integer> rowCounts = new EnumMap<>(ParseStatus.class);
        Map<ParseStatus, Set<String>> distinctByStatus = new EnumMap<>(ParseStatus.class);
        for (ParseStatus status : ParseStatus.values()) {
            rowCounts.put(status, 0);
            distinctByStatus.put(status, new HashSet<>());
        }
        Set<String> allDistinctDescriptions = new HashSet<>();

        for (Ship ship : data.ships()) {
            SpecialAbility ability = ship.getSpecialAbility();
            assertNotNull(ability, () -> "Missing SpecialAbility on " + ship.getName());
            String desc = ability.description();
            assertEquals(desc, ability.toString(), () -> "toString diverged on " + ship.getName());
            assertEquals(desc.trim(), desc, () -> "Untrimmed description on " + ship.getName());
            assertFalse(desc.isEmpty(), () -> "Unexpected empty description on " + ship.getName());

            ParseStatus status = ability.parseStatus();
            rowCounts.merge(status, 1, Integer::sum);
            distinctByStatus.get(status).add(desc);
            allDistinctDescriptions.add(desc);
        }

        assertEquals(121, allDistinctDescriptions.size());
        assertEquals(0, rowCounts.get(ParseStatus.NONE));
        assertEquals(56, rowCounts.get(ParseStatus.INERT));
        assertEquals(12, distinctByStatus.get(ParseStatus.INERT).size());
        assertEquals(8, rowCounts.get(ParseStatus.UNRECOGNIZED));
        assertEquals(Set.of(
                "'+20 SCI and ENG when Alone",
                "'+20 TAC and ENG when Alone",
                "'+20 TAC and SCI when Alone",
                "x2.5 BONUS from SCI"),
                distinctByStatus.get(ParseStatus.UNRECOGNIZED));
        assertEquals(494, rowCounts.get(ParseStatus.ACTIVE));
        assertEquals(105, distinctByStatus.get(ParseStatus.ACTIVE).size());

        // Regression: later UNRECOGNIZED rows must never clobber Temporal Battlecruiser.
        Ship temporal = data.ship("Temporal Battlecruiser");
        assertNotNull(temporal);
        assertEquals(ParseStatus.UNRECOGNIZED, temporal.getSpecialAbility().parseStatus());
        assertEquals("x2.5 BONUS from SCI", temporal.getSpecialAbility().description());
        assertEquals("x2.5 BONUS from SCI", temporal.getSpecialAbility().toString());

        // Trailing CSV whitespace is trimmed on parsed INERT descriptions.
        Ship fleetSupport = data.ship("Fleet Support Cruiser Retrofit");
        assertNotNull(fleetSupport);
        assertEquals(ParseStatus.INERT, fleetSupport.getSpecialAbility().parseStatus());
        assertEquals("-10% Maintenance per SciShip and TacShip", fleetSupport.getSpecialAbility().description());

        // Both compound "and" Ships parse as ACTIVE and evaluate both halves.
        Ship pastak = data.ship("U.S.S. Pastak");
        Ship appalachia = data.ship("U.S.S. Appalachia");
        assertNotNull(pastak);
        assertNotNull(appalachia);
        assertEquals(ParseStatus.ACTIVE, pastak.getSpecialAbility().parseStatus());
        assertEquals("Ignores +/- SCI from Events and +8 SCI per Any Ship",
                pastak.getSpecialAbility().description());
        assertEquals(ParseStatus.ACTIVE, appalachia.getSpecialAbility().parseStatus());
        assertEquals("Ignores +/- TAC from Events and +8 TAC per Any Ship",
                appalachia.getSpecialAbility().description());

        Ship companion = ship("Companion", Role.Eng, SpecialAbility.none());
        Effects pastakEffects = SpecialAbility.evaluate(pastak, companion, null);
        assertEquals(0, pastakEffects.bonusEng());
        assertEquals(0, pastakEffects.bonusTac());
        assertEquals(8, pastakEffects.bonusSci());
        assertFalse(pastakEffects.ignoreEventEng());
        assertFalse(pastakEffects.ignoreEventTac());
        assertTrue(pastakEffects.ignoreEventSci());

        Effects appalachiaEffects = SpecialAbility.evaluate(appalachia, companion, null);
        assertEquals(0, appalachiaEffects.bonusEng());
        assertEquals(8, appalachiaEffects.bonusTac());
        assertEquals(0, appalachiaEffects.bonusSci());
        assertFalse(appalachiaEffects.ignoreEventEng());
        assertTrue(appalachiaEffects.ignoreEventTac());
        assertFalse(appalachiaEffects.ignoreEventSci());
    }

    /** Null, empty, and whitespace-only inputs collapse to the shared none() singleton. */
    @Test
    void parseNullEmptyAndBlankReturnSharedNoneSingleton() {
        SpecialAbility none = SpecialAbility.none();

        assertSame(none, SpecialAbility.parse(null));
        assertSame(none, SpecialAbility.parse(""));
        assertSame(none, SpecialAbility.parse("   "));
        assertSame(none, SpecialAbility.parse("\t \n "));
        assertEquals(ParseStatus.NONE, none.parseStatus());
        assertEquals("", none.description());
        assertEquals("", none.toString());
    }

    /**
     * parseStrict rejects null, blank, and unrecognized inputs while accepting
     * both ACTIVE and INERT abilities.
     */
    @Test
    void parseStrictEnforcesNonNullRecognizedInputs() {
        assertThrows(NullPointerException.class, () -> SpecialAbility.parseStrict(null));
        assertThrows(IllegalArgumentException.class, () -> SpecialAbility.parseStrict(""));
        assertThrows(IllegalArgumentException.class, () -> SpecialAbility.parseStrict("   "));
        assertThrows(IllegalArgumentException.class, () -> SpecialAbility.parseStrict("unknown text"));
        assertThrows(IllegalArgumentException.class, () -> SpecialAbility.parseStrict("x2.5 BONUS from SCI"));
        assertThrows(IllegalArgumentException.class,
                () -> SpecialAbility.parseStrict("'+20 TAC and ENG when Alone"));

        SpecialAbility inert = SpecialAbility.parseStrict("-25% Maintenance per EngShip");
        assertEquals(ParseStatus.INERT, inert.parseStatus());
        assertEquals("-25% Maintenance per EngShip", inert.description());

        SpecialAbility active = SpecialAbility.parseStrict("  +10 ENG per TacShip  ");
        assertEquals(ParseStatus.ACTIVE, active.parseStatus());
        assertEquals("+10 ENG per TacShip", active.description());
    }

    /**
     * Compound composition validates operands, rejects unrecognized clauses,
     * joins non-empty descriptions, and derives aggregate ParseStatus.
     */
    @Test
    void compoundValidatesOperandsAndComputesAggregateStatus() {
        SpecialAbility active = SpecialAbility.parseStrict("+8 SCI per Any Ship");
        SpecialAbility inert = SpecialAbility.parseStrict("-25% Maintenance per EngShip");
        SpecialAbility unrecognized = SpecialAbility.parse("x2.5 BONUS from SCI");

        assertThrows(NullPointerException.class, () -> SpecialAbility.compound(null));
        assertThrows(NullPointerException.class, () -> SpecialAbility.compound(active, (SpecialAbility) null));
        assertThrows(IllegalArgumentException.class, () -> SpecialAbility.compound(unrecognized));
        assertThrows(IllegalArgumentException.class, () -> SpecialAbility.compound(active, unrecognized));

        SpecialAbility noneCompound = SpecialAbility.compound(SpecialAbility.none(), SpecialAbility.none());
        assertEquals(ParseStatus.NONE, noneCompound.parseStatus());
        assertEquals("", noneCompound.description());

        SpecialAbility inertCompound = SpecialAbility.compound(SpecialAbility.none(), inert);
        assertEquals(ParseStatus.INERT, inertCompound.parseStatus());
        assertEquals("-25% Maintenance per EngShip", inertCompound.description());

        SpecialAbility mixedCompound = SpecialAbility.compound(inert, active);
        assertEquals(ParseStatus.ACTIVE, mixedCompound.parseStatus());
        assertEquals("-25% Maintenance per EngShip and +8 SCI per Any Ship", mixedCompound.description());
    }

    /**
     * Value equality and hashCode compare canonical description, status, and
     * semantic representation without collapsing distinct compound, inert, or
     * unrecognized abilities.
     */
    @Test
    void valueEqualityAndHashCodeDistinguishCompoundInertUnrecognizedAndDescription() {
        SpecialAbility eng1 = SpecialAbility.parseStrict("+10 ENG per TacShip");
        SpecialAbility eng2 = SpecialAbility.parseStrict(" +10 ENG per TacShip ");
        assertEquals(eng1, eng2);
        assertEquals(eng1.hashCode(), eng2.hashCode());

        // Regression for old And super(null) equality bug.
        SpecialAbility pastak = SpecialAbility.parseStrict("Ignores +/- SCI from Events and +8 SCI per Any Ship");
        SpecialAbility pastakCopy = SpecialAbility.parseStrict("Ignores +/- SCI from Events and +8 SCI per Any Ship");
        SpecialAbility appalachia = SpecialAbility.parseStrict("Ignores +/- TAC from Events and +8 TAC per Any Ship");
        assertEquals(pastak, pastakCopy);
        assertEquals(pastak.hashCode(), pastakCopy.hashCode());
        assertNotEquals(pastak, appalachia);

        // Distinct UNRECOGNIZED strings are isolated values, not equal to each other or none().
        SpecialAbility unrec1 = SpecialAbility.parse("x2.5 BONUS from SCI");
        SpecialAbility unrec1Copy = SpecialAbility.parse("x2.5 BONUS from SCI");
        SpecialAbility unrec2 = SpecialAbility.parse("'+20 TAC and ENG when Alone");
        assertEquals(unrec1, unrec1Copy);
        assertEquals(unrec1.hashCode(), unrec1Copy.hashCode());
        assertNotEquals(unrec1, unrec2);
        assertNotEquals(unrec1, SpecialAbility.none());

        // Distinct INERT maintenance abilities are not equal.
        SpecialAbility maintEng = SpecialAbility.parseStrict("-25% Maintenance per EngShip");
        SpecialAbility maintEngCopy = SpecialAbility.parseStrict("-25% Maintenance per EngShip");
        SpecialAbility maintSci = SpecialAbility.parseStrict("-25% Maintenance per SciShip");
        SpecialAbility maintRate = SpecialAbility.parseStrict("-10% Maintenance per EngShip or SciShip");
        assertEquals(maintEng, maintEngCopy);
        assertEquals(maintEng.hashCode(), maintEngCopy.hashCode());
        assertNotEquals(maintEng, maintSci);
        assertNotEquals(maintEng, maintRate);
        assertNotEquals(maintEng, SpecialAbility.none());

        // Canonical description differences remain distinct even with matching scoring effects.
        SpecialAbility ignoreSingular = SpecialAbility.parseStrict("Ignore +/- ENG from Events");
        SpecialAbility ignorePlural = SpecialAbility.parseStrict("Ignores +/- ENG from Events");
        assertNotEquals(ignoreSingular, ignorePlural);
    }

    /**
     * Direct evaluation takes the cached identity fast path when no occupied
     * slot carries an active scoring effect.
     */
    @Test
    void evaluateUsesCachedIdentityFastPathWhenNoSlotIsActive() {
        Ship noneShip = ship("None", Role.Eng, SpecialAbility.none());
        Ship inertShip = ship("Inert", Role.Eng, SpecialAbility.parseStrict("-25% Maintenance per EngShip"));
        Ship unrecognizedShip = ship("Unrecognized", Role.Sci, SpecialAbility.parse("x2.5 BONUS from SCI"));

        Effects allEmpty = SpecialAbility.evaluate(null, null, null);
        Effects nonActive = SpecialAbility.evaluate(noneShip, inertShip, unrecognizedShip);
        Effects singleNone = SpecialAbility.evaluate(null, noneShip, null);

        assertEquals(EXPECTED_IDENTITY, allEmpty);
        assertSame(allEmpty, nonActive);
        assertSame(allEmpty, singleNone);
    }

    /** Direct evaluation enforces PerAnyShip Small Craft asymmetry and skips empty slots. */
    @Test
    void evaluateEnforcesPerAnyShipSmallCraftAsymmetryAndEmptySlots() {
        Ship engAny = ship("Eng Any", Role.Eng, SpecialAbility.parseStrict("+10 ENG per Any Ship"));
        Ship smcAny = ship("Smc Any", Role.Smc, SpecialAbility.parseStrict("+10 ENG per Any Ship"));
        Ship smcNotSmc = ship("Smc NotSmc", Role.Smc,
                SpecialAbility.parseStrict("+10 ENG per Any Ship (Not Small Craft)"));
        Ship tacCompanion = ship("Tac", Role.Tac, SpecialAbility.none());
        Ship smcCompanion = ship("Smc", Role.Smc, SpecialAbility.none());

        assertEquals(0, SpecialAbility.evaluate(engAny, null, null).bonusEng());
        assertEquals(10, SpecialAbility.evaluate(engAny, tacCompanion, null).bonusEng());
        assertEquals(0, SpecialAbility.evaluate(engAny, smcCompanion, null).bonusEng());
        assertEquals(10, SpecialAbility.evaluate(engAny, tacCompanion, smcCompanion).bonusEng());

        assertEquals(10, SpecialAbility.evaluate(smcAny, smcCompanion, null).bonusEng());
        assertEquals(10, SpecialAbility.evaluate(smcAny, tacCompanion, null).bonusEng());
        assertEquals(20, SpecialAbility.evaluate(smcAny, tacCompanion, smcCompanion).bonusEng());

        assertEquals(0, SpecialAbility.evaluate(smcNotSmc, smcCompanion, null).bonusEng());
        assertEquals(10, SpecialAbility.evaluate(smcNotSmc, tacCompanion, null).bonusEng());
        assertEquals(10, SpecialAbility.evaluate(smcNotSmc, tacCompanion, smcCompanion).bonusEng());
    }

    /** Direct evaluation applies PerShipCategory for matching single and dual roles. */
    @Test
    void evaluateAppliesPerShipCategoryMatches() {
        Ship single = ship("Single", Role.Eng, SpecialAbility.parseStrict("+10 SCI per TacShip"));
        Ship dual = ship("Dual", Role.Eng,
                SpecialAbility.parseStrict("+8 ENG and TAC per SciShip or TacShip"));
        Ship tac1 = ship("Tac1", Role.Tac, SpecialAbility.none());
        Ship tac2 = ship("Tac2", Role.Tac, SpecialAbility.none());
        Ship sci = ship("Sci", Role.Sci, SpecialAbility.none());
        Ship smc = ship("Smc", Role.Smc, SpecialAbility.none());

        Effects singleTwoTacs = SpecialAbility.evaluate(single, tac1, tac2);
        assertEquals(0, singleTwoTacs.bonusEng());
        assertEquals(0, singleTwoTacs.bonusTac());
        assertEquals(20, singleTwoTacs.bonusSci());
        assertEquals(0, SpecialAbility.evaluate(single, sci, smc).bonusSci());

        Effects dualMatched = SpecialAbility.evaluate(dual, sci, tac1);
        assertEquals(16, dualMatched.bonusEng());
        assertEquals(16, dualMatched.bonusTac());
        assertEquals(0, dualMatched.bonusSci());
        assertEquals(0, SpecialAbility.evaluate(dual, smc, null).bonusEng());
    }

    /** Direct evaluation applies WhenAlone only when exactly one slot is occupied. */
    @Test
    void evaluateAppliesWhenAloneOnlyForSingleOccupiedSlot() {
        Ship alone = ship("Alone", Role.Eng, SpecialAbility.parseStrict("+15 All Stats when Alone"));
        Ship companion = ship("Companion", Role.Tac, SpecialAbility.none());

        for (Effects solo : new Effects[] {
                SpecialAbility.evaluate(alone, null, null),
                SpecialAbility.evaluate(null, alone, null),
                SpecialAbility.evaluate(null, null, alone)
        }) {
            assertEquals(15, solo.bonusEng());
            assertEquals(15, solo.bonusTac());
            assertEquals(15, solo.bonusSci());
        }

        Effects paired = SpecialAbility.evaluate(alone, companion, null);
        assertEquals(0, paired.bonusEng());
        assertEquals(0, paired.bonusTac());
        assertEquals(0, paired.bonusSci());
    }

    /**
     * Direct evaluation applies IgnoreEvents last-writer-wins across slot order
     * and compound clause order.
     */
    @Test
    void evaluateOverwritesIgnoreEventFlagsInSlotAndCompoundOrder() {
        Ship ignoreEng = ship("Eng", Role.Eng, SpecialAbility.parseStrict("Ignores +/- ENG from Events"));
        Ship ignoreTac = ship("Tac", Role.Tac, SpecialAbility.parseStrict("Ignores +/- TAC from Events"));
        Ship ignoreAll = ship("All", Role.Smc, SpecialAbility.parseStrict("Ignores ALL Event Modifiers"));

        Effects engThenTac = SpecialAbility.evaluate(ignoreEng, ignoreTac, null);
        assertFalse(engThenTac.ignoreEventEng());
        assertTrue(engThenTac.ignoreEventTac());
        assertFalse(engThenTac.ignoreEventSci());

        Effects tacThenEng = SpecialAbility.evaluate(ignoreTac, ignoreEng, null);
        assertTrue(tacThenEng.ignoreEventEng());
        assertFalse(tacThenEng.ignoreEventTac());
        assertFalse(tacThenEng.ignoreEventSci());

        Effects allThenEng = SpecialAbility.evaluate(ignoreAll, ignoreEng, null);
        assertTrue(allThenEng.ignoreEventEng());
        assertFalse(allThenEng.ignoreEventTac());
        assertFalse(allThenEng.ignoreEventSci());

        Ship compoundSciLast = ship("Compound", Role.Eng, SpecialAbility.compound(
                SpecialAbility.parseStrict("Ignores ALL Event Modifiers"),
                SpecialAbility.parseStrict("Ignores +/- SCI from Events")));
        Effects compoundEffects = SpecialAbility.evaluate(compoundSciLast, null, null);
        assertFalse(compoundEffects.ignoreEventEng());
        assertFalse(compoundEffects.ignoreEventTac());
        assertTrue(compoundEffects.ignoreEventSci());
    }

    /** Direct evaluation adds critical multiplier deltas onto the base 1.0x multipliers. */
    @Test
    void evaluateAddsCriticalMultiplierDeltas() {
        Ship eng2x = ship("Eng2x", Role.Eng, SpecialAbility.parseStrict("2x Critical Rating from ENG"));
        Ship engSci15x = ship("EngSci", Role.Sci,
                SpecialAbility.parseStrict("1.5x Critical Rating from ENG and SCI"));
        Ship event2x = ship("Event2x", Role.Tac,
                SpecialAbility.parseStrict("2x Critical Rating from Events"));

        Effects combined = SpecialAbility.evaluate(eng2x, engSci15x, event2x);
        assertEquals(2.0d, combined.eventCritMultiplier(), 1e-12);
        assertEquals(2.5d, combined.engCritMultiplier(), 1e-12);
        assertEquals(1.0d, combined.tacCritMultiplier(), 1e-12);
        assertEquals(1.5d, combined.sciCritMultiplier(), 1e-12);

        Effects twoEng2x = SpecialAbility.evaluate(eng2x, eng2x, null);
        assertEquals(1.0d, twoEng2x.eventCritMultiplier(), 1e-12);
        assertEquals(3.0d, twoEng2x.engCritMultiplier(), 1e-12);
        assertEquals(1.0d, twoEng2x.tacCritMultiplier(), 1e-12);
        assertEquals(1.0d, twoEng2x.sciCritMultiplier(), 1e-12);

        Ship all5x = ship("All5x", Role.Smc,
                SpecialAbility.parseStrict("5x Critical Rating from ALL Stats (Not Small Craft)"));
        Effects allEffects = SpecialAbility.evaluate(all5x, null, null);
        assertEquals(1.0d, allEffects.eventCritMultiplier(), 1e-12);
        assertEquals(5.0d, allEffects.engCritMultiplier(), 1e-12);
        assertEquals(5.0d, allEffects.tacCritMultiplier(), 1e-12);
        assertEquals(5.0d, allEffects.sciCritMultiplier(), 1e-12);
    }

    /** Inert maintenance abilities produce zero scoring effects even with matching companions. */
    @Test
    void evaluateTreatsInertMaintenanceAsNoOpEvenWhenCompanionMatches() {
        Ship maint = ship("Maint", Role.Eng, SpecialAbility.parseStrict("-25% Maintenance per EngShip"));
        Ship engCompanion = ship("Eng", Role.Eng, SpecialAbility.none());

        Effects effects = SpecialAbility.evaluate(maint, engCompanion, null);
        assertEquals(EXPECTED_IDENTITY, effects);
    }
}
