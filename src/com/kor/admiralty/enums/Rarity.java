/*******************************************************************************
 * Copyright (C) 2015, 2019 Dave Kor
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
package com.kor.admiralty.enums;

import java.util.Objects;

/**
 * Canonical rarity levels for Ships and Assignments.
 */
public enum Rarity {

    None("Rarity"),
    Common("Common"),
    Uncommon("Uncommon"),
    Rare("Rare"),
    VeryRare("Very Rare"),
    UltraRare("Ultra Rare"),
    Epic("Epic");

    private final String label;

    Rarity(String label) {
        this.label = label;
    }

    /**
     * Parses a canonical rarity label case-insensitively.
     *
     * @param value rarity label to match
     * @return matching {@code Rarity} constant
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} does not match any rarity label
     */
    public static Rarity fromString(String value) {
        Objects.requireNonNull(value, "rarity");
        for (Rarity rarity : values()) {
            if (rarity.label.equalsIgnoreCase(value)) {
                return rarity;
            }
        }
        throw new IllegalArgumentException("Unknown Rarity: " + value);
    }

    @Override
    public String toString() {
        return label;
    }

}
