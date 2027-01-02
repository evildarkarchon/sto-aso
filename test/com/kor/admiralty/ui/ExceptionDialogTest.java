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
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.Strings;
import org.junit.jupiter.api.Test;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.HeadlessException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies constructor confinement, null validation, and headless dialog content
 * behavior for {@link ExceptionDialog}.
 */
class ExceptionDialogTest {

    /**
     * Verifies ExceptionDialog enforces EDT confinement and non-null
     * errorLabelText/cause before native JDialog construction, while valid
     * arguments (including a null description) reach HeadlessException.
     *
     * @throws Exception if Swing EDT dispatch fails
     */
    @Test
    void dialogConstructorValidatesEdtAndRequiredArgumentsBeforeSuper() throws Exception {
        RuntimeException cause = new RuntimeException("boom");
        assertThrows(IllegalStateException.class,
                () -> new ExceptionDialog(null, "Error", "Details", cause));

        AtomicReference<Throwable> nullLabelFailure = new AtomicReference<>();
        AtomicReference<Throwable> nullCauseFailure = new AtomicReference<>();
        AtomicReference<Throwable> validDescriptionHeadless = new AtomicReference<>();
        AtomicReference<Throwable> nullDescriptionHeadless = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            nullLabelFailure.set(assertThrows(
                    NullPointerException.class,
                    () -> new ExceptionDialog(null, null, "Details", cause)));
            nullCauseFailure.set(assertThrows(
                    NullPointerException.class,
                    () -> new ExceptionDialog(null, "Error", "Details", null)));
            validDescriptionHeadless.set(assertThrows(
                    HeadlessException.class,
                    () -> new ExceptionDialog(null, "Error", "Details", cause)));
            nullDescriptionHeadless.set(assertThrows(
                    HeadlessException.class,
                    () -> new ExceptionDialog(null, "Error", null, cause)));
        });

        assertAll(
                () -> assertTrue(nullLabelFailure.get().getMessage().contains("errorLabelText")),
                () -> assertTrue(nullCauseFailure.get().getMessage().contains("cause")),
                () -> assertTrue(validDescriptionHeadless.get() instanceof HeadlessException),
                () -> assertTrue(nullDescriptionHeadless.get() instanceof HeadlessException));
    }

    /**
     * Verifies ExceptionDialog.Content enforces EDT confinement and rejects
     * null errorLabelText, cause, onClose, or onExpandedChanged arguments.
     *
     * @throws Exception if Swing EDT dispatch fails
     */
    @Test
    void contentConstructorValidatesEdtAndRequiredArguments() throws Exception {
        RuntimeException cause = new RuntimeException("boom");
        assertThrows(IllegalStateException.class,
                () -> new ExceptionDialog.Content("Error", "Details", cause, () -> {}, expanded -> {}));

        AtomicReference<Throwable> nullLabelFailure = new AtomicReference<>();
        AtomicReference<Throwable> nullCauseFailure = new AtomicReference<>();
        AtomicReference<Throwable> nullCloseFailure = new AtomicReference<>();
        AtomicReference<Throwable> nullExpandedFailure = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            nullLabelFailure.set(assertThrows(
                    NullPointerException.class,
                    () -> new ExceptionDialog.Content(null, "Details", cause, () -> {}, expanded -> {})));
            nullCauseFailure.set(assertThrows(
                    NullPointerException.class,
                    () -> new ExceptionDialog.Content("Error", "Details", null, () -> {}, expanded -> {})));
            nullCloseFailure.set(assertThrows(
                    NullPointerException.class,
                    () -> new ExceptionDialog.Content("Error", "Details", cause, null, expanded -> {})));
            nullExpandedFailure.set(assertThrows(
                    NullPointerException.class,
                    () -> new ExceptionDialog.Content("Error", "Details", cause, () -> {}, null)));
        });

        assertAll(
                () -> assertTrue(nullLabelFailure.get().getMessage().contains("errorLabelText")),
                () -> assertTrue(nullCauseFailure.get().getMessage().contains("cause")),
                () -> assertTrue(nullCloseFailure.get().getMessage().contains("onClose")),
                () -> assertTrue(nullExpandedFailure.get().getMessage().contains("onExpandedChanged")));
    }

    /**
     * Verifies ExceptionDialog.Content starts collapsed with the error icon,
     * heading, read-only description (normalizing null descriptions to empty),
     * OK and View Error buttons, and no mounted stack-trace scroll pane.
     *
     * @throws Exception if Swing EDT dispatch fails
     */
    @Test
    void contentStartsCollapsedWithReadOnlyDescriptionAndNormalizesNullDescription() throws Exception {
        RuntimeException cause = new RuntimeException("failure message");

        SwingUtilities.invokeAndWait(() -> {
            ExceptionDialog.Content populated = new ExceptionDialog.Content(
                    "Unexpected failure",
                    "Could not open workspace.",
                    cause,
                    () -> {},
                    expanded -> {});

            List<JLabel> labels = descendants(populated, JLabel.class);
            List<JTextArea> textAreas = descendants(populated, JTextArea.class);
            List<JScrollPane> scrollPanes = descendants(populated, JScrollPane.class);
            List<JButton> buttons = actionButtons(populated);

            assertAll(
                    () -> assertTrue(labels.stream().anyMatch(label -> "Unexpected failure".equals(label.getText())),
                            "Expected heading label displaying errorLabelText"),
                    () -> assertTrue(labels.stream().anyMatch(
                            label -> UIManager.getIcon("OptionPane.errorIcon") == label.getIcon()),
                            "Expected error icon label"),
                    () -> assertEquals(1, textAreas.size(),
                            "Collapsed content should mount only the description text area"),
                    () -> assertEquals("Could not open workspace.", textAreas.getFirst().getText()),
                    () -> assertFalse(textAreas.getFirst().isEditable(),
                            "Description text area must be read-only"),
                    () -> assertTrue(textAreas.getFirst().getLineWrap(),
                            "Description text area must wrap lines"),
                    () -> assertTrue(textAreas.getFirst().getWrapStyleWord(),
                            "Description text area must wrap on word boundaries"),
                    () -> assertEquals(1, scrollPanes.size(),
                            "Collapsed content should mount only the description scroll pane"),
                    () -> assertEquals(
                            List.of(Strings.ExceptionDialog.LabelOkay, Strings.ExceptionDialog.LabelViewError),
                            buttons.stream().map(JButton::getText).toList(),
                            "Collapsed content should show OK and View Error buttons"));

            ExceptionDialog.Content nullDescription = new ExceptionDialog.Content(
                    "Unexpected failure",
                    null,
                    cause,
                    () -> {},
                    expanded -> {});
            JTextArea normalizedArea = descendants(nullDescription, JTextArea.class).getFirst();
            assertEquals("", normalizedArea.getText(),
                    "Null errorDescription must normalize to empty string");
        });
    }

    /**
     * Verifies clicking View Error mounts a read-only stack-trace text area
     * (including nested cause frames) inside a 100x100 preferred-size scroll
     * pane without capping the JTextArea's preferred size, notifies
     * onExpandedChanged, and toggles cleanly back to collapsed on Hide Error.
     *
     * @throws Exception if Swing EDT dispatch fails
     */
    @Test
    void viewAndHideErrorToggleStackTraceScrollPaneAndNotifyExpansionCallback() throws Exception {
        IllegalArgumentException rootCause = new IllegalArgumentException("missing ship column");
        IllegalStateException topCause = new IllegalStateException("failed to load reference data", rootCause);
        List<Boolean> expansionEvents = new ArrayList<>();

        SwingUtilities.invokeAndWait(() -> {
            ExceptionDialog.Content content = new ExceptionDialog.Content(
                    "Unexpected failure",
                    "Reference data could not be loaded.",
                    topCause,
                    () -> {},
                    expansionEvents::add);

            JButton toggleButton = findButton(content, Strings.ExceptionDialog.LabelViewError);
            toggleButton.doClick();

            List<JScrollPane> expandedScrollPanes = descendants(content, JScrollPane.class);
            List<JTextArea> expandedTextAreas = descendants(content, JTextArea.class);
            JScrollPane traceScrollPane = expandedScrollPanes.stream()
                    .filter(sp -> sp.getViewport().getView() instanceof JTextArea area
                            && area.getText().contains("failed to load reference data"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Expected mounted stack-trace JScrollPane"));
            JTextArea traceArea = (JTextArea) traceScrollPane.getViewport().getView();
            String traceText = traceArea.getText();

            assertAll(
                    () -> assertEquals(Strings.ExceptionDialog.LabelHideError, toggleButton.getText(),
                            "Expanded toggle button must read Hide Error"),
                    () -> assertEquals(List.of(Boolean.TRUE), expansionEvents,
                            "Expanding must notify onExpandedChanged(true)"),
                    () -> assertEquals(2, expandedScrollPanes.size(),
                            "Expanded content must mount description and stack-trace scroll panes"),
                    () -> assertEquals(2, expandedTextAreas.size(),
                            "Expanded content must mount description and stack-trace text areas"),
                    () -> assertFalse(traceArea.isEditable(),
                            "Stack-trace text area must be read-only"),
                    () -> assertFalse(traceArea.isPreferredSizeSet(),
                            "Stack-trace text area must not cap its preferred size"),
                    () -> assertEquals(new Dimension(100, 100), traceScrollPane.getPreferredSize(),
                            "Stack-trace scroll pane must hold the 100x100 preferred size"),
                    () -> assertTrue(traceText.contains("java.lang.IllegalStateException: failed to load reference data"),
                            "Stack trace must include primary exception class and message"),
                    () -> assertTrue(traceText.contains("Caused by: java.lang.IllegalArgumentException: missing ship column"),
                            "Stack trace must include nested cause details"),
                    () -> assertTrue(traceText.contains(ExceptionDialogTest.class.getName()),
                            "Stack trace must include stack frames"),
                    () -> assertEquals(0, traceArea.getCaretPosition(),
                            "Stack-trace caret should start at the top of the trace"));

            toggleButton.doClick();

            assertAll(
                    () -> assertEquals(Strings.ExceptionDialog.LabelViewError, toggleButton.getText(),
                            "Collapsed toggle button must return to View Error"),
                    () -> assertEquals(List.of(Boolean.TRUE, Boolean.FALSE), expansionEvents,
                            "Collapsing must notify onExpandedChanged(false)"),
                    () -> assertEquals(1, descendants(content, JScrollPane.class).size(),
                            "Collapsed content must unmount the stack-trace scroll pane"),
                    () -> assertEquals(1, descendants(content, JTextArea.class).size(),
                            "Collapsed content must unmount the stack-trace text area"));

            toggleButton.doClick();

            assertAll(
                    () -> assertEquals(Strings.ExceptionDialog.LabelHideError, toggleButton.getText(),
                            "Re-expanding must restore Hide Error label"),
                    () -> assertEquals(List.of(Boolean.TRUE, Boolean.FALSE, Boolean.TRUE), expansionEvents,
                            "Re-expanding must notify onExpandedChanged(true)"),
                    () -> assertEquals(2, descendants(content, JScrollPane.class).size(),
                            "Re-expanding must remount the stack-trace scroll pane"));
        });
    }

    /**
     * Verifies activating OK invokes onClose without altering expansion state.
     *
     * @throws Exception if Swing EDT dispatch fails
     */
    @Test
    void okayButtonInvokesOnCloseCallback() throws Exception {
        RuntimeException cause = new RuntimeException("boom");
        AtomicInteger closeCount = new AtomicInteger();
        List<Boolean> expansionEvents = new ArrayList<>();

        SwingUtilities.invokeAndWait(() -> {
            ExceptionDialog.Content content = new ExceptionDialog.Content(
                    "Unexpected failure",
                    "Details",
                    cause,
                    closeCount::incrementAndGet,
                    expansionEvents::add);

            findButton(content, Strings.ExceptionDialog.LabelOkay).doClick();
        });

        assertAll(
                () -> assertEquals(1, closeCount.get(), "Clicking OK must invoke onClose"),
                () -> assertEquals(List.of(), expansionEvents,
                        "Clicking OK must not emit expansion notifications"));
    }

    /**
     * Verifies a multi-frame stack trace grows naturally beyond the 100px
     * scroll-pane preferred height so vertical scrolling stays active instead
     * of clipping at a fixed JTextArea size.
     *
     * @throws Exception if Swing EDT dispatch fails
     */
    @Test
    void longStackTraceNaturalPreferredHeightExceedsScrollPaneViewportHeight() throws Exception {
        RuntimeException cause = new RuntimeException("outer failure",
                new IllegalStateException("middle failure",
                        new IllegalArgumentException("deep root cause")));
        StackTraceElement[] frames = new StackTraceElement[40];
        for (int i = 0; i < frames.length; i++) {
            frames[i] = new StackTraceElement(
                    "com.kor.admiralty.ui.SyntheticTrace",
                    "frame" + i,
                    "SyntheticTrace.java",
                    100 + i);
        }
        cause.setStackTrace(frames);

        SwingUtilities.invokeAndWait(() -> {
            ExceptionDialog.Content content = new ExceptionDialog.Content(
                    "Unexpected failure",
                    "Long trace test",
                    cause,
                    () -> {},
                    expanded -> {});

            findButton(content, Strings.ExceptionDialog.LabelViewError).doClick();

            JScrollPane traceScrollPane = descendants(content, JScrollPane.class).stream()
                    .filter(sp -> sp.getViewport().getView() instanceof JTextArea area
                            && area.getText().contains("SyntheticTrace.frame39"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Expected stack-trace scroll pane"));
            JTextArea traceArea = (JTextArea) traceScrollPane.getViewport().getView();

            assertAll(
                    () -> assertEquals(new Dimension(100, 100), traceScrollPane.getPreferredSize()),
                    () -> assertTrue(traceArea.getPreferredSize().height > traceScrollPane.getPreferredSize().height,
                            "Long stack trace must exceed 100px preferred height so JScrollPane scrolls"));
        });
    }

    /**
     * Locates a dialog action button by exact label text.
     */
    private static JButton findButton(Container root, String label) {
        return actionButtons(root).stream()
                .filter(button -> label.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing button with text: " + label));
    }

    /**
     * Collects dialog action buttons while skipping internal Look-and-Feel
     * arrow buttons owned by {@link JScrollBar}.
     */
    private static List<JButton> actionButtons(Container root) {
        List<JButton> found = new ArrayList<>();
        collectActionButtons(root, found);
        return found;
    }

    private static void collectActionButtons(Container root, List<JButton> found) {
        for (Component child : root.getComponents()) {
            if (child instanceof JScrollBar) {
                continue;
            }
            if (child instanceof JButton button) {
                found.add(button);
            }
            if (child instanceof Container container) {
                collectActionButtons(container, found);
            }
        }
    }

    /**
     * Collects every descendant component matching {@code type} in traversal order.
     */
    private static <T extends Component> List<T> descendants(Container root, Class<T> type) {
        List<T> found = new ArrayList<>();
        collectDescendants(root, type, found);
        return found;
    }

    private static <T extends Component> void collectDescendants(Container root, Class<T> type, List<T> found) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                found.add(type.cast(child));
            }
            if (child instanceof Container container) {
                collectDescendants(container, type, found);
            }
        }
    }
}
