/*******************************************************************************
 * Copyright (C) 2015, 2026 Dave Kor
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

/**
 * Immutable Admiralty planning entry with required stats, Event modifiers,
 * target critical chance, and duration.
 *
 * @param requiredEng      base engineering requirement
 * @param requiredTac      base tactical requirement
 * @param requiredSci      base science requirement
 * @param eventEng         Event engineering modifier, which may be negative
 * @param eventTac         Event tactical modifier, which may be negative
 * @param eventSci         Event science modifier, which may be negative
 * @param eventCritRate    Event critical rating modifier
 * @param targetCritChance target critical chance percentage
 * @param duration         Assignment duration in minutes
 */
public record Assignment(
        int requiredEng,
        int requiredTac,
        int requiredSci,
        int eventEng,
        int eventTac,
        int eventSci,
        int eventCritRate,
        int targetCritChance,
        int duration) {

    private static final Assignment EMPTY = new Assignment(0, 0, 0, 0, 0, 0, 0, 0, 0);

    /**
     * Returns the cached all-zero empty Assignment.
     *
     * @return immutable empty Assignment singleton
     */
    public static Assignment empty() {
        return EMPTY;
    }

    /**
     * Returns the total Eng requirement including the Event modifier.
     *
     * @return combined engineering requirement
     */
    public int eng() {
        return requiredEng + eventEng;
    }

    /**
     * Returns the total Tac requirement including the Event modifier.
     *
     * @return combined tactical requirement
     */
    public int tac() {
        return requiredTac + eventTac;
    }

    /**
     * Returns the total Sci requirement including the Event modifier.
     *
     * @return combined science requirement
     */
    public int sci() {
        return requiredSci + eventSci;
    }

    /**
     * Returns the target critical rating derived from the total requirements
     * and target critical chance.
     *
     * @return derived target critical rating
     */
    public int critRate() {
        int total = eng() + tac() + sci();
        double chance = targetCritChance / 100d;
        double criticalRateMultiplier = (2 * chance) / (1 - chance);
        return (int) Math.floor(total * criticalRateMultiplier);
    }

    /**
     * Returns a copy with all base requirements and duration replaced together.
     *
     * @param eng         new base engineering requirement
     * @param tac         new base tactical requirement
     * @param sci         new base science requirement
     * @param newDuration new duration in minutes
     * @return updated immutable Assignment
     */
    public Assignment withRequirements(int eng, int tac, int sci, int newDuration) {
        return new Assignment(
                eng,
                tac,
                sci,
                eventEng,
                eventTac,
                eventSci,
                eventCritRate,
                targetCritChance,
                newDuration);
    }

    /**
     * Returns a copy with all Event values replaced together.
     *
     * @param eng      new Event engineering modifier
     * @param tac      new Event tactical modifier
     * @param sci      new Event science modifier
     * @param critRate new Event critical rating modifier
     * @return updated immutable Assignment
     */
    public Assignment withEvent(int eng, int tac, int sci, int critRate) {
        return new Assignment(
                requiredEng,
                requiredTac,
                requiredSci,
                eng,
                tac,
                sci,
                critRate,
                targetCritChance,
                duration);
    }

    /**
     * Returns a copy with the base Eng requirement replaced.
     *
     * @param eng new base engineering requirement
     * @return updated immutable Assignment
     */
    public Assignment withRequiredEng(int eng) {
        return new Assignment(
                eng, requiredTac, requiredSci, eventEng, eventTac, eventSci,
                eventCritRate, targetCritChance, duration);
    }

    /**
     * Returns a copy with the base Tac requirement replaced.
     *
     * @param tac new base tactical requirement
     * @return updated immutable Assignment
     */
    public Assignment withRequiredTac(int tac) {
        return new Assignment(
                requiredEng, tac, requiredSci, eventEng, eventTac, eventSci,
                eventCritRate, targetCritChance, duration);
    }

    /**
     * Returns a copy with the base Sci requirement replaced.
     *
     * @param sci new base science requirement
     * @return updated immutable Assignment
     */
    public Assignment withRequiredSci(int sci) {
        return new Assignment(
                requiredEng, requiredTac, sci, eventEng, eventTac, eventSci,
                eventCritRate, targetCritChance, duration);
    }

    /**
     * Returns a copy with the Event Eng modifier replaced.
     *
     * @param eng new Event engineering modifier
     * @return updated immutable Assignment
     */
    public Assignment withEventEng(int eng) {
        return new Assignment(
                requiredEng, requiredTac, requiredSci, eng, eventTac, eventSci,
                eventCritRate, targetCritChance, duration);
    }

    /**
     * Returns a copy with the Event Tac modifier replaced.
     *
     * @param tac new Event tactical modifier
     * @return updated immutable Assignment
     */
    public Assignment withEventTac(int tac) {
        return new Assignment(
                requiredEng, requiredTac, requiredSci, eventEng, tac, eventSci,
                eventCritRate, targetCritChance, duration);
    }

    /**
     * Returns a copy with the Event Sci modifier replaced.
     *
     * @param sci new Event science modifier
     * @return updated immutable Assignment
     */
    public Assignment withEventSci(int sci) {
        return new Assignment(
                requiredEng, requiredTac, requiredSci, eventEng, eventTac, sci,
                eventCritRate, targetCritChance, duration);
    }

    /**
     * Returns a copy with the Event critical rating modifier replaced.
     *
     * @param critRate new Event critical rating modifier
     * @return updated immutable Assignment
     */
    public Assignment withEventCritRate(int critRate) {
        return new Assignment(
                requiredEng, requiredTac, requiredSci, eventEng, eventTac, eventSci,
                critRate, targetCritChance, duration);
    }

    /**
     * Returns a copy with the target critical chance replaced.
     *
     * @param chance new target critical chance percentage
     * @return updated immutable Assignment
     */
    public Assignment withTargetCritChance(int chance) {
        return new Assignment(
                requiredEng, requiredTac, requiredSci, eventEng, eventTac, eventSci,
                eventCritRate, chance, duration);
    }

    /**
     * Returns a copy with the duration replaced.
     *
     * @param newDuration new duration in minutes
     * @return updated immutable Assignment
     */
    public Assignment withDuration(int newDuration) {
        return new Assignment(
                requiredEng, requiredTac, requiredSci, eventEng, eventTac, eventSci,
                eventCritRate, targetCritChance, newDuration);
    }
}
