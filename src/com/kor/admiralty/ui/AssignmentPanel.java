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

import com.kor.admiralty.Globals;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentSolution;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.renderers.ShipCellRenderer;
import com.kor.admiralty.ui.resources.Swing;
import com.kor.admiralty.ui.util.AutoCompletion;

import javax.swing.*;
import javax.swing.border.EtchedBorder;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.beans.Beans;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.Serial;
import java.text.NumberFormat;
import java.util.Hashtable;
import java.util.Objects;
import java.util.function.Consumer;

import static com.kor.admiralty.ui.resources.Strings.AssignmentPanel.*;

public final class AssignmentPanel extends JPanel {

    private static final int MIN_CRITCHANCE = 0;
    private static final int MAX_CRITCHANCE = 80;
    @Serial
    private static final long serialVersionUID = -8480574144082649994L;
    private static final Consumer<Assignment> NO_ASSIGNMENT_INTENT = ignored -> {
        // Unbound editors intentionally discard control events emitted during disposal.
    };
    private static final AssignmentOption NO_ASSIGNMENT_OPTION =
            new AssignmentOption("~~ Select Assignment ~~", null);
    private static final EventOption NO_EVENT_OPTION =
            new EventOption("~~ Select Event ~~", null);
    private final JPanel panel_1;
    private final JLabel lblScore;
    private final JComboBox<AssignmentOption> cbxAssignment;
    private final JComboBox<EventOption> cbxEvent;
    private final JSlider sliTargetCritChance;
    private final JTabbedPane tabbedPane;
    private final JPanel pnlShips;
    private final JPanel panel;
    private final JLabel lblTargetCritChance;
    private final GameData gameData;
    private final NumberFormat intFormat;
    private final JFormattedTextField txtAssignmentEng;
    private final JFormattedTextField txtEventEng;
    private final JFormattedTextField txtAssignmentTac;
    private final JFormattedTextField txtEventTac;
    private final JFormattedTextField txtAssignmentSci;
    private final JFormattedTextField txtEventSci;
    private final JFormattedTextField txtEventCritRating;
    private final JLabel lblSlottedEng;
    private final JLabel lblSlottedTac;
    private final JLabel lblSlottedSci;
    private final JLabel lblSlottedCritRating;
    private final ShipCellRenderer pnlShip1;
    private final ShipCellRenderer pnlShip2;
    private final ShipCellRenderer pnlShip3;
    /** Defers select-all until Swing finishes transferring focus to the field. */
    private final FocusListener selectAllOnFocus = new FocusListener() {
        @Override
        public void focusGained(FocusEvent event) {
            if (event.getSource() instanceof JFormattedTextField field) {
                SwingUtilities.invokeLater(field::selectAll);
            }
        }

        @Override
        public void focusLost(FocusEvent event) {
            // Losing focus intentionally leaves the field's selection unchanged.
        }
    };
    private Assignment assignment;
    private AssignmentSolution solution;
    private Consumer<Assignment> assignmentIntent = NO_ASSIGNMENT_INTENT;
    private boolean projectingAssignment;

