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
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;

import java.beans.PropertyChangeEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies immutable Assignment value behavior and atomic Admiral Assignment
 * slot ownership.
 */
class AdmiralAssignmentTest {

    /** Creates an Admiral backed by empty canonical GameData. */
    private static Admiral emptyAdmiral() {
        return new Admiral(GameData.builder().build());
    }

    /** Sets an Admiral's planning revision to verify overflow prevalidation. */
    private static void setPlanningRevision(Admiral admiral, long revision) throws Exception {
        Field field = Admiral.class.getDeclaredField("planningRevision");
        field.setAccessible(true);
        field.setLong(admiral, revision);
    }

    /** Asserts that a list exposed through the seam rejects structural mutation. */
    @SuppressWarnings("unchecked")
    private static List<Assignment> assertUnmodifiableAssignmentList(Object value) {
        List<Assignment> list = assertInstanceOf(List.class, value);
        assertEquals(Globals.MAX_ASSIGNMENTS, list.size());
        assertThrows(UnsupportedOperationException.class, () -> list.add(Assignment.empty()));
        assertThrows(UnsupportedOperationException.class, () -> list.set(0, Assignment.empty()));
        assertThrows(UnsupportedOperationException.class, list::clear);
        return list;
    }

    /**
     * Verifies a newly created Admiral starts with three immutable empty
     * Assignment slots and an active count of one.
     */
    @Test
    void newAdmiralStartsWithThreeImmutableEmptyAssignmentSlots() {
        Admiral admiral = emptyAdmiral();

        List<Assignment> assignments = assertUnmodifiableAssignmentList(admiral.getAssignments());
        assertEquals(1, admiral.getAssignmentCount());
        assertEquals(0L, admiral.getPlanningRevision());
        for (int index = 0; index < Globals.MAX_ASSIGNMENTS; index++) {
            assertSame(Assignment.empty(), assignments.get(index));
            assertSame(Assignment.empty(), admiral.getAssignment(index));
        }
    }

