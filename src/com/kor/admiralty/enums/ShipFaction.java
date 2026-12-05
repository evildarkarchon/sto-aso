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

/**
 * Canonical Ship faction classifications.
 */
public enum ShipFaction {

    None("Faction"),
    Federation("Federation"),
    Klingon("Klingon"),
    Romulan("Romulan"),
    JemHadar("JemHadar"),
    Universal("Universal");

    private final String label;

    ShipFaction(String label) {
        this.label = label;
    }

    @Override
    public String toString() {
        return label;
    }

}