    /**
     * Creates an unbound Assignment editor with explicit lookup and artwork dependencies.
     * The workspace root owns Assignment mutation and subscriptions; it binds an
     * immutable Assignment and synchronously applies and reprojects accepted edits.
     * An editor may be unbound and later rebound to another owner.
     * Construction requires the Swing event thread and rejects off-thread calls
     * before initializing editor controls.
     *
     * @param gameData     reference data used by Assignment and Event lookup
     * @param shipArtwork  shared artwork used by slotted Ship cards
     * @throws NullPointerException  if either dependency is {@code null}
     * @throws IllegalStateException if called outside the Swing event thread
     */
    public AssignmentPanel(GameData gameData, ShipArtwork shipArtwork) {
        Swing.requireEventDispatchThread("create an Assignment editor");
        this.gameData = Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        intFormat = NumberFormat.getIntegerInstance();
        solution = null;

        setBorder(new EtchedBorder(EtchedBorder.LOWERED, null, null));

        GridBagLayout gridBagLayout = new GridBagLayout();
        gridBagLayout.columnWidths = new int[]{0};
        gridBagLayout.rowHeights = new int[]{0, 0, 0, 0};
        gridBagLayout.columnWeights = new double[]{1.0};
        gridBagLayout.rowWeights = new double[]{1.0, 1.0, 0.0, 0.0};
        setLayout(gridBagLayout);

        cbxAssignment = new JComboBox<AssignmentOption>();
        AutoCompletion.enable(cbxAssignment);
        Swing.setFont(cbxAssignment, Font.PLAIN, 16);
        GridBagConstraints gbc_cbxAssignment = new GridBagConstraints();
        gbc_cbxAssignment.gridwidth = 4;
        gbc_cbxAssignment.weighty = 1.0;
        gbc_cbxAssignment.insets = new Insets(5, 5, 5, 0);
        gbc_cbxAssignment.fill = GridBagConstraints.HORIZONTAL;
        gbc_cbxAssignment.gridx = 0;
        gbc_cbxAssignment.gridy = 0;
        add(cbxAssignment, gbc_cbxAssignment);

        panel = new JPanel();
        GridBagConstraints gbc_panel = new GridBagConstraints();
        gbc_panel.fill = GridBagConstraints.BOTH;
        gbc_panel.gridwidth = 4;
        gbc_panel.insets = new Insets(0, 0, 5, 5);
        gbc_panel.gridx = 0;
        gbc_panel.gridy = 1;
        add(panel, gbc_panel);
        GridBagLayout gbl_panel = new GridBagLayout();
        gbl_panel.columnWidths = new int[]{0, 0, 0};
        gbl_panel.rowHeights = new int[]{0};
        gbl_panel.columnWeights = new double[]{1.0, 0.0, 0.0};
        gbl_panel.rowWeights = new double[]{1.0};
        panel.setLayout(gbl_panel);

        cbxEvent = new JComboBox<EventOption>();
        AutoCompletion.enable(cbxEvent);
        GridBagConstraints gbc_cbxEvent = new GridBagConstraints();
        gbc_cbxEvent.anchor = GridBagConstraints.NORTH;
        gbc_cbxEvent.weighty = 1.0;
        gbc_cbxEvent.weightx = 1.0;
        gbc_cbxEvent.insets = new Insets(0, 5, 0, 5);
        gbc_cbxEvent.fill = GridBagConstraints.HORIZONTAL;
        gbc_cbxEvent.gridx = 0;
        gbc_cbxEvent.gridy = 0;
        panel.add(cbxEvent, gbc_cbxEvent);

        lblTargetCritChance = new JLabel(LabelCriticalChance);
        GridBagConstraints gbc_lblTargetCritChance = new GridBagConstraints();
        gbc_lblTargetCritChance.fill = GridBagConstraints.HORIZONTAL;
        gbc_lblTargetCritChance.anchor = GridBagConstraints.NORTH;
        gbc_lblTargetCritChance.insets = new Insets(5, 5, 0, 5);
        gbc_lblTargetCritChance.gridx = 1;
        gbc_lblTargetCritChance.gridy = 0;
        panel.add(lblTargetCritChance, gbc_lblTargetCritChance);

        Hashtable<Integer, JLabel> labels = new Hashtable<Integer, JLabel>();
        for (int i = MIN_CRITCHANCE; i <= MAX_CRITCHANCE; i += 10) {
            labels.put(i, new JLabel(String.format(Percent, i)));
        }

        sliTargetCritChance = new JSlider();
        sliTargetCritChance.setValue(MIN_CRITCHANCE);
        sliTargetCritChance.setMinimum(MIN_CRITCHANCE);
        sliTargetCritChance.setMaximum(MAX_CRITCHANCE);
        sliTargetCritChance.setLabelTable(labels);
        sliTargetCritChance.setSnapToTicks(true);
        sliTargetCritChance.setPaintTicks(true);
        sliTargetCritChance.setPaintLabels(true);
        sliTargetCritChance.setMinorTickSpacing(5);
        sliTargetCritChance.setMajorTickSpacing(10);
        GridBagConstraints gbc_sliTargetCritChance = new GridBagConstraints();
        gbc_sliTargetCritChance.fill = GridBagConstraints.HORIZONTAL;
        gbc_sliTargetCritChance.weightx = 1.0;
        gbc_sliTargetCritChance.insets = new Insets(0, 0, 0, 5);
        gbc_sliTargetCritChance.gridx = 2;
        gbc_sliTargetCritChance.gridy = 0;
        panel.add(sliTargetCritChance, gbc_sliTargetCritChance);

        lblSlottedEng = new JLabel(String.format(HtmlSlot, LabelENG, ColorPositive, 0, 0));
        Swing.setFont(lblSlottedEng, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedEng = new GridBagConstraints();
        gbc_lblSlottedEng.weighty = 1.0;
        gbc_lblSlottedEng.weightx = 1.0;
        gbc_lblSlottedEng.insets = new Insets(5, 5, 5, 5);
        gbc_lblSlottedEng.gridx = 0;
        gbc_lblSlottedEng.gridy = 2;
        add(lblSlottedEng, gbc_lblSlottedEng);

        lblSlottedTac = new JLabel(String.format(HtmlSlot, LabelTAC, ColorPositive, 0, 0));
        Swing.setFont(lblSlottedTac, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedTac = new GridBagConstraints();
        gbc_lblSlottedTac.weighty = 1.0;
        gbc_lblSlottedTac.weightx = 1.0;
        gbc_lblSlottedTac.insets = new Insets(5, 0, 5, 5);
        gbc_lblSlottedTac.gridx = 1;
        gbc_lblSlottedTac.gridy = 2;
        add(lblSlottedTac, gbc_lblSlottedTac);

        lblSlottedSci = new JLabel(String.format(HtmlSlot, LabelSCI, ColorPositive, 0, 0));
        Swing.setFont(lblSlottedSci, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedSci = new GridBagConstraints();
        gbc_lblSlottedSci.weighty = 1.0;
        gbc_lblSlottedSci.weightx = 1.0;
        gbc_lblSlottedSci.insets = new Insets(5, 0, 5, 5);
        gbc_lblSlottedSci.gridx = 2;
        gbc_lblSlottedSci.gridy = 2;
        add(lblSlottedSci, gbc_lblSlottedSci);

        lblSlottedCritRating = new JLabel(String.format(HtmlSlot, labelCRIT, ColorPositive, 0, 0));
        Swing.setFont(lblSlottedCritRating, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedCritRating = new GridBagConstraints();
        gbc_lblSlottedCritRating.weighty = 1.0;
        gbc_lblSlottedCritRating.weightx = 1.0;
        gbc_lblSlottedCritRating.insets = new Insets(5, 0, 5, 0);
        gbc_lblSlottedCritRating.gridx = 3;
        gbc_lblSlottedCritRating.gridy = 2;
        add(lblSlottedCritRating, gbc_lblSlottedCritRating);

        tabbedPane = new JTabbedPane(JTabbedPane.LEFT);
        GridBagConstraints gbc_tabbedPane = new GridBagConstraints();
        gbc_tabbedPane.gridwidth = 4;
        gbc_tabbedPane.weighty = 20.0;
        gbc_tabbedPane.insets = new Insets(5, 5, 0, 0);
        gbc_tabbedPane.fill = GridBagConstraints.BOTH;
        gbc_tabbedPane.gridx = 0;
        gbc_tabbedPane.gridy = 3;
        add(tabbedPane, gbc_tabbedPane);

        pnlShips = new JPanel();
        tabbedPane.addTab(TabAssignedShips, null, pnlShips, null);
        pnlShips.setLayout(new GridLayout(3, 1, 0, 1));

        pnlShip1 = new ShipCellRenderer(shipArtwork);
        pnlShips.add(pnlShip1);

        pnlShip2 = new ShipCellRenderer(shipArtwork);
        pnlShips.add(pnlShip2);

        pnlShip3 = new ShipCellRenderer(shipArtwork);
        pnlShips.add(pnlShip3);

        JPanel pnlStats = new JPanel();
        tabbedPane.addTab(TabAssignmentStats, null, pnlStats, null);
        pnlStats.setBorder(null);
        GridBagLayout gbl_pnlStats = new GridBagLayout();
        gbl_pnlStats.columnWidths = new int[]{0, 0, 0, 0, 0};
        gbl_pnlStats.rowHeights = new int[]{0, 0, 0, 0, 0, 0, 0, 30};
        gbl_pnlStats.columnWeights = new double[]{1.0, 1.0, 1.0, 0.0, Double.MIN_VALUE};
        gbl_pnlStats.rowWeights = new double[]{0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0};
        pnlStats.setLayout(gbl_pnlStats);

        JLabel lblAssignment = new JLabel(LabelRequired);
        Swing.setFont(lblAssignment, Font.BOLD, 11);
        GridBagConstraints gbc_lblAssignment = new GridBagConstraints();
        gbc_lblAssignment.weightx = 1.0;
        gbc_lblAssignment.insets = new Insets(0, 0, 5, 5);
        gbc_lblAssignment.gridx = 1;
        gbc_lblAssignment.gridy = 2;
        pnlStats.add(lblAssignment, gbc_lblAssignment);

        JLabel lblEvent = new JLabel("Event");
        lblEvent.setFont(new Font("Tahoma", Font.BOLD, 11));
        GridBagConstraints gbc_lblEvent = new GridBagConstraints();
        gbc_lblEvent.weightx = 1.0;
        gbc_lblEvent.insets = new Insets(0, 0, 5, 5);
        gbc_lblEvent.gridx = 2;
        gbc_lblEvent.gridy = 2;
        pnlStats.add(lblEvent, gbc_lblEvent);

        JLabel lblSlotted = new JLabel("Slotted");
        lblSlotted.setFont(new Font("Tahoma", Font.BOLD, 11));
        GridBagConstraints gbc_lblSlotted = new GridBagConstraints();
        gbc_lblSlotted.weightx = 1.0;
        gbc_lblSlotted.insets = new Insets(0, 0, 5, 0);
        gbc_lblSlotted.gridx = 3;
        gbc_lblSlotted.gridy = 2;
        pnlStats.add(lblSlotted, gbc_lblSlotted);

        JLabel lblEng = new JLabel(LabelENG);
        lblEng.setFont(new Font("Tahoma", Font.BOLD, 11));
        GridBagConstraints gbc_lblEng = new GridBagConstraints();
        gbc_lblEng.weightx = 1.0;
        gbc_lblEng.anchor = GridBagConstraints.WEST;
        gbc_lblEng.insets = new Insets(0, 5, 5, 5);
        gbc_lblEng.gridx = 0;
        gbc_lblEng.gridy = 3;
        pnlStats.add(lblEng, gbc_lblEng);

        JLabel lblTac = new JLabel(LabelTAC);
        lblTac.setFont(new Font("Tahoma", Font.BOLD, 11));
        GridBagConstraints gbc_lblTac = new GridBagConstraints();
        gbc_lblTac.weightx = 1.0;
        gbc_lblTac.anchor = GridBagConstraints.WEST;
        gbc_lblTac.insets = new Insets(0, 5, 5, 5);
        gbc_lblTac.gridx = 0;
        gbc_lblTac.gridy = 4;
        pnlStats.add(lblTac, gbc_lblTac);

        JLabel lblSci = new JLabel(LabelSCI);
        lblSci.setFont(new Font("Tahoma", Font.BOLD, 11));
        GridBagConstraints gbc_lblSci = new GridBagConstraints();
        gbc_lblSci.weightx = 1.0;
        gbc_lblSci.anchor = GridBagConstraints.WEST;
        gbc_lblSci.insets = new Insets(0, 5, 5, 5);
        gbc_lblSci.gridx = 0;
        gbc_lblSci.gridy = 5;
        pnlStats.add(lblSci, gbc_lblSci);

        JLabel lblCritRating = new JLabel("Crit Rating");
        // lblCritRating.setVisible(false);
        lblCritRating.setFont(new Font("Tahoma", Font.BOLD, 11));
        GridBagConstraints gbc_lblCritRating = new GridBagConstraints();
        gbc_lblCritRating.weightx = 2.0;
        gbc_lblCritRating.anchor = GridBagConstraints.WEST;
        gbc_lblCritRating.gridwidth = 2;
        gbc_lblCritRating.insets = new Insets(0, 5, 5, 5);
        gbc_lblCritRating.gridx = 0;
        gbc_lblCritRating.gridy = 6;
        pnlStats.add(lblCritRating, gbc_lblCritRating);

        txtAssignmentEng = new JFormattedTextField(intFormat);
        txtAssignmentEng.addFocusListener(selectAllOnFocus);
        txtAssignmentEng.setText("0");
        GridBagConstraints gbc_txtAssignmentEng = new GridBagConstraints();
        gbc_txtAssignmentEng.weightx = 1.0;
        gbc_txtAssignmentEng.insets = new Insets(0, 0, 5, 5);
        gbc_txtAssignmentEng.gridx = 1;
        gbc_txtAssignmentEng.gridy = 3;
        pnlStats.add(txtAssignmentEng, gbc_txtAssignmentEng);
        txtAssignmentEng.setColumns(4);

        txtAssignmentTac = new JFormattedTextField(intFormat);
        txtAssignmentTac.addFocusListener(selectAllOnFocus);
        txtAssignmentTac.setText("0");
        GridBagConstraints gbc_txtAssignmentTac = new GridBagConstraints();
        gbc_txtAssignmentTac.weightx = 1.0;
        gbc_txtAssignmentTac.insets = new Insets(0, 0, 5, 5);
        gbc_txtAssignmentTac.gridx = 1;
        gbc_txtAssignmentTac.gridy = 4;
        pnlStats.add(txtAssignmentTac, gbc_txtAssignmentTac);
        txtAssignmentTac.setColumns(4);

        txtAssignmentSci = new JFormattedTextField(intFormat);
        txtAssignmentSci.addFocusListener(selectAllOnFocus);
        txtAssignmentSci.setText("0");
        GridBagConstraints gbc_txtAssignmentSci = new GridBagConstraints();
        gbc_txtAssignmentSci.weightx = 1.0;
        gbc_txtAssignmentSci.insets = new Insets(0, 0, 5, 5);
        gbc_txtAssignmentSci.gridx = 1;
        gbc_txtAssignmentSci.gridy = 5;
        pnlStats.add(txtAssignmentSci, gbc_txtAssignmentSci);
        txtAssignmentSci.setColumns(4);

        txtEventEng = new JFormattedTextField(intFormat);
        txtEventEng.addFocusListener(selectAllOnFocus);
        txtEventEng.setText("0");
        GridBagConstraints gbc_txtEventEng = new GridBagConstraints();
        gbc_txtEventEng.weightx = 1.0;
        gbc_txtEventEng.insets = new Insets(0, 0, 5, 5);
        gbc_txtEventEng.gridx = 2;
        gbc_txtEventEng.gridy = 3;
        pnlStats.add(txtEventEng, gbc_txtEventEng);
        txtEventEng.setColumns(4);

        txtEventTac = new JFormattedTextField(intFormat);
        txtEventTac.addFocusListener(selectAllOnFocus);
        txtEventTac.setText("0");
        GridBagConstraints gbc_txtEventTac = new GridBagConstraints();
        gbc_txtEventTac.weightx = 1.0;
        gbc_txtEventTac.insets = new Insets(0, 0, 5, 5);
        gbc_txtEventTac.gridx = 2;
        gbc_txtEventTac.gridy = 4;
        pnlStats.add(txtEventTac, gbc_txtEventTac);
        txtEventTac.setColumns(4);

        txtEventSci = new JFormattedTextField(intFormat);
        txtEventSci.addFocusListener(selectAllOnFocus);
        txtEventSci.setText("0");
        GridBagConstraints gbc_txtEventSci = new GridBagConstraints();
        gbc_txtEventSci.weightx = 1.0;
        gbc_txtEventSci.insets = new Insets(0, 0, 5, 5);
        gbc_txtEventSci.gridx = 2;
        gbc_txtEventSci.gridy = 5;
        pnlStats.add(txtEventSci, gbc_txtEventSci);
        txtEventSci.setColumns(4);

        txtEventCritRating = new JFormattedTextField(intFormat);
        txtEventCritRating.addFocusListener(selectAllOnFocus);
        txtEventCritRating.setText("0");
        GridBagConstraints gbc_txtEventCritRating = new GridBagConstraints();
        gbc_txtEventCritRating.weightx = 1.0;
        gbc_txtEventCritRating.insets = new Insets(0, 0, 5, 5);
        gbc_txtEventCritRating.gridx = 2;
        gbc_txtEventCritRating.gridy = 6;
        pnlStats.add(txtEventCritRating, gbc_txtEventCritRating);
        txtEventCritRating.setColumns(4);

        panel_1 = new JPanel();
        panel_1.setBorder(null);
        GridBagConstraints gbc_panel_1 = new GridBagConstraints();
        gbc_panel_1.insets = new Insets(0, 0, 5, 0);
        gbc_panel_1.weighty = 100.0;
        gbc_panel_1.gridwidth = 4;
        gbc_panel_1.fill = GridBagConstraints.BOTH;
        gbc_panel_1.gridx = 0;
        gbc_panel_1.gridy = 7;
        pnlStats.add(panel_1, gbc_panel_1);

        lblScore = new JLabel("Score");
        panel_1.add(lblScore);

        if (Beans.isDesignTime()) {
            initDesignTime();
        } else {
            initRunTime();
        }
    }

    /**
     * Returns the package-local seam for observing and driving the seven numeric
     * Assignment and Event controls through their real Swing values.
     *
     * @return a narrow wrapper that does not expose the underlying components
     */
    NumericControls numericControls() {
        return new NumericControls();
    }

    /**
     * Package-local access to numeric control values without exposing Swing
     * components or editor ownership state. Every operation requires the Swing
     * event thread.
     */
    final class NumericControls {

        /**
         * Returns an immutable snapshot of all seven numeric control values.
         *
         * @return current values in Assignment/Event display order
         * @throws IllegalStateException if called outside the Swing event thread
         */
        NumericControlValues values() {
            Swing.requireEventDispatchThread("inspect Assignment numeric controls");
            return new NumericControlValues(
                    valueOf(txtAssignmentEng),
                    valueOf(txtAssignmentTac),
                    valueOf(txtAssignmentSci),
                    valueOf(txtEventEng),
                    valueOf(txtEventTac),
                    valueOf(txtEventSci),
                    valueOf(txtEventCritRating));
        }

        /**
         * Changes the required Engineering value through its real Swing control.
         *
         * @throws IllegalStateException if called outside the Swing event thread
         */
        void setAssignmentEng(int value) {
            setValue(txtAssignmentEng, value);
        }

        /**
         * Changes the required Tactical value through its real Swing control.
         *
         * @throws IllegalStateException if called outside the Swing event thread
         */
        void setAssignmentTac(int value) {
            setValue(txtAssignmentTac, value);
        }

        /**
         * Changes the required Science value through its real Swing control.
         *
         * @throws IllegalStateException if called outside the Swing event thread
         */
        void setAssignmentSci(int value) {
            setValue(txtAssignmentSci, value);
        }

        /**
         * Changes the Event Engineering value through its real Swing control.
         *
         * @throws IllegalStateException if called outside the Swing event thread
         */
        void setEventEng(int value) {
            setValue(txtEventEng, value);
        }

        /**
         * Changes the Event Tactical value through its real Swing control.
         *
         * @throws IllegalStateException if called outside the Swing event thread
         */
        void setEventTac(int value) {
            setValue(txtEventTac, value);
        }

        /**
         * Changes the Event Science value through its real Swing control.
         *
         * @throws IllegalStateException if called outside the Swing event thread
         */
        void setEventSci(int value) {
            setValue(txtEventSci, value);
        }

        /**
         * Changes the Event critical rating through its real Swing control.
         *
         * @throws IllegalStateException if called outside the Swing event thread
         */
        void setEventCritRate(int value) {
            setValue(txtEventCritRating, value);
        }

        /** Returns one numeric formatted field value as an integer. */
        private int valueOf(JFormattedTextField field) {
            return ((Number) field.getValue()).intValue();
        }

        /** Changes one numeric field after enforcing the seam's event-thread contract. */
        private void setValue(JFormattedTextField field, int value) {
            Swing.requireEventDispatchThread("change an Assignment numeric control");
            field.setValue(value);
        }
    }

    /**
     * Immutable values of the seven numeric Assignment and Event controls.
     *
     * @param assignmentEng required Engineering
     * @param assignmentTac required Tactical
     * @param assignmentSci required Science
     * @param eventEng      Event Engineering
     * @param eventTac      Event Tactical
     * @param eventSci      Event Science
     * @param eventCritRate Event critical rating
     */
    record NumericControlValues(
            int assignmentEng,
            int assignmentTac,
            int assignmentSci,
            int eventEng,
            int eventTac,
            int eventSci,
            int eventCritRate) {
    }

    private void initDesignTime() {

    }

    private void initRunTime() {
        lblScore.setVisible(Globals.DEBUG);

        cbxAssignment.addItem(NO_ASSIGNMENT_OPTION);
        for (AssignmentTemplate template : gameData.assignmentTemplates()) {
            cbxAssignment.addItem(new AssignmentOption(template.name(), template));
        }

        cbxEvent.addItem(NO_EVENT_OPTION);
        for (Event event : gameData.events()) {
            cbxEvent.addItem(new EventOption(event.name(), event));
        }

        cbxAssignment.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                AssignmentTemplate selected = cbxAssignment.getSelectedItem() instanceof AssignmentOption option
                        ? option.template()
                        : null;
                int eng = selected == null ? 0 : selected.eng();
                int tac = selected == null ? 0 : selected.tac();
                int sci = selected == null ? 0 : selected.sci();
                int duration = selected == null ? 0 : selected.duration();
                reportAssignmentIntent(assignment.withRequirements(eng, tac, sci, duration));
            }
        });

        cbxEvent.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                Event selected = cbxEvent.getSelectedItem() instanceof EventOption option
                        ? option.event()
                        : null;
                int eng = selected == null ? 0 : selected.eng();
                int tac = selected == null ? 0 : selected.tac();
                int sci = selected == null ? 0 : selected.sci();
                int critRate = selected == null ? 0 : selected.critRate();
                reportAssignmentIntent(assignment.withEvent(eng, tac, sci, critRate));
            }
        });
        txtAssignmentEng.addPropertyChangeListener(new PropertyChangeListener() {
            public void propertyChange(PropertyChangeEvent evt) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                int value = ((Number) txtAssignmentEng.getValue()).intValue();
                reportAssignmentIntent(assignment.withRequiredEng(value));
            }
        });
        txtEventEng.addPropertyChangeListener(new PropertyChangeListener() {
            public void propertyChange(PropertyChangeEvent evt) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                int value = ((Number) txtEventEng.getValue()).intValue();
                reportAssignmentIntent(assignment.withEventEng(value));
            }
        });
        txtAssignmentTac.addPropertyChangeListener(new PropertyChangeListener() {
            public void propertyChange(PropertyChangeEvent evt) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                int value = ((Number) txtAssignmentTac.getValue()).intValue();
                reportAssignmentIntent(assignment.withRequiredTac(value));
            }
        });
        txtEventTac.addPropertyChangeListener(new PropertyChangeListener() {
            public void propertyChange(PropertyChangeEvent evt) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                int value = ((Number) txtEventTac.getValue()).intValue();
                reportAssignmentIntent(assignment.withEventTac(value));
            }
        });
        txtAssignmentSci.addPropertyChangeListener(new PropertyChangeListener() {
            public void propertyChange(PropertyChangeEvent evt) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                int value = ((Number) txtAssignmentSci.getValue()).intValue();
                reportAssignmentIntent(assignment.withRequiredSci(value));
            }
        });
        txtEventSci.addPropertyChangeListener(new PropertyChangeListener() {
            public void propertyChange(PropertyChangeEvent evt) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                int value = ((Number) txtEventSci.getValue()).intValue();
                reportAssignmentIntent(assignment.withEventSci(value));
            }
        });
        txtEventCritRating.addPropertyChangeListener(new PropertyChangeListener() {
            public void propertyChange(PropertyChangeEvent evt) {
                if (!acceptsAssignmentIntent()) {
                    return;
                }
                int value = ((Number) txtEventCritRating.getValue()).intValue();
                reportAssignmentIntent(assignment.withEventCritRate(value));
            }
        });
        sliTargetCritChance.addChangeListener(new ChangeListener() {
            public void stateChanged(ChangeEvent e) {
                if (!acceptsAssignmentIntent() || sliTargetCritChance.getValueIsAdjusting())
                    return;
                int value = sliTargetCritChance.getValue();
                reportAssignmentIntent(assignment.withTargetCritChance(value));
            }

        });
        clearSolutionPresentation();
    }

    /**
     * Returns whether this editor currently renders an immutable Assignment.
     */
    public boolean hasAssignment() {
        return assignment != null;
    }

    /**
     * Renders one immutable Assignment and reports later edits through the
     * supplied intent callback without retaining or subscribing to Admiral.
     * Edits are delivered synchronously on the Swing event thread; the owner must
     * apply and reproject authoritative state before returning, so successive edits
     * retain earlier changes. Projection itself never reports an edit.
     * Passing a null Assignment releases the Assignment, callback, and retained
     * Solution while preserving frozen controls; the callback argument is ignored,
     * even if null. Unbinding is reversible. A null callback for a non-null
     * Assignment fails before replacing the existing Assignment or callback.
     * Off-thread calls fail before changing any editor state.
     *
     * @param assignment immutable Assignment state, or {@code null} to unbind
     * @param intent     root-owned synchronous callback receiving complete intended state
     * @throws NullPointerException  if {@code assignment} is non-null and {@code intent} is null
     * @throws IllegalStateException if called outside the Swing event thread
     */
    public void setAssignment(Assignment assignment, Consumer<Assignment> intent) {
        Swing.requireEventDispatchThread("project an Assignment");
        if (assignment == null) {
            this.assignment = null;
            assignmentIntent = NO_ASSIGNMENT_INTENT;
            solution = null;
            return;
        }
        projectAssignment(assignment, Objects.requireNonNull(intent, "intent"));
    }

    /**
     * Returns whether a bound Assignment can publish user intent right now.
     *
     * @throws IllegalStateException if called outside the Swing event thread
     */
    private boolean acceptsAssignmentIntent() {
        Swing.requireEventDispatchThread("handle Assignment interaction");
        // Disposal unbinds before recursively disabling controls; Swing may publish
        // control property events during that disable walk, which must stay local.
        return assignment != null && !projectingAssignment;
    }

    /**
     * Publishes one complete intended Assignment state synchronously to the current
     * owner, which must apply and reproject authoritative state before returning.
     *
     * @param intendedAssignment complete immutable user-intended state
     * @throws NullPointerException  if {@code intendedAssignment} is {@code null}
     * @throws IllegalStateException if called outside the Swing event thread
     */
    private void reportAssignmentIntent(Assignment intendedAssignment) {
        Swing.requireEventDispatchThread("report Assignment interaction");
        assignmentIntent.accept(Objects.requireNonNull(intendedAssignment, "intendedAssignment"));
    }

    /**
     * Applies one immutable Assignment to Swing controls without echoing user intent.
     *
     * @param assignment immutable state to render
     * @param intent     callback that owns later user edits
     * @throws NullPointerException if an argument is {@code null}
     */
    private void projectAssignment(Assignment assignment, Consumer<Assignment> intent) {
        this.assignment = Objects.requireNonNull(assignment, "assignment");
        assignmentIntent = Objects.requireNonNull(intent, "intent");
        projectingAssignment = true;
        try {
            txtAssignmentEng.setValue(assignment.requiredEng());
            txtAssignmentTac.setValue(assignment.requiredTac());
            txtAssignmentSci.setValue(assignment.requiredSci());
            txtEventEng.setValue(assignment.eventEng());
            txtEventTac.setValue(assignment.eventTac());
            txtEventSci.setValue(assignment.eventSci());
            txtEventCritRating.setValue(assignment.eventCritRate());
            sliTargetCritChance.setValue(assignment.targetCritChance());
        } finally {
            // Projection events are intentionally suppressed only for this synchronous walk.
            projectingAssignment = false;
        }
        if (solution == null) {
            // Clearing Solutions precedes the owner's new Assignment projection, so refresh
            // the unslotted totals from that new Assignment before the edit returns.
            setAssignmentSolution(null);
        }
    }

    /**
     * Presents one calculated Assignment solution from its exact immutable
     * Roster-card identities. Off-thread or unbound calls fail before changing
     * any editor state.
     *
     * @param solution calculated solution, or null to clear the assigned-card
     *                 presentation
     * @throws IllegalStateException if no Assignment is bound or the call is off the Swing event thread
     */
    public void setAssignmentSolution(AssignmentSolution solution) {
        Swing.requireEventDispatchThread("project an Assignment Solution");
        if (assignment == null) {
            throw new IllegalStateException("Cannot project a Solution without an Assignment");
        }
        if (solution == null) {
            int aEng = assignment.eng();
            int aTac = assignment.tac();
            int aSci = assignment.sci();
            int aCrit = assignment.critRate();
            int eventCrit = assignment.eventCritRate();
            String cEng = 0 >= aEng ? ColorPositive : ColorNegative;
            String cTac = 0 >= aTac ? ColorPositive : ColorNegative;
            String cSci = 0 >= aSci ? ColorPositive : ColorNegative;
            String cCrit = 0 >= aCrit ? ColorPositive : ColorNegative;
            lblSlottedEng.setText(String.format(HtmlSlot, LabelENG, cEng, 0, aEng));
            lblSlottedTac.setText(String.format(HtmlSlot, LabelTAC, cTac, 0, aTac));
            lblSlottedSci.setText(String.format(HtmlSlot, LabelSCI, cSci, 0, aSci));
            lblSlottedCritRating.setText(String.format(HtmlSlot, labelCRIT, cCrit, eventCrit, aCrit));
            lblScore.setText("0");
            clearSolutionPresentation();
        } else {
            this.solution = solution;
            int aEng = assignment.eng();
            int aTac = assignment.tac();
            int aSci = assignment.sci();
            int aCrit = assignment.critRate();
            int sEng = solution.getEng();
            int sTac = solution.getTac();
            int sSci = solution.getSci();
            int sCrit = solution.getCritRate();
            String cEng = sEng >= aEng ? ColorPositive : ColorNegative;
            String cTac = sTac >= aTac ? ColorPositive : ColorNegative;
            String cSci = sSci >= aSci ? ColorPositive : ColorNegative;
            String cCrit = sCrit >= aCrit ? ColorPositive : ColorNegative;
            lblSlottedEng.setText(String.format(HtmlSlot, LabelENG, cEng, sEng, aEng));
            lblSlottedTac.setText(String.format(HtmlSlot, LabelTAC, cTac, sTac, aTac));
            lblSlottedSci.setText(String.format(HtmlSlot, LabelSCI, cSci, sSci, aSci));
            lblSlottedCritRating.setText(String.format(HtmlSlot, labelCRIT, cCrit, sCrit, aCrit));
            lblScore.setText("" + solution.getScore());
            RosterCard[] bestCards = solution.getRosterCards();
            pnlShip1.setRosterCard(bestCards[0]);
            pnlShip2.setRosterCard(bestCards[1]);
            pnlShip3.setRosterCard(bestCards[2]);
        }
    }

    /**
     * Releases the retained Solution and empties every assigned Ship card.
     */
    private void clearSolutionPresentation() {
        solution = null;
        clearShipCards();
    }

    /**
     * Empties all assigned Ship-card renderers without exposing slot coordination.
     */
    private void clearShipCards() {
        pnlShip1.setShip(null);
        pnlShip2.setShip(null);
        pnlShip3.setShip(null);
    }

    /**
     * Private combo-box option wrapping either the unselected placeholder or an
     * immutable {@link AssignmentTemplate}.
     */
    private record AssignmentOption(String label, AssignmentTemplate template) {

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Private combo-box option wrapping either the unselected placeholder or an
     * immutable {@link Event}.
     */
    private record EventOption(String label, Event event) {

        @Override
        public String toString() {
            return label;
        }
    }

}