    /**
     * Verifies getAssignment fails loudly when the slot index is outside the
     * fixed three-slot range.
     */
    @Test
    void getAssignmentRejectsOutOfBoundsIndex() {
        Admiral admiral = emptyAdmiral();

        assertThrows(IndexOutOfBoundsException.class, () -> admiral.getAssignment(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> admiral.getAssignment(Globals.MAX_ASSIGNMENTS));
        assertThrows(IndexOutOfBoundsException.class, () -> admiral.getAssignment(Integer.MIN_VALUE));
        assertThrows(IndexOutOfBoundsException.class, () -> admiral.getAssignment(Integer.MAX_VALUE));
    }

    /**
     * Verifies setAssignment commits atomically, advances planningRevision once,
     * and fires one PROP_ASSIGNMENTS event with immutable old and new snapshots.
     */
    @Test
    void setAssignmentCommitsAtomicallyAndFiresSingleEventWithImmutableSnapshots() {
        Admiral admiral = emptyAdmiral();
        Assignment initial = admiral.getAssignment(1);
        Assignment updated = new Assignment(30, 20, 10, 5, -2, 3, 15, 25, 45);
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        List<Long> revisionsObserved = new ArrayList<Long>();
        List<Assignment> slotObserved = new ArrayList<Assignment>();
        admiral.addPropertyChangeListener(event -> {
            events.add(event);
            revisionsObserved.add(admiral.getPlanningRevision());
            slotObserved.add(admiral.getAssignment(1));
        });

        admiral.setAssignment(1, updated);

        assertEquals(1L, admiral.getPlanningRevision());
        assertEquals(Assignment.empty(), admiral.getAssignment(0));
        assertEquals(updated, admiral.getAssignment(1));
        assertEquals(Assignment.empty(), admiral.getAssignment(2));
        assertEquals(1, events.size());

        PropertyChangeEvent event = events.getFirst();
        assertEquals(Admiral.PROP_ASSIGNMENTS, event.getPropertyName());
        List<Assignment> oldSnapshot = assertUnmodifiableAssignmentList(event.getOldValue());
        List<Assignment> newSnapshot = assertUnmodifiableAssignmentList(event.getNewValue());
        assertEquals(List.of(Assignment.empty(), initial, Assignment.empty()), oldSnapshot);
        assertEquals(List.of(Assignment.empty(), updated, Assignment.empty()), newSnapshot);
        assertEquals(List.of(1L), revisionsObserved);
        assertEquals(List.of(updated), slotObserved);
    }

    /**
     * Verifies setAssignment validates bounds and null before mutating and treats
     * equal values as a silent no-op.
     */
    @Test
    void setAssignmentValidatesArgumentsAndSuppressesEqualNoOp() {
        Admiral admiral = emptyAdmiral();
        Assignment initial = new Assignment(12, 14, 16, 2, -1, 0, 5, 20, 30);
        admiral.setAssignment(0, initial);
        long revisionAfterInitial = admiral.getPlanningRevision();
        List<Assignment> snapshotBefore = admiral.getAssignments();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        admiral.addPropertyChangeListener(events::add);

        assertThrows(IndexOutOfBoundsException.class, () -> admiral.setAssignment(-1, initial));
        assertThrows(IndexOutOfBoundsException.class, () -> admiral.setAssignment(Globals.MAX_ASSIGNMENTS, initial));
        assertThrows(NullPointerException.class, () -> admiral.setAssignment(0, null));

        // Setting a distinct equal record instance must also be a silent no-op.
        admiral.setAssignment(0, new Assignment(12, 14, 16, 2, -1, 0, 5, 20, 30));

        assertEquals(revisionAfterInitial, admiral.getPlanningRevision());
        assertSame(snapshotBefore, admiral.getAssignments());
        assertTrue(events.isEmpty());
    }

    /**
     * Verifies clearActiveAssignments resets only active slots atomically while
     * preserving inactive slots and firing one PROP_ASSIGNMENTS event.
     */
    @Test
    void clearActiveAssignmentsClearsActiveSlotsAtomicallyAndPreservesInactiveSlots() {
        Admiral admiral = emptyAdmiral();
        Assignment slot0 = new Assignment(10, 20, 30, 1, 2, 3, 4, 10, 15);
        Assignment slot1 = new Assignment(40, 50, 60, -5, 0, 5, 10, 20, 30);
        Assignment slot2 = new Assignment(70, 80, 90, 0, -3, 0, 12, 30, 60);
        admiral.setAssignment(0, slot0);
        admiral.setAssignment(1, slot1);
        admiral.setAssignment(2, slot2);
        admiral.setAssignmentCount(2);
        long revisionBeforeClear = admiral.getPlanningRevision();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        admiral.addPropertyChangeListener(events::add);

        admiral.clearActiveAssignments();

        assertEquals(revisionBeforeClear + 1, admiral.getPlanningRevision());
        assertEquals(List.of(Assignment.empty(), Assignment.empty(), slot2), admiral.getAssignments());
        assertEquals(1, events.size());

        PropertyChangeEvent event = events.getFirst();
        assertEquals(Admiral.PROP_ASSIGNMENTS, event.getPropertyName());
        List<Assignment> oldSnapshot = assertUnmodifiableAssignmentList(event.getOldValue());
        List<Assignment> newSnapshot = assertUnmodifiableAssignmentList(event.getNewValue());
        assertEquals(List.of(slot0, slot1, slot2), oldSnapshot);
        assertEquals(List.of(Assignment.empty(), Assignment.empty(), slot2), newSnapshot);

        // Clearing again while active slots are empty must be a silent no-op even with slot 2 populated.
        admiral.clearActiveAssignments();

        assertEquals(revisionBeforeClear + 1, admiral.getPlanningRevision());
        assertEquals(1, events.size());
        assertEquals(slot2, admiral.getAssignment(2));
    }

    /**
     * Verifies setAssignmentCount enforces the 1..3 range, advances revision on
     * change, and suppresses no-op updates.
     */
    @Test
    void setAssignmentCountEnforcesBoundsAndPublishesChanges() {
        Admiral admiral = emptyAdmiral();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        admiral.addPropertyChangeListener(events::add);

        assertThrows(IllegalArgumentException.class, () -> admiral.setAssignmentCount(0));
        assertThrows(IllegalArgumentException.class, () -> admiral.setAssignmentCount(-1));
        assertThrows(IllegalArgumentException.class, () -> admiral.setAssignmentCount(Globals.MAX_ASSIGNMENTS + 1));
        assertEquals(1, admiral.getAssignmentCount());
        assertEquals(0L, admiral.getPlanningRevision());
        assertTrue(events.isEmpty());

        admiral.setAssignmentCount(1);
        assertEquals(0L, admiral.getPlanningRevision());
        assertTrue(events.isEmpty());

        admiral.setAssignmentCount(3);
        assertEquals(3, admiral.getAssignmentCount());
        assertEquals(1L, admiral.getPlanningRevision());
        assertEquals(1, events.size());
        assertEquals(Admiral.PROP_ASSIGNMENTCOUNT, events.getFirst().getPropertyName());
        assertEquals(1, events.getFirst().getOldValue());
        assertEquals(3, events.getFirst().getNewValue());
    }

    /**
     * Verifies revision overflow fails before mutating assignments, count, or
     * notifying listeners, while no-op calls still return cleanly.
     */
    @Test
    void planningRevisionOverflowFailsAtomicallyWithoutMutationOrEvents() throws Exception {
        Admiral admiral = emptyAdmiral();
        Assignment populated = new Assignment(15, 10, 5, 0, 0, 0, 0, 0, 30);
        admiral.setAssignment(0, populated);
        setPlanningRevision(admiral, Long.MAX_VALUE);
        List<Assignment> before = admiral.getAssignments();
        List<PropertyChangeEvent> events = new ArrayList<PropertyChangeEvent>();
        admiral.addPropertyChangeListener(events::add);

        assertThrows(ArithmeticException.class,
                () -> admiral.setAssignment(0, populated.withRequiredEng(20)));
        assertThrows(ArithmeticException.class, admiral::clearActiveAssignments);
        assertThrows(ArithmeticException.class, () -> admiral.setAssignmentCount(2));

        assertSame(before, admiral.getAssignments());
        assertEquals(1, admiral.getAssignmentCount());
        assertEquals(Long.MAX_VALUE, admiral.getPlanningRevision());
        assertTrue(events.isEmpty());

        // Equal no-op calls must not attempt to increment the revision.
        admiral.setAssignment(0, populated);
        admiral.setAssignmentCount(1);
        assertTrue(events.isEmpty());
    }

    /**
     * Verifies Assignment derived math handles positive and negative Event
     * modifiers and matches the authoritative critical-rate formula.
     */
    @Test
    void assignmentDerivedMathMatchesTotalsAndCriticalRateFormula() {
        Assignment empty = Assignment.empty();
        assertSame(empty, Assignment.empty());
        assertEquals(0, empty.requiredEng());
        assertEquals(0, empty.requiredTac());
        assertEquals(0, empty.requiredSci());
        assertEquals(0, empty.eventEng());
        assertEquals(0, empty.eventTac());
        assertEquals(0, empty.eventSci());
        assertEquals(0, empty.eventCritRate());
        assertEquals(0, empty.targetCritChance());
        assertEquals(0, empty.duration());
        assertEquals(0, empty.eng());
        assertEquals(0, empty.tac());
        assertEquals(0, empty.sci());
        assertEquals(0, empty.critRate());

        Assignment withEvents = new Assignment(20, 15, 10, -5, 5, -10, 7, 25, 60);
        assertEquals(15, withEvents.eng());
        assertEquals(20, withEvents.tac());
        assertEquals(0, withEvents.sci());
        // total = 35, chance = 0.25, multiplier = 0.5 / 0.75 = 2/3 -> floor(23.333...) = 23
        assertEquals(23, withEvents.critRate());

        Assignment thirtyThreePercent = new Assignment(10, 0, 0, 0, 0, 0, 0, 33, 0);
        // total = 10, chance = 0.33, multiplier = 0.66 / 0.67 -> floor(9.8507...) = 9
        assertEquals(9, thirtyThreePercent.critRate());
    }

    /**
     * Verifies every immutable wither replaces only its target component(s)
     * without mutating the source record.
     */
    @Test
    void assignmentWithersReturnUpdatedCopiesWithoutMutatingOriginal() {
        Assignment base = new Assignment(1, 2, 3, 4, 5, 6, 7, 8, 9);

        assertEquals(new Assignment(10, 20, 30, 4, 5, 6, 7, 8, 40),
                base.withRequirements(10, 20, 30, 40));
        assertEquals(new Assignment(1, 2, 3, -4, -5, -6, 17, 8, 9),
                base.withEvent(-4, -5, -6, 17));
        assertEquals(new Assignment(11, 2, 3, 4, 5, 6, 7, 8, 9),
                base.withRequiredEng(11));
        assertEquals(new Assignment(1, 12, 3, 4, 5, 6, 7, 8, 9),
                base.withRequiredTac(12));
        assertEquals(new Assignment(1, 2, 13, 4, 5, 6, 7, 8, 9),
                base.withRequiredSci(13));
        assertEquals(new Assignment(1, 2, 3, -14, 5, 6, 7, 8, 9),
                base.withEventEng(-14));
        assertEquals(new Assignment(1, 2, 3, 4, -15, 6, 7, 8, 9),
                base.withEventTac(-15));
        assertEquals(new Assignment(1, 2, 3, 4, 5, -16, 7, 8, 9),
                base.withEventSci(-16));
        assertEquals(new Assignment(1, 2, 3, 4, 5, 6, 17, 8, 9),
                base.withEventCritRate(17));
        assertEquals(new Assignment(1, 2, 3, 4, 5, 6, 7, 18, 9),
                base.withTargetCritChance(18));
        assertEquals(new Assignment(1, 2, 3, 4, 5, 6, 7, 8, 19),
                base.withDuration(19));

        // Source record remains completely unchanged.
        assertEquals(new Assignment(1, 2, 3, 4, 5, 6, 7, 8, 9), base);
    }
}
