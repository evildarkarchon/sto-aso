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

import javax.swing.*;
import javax.swing.border.EtchedBorder;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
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
    private final JLabel lblScore;
    private final JComboBox<AssignmentOption> cbxAssignment;
    private final JComboBox<EventOption> cbxEvent;
    private final JSlider sliTargetCritChance;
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
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        NumberFormat intFormat = NumberFormat.getIntegerInstance();
        solution = null;

        setBorder(new EtchedBorder(EtchedBorder.LOWERED, null, null));

        GridBagLayout gridBagLayout = new GridBagLayout();
        gridBagLayout.columnWidths = new int[]{0};
        gridBagLayout.rowHeights = new int[]{0, 0, 0, 0};
        gridBagLayout.columnWeights = new double[]{1.0};
        gridBagLayout.rowWeights = new double[]{1.0, 1.0, 0.0, 0.0};
        setLayout(gridBagLayout);

        cbxAssignment = new JComboBox<AssignmentOption>();
        ComboBoxAutoCompletion.enable(cbxAssignment);
        Swing.setFont(cbxAssignment, Font.PLAIN, 16);
        GridBagConstraints gbc_cbxAssignment = new GridBagConstraints();
        gbc_cbxAssignment.gridwidth = 4;
        gbc_cbxAssignment.weighty = 1.0;
        gbc_cbxAssignment.insets = new Insets(5, 5, 5, 0);
        gbc_cbxAssignment.fill = GridBagConstraints.HORIZONTAL;
        gbc_cbxAssignment.gridx = 0;
        gbc_cbxAssignment.gridy = 0;
        add(cbxAssignment, gbc_cbxAssignment);

        JPanel panel = new JPanel();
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
        ComboBoxAutoCompletion.enable(cbxEvent);
        GridBagConstraints gbc_cbxEvent = new GridBagConstraints();
        gbc_cbxEvent.anchor = GridBagConstraints.NORTH;
        gbc_cbxEvent.weighty = 1.0;
        gbc_cbxEvent.weightx = 1.0;
        gbc_cbxEvent.insets = new Insets(0, 5, 0, 5);
        gbc_cbxEvent.fill = GridBagConstraints.HORIZONTAL;
        gbc_cbxEvent.gridx = 0;
        gbc_cbxEvent.gridy = 0;
        panel.add(cbxEvent, gbc_cbxEvent);

        JLabel lblTargetCritChance = new JLabel(LabelCriticalChance);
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

        lblSlottedEng = new JLabel(formatStatSummary(LabelENG, 0, 0));
        Swing.setFont(lblSlottedEng, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedEng = new GridBagConstraints();
        gbc_lblSlottedEng.weighty = 1.0;
        gbc_lblSlottedEng.weightx = 1.0;
        gbc_lblSlottedEng.insets = new Insets(5, 5, 5, 5);
        gbc_lblSlottedEng.gridx = 0;
        gbc_lblSlottedEng.gridy = 2;
        add(lblSlottedEng, gbc_lblSlottedEng);

        lblSlottedTac = new JLabel(formatStatSummary(LabelTAC, 0, 0));
        Swing.setFont(lblSlottedTac, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedTac = new GridBagConstraints();
        gbc_lblSlottedTac.weighty = 1.0;
        gbc_lblSlottedTac.weightx = 1.0;
        gbc_lblSlottedTac.insets = new Insets(5, 0, 5, 5);
        gbc_lblSlottedTac.gridx = 1;
        gbc_lblSlottedTac.gridy = 2;
        add(lblSlottedTac, gbc_lblSlottedTac);

        lblSlottedSci = new JLabel(formatStatSummary(LabelSCI, 0, 0));
        Swing.setFont(lblSlottedSci, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedSci = new GridBagConstraints();
        gbc_lblSlottedSci.weighty = 1.0;
        gbc_lblSlottedSci.weightx = 1.0;
        gbc_lblSlottedSci.insets = new Insets(5, 0, 5, 5);
        gbc_lblSlottedSci.gridx = 2;
        gbc_lblSlottedSci.gridy = 2;
        add(lblSlottedSci, gbc_lblSlottedSci);

        lblSlottedCritRating = new JLabel(formatStatSummary(labelCRIT, 0, 0));
        Swing.setFont(lblSlottedCritRating, Font.BOLD, 12);
        GridBagConstraints gbc_lblSlottedCritRating = new GridBagConstraints();
        gbc_lblSlottedCritRating.weighty = 1.0;
        gbc_lblSlottedCritRating.weightx = 1.0;
        gbc_lblSlottedCritRating.insets = new Insets(5, 0, 5, 0);
        gbc_lblSlottedCritRating.gridx = 3;
        gbc_lblSlottedCritRating.gridy = 2;
        add(lblSlottedCritRating, gbc_lblSlottedCritRating);

        JTabbedPane tabbedPane = new JTabbedPane(JTabbedPane.LEFT);
        GridBagConstraints gbc_tabbedPane = new GridBagConstraints();
        gbc_tabbedPane.gridwidth = 4;
        gbc_tabbedPane.weighty = 20.0;
        gbc_tabbedPane.insets = new Insets(5, 5, 0, 0);
        gbc_tabbedPane.fill = GridBagConstraints.BOTH;
        gbc_tabbedPane.gridx = 0;
        gbc_tabbedPane.gridy = 3;
        add(tabbedPane, gbc_tabbedPane);

        JPanel pnlShips = new JPanel();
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

        txtAssignmentEng = createNumericField(pnlStats, intFormat, 1, 3, Assignment::withRequiredEng);
        txtAssignmentTac = createNumericField(pnlStats, intFormat, 1, 4, Assignment::withRequiredTac);
        txtAssignmentSci = createNumericField(pnlStats, intFormat, 1, 5, Assignment::withRequiredSci);
        txtEventEng = createNumericField(pnlStats, intFormat, 2, 3, Assignment::withEventEng);
        txtEventTac = createNumericField(pnlStats, intFormat, 2, 4, Assignment::withEventTac);
        txtEventSci = createNumericField(pnlStats, intFormat, 2, 5, Assignment::withEventSci);
        txtEventCritRating = createNumericField(pnlStats, intFormat, 2, 6, Assignment::withEventCritRate);

        JPanel scorePanel = new JPanel();
        scorePanel.setBorder(null);
        GridBagConstraints scorePanelConstraints = new GridBagConstraints();
        scorePanelConstraints.insets = new Insets(0, 0, 5, 0);
        scorePanelConstraints.weighty = 100.0;
        scorePanelConstraints.gridwidth = 4;
        scorePanelConstraints.fill = GridBagConstraints.BOTH;
        scorePanelConstraints.gridx = 0;
        scorePanelConstraints.gridy = 7;
        pnlStats.add(scorePanel, scorePanelConstraints);

        lblScore = new JLabel("Score");
        scorePanel.add(lblScore);

        initRunTime(gameData);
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

    /**
     * Populates the Assignment Template and Event combo boxes from {@code gameData},
     * wires combo-box and critical-chance slider intent listeners, configures debug
     * score visibility, and clears the initial Solution presentation.
     *
     * @param gameData reference data supplying Assignment Templates and Events
     */
    private void initRunTime(GameData gameData) {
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
            reconcileComboBoxes(assignment);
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
     * Reconciles the Assignment Template and Event combo boxes with the projected
     * Assignment while projection suppression is active so stale names are cleared
     * without emitting intent callbacks or inferring entries from raw numbers.
     *
     * @param projected immutable Assignment currently being projected
     */
    private void reconcileComboBoxes(Assignment projected) {
        if (projected.equals(Assignment.empty())) {
            resetComboBoxToPlaceholder(cbxAssignment, NO_ASSIGNMENT_OPTION);
            resetComboBoxToPlaceholder(cbxEvent, NO_EVENT_OPTION);
            return;
        }
        if (!matchesSelectedTemplate(projected)) {
            resetComboBoxToPlaceholder(cbxAssignment, NO_ASSIGNMENT_OPTION);
        }
        if (!matchesSelectedEvent(projected)) {
            resetComboBoxToPlaceholder(cbxEvent, NO_EVENT_OPTION);
        }
    }

    /** Returns whether the selected Assignment Template still matches the projected Assignment. */
    private boolean matchesSelectedTemplate(Assignment projected) {
        Object selected = cbxAssignment.getSelectedItem();
        if (selected == NO_ASSIGNMENT_OPTION) {
            return true;
        }
        return selected instanceof AssignmentOption option && option.matches(projected);
    }

    /** Returns whether the selected Event still matches the projected Assignment. */
    private boolean matchesSelectedEvent(Assignment projected) {
        Object selected = cbxEvent.getSelectedItem();
        if (selected == NO_EVENT_OPTION) {
            return true;
        }
        return selected instanceof EventOption option && option.matches(projected);
    }

    /** Resets a combo box to its placeholder only when it is not already selected. */
    private static <T> void resetComboBoxToPlaceholder(JComboBox<T> comboBox, T placeholder) {
        if (comboBox.getSelectedItem() != placeholder) {
            comboBox.setSelectedItem(placeholder);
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
            updateStatSummary(0, 0, 0, assignment.eventCritRate());
            lblScore.setText("0");
            clearSolutionPresentation();
        } else {
            this.solution = solution;
            updateStatSummary(
                    solution.getEng(),
                    solution.getTac(),
                    solution.getSci(),
                    solution.getCritRate());
            lblScore.setText("" + solution.getScore());
            RosterCard[] bestCards = solution.getRosterCards();
            pnlShip1.setRosterCard(bestCards[0]);
            pnlShip2.setRosterCard(bestCards[1]);
            pnlShip3.setRosterCard(bestCards[2]);
        }
    }

    /**
     * Updates all four stat summary labels uniformly by comparing each slotted
     * total against the current Assignment's required total.
     */
    private void updateStatSummary(int slottedEng, int slottedTac, int slottedSci, int slottedCrit) {
        lblSlottedEng.setText(formatStatSummary(LabelENG, slottedEng, assignment.eng()));
        lblSlottedTac.setText(formatStatSummary(LabelTAC, slottedTac, assignment.tac()));
        lblSlottedSci.setText(formatStatSummary(LabelSCI, slottedSci, assignment.sci()));
        lblSlottedCritRating.setText(formatStatSummary(labelCRIT, slottedCrit, assignment.critRate()));
    }

    /**
     * Formats one HTML stat summary label, coloring the slotted total green when
     * it meets or exceeds {@code required} and black otherwise.
     */
    private static String formatStatSummary(String label, int slotted, int required) {
        String color = slotted >= required ? ColorPositive : ColorNegative;
        return String.format(HtmlSlot, label, color, slotted, required);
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
        pnlShip1.setRosterCard(null);
        pnlShip2.setRosterCard(null);
        pnlShip3.setRosterCard(null);
    }

    /**
     * Creates one numeric formatted field initialized to numeric {@code 0}, adds it to the
     * stats grid at the given coordinates, and listens strictly to {@code "value"} property
     * changes while ignoring {@code null} or non-numeric values.
     *
     * @param container stats grid container
     * @param format    integer formatter
     * @param gridx     GridBag column coordinate
     * @param gridy     GridBag row coordinate
     * @param updater   pure Assignment wither applying the edited integer value
     * @return configured formatted text field
     */
    private JFormattedTextField createNumericField(
            JPanel container,
            NumberFormat format,
            int gridx,
            int gridy,
            AssignmentIntUpdater updater) {
        JFormattedTextField field = new JFormattedTextField(format);
        field.addFocusListener(selectAllOnFocus);
        field.setValue(0);
        field.setColumns(4);
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.weightx = 1.0;
        constraints.insets = new Insets(0, 0, 5, 5);
        constraints.gridx = gridx;
        constraints.gridy = gridy;
        container.add(field, constraints);
        field.addPropertyChangeListener("value", evt -> {
            // Re-check property name because PropertyChangeSupport delivers null-named
            // wildcard PropertyChangeEvents to named listeners as well.
            if (!"value".equals(evt.getPropertyName()) || !acceptsAssignmentIntent()) {
                return;
            }
            if (evt.getNewValue() instanceof Number number) {
                reportAssignmentIntent(updater.apply(assignment, number.intValue()));
            }
        });
        return field;
    }

    /**
     * Applies one edited integer value to an immutable {@link Assignment}.
     */
    @FunctionalInterface
    private interface AssignmentIntUpdater {
        Assignment apply(Assignment current, int value);
    }

    /**
     * Private combo-box option wrapping either the unselected placeholder or an
     * immutable {@link AssignmentTemplate}.
     */
    private record AssignmentOption(String label, AssignmentTemplate template) {

        /**
         * Returns whether this option wraps an Assignment Template whose required
         * stats and duration match {@code projected}.
         */
        private boolean matches(Assignment projected) {
            return template != null
                    && template.eng() == projected.requiredEng()
                    && template.tac() == projected.requiredTac()
                    && template.sci() == projected.requiredSci()
                    && template.duration() == projected.duration();
        }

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

        /**
         * Returns whether this option wraps an Event whose modifiers and critical
         * rating match {@code projected}.
         */
        private boolean matches(Assignment projected) {
            return event != null
                    && event.eng() == projected.eventEng()
                    && event.tac() == projected.eventTac()
                    && event.sci() == projected.eventSci()
                    && event.critRate() == projected.eventCritRate();
        }

        @Override
        public String toString() {
            return label;
        }
    }

}
