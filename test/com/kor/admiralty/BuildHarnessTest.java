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
package com.kor.admiralty;

import com.kor.admiralty.ui.FxTest;
import com.kor.admiralty.ui.FxTestNodes;
import com.kor.admiralty.ui.FxToolkitExtension;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the single default JUnit 5 task configures both headless AWT and
 * OpenJFX 27 Headless Glass with software Prism rendering.
 */
class BuildHarnessTest {

    /**
     * Verifies the build supplies dual-headless JVM properties without starting
     * the JavaFX toolkit.
     */
    @Test
    void testsRunHeadlessly() {
        assertAll(
                () -> assertTrue(GraphicsEnvironment.isHeadless(),
                        "AWT must run in headless mode"),
                () -> assertEquals("headless", System.getProperty("glass.platform"),
                        "JavaFX Glass must run on the headless platform"),
                () -> assertEquals("sw", System.getProperty("prism.order"),
                        "JavaFX Prism must use the software pipeline"));
    }

    /**
     * Smoke-checks {@link FxTest} and {@link FxToolkitExtension} on OpenJFX 27
     * Headless Glass.
     */
    @FxTest
    @Test
    void fxApplicationThreadRunsOnHeadlessGlass() {
        boolean onFxThread = FxToolkitExtension.fxCall(Platform::isFxApplicationThread);
        assertTrue(onFxThread, "fxCall must execute on the JavaFX Application Thread");

        FxToolkitExtension.fxRunAndWait(() -> {
            assertTrue(Platform.isFxApplicationThread(),
                    "fxRunAndWait must execute on the JavaFX Application Thread");
            Scene scene = FxTestNodes.mountInScene(new StackPane(new Label("Headless Glass")), 1280, 800);
            assertEquals(1280.0, scene.getWidth());
            assertEquals(800.0, scene.getHeight());
        });
    }
}
