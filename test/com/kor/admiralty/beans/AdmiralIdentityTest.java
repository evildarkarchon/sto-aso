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

import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;

import java.beans.PropertyChangeEvent;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies non-null validation, silent equal-value no-ops, and empty-name
 * support on Admiral identity setters.
 */
class AdmiralIdentityTest {

    /** Creates an Admiral backed by empty canonical GameData. */
    private static Admiral emptyAdmiral() {
        return new Admiral(GameData.builder().build());
    }

    @Test
    void setNameRejectsNullWithoutMutatingStateOrNotifyingListeners() {
        Admiral admiral = emptyAdmiral();
        String nameBefore = admiral.getName();
        long planningRevisionBefore = admiral.getPlanningRevision();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        admiral.addPropertyChangeListener(events::add);

        assertThrows(NullPointerException.class, () -> admiral.setName(null));

        assertEquals(nameBefore, admiral.getName());
        assertEquals(planningRevisionBefore, admiral.getPlanningRevision());
        assertTrue(events.isEmpty());
    }

    @Test
    void setFactionRejectsNullWithoutMutatingStateOrNotifyingListeners() {
        Admiral admiral = emptyAdmiral();
        PlayerFaction factionBefore = admiral.getFaction();
        long planningRevisionBefore = admiral.getPlanningRevision();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        admiral.addPropertyChangeListener(events::add);

        assertThrows(NullPointerException.class, () -> admiral.setFaction(null));

        assertSame(factionBefore, admiral.getFaction());
        assertEquals(planningRevisionBefore, admiral.getPlanningRevision());
        assertTrue(events.isEmpty());
    }

    @Test
    void setNameAndSetFactionSuppressEqualValueNoOpsAndPreservePlanningRevision() {
        Admiral admiral = emptyAdmiral();
        String canonicalName = "Jean-Luc Picard";
        admiral.setName(canonicalName);
        admiral.setFaction(PlayerFaction.Klingon);
        long planningRevisionBefore = admiral.getPlanningRevision();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        admiral.addPropertyChangeListener(events::add);

        // Distinct equal String instance and identical enum constant must both be silent no-ops.
        admiral.setName(new String(canonicalName));
        admiral.setFaction(PlayerFaction.Klingon);

        assertSame(canonicalName, admiral.getName());
        assertSame(PlayerFaction.Klingon, admiral.getFaction());
        assertEquals(planningRevisionBefore, admiral.getPlanningRevision());
        assertTrue(events.isEmpty());
    }

    @Test
    void setNameAcceptsEmptyStringAndPublishesSinglePropertyChangeWithoutAdvancingPlanningRevision() {
        Admiral admiral = emptyAdmiral();
        String initialName = admiral.getName();
        long planningRevisionBefore = admiral.getPlanningRevision();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        List<String> observedNames = new ArrayList<String>();
        admiral.addPropertyChangeListener(event -> {
            events.add(event);
            observedNames.add(admiral.getName());
        });

        admiral.setName("");
        // Repeating an empty string must be a silent no-op.
        admiral.setName("");
        admiral.setName("Kathryn Janeway");

        assertEquals("Kathryn Janeway", admiral.getName());
        assertEquals(planningRevisionBefore, admiral.getPlanningRevision());
        assertEquals(2, events.size());
        assertEquals(List.of("", "Kathryn Janeway"), observedNames);

        PropertyChangeEvent cleared = events.getFirst();
        assertEquals(Admiral.PROP_NAME, cleared.getPropertyName());
        assertEquals(initialName, cleared.getOldValue());
        assertEquals("", cleared.getNewValue());

        PropertyChangeEvent renamed = events.get(1);
        assertEquals(Admiral.PROP_NAME, renamed.getPropertyName());
        assertEquals("", renamed.getOldValue());
        assertEquals("Kathryn Janeway", renamed.getNewValue());
    }

    @Test
    void setFactionPublishesSinglePropertyChangeWithoutAdvancingPlanningRevision() {
        Admiral admiral = emptyAdmiral();
        PlayerFaction initialFaction = admiral.getFaction();
        long planningRevisionBefore = admiral.getPlanningRevision();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        List<PlayerFaction> observedFactions = new ArrayList<PlayerFaction>();
        admiral.addPropertyChangeListener(event -> {
            events.add(event);
            observedFactions.add(admiral.getFaction());
        });

        admiral.setFaction(PlayerFaction.RomulanFed);

        assertSame(PlayerFaction.RomulanFed, admiral.getFaction());
        assertEquals(planningRevisionBefore, admiral.getPlanningRevision());
        assertEquals(1, events.size());
        assertEquals(List.of(PlayerFaction.RomulanFed), observedFactions);

        PropertyChangeEvent changed = events.getFirst();
        assertEquals(Admiral.PROP_FACTION, changed.getPropertyName());
        assertSame(initialFaction, changed.getOldValue());
        assertSame(PlayerFaction.RomulanFed, changed.getNewValue());
    }
}
