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

import java.util.Objects;

/**
 * Immutable Ship Usage value combining canonical Ship facts, aggregate
 * deployments, current Roster membership, and reusable card membership for
 * Ship Artwork presentation.
 *
 * @param ship             canonical GameData Ship represented by this row
 * @param deploymentCount  non-negative aggregate deployments across the selected Admirals
 * @param inCurrentRoster  whether this Ship type occurs in any selected current Roster
 * @param inReusableRoster whether this Ship type has a reusable card in any selected
 *                         current Roster whose owned Ship Artwork should be used in Ship Usage
 */
public record ShipUsageRow(Ship ship, int deploymentCount, boolean inCurrentRoster, boolean inReusableRoster) {

    /**
     * Validates one Ship Usage snapshot row without copying its canonical GameData Ship.
     *
     * @throws NullPointerException     if {@code ship} is null
     * @throws IllegalArgumentException if {@code deploymentCount} is negative
     */
    public ShipUsageRow {
        Objects.requireNonNull(ship, "ship");
        if (deploymentCount < 0) {
            throw new IllegalArgumentException("deploymentCount must be non-negative");
        }
    }

    @Override
    public String toString() {
        return ship.getName() + " {deployments=" + deploymentCount + ", inCurrentRoster=" + inCurrentRoster + "}";
    }
}
