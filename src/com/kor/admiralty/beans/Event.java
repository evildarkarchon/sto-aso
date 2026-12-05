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

import com.kor.admiralty.enums.EventReward;

import java.util.Objects;

/**
 * Immutable reference-data Event describing stat modifiers, critical rating
 * modifier, and Event reward.
 *
 * @param name     trimmed non-blank Event name
 * @param eng      Engineering modifier (may be negative, zero, or positive)
 * @param tac      Tactical modifier (may be negative, zero, or positive)
 * @param sci      Science modifier (may be negative, zero, or positive)
 * @param critRate critical rating modifier (may be negative, zero, or positive)
 * @param reward   Event reward classification; must not be {@code null}
 */
public record Event(String name, int eng, int tac, int sci, int critRate, EventReward reward) {

    /**
     * Validates non-null fields and trims {@code name}, rejecting blank names
     * while preserving signed modifiers and {@link EventReward#None}.
     *
     * @throws NullPointerException     if {@code name} or {@code reward} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    public Event {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(reward, "reward");
        name = name.trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Event name must not be blank");
        }
    }

    @Override
    public String toString() {
        return name;
    }

}
