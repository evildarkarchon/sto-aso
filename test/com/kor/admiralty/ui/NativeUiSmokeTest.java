/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.AssignmentSolution;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterState;
import com.kor.admiralty.beans.StarshipTrait;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-JVM tests for {@link NativeUiSmoke} CLI parsing and
 * {@link UiVerificationFixture} deterministic GameData/solution invariants.
 */
class NativeUiSmokeTest {

    @Test
    void parseModeAcceptsSmokeAndInteractiveAndRejectsInvalidArguments() {
        assertAll(
                () -> assertEquals(NativeUiSmoke.Mode.SMOKE, NativeUiSmoke.parseMode(new String[]{"--smoke"})),
                () -> assertEquals(NativeUiSmoke.Mode.INTERACTIVE,
                        NativeUiSmoke.parseMode(new String[]{"--interactive"})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> NativeUiSmoke.parseMode(new String[]{})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> NativeUiSmoke.parseMode(new String[]{"--unknown"})),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> NativeUiSmoke.parseMode(new String[]{"--smoke", "--interactive"})));
    }

    @Test
    void verificationFixtureIncludesRichTraitsSolvableThreeSlotMixAndCleansUpTempDirectory() throws Exception {
        Path fixtureDataDir;
        try (UiVerificationFixture fixture = UiVerificationFixture.openPopulated()) {
            fixtureDataDir = fixture.dataDirectory();
            assertTrue(Files.isDirectory(fixtureDataDir));

            StarshipTrait condensers = fixture.session().gameData()
                    .ship("Breen Rezreth Dreadnought Cruiser (T6)").getTrait();
            StarshipTrait delphic = fixture.session().gameData()
                    .ship("Sphere Builder Edoulg Science Vessel [T6]").getTrait();

            Admiral picard = fixture.session().admirals().getAdmirals().getFirst();
            List<CompositeSolution> oneSlot = picard.solveAssignments();
            picard.setAssignmentCount(3);
            List<CompositeSolution> threeSlot = picard.solveAssignments();

            boolean hasReusable = false;
            boolean hasOneTime = false;
            if (!threeSlot.isEmpty()) {
                CompositeSolution best = threeSlot.getFirst();
                for (int i = 0; i < best.size(); i++) {
                    AssignmentSolution slot = best.getSolution(i);
                    for (RosterCard card : slot.getRosterCards()) {
                        if (card != null) {
                            if (card.getState() == RosterState.ONE_TIME) {
                                hasOneTime = true;
                            } else {
                                hasReusable = true;
                            }
                        }
                    }
                }
            }
            boolean foundReusable = hasReusable;
            boolean foundOneTime = hasOneTime;

            assertAll(
                    () -> assertTrue(condensers.description().contains("##Applies Enhanced Power Condensers:")),
                    () -> assertTrue(delphic.description().contains("   * Self: Immunity to All Energy Damage")),
                    () -> assertFalse(oneSlot.isEmpty(), "1-slot Assignments must solve"),
                    () -> assertFalse(threeSlot.isEmpty(), "3-slot Assignments must solve"),
                    () -> assertTrue(foundReusable, "3-slot best solution must include reusable Active Ship(s)"),
                    () -> assertTrue(foundOneTime, "3-slot best solution must include One-Time Ship(s)"));
        }
        assertFalse(Files.exists(fixtureDataDir), "Closing UiVerificationFixture must clean up temp directory");
    }
}
