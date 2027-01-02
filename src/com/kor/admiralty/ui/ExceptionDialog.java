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
package com.kor.admiralty.ui;

import com.kor.admiralty.ui.resources.Swing;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.PrintWriter;
import java.io.Serial;
import java.io.StringWriter;
import java.util.Objects;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.Empty;
import static com.kor.admiralty.ui.resources.Strings.ExceptionDialog.LabelHideError;
import static com.kor.admiralty.ui.resources.Strings.ExceptionDialog.LabelOkay;
import static com.kor.admiralty.ui.resources.Strings.ExceptionDialog.LabelViewError;
import static com.kor.admiralty.ui.resources.Strings.ExceptionDialog.TitleError;

/**
 * Native error dialog hosting {@link DesktopLaunch}'s unexpected-failure
 * presentation on the Swing event-dispatch thread.
 */
final class ExceptionDialog extends JDialog {

    @Serial
    private static final long serialVersionUID = -4020136089542992194L;
    private static final int DIALOG_WIDTH = 500;
    private static final int COLLAPSED_DIALOG_HEIGHT = 140;
    private static final int EXPANDED_DIALOG_HEIGHT = 240;

    /**
     * Creates an error dialog displaying the failure heading, optional
     * description, and expandable stack trace.
     *
     * @param window           owning window, or {@code null} when unparented
     * @param errorLabelText   summary heading shown beside the error icon
     * @param errorDescription detail description, or {@code null} for empty text
     * @param cause            failure whose stack trace is displayed on demand
     * @throws IllegalStateException if constructed outside the event-dispatch thread
     * @throws NullPointerException  if {@code errorLabelText} or {@code cause} is {@code null}
     */
    ExceptionDialog(Window window, String errorLabelText, String errorDescription, Throwable cause) {
        Swing.requireEventDispatchThread("construct ExceptionDialog");
        Objects.requireNonNull(errorLabelText, "errorLabelText");
        Objects.requireNonNull(cause, "cause");
        super(window);
        setTitle(TitleError);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(DIALOG_WIDTH, COLLAPSED_DIALOG_HEIGHT);
        setResizable(false);
        Content content = new Content(
                errorLabelText,
                errorDescription,
                cause,
                this::dispose,
                expanded -> setSize(
                        DIALOG_WIDTH,
                        expanded ? EXPANDED_DIALOG_HEIGHT : COLLAPSED_DIALOG_HEIGHT));
        getContentPane().add(content, BorderLayout.CENTER);
    }

    /**
     * Headless-testable Swing content panel owning the error dialog layout,
     * stack-trace formatting, and expand/collapse toggle state.
     */
    static final class Content extends JPanel {

        @Serial
        private static final long serialVersionUID = 1L;
        private static final Dimension STACK_TRACE_SCROLL_PREFERRED_SIZE = new Dimension(100, 100);

        private final JPanel topPanel = new JPanel(new BorderLayout());
        private final JScrollPane exceptionScrollPane;
        private final JButton okButton = new JButton(LabelOkay);
        private final JButton viewButton = new JButton(LabelViewError);
        private boolean expanded;

        /**
         * Builds the collapsed error presentation on the Swing event-dispatch thread.
         *
         * @param errorLabelText    summary heading shown beside the error icon
         * @param errorDescription  detail description, or {@code null} for empty text
         * @param cause             failure whose stack trace is displayed on demand
         * @param onClose           callback invoked when the user activates OK
         * @param onExpandedChanged callback notified whenever stack-trace details expand or collapse
         * @throws IllegalStateException if constructed outside the event-dispatch thread
         * @throws NullPointerException  if {@code errorLabelText}, {@code cause}, {@code onClose},
         *                               or {@code onExpandedChanged} is {@code null}
         */
        Content(
                String errorLabelText,
                String errorDescription,
                Throwable cause,
                Runnable onClose,
                Consumer<Boolean> onExpandedChanged) {
            Swing.requireEventDispatchThread("construct ExceptionDialog.Content");
            Objects.requireNonNull(errorLabelText, "errorLabelText");
            Objects.requireNonNull(cause, "cause");
            Objects.requireNonNull(onClose, "onClose");
            Objects.requireNonNull(onExpandedChanged, "onExpandedChanged");
            String normalizedDescription = errorDescription == null ? Empty : errorDescription;
            super(new BorderLayout());

            JLabel iconLabel = new JLabel();
            iconLabel.setBorder(new EmptyBorder(new Insets(10, 10, 10, 10)));
            iconLabel.setIcon(UIManager.getIcon("OptionPane.errorIcon"));

            JLabel errorLabel = new JLabel(errorLabelText);
            errorLabel.setBorder(new EmptyBorder(new Insets(5, 5, 5, 5)));

            JTextArea errorTextArea = new JTextArea(normalizedDescription);
            errorTextArea.setLineWrap(true);
            errorTextArea.setWrapStyleWord(true);
            errorTextArea.setEditable(false);
            errorTextArea.setBackground(iconLabel.getBackground());
            errorTextArea.setCaretPosition(0);

            JScrollPane errorScrollPane = new JScrollPane(errorTextArea);
            errorScrollPane.setBorder(new EmptyBorder(new Insets(5, 5, 5, 5)));

            JTextArea exceptionTextArea = new JTextArea(formatStackTrace(cause));
            exceptionTextArea.setEditable(false);
            exceptionTextArea.setCaretPosition(0);
            exceptionScrollPane = new JScrollPane(exceptionTextArea);
            exceptionScrollPane.setPreferredSize(STACK_TRACE_SCROLL_PREFERRED_SIZE);

            JPanel messagePanel = new JPanel(new BorderLayout());
            messagePanel.add(errorLabel, BorderLayout.NORTH);
            messagePanel.add(errorScrollPane, BorderLayout.CENTER);

            topPanel.add(iconLabel, BorderLayout.WEST);
            topPanel.add(messagePanel, BorderLayout.CENTER);

            JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            buttonPanel.add(okButton);
            buttonPanel.add(viewButton);

            add(topPanel, BorderLayout.CENTER);
            add(buttonPanel, BorderLayout.SOUTH);

            okButton.addActionListener(event -> onClose.run());
            viewButton.addActionListener(event -> toggleExpanded(onExpandedChanged));
        }

        /**
         * Toggles the stack-trace scroll pane between collapsed and expanded states,
         * updates the toggle button label, and notifies the host callback.
         *
         * @param onExpandedChanged callback receiving the updated expansion state
         */
        private void toggleExpanded(Consumer<Boolean> onExpandedChanged) {
            if (expanded) {
                viewButton.setText(LabelViewError);
                topPanel.remove(exceptionScrollPane);
                expanded = false;
            } else {
                viewButton.setText(LabelHideError);
                topPanel.add(exceptionScrollPane, BorderLayout.SOUTH);
                expanded = true;
            }
            topPanel.revalidate();
            topPanel.repaint();
            onExpandedChanged.accept(expanded);
        }

        /**
         * Formats the failure and any nested causes into a printable stack trace.
         *
         * @param cause failure whose stack trace is formatted
         * @return formatted stack-trace text
         */
        private static String formatStackTrace(Throwable cause) {
            StringWriter errors = new StringWriter();
            try (PrintWriter writer = new PrintWriter(errors)) {
                cause.printStackTrace(writer);
            }
            return errors.toString();
        }
    }
}
