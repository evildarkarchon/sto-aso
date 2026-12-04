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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.AppBootstrapException;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.ui.shipfilter.ShipFilters;

import java.io.PrintStream;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Standalone diagnostic for inspecting the headless canonical Ship Filter.
 */
public final class ShipFilterDiagnostic {

    /**
     * Prevents construction of the command-line diagnostic owner.
     */
    private ShipFilterDiagnostic() {
    }

    /**
     * Loads GameData headlessly before printing the standalone Ship Filter
     * diagnostic without loading Admirals, opening Ship Artwork, or scheduling
     * GameData Refresh.
     *
     * @param args ignored command-line arguments
     * @throws AppBootstrapException if the runtime data directory or GameData
     *                               cannot be loaded completely
     */
    static void main(String[] args) throws AppBootstrapException {
        run(AppBootstrap.forRuntime(), System.out);
    }

    /**
     * Loads canonical GameData through the supplied bootstrap and prints the
     * headless Ship Filter projection. The caller retains ownership of the stream.
     *
     * @param bootstrap bootstrap resolving the data directory and loading GameData
     * @param output    caller-owned destination for the diagnostic
     * @throws AppBootstrapException if GameData cannot be loaded completely
     */
    static void run(AppBootstrap bootstrap, PrintStream output) throws AppBootstrapException {
        Objects.requireNonNull(bootstrap, "bootstrap");
        Objects.requireNonNull(output, "output");
        printShips(bootstrap.loadGameData().ships(), output);
    }

    /**
     * Prints the canonical projection and its visible/source totals without
     * constructing Swing controls. The caller retains ownership of the stream.
     *
     * @param ships  canonical Ships to project
     * @param output destination for numbered Ships and the count summary
     */
    static void printShips(Collection<Ship> ships, PrintStream output) {
        List<Ship> visible = ShipFilters.ships().project(ships);
        for (int i = 0; i < visible.size(); i++) {
            output.println((i + 1) + ": " + visible.get(i));
        }
        output.println(visible.size() + "/" + ships.size() + " ships.");
    }
}
