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
package com.kor.admiralty.enums;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies canonical labels, maintenance durations, Rarity parsing, and pure
 * sort-order tokens for domain enums.
 */
class DomainEnumsTest {

    /**
     * Verifies every Rarity constant exposes its exact canonical label via
     * {@link Rarity#toString()}.
     */
    @Test
    void rarityToStringPreservesCanonicalLabels() {
        Map<Rarity, String> expected = new LinkedHashMap<>();
        expected.put(Rarity.None, "Rarity");
        expected.put(Rarity.Common, "Common");
        expected.put(Rarity.Uncommon, "Uncommon");
        expected.put(Rarity.Rare, "Rare");
        expected.put(Rarity.VeryRare, "Very Rare");
        expected.put(Rarity.UltraRare, "Ultra Rare");
        expected.put(Rarity.Epic, "Epic");

        assertEquals(expected.size(), Rarity.values().length);
        for (Map.Entry<Rarity, String> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), entry.getKey().toString(),
                    () -> "Unexpected toString() for " + entry.getKey().name());
        }
    }

    /**
     * Verifies {@link Rarity#fromString(String)} matches all seven canonical
     * labels case-insensitively, rejects null with {@link NullPointerException},
     * and rejects unknown tokens with an informative
     * {@link IllegalArgumentException}.
     */
    @Test
    void rarityFromStringParsesLabelsCaseInsensitivelyAndRejectsInvalidInput() {
        for (Rarity rarity : Rarity.values()) {
            assertEquals(rarity, Rarity.fromString(rarity.toString()));
        }

        IllegalArgumentException unknown = assertThrows(
                IllegalArgumentException.class,
                () -> Rarity.fromString("Mythic"));

        assertAll(
                () -> assertEquals(Rarity.None, Rarity.fromString("rarity")),
                () -> assertEquals(Rarity.Common, Rarity.fromString("COMMON")),
                () -> assertEquals(Rarity.Uncommon, Rarity.fromString("uNcOmMoN")),
                () -> assertEquals(Rarity.Rare, Rarity.fromString("rArE")),
                () -> assertEquals(Rarity.VeryRare, Rarity.fromString("vErY rArE")),
                () -> assertEquals(Rarity.UltraRare, Rarity.fromString("ULTRA RARE")),
                () -> assertEquals(Rarity.Epic, Rarity.fromString("epic")),
                () -> assertTrue(unknown.getMessage().contains("Mythic"),
                        () -> "Expected unknown token in message, got: " + unknown.getMessage()),
                () -> assertThrows(NullPointerException.class, () -> Rarity.fromString(null)));
    }

    /**
     * Verifies every Tier constant exposes its exact canonical label and
     * maintenance duration.
     */
    @Test
    void tierPreservesCanonicalLabelsAndMaintenanceTimes() {
        Map<Tier, String> expectedLabels = new LinkedHashMap<>();
        expectedLabels.put(Tier.None, "Unknown Tier");
        expectedLabels.put(Tier.SmallCraft, "Small Craft");
        expectedLabels.put(Tier.Tier1, "Tier 1");
        expectedLabels.put(Tier.Tier2, "Tier 2");
        expectedLabels.put(Tier.Tier3, "Tier 3");
        expectedLabels.put(Tier.Tier4, "Tier 4");
        expectedLabels.put(Tier.Tier5, "Tier 5");
        expectedLabels.put(Tier.Tier6, "Tier 6");

        Map<Tier, String> expectedMaintenance = new LinkedHashMap<>();
        expectedMaintenance.put(Tier.None, "--");
        expectedMaintenance.put(Tier.SmallCraft, "5m");
        expectedMaintenance.put(Tier.Tier1, "30m");
        expectedMaintenance.put(Tier.Tier2, "2h");
        expectedMaintenance.put(Tier.Tier3, "4h 30m");
        expectedMaintenance.put(Tier.Tier4, "8h");
        expectedMaintenance.put(Tier.Tier5, "12h 30m");
        expectedMaintenance.put(Tier.Tier6, "18h");

        assertEquals(expectedLabels.size(), Tier.values().length);
        assertEquals(expectedMaintenance.size(), Tier.values().length);
        for (Tier tier : Tier.values()) {
            assertAll(
                    () -> assertEquals(expectedLabels.get(tier), tier.toString(),
                            () -> "Unexpected toString() for " + tier.name()),
                    () -> assertEquals(expectedMaintenance.get(tier), tier.getMaintenanceTime(),
                            () -> "Unexpected getMaintenanceTime() for " + tier.name()));
        }
    }

    /**
     * Verifies every Role constant exposes its exact canonical label.
     */
    @Test
    void roleToStringPreservesCanonicalLabels() {
        Map<Role, String> expected = new LinkedHashMap<>();
        expected.put(Role.None, "None");
        expected.put(Role.Eng, "Engineering Ship");
        expected.put(Role.Sci, "Science Ship");
        expected.put(Role.Tac, "Tactical Ship");
        expected.put(Role.Smc, "Small Craft");

        assertEquals(expected.size(), Role.values().length);
        for (Map.Entry<Role, String> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), entry.getKey().toString(),
                    () -> "Unexpected toString() for " + entry.getKey().name());
        }
    }

    /**
     * Verifies every ShipFaction constant exposes its exact canonical label.
     */
    @Test
    void shipFactionToStringPreservesCanonicalLabels() {
        Map<ShipFaction, String> expected = new LinkedHashMap<>();
        expected.put(ShipFaction.None, "Faction");
        expected.put(ShipFaction.Federation, "Federation");
        expected.put(ShipFaction.Klingon, "Klingon");
        expected.put(ShipFaction.Romulan, "Romulan");
        expected.put(ShipFaction.JemHadar, "JemHadar");
        expected.put(ShipFaction.Universal, "Universal");

        assertEquals(expected.size(), ShipFaction.values().length);
        for (Map.Entry<ShipFaction, String> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), entry.getKey().toString(),
                    () -> "Unexpected toString() for " + entry.getKey().name());
        }
    }

    /**
     * Verifies every PlayerFaction constant exposes its exact canonical label.
     */
    @Test
    void playerFactionToStringPreservesCanonicalLabels() {
        Map<PlayerFaction, String> expected = new LinkedHashMap<>();
        expected.put(PlayerFaction.Federation, "Federation");
        expected.put(PlayerFaction.Klingon, "Klingon");
        expected.put(PlayerFaction.RomulanFed, "Romulan (Fed)");
        expected.put(PlayerFaction.RomulanKDF, "Romulan (KDF)");
        expected.put(PlayerFaction.JemHadarFed, "Jem'Hadar (Fed)");
        expected.put(PlayerFaction.JemHadarKDF, "Jem'Hadar (KDF)");

        assertEquals(expected.size(), PlayerFaction.values().length);
        for (Map.Entry<PlayerFaction, String> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), entry.getKey().toString(),
                    () -> "Unexpected toString() for " + entry.getKey().name());
        }
    }

    /**
     * Verifies every ShipPriority constant exposes its exact canonical label.
     */
    @Test
    void shipPriorityToStringPreservesCanonicalLabels() {
        Map<ShipPriority, String> expected = new LinkedHashMap<>();
        expected.put(ShipPriority.Active, "Active Ships");
        expected.put(ShipPriority.OneTime, "One-Time Ships");

        assertEquals(expected.size(), ShipPriority.values().length);
        for (Map.Entry<ShipPriority, String> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), entry.getKey().toString(),
                    () -> "Unexpected toString() for " + entry.getKey().name());
        }
    }

    /**
     * Verifies every EventReward constant exposes its exact canonical label,
     * including explicit {@code "None"} labels for maintenance-reduction values.
     */
    @Test
    void eventRewardToStringPreservesCanonicalLabels() {
        Map<EventReward, String> expected = new LinkedHashMap<>();
        expected.put(EventReward.None, "None");
        expected.put(EventReward.EcS, "Small Energy Credit Package");
        expected.put(EventReward.EcM, "Medium Energy Credit Package");
        expected.put(EventReward.EcL, "Large Energy Credit Package");
        expected.put(EventReward.DilithiumS, "Small Dilithium Ore Package");
        expected.put(EventReward.DilithiumM, "Medium Dilithium Ore Package");
        expected.put(EventReward.DilithiumL, "Large Dilithium Ore Package");
        expected.put(EventReward.ResearchC, "Common R&D Materials Crate");
        expected.put(EventReward.ResearchU, "Uncommon R&D Materials Crate");
        expected.put(EventReward.ResearchR, "Rare R&D Materials Crate");
        expected.put(EventReward.ResearchVR, "Very Rare R&D Materials Crate");
        expected.put(EventReward.ResearchE, "Epic R&D Materials Crate");
        expected.put(EventReward.Maintenance50, "None");
        expected.put(EventReward.Maintenance100, "None");

        assertEquals(expected.size(), EventReward.values().length);
        for (Map.Entry<EventReward, String> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), entry.getKey().toString(),
                    () -> "Unexpected toString() for " + entry.getKey().name());
        }
    }

    /**
     * Verifies ShipSortOrder and ShipUsageSortOrder preserve their exact
     * ordered token sets.
     */
    @Test
    void sortOrderEnumsExposeExpectedTokens() {
        assertAll(
                () -> assertArrayEquals(
                        new ShipSortOrder[]{ShipSortOrder.Default},
                        ShipSortOrder.values()),
                () -> assertArrayEquals(
                        new ShipUsageSortOrder[]{
                                ShipUsageSortOrder.Default,
                                ShipUsageSortOrder.MostUsed,
                                ShipUsageSortOrder.LeastUsed
                        },
                        ShipUsageSortOrder.values()));
    }
}
