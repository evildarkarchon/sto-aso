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
package com.kor.admiralty;

public class Globals {

    public static final int MAX_ASSIGNMENTS = 3;
    public static final int SOLVER_DEPTH = 10;
    // GameData files must come from the repository that publishes their digest manifest.
    public static final String URL_UPDATE = "https://github.com/evildarkarchon/sto-aso/raw/master/%s";
    public static final String FILENAME_ADMIRALS = "admirals.xml";
    public static boolean DEBUG;

    static {
        try {
            DEBUG = System.getenv("USERDOMAIN").equals("ENTERPRISE");
        } catch (Throwable cause) {
            DEBUG = false;
        }
    }

}
