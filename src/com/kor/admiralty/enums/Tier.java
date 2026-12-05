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
 * Canonical Ship tiers and their maintenance durations.
 */
public enum Tier {

    None("Unknown Tier", "--"),
    SmallCraft("Small Craft", "5m"),
    Tier1("Tier 1", "30m"),
    Tier2("Tier 2", "2h"),
    Tier3("Tier 3", "4h 30m"),
    Tier4("Tier 4", "8h"),
    Tier5("Tier 5", "12h 30m"),
    Tier6("Tier 6", "18h");

    private final String label;
    private final String maintenanceTime;

    Tier(String label, String maintenanceTime) {
        this.label = label;
        this.maintenanceTime = maintenanceTime;
    }

    /**
     * Returns the canonical maintenance duration label for this tier.
     *
     * @return maintenance duration string
     */
    public String getMaintenanceTime() {
        return maintenanceTime;
    }

    @Override
    public String toString() {
        return label;
    }

}
