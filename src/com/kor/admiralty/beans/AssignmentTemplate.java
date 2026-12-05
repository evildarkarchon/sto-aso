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

import com.kor.admiralty.enums.Rarity;

import java.util.Objects;

/**
 * Immutable reference-data template describing a known Admiralty Assignment's
 * name, rarity, required stats, and duration.
 *
 * @param name    trimmed non-blank Assignment Template name
 * @param rarity  Assignment Template rarity; must not be {@link Rarity#None}
 * @param eng     non-negative required Engineering stat
 * @param tac     non-negative required Tactical stat
 * @param sci     non-negative required Science stat
 * @param hours   non-negative duration hours component
 * @param minutes non-negative duration minutes component
 */
public record AssignmentTemplate(
        String name,
        Rarity rarity,
        int eng,
        int tac,
        int sci,
        int hours,
        int minutes) {

    /**
     * Validates non-null fields, trims {@code name} and rejects blank values,
     * rejects {@link Rarity#None}, and rejects negative stats or durations.
     *
     * @throws NullPointerException     if {@code name} or {@code rarity} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank, {@code rarity} is
     *                                  {@link Rarity#None}, or any numeric component is negative
     */
    public AssignmentTemplate {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(rarity, "rarity");
        name = name.trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("AssignmentTemplate name must not be blank");
        }
        if (rarity == Rarity.None) {
            throw new IllegalArgumentException("AssignmentTemplate rarity must not be None");
        }
        if (eng < 0) {
            throw new IllegalArgumentException("eng must be non-negative; received " + eng);
        }
        if (tac < 0) {
            throw new IllegalArgumentException("tac must be non-negative; received " + tac);
        }
        if (sci < 0) {
            throw new IllegalArgumentException("sci must be non-negative; received " + sci);
        }
        if (hours < 0) {
            throw new IllegalArgumentException("hours must be non-negative; received " + hours);
        }
        if (minutes < 0) {
            throw new IllegalArgumentException("minutes must be non-negative; received " + minutes);
        }
    }

    /**
     * Returns the total Assignment Template duration in minutes.
     *
     * @return {@code hours * 60 + minutes}
     */
    public int duration() {
        return hours * 60 + minutes;
    }

    @Override
    public String toString() {
        return name;
    }

}
