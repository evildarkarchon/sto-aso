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

import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.RosterChangeListener;
import com.kor.admiralty.beans.ShipUsageRow;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.ShipUsageSortOrder;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Swing;
import com.kor.admiralty.ui.shipfilter.ShipFilterView;
import com.kor.admiralty.ui.shipfilter.ShipFilterViews;

import javax.swing.*;
import javax.swing.border.LineBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.kor.admiralty.ui.resources.Strings.ShipStatistics.*;

/**
 * Usage window content shared by the native frame and headless consumer tests.
 */
final class ShipUsagePanel extends JPanel {

    @Serial
    private static final long serialVersionUID = -7842523811419803589L;
    private final ShipViewAction actionShipView = new ShipViewAction();
    private final Action actionDefaultSort = new DefaultSortAction();
    private final Action actionMostUsed = new MostUsedAction();
    private final Action actionLeastUsed = new LeastUsedAction();
    private final Action actionClearUsageData = new ClearUsageDataAction();
    private final Admirals admirals;
    private final ClearUsageConfirmation clearUsageConfirmation;
    private final ShipFilterView<ShipUsageRow, ShipUsageSortOrder> pnlShips;
    private final UsageScopeComboBoxModel scopeModel = new UsageScopeComboBoxModel();
    private final JComboBox<UsageScope> cbxAdmirals;
    private final Map<Admiral, TrackedAdmiral> trackedAdmirals = new IdentityHashMap<Admiral, TrackedAdmiral>();
    private final PropertyChangeListener admiralsListener = this::handleAdmiralsChange;
    private final PropertyChangeListener admiralListener = this::handleAdmiralChange;
    private List<ShipUsageRow> lastPresentedRows;
    private boolean suppressingSelectionEvents;
    private boolean clearingUsage;
    private boolean disposed;

    /**
     * Builds usage controls and the initial Most Used projection on the EDT.
     *
     * @param admirals    Admirals whose current Rosters and history are represented
     * @param shipArtwork application-owned artwork for usage rows
     * @throws IllegalStateException if constructed outside the event-dispatch thread
     * @throws NullPointerException  if a dependency is null
     */
    ShipUsagePanel(Admirals admirals, ShipArtwork shipArtwork) {
        SwingClearUsageConfirmation defaultConfirmation = new SwingClearUsageConfirmation();
        this(admirals, shipArtwork, defaultConfirmation);
        defaultConfirmation.owner = this;
    }

    /**
     * Builds usage controls with a caller-supplied confirmation boundary for
     * headless tests.
     *
     * @param admirals               Admirals whose current Rosters and history are represented
     * @param shipArtwork            application-owned artwork for usage rows
     * @param clearUsageConfirmation destructive usage-clearing confirmation boundary
     * @throws IllegalStateException if constructed outside the event-dispatch thread
     * @throws NullPointerException  if a dependency is null
     */
    ShipUsagePanel(Admirals admirals, ShipArtwork shipArtwork, ClearUsageConfirmation clearUsageConfirmation) {
        Swing.requireEventDispatchThread("construct Ship usage content");
        this.admirals = Objects.requireNonNull(admirals, "admirals");
        Objects.requireNonNull(shipArtwork, "shipArtwork");
        this.clearUsageConfirmation = Objects.requireNonNull(clearUsageConfirmation, "clearUsageConfirmation");
        LineBorder border = new LineBorder(getBackground().darker(), 1, true);

        setLayout(new BorderLayout(5, 5));

        JPanel pnlControls = new JPanel();
        add(pnlControls, BorderLayout.NORTH);
        GridBagLayout gbl_pnlControls = new GridBagLayout();
        gbl_pnlControls.columnWidths = new int[]{0, 0};
        gbl_pnlControls.rowHeights = new int[]{0};
        gbl_pnlControls.columnWeights = new double[]{0.0, 0.0};
        gbl_pnlControls.rowWeights = new double[]{0.0};
        pnlControls.setLayout(gbl_pnlControls);

        JPanel pnlAdmirals = new JPanel();
        pnlAdmirals.setBorder(new TitledBorder(border, LabelAdmirals, TitledBorder.LEADING, TitledBorder.TOP, null,
                new Color(0, 0, 0)));
        GridBagConstraints gbc_pnlAdmirals = new GridBagConstraints();
        gbc_pnlAdmirals.weighty = 1.0;
        gbc_pnlAdmirals.weightx = 9.0;
        gbc_pnlAdmirals.fill = GridBagConstraints.BOTH;
        gbc_pnlAdmirals.insets = new Insets(0, 0, 0, 5);
        gbc_pnlAdmirals.gridx = 0;
        gbc_pnlAdmirals.gridy = 0;
        pnlControls.add(pnlAdmirals, gbc_pnlAdmirals);
        GridBagLayout gbl_pnlAdmirals = new GridBagLayout();
        gbl_pnlAdmirals.columnWidths = new int[]{0, 0, 0};
        gbl_pnlAdmirals.rowHeights = new int[]{0};
        gbl_pnlAdmirals.columnWeights = new double[]{0.0, 0.0, Double.MIN_VALUE};
        gbl_pnlAdmirals.rowWeights = new double[]{0.0};
        pnlAdmirals.setLayout(gbl_pnlAdmirals);

        cbxAdmirals = new JComboBox<UsageScope>(scopeModel);
        GridBagConstraints gbc_cbxAdmirals = new GridBagConstraints();
        gbc_cbxAdmirals.insets = new Insets(0, 5, 5, 0);
        gbc_cbxAdmirals.weightx = 1.0;
        gbc_cbxAdmirals.fill = GridBagConstraints.HORIZONTAL;
        gbc_cbxAdmirals.gridx = 0;
        gbc_cbxAdmirals.gridy = 0;
        pnlAdmirals.add(cbxAdmirals, gbc_cbxAdmirals);

        JButton btnClearUsageData = new JButton();
        btnClearUsageData.setAction(actionClearUsageData);
        GridBagConstraints gbc_btnClearUsageData = new GridBagConstraints();
        gbc_btnClearUsageData.insets = new Insets(0, 1, 5, 5);
        gbc_btnClearUsageData.gridx = 1;
        gbc_btnClearUsageData.gridy = 0;
        pnlAdmirals.add(btnClearUsageData, gbc_btnClearUsageData);

        JPanel pnlSortBy = new JPanel();
        pnlSortBy.setBorder(new TitledBorder(border, "Sort by...", TitledBorder.LEADING, TitledBorder.TOP, null,
                new Color(0, 0, 0)));
        GridBagConstraints gbc_pnlSortBy = new GridBagConstraints();
        gbc_pnlSortBy.weighty = 1.0;
        gbc_pnlSortBy.weightx = 1.0;
        gbc_pnlSortBy.fill = GridBagConstraints.BOTH;
        gbc_pnlSortBy.gridx = 1;
        gbc_pnlSortBy.gridy = 0;
        pnlControls.add(pnlSortBy, gbc_pnlSortBy);

        ButtonGroup grpSortBy = new ButtonGroup();
        pnlSortBy.setLayout(new GridLayout(0, 3, 0, 0));
        JToggleButton btnDefault = new JToggleButton(actionDefaultSort);
        pnlSortBy.add(btnDefault);
        grpSortBy.add(btnDefault);

        JToggleButton btnMostUsed = new JToggleButton(actionMostUsed);
        btnMostUsed.setSelected(true);
        pnlSortBy.add(btnMostUsed);
        grpSortBy.add(btnMostUsed);

        JToggleButton btnLeastUsed = new JToggleButton(actionLeastUsed);
        pnlSortBy.add(btnLeastUsed);
        grpSortBy.add(btnLeastUsed);

        // Install the complete usage preset before any history is published.
        List<ShipUsageRow> initialRows = admirals.getShipUsageRows(admirals.getAdmirals());
        lastPresentedRows = initialRows;
        pnlShips = new ShipFilterViews(shipArtwork).shipUsage(initialRows);
        add(pnlShips);

        reconcileScopes(GroupScope.ALL);
        // Population selects the first item; listen only after the initial projection
        // so construction never publishes a redundant intermediate history snapshot.
        cbxAdmirals.addActionListener(actionShipView);
        admirals.addPropertyChangeListener(admiralsListener);
    }

    /**
     * Releases all domain listeners owned by this panel on the EDT. Repeated
     * calls are safe no-ops and subsequent action callbacks or domain
     * notifications perform no mutations or publications.
     *
     * @throws IllegalStateException if called outside the event-dispatch thread
     */
    void dispose() {
        Swing.requireEventDispatchThread("dispose Ship usage content");
        if (disposed) {
            return;
        }
        // Mark first so synchronous callbacks cannot re-enter while listener
        // ownership is being dismantled.
        disposed = true;
        admirals.removePropertyChangeListener(admiralsListener);
        for (Admiral admiral : List.copyOf(trackedAdmirals.keySet())) {
            TrackedAdmiral tracked = trackedAdmirals.get(admiral);
            admiral.removePropertyChangeListener(admiralListener);
            admiral.removeRosterChangeListener(tracked.rosterListener());
        }
        trackedAdmirals.clear();
    }

    /**
     * Synchronizes scope items and per-Admiral subscriptions when Admirals are
     * added or removed, publishing rows once only when the active view is affected.
     */
    private void handleAdmiralsChange(PropertyChangeEvent event) {
        if (disposed || !Admirals.PROP_ADMIRALS.equals(event.getPropertyName())) {
            return;
        }
        Swing.requireEventDispatchThread("synchronize Ship usage Admirals");
        UsageScope previousSelection = selectedScope();
        UsageScope nextSelection = reconcileScopes(previousSelection);
        Admiral affected = event.getNewValue() instanceof Admiral added
                ? added
                : (event.getOldValue() instanceof Admiral removed ? removed : null);
        boolean shouldPublish = nextSelection != previousSelection
                || affected == null
                || previousSelection.includes(affected);
        if (shouldPublish) {
            presentScope(nextSelection);
        }
    }

    /**
     * Synchronizes individual Admiral name, faction, and usage edits without
     * redundant publications.
     */
    private void handleAdmiralChange(PropertyChangeEvent event) {
        if (disposed || !(event.getSource() instanceof Admiral admiral)) {
            return;
        }
        Swing.requireEventDispatchThread("synchronize Ship usage Admiral");
        TrackedAdmiral tracked = trackedAdmirals.get(admiral);
        if (tracked == null) {
            return;
        }
        String property = event.getPropertyName();
        if (Admiral.PROP_NAME.equals(property)) {
            int index = scopeModel.getIndexOf(tracked.scope());
            if (index >= 0) {
                suppressingSelectionEvents = true;
                try {
                    scopeModel.notifyItemChanged(index);
                    cbxAdmirals.revalidate();
                    cbxAdmirals.repaint();
                } finally {
                    suppressingSelectionEvents = false;
                }
            }
        } else if (Admiral.PROP_FACTION.equals(property)
                && selectedScope() instanceof GroupScope group
                && group.isFactionGroup()) {
            presentScope(group);
        } else if (Admiral.PROP_USAGE.equals(property) && !clearingUsage) {
            presentActiveScopeIfChanged(admiral);
        }
    }

    /**
     * Synchronizes live Roster changes for tracked Admirals in the active scope,
     * publishing only when projected usage rows actually change.
     */
    private void handleRosterChange(Admiral admiral) {
        if (disposed) {
            return;
        }
        Swing.requireEventDispatchThread("synchronize Ship usage Roster");
        if (!trackedAdmirals.containsKey(admiral)) {
            return;
        }
        presentActiveScopeIfChanged(admiral);
    }

    /**
     * Returns the currently selected typed scope, defaulting to All Admirals.
     */
    private UsageScope selectedScope() {
        Object selected = cbxAdmirals.getSelectedItem();
        return selected instanceof UsageScope scope ? scope : GroupScope.ALL;
    }

    /**
     * Reconciles per-Admiral property and Roster listeners and combo-box entries
     * against live Admirals while suppressing programmatic selection action
     * callbacks.
     */
    private UsageScope reconcileScopes(UsageScope desiredSelection) {
        List<Admiral> liveAdmirals = admirals.getAdmirals();
        Map<Admiral, Boolean> liveSet = new IdentityHashMap<Admiral, Boolean>(liveAdmirals.size());
        for (Admiral admiral : liveAdmirals) {
            liveSet.put(admiral, Boolean.TRUE);
        }

        List<Admiral> removedAdmirals = new ArrayList<Admiral>();
        for (Admiral tracked : trackedAdmirals.keySet()) {
            if (!liveSet.containsKey(tracked)) {
                removedAdmirals.add(tracked);
            }
        }
        for (Admiral removed : removedAdmirals) {
            TrackedAdmiral removedEntry = trackedAdmirals.remove(removed);
            removed.removePropertyChangeListener(admiralListener);
            removed.removeRosterChangeListener(removedEntry.rosterListener());
        }

        for (Admiral live : liveAdmirals) {
            if (!trackedAdmirals.containsKey(live)) {
                RosterChangeListener rosterListener = change -> handleRosterChange(live);
                trackedAdmirals.put(live, new TrackedAdmiral(new AdmiralScope(live), rosterListener));
                live.addPropertyChangeListener(admiralListener);
                live.addRosterChangeListener(rosterListener);
            }
        }

        UsageScope nextSelection;
        if (desiredSelection instanceof AdmiralScope admiralScope) {
            TrackedAdmiral surviving = trackedAdmirals.get(admiralScope.admiral());
            nextSelection = surviving != null ? surviving.scope() : GroupScope.ALL;
        } else if (desiredSelection != null) {
            nextSelection = desiredSelection;
        } else {
            nextSelection = GroupScope.ALL;
        }

        List<UsageScope> items = new ArrayList<UsageScope>(GroupScope.values().length + liveAdmirals.size());
        Collections.addAll(items, GroupScope.values());
        for (Admiral live : liveAdmirals) {
            items.add(trackedAdmirals.get(live).scope());
        }

        suppressingSelectionEvents = true;
        try {
            scopeModel.replaceAll(items, nextSelection);
        } finally {
            suppressingSelectionEvents = false;
        }
        return nextSelection;
    }

    /**
     * Resolves one typed scope against live Admirals and publishes its immutable
     * Ship Statistics rows once.
     */
    private void presentScope(UsageScope scope) {
        List<ShipUsageRow> rows = admirals.getShipUsageRows(scope.resolve(admirals));
        lastPresentedRows = rows;
        pnlShips.present(rows);
    }

    /**
     * Publishes the active scope when it includes {@code admiral} and its
     * projected Ship Statistics rows differ from the last presented snapshot.
     *
     * @param admiral Admiral whose Roster or usage state changed
     */
    private void presentActiveScopeIfChanged(Admiral admiral) {
        UsageScope activeScope = selectedScope();
        if (!activeScope.includes(admiral)) {
            return;
        }
        List<ShipUsageRow> rows = admirals.getShipUsageRows(activeScope.resolve(admirals));
        if (rows.equals(lastPresentedRows)) {
            return;
        }
        lastPresentedRows = rows;
        pnlShips.present(rows);
    }

    /**
     * Pairs an individual Admiral scope with its per-Admiral Roster listener so
     * reconciliation and disposal always attach and detach both subscriptions
     * together.
     */
    private record TrackedAdmiral(AdmiralScope scope, RosterChangeListener rosterListener) {
    }

    /**
     * Confirms whether Ship usage history for the selected scope may be cleared.
     */
    @FunctionalInterface
    interface ClearUsageConfirmation {

        /**
         * Returns {@code true} only when usage history for {@code scopeLabel}
         * should be cleared.
         *
         * @param scopeLabel player-visible label of the targeted usage scope
         * @return {@code true} to clear usage history
         */
        boolean confirm(String scopeLabel);
    }

    /**
     * Production confirmation dialog anchored to the panel's enclosing window.
     */
    private static final class SwingClearUsageConfirmation implements ClearUsageConfirmation {

        private Component owner;

        @Override
        public boolean confirm(String scopeLabel) {
            int result = JOptionPane.showConfirmDialog(
                    SwingUtilities.getWindowAncestor(owner),
                    String.format(MsgClearUsageData, scopeLabel),
                    TitleClearUsageData,
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE);
            return result == JOptionPane.YES_OPTION;
        }
    }

    /**
     * Typed Ship usage selector scope shared by row projection and usage clearing.
     */
    private sealed interface UsageScope permits GroupScope, AdmiralScope {

        /**
         * Returns the player-facing display label for this scope.
         */
        String label();

        /**
         * Resolves the live Admirals currently covered by this scope.
         */
        List<Admiral> resolve(Admirals admirals);

        /**
         * Reports whether this scope covers the supplied Admiral.
         */
        boolean includes(Admiral admiral);
    }

    /**
     * Fixed aggregate usage scopes in canonical selector order.
     */
    private enum GroupScope implements UsageScope {
        ALL(LabelAllAdmirals, EnumSet.allOf(PlayerFaction.class)),
        FEDERATION(LabelFederationAdmirals, EnumSet.of(
                PlayerFaction.Federation, PlayerFaction.RomulanFed, PlayerFaction.JemHadarFed)),
        KLINGON(LabelKlingonAdmirals, EnumSet.of(
                PlayerFaction.Klingon, PlayerFaction.RomulanKDF, PlayerFaction.JemHadarKDF)),
        ROMULAN(LabelRomulanAdmirals, EnumSet.of(
                PlayerFaction.RomulanFed, PlayerFaction.RomulanKDF)),
        JEM_HADAR(LabelJemHadarAdmirals, EnumSet.of(
                PlayerFaction.JemHadarFed, PlayerFaction.JemHadarKDF));

        private final String label;
        private final EnumSet<PlayerFaction> factions;

        GroupScope(String label, EnumSet<PlayerFaction> factions) {
            this.label = label;
            this.factions = factions;
        }

        private boolean isFactionGroup() {
            return this != ALL;
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public List<Admiral> resolve(Admirals admirals) {
            List<Admiral> liveAdmirals = admirals.getAdmirals();
            if (this == ALL) {
                return liveAdmirals;
            }
            List<Admiral> matching = new ArrayList<Admiral>();
            for (Admiral admiral : liveAdmirals) {
                if (includes(admiral)) {
                    matching.add(admiral);
                }
            }
            return List.copyOf(matching);
        }

        @Override
        public boolean includes(Admiral admiral) {
            return admiral != null && (this == ALL || factions.contains(admiral.getFaction()));
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Individual Admiral usage scope matched strictly by reference identity.
     */
    private static final class AdmiralScope implements UsageScope {

        private final Admiral admiral;

        private AdmiralScope(Admiral admiral) {
            this.admiral = Objects.requireNonNull(admiral, "admiral");
        }

        private Admiral admiral() {
            return admiral;
        }

        @Override
        public String label() {
            return admiral.getName();
        }

        @Override
        public List<Admiral> resolve(Admirals admirals) {
            for (Admiral candidate : admirals.getAdmirals()) {
                if (candidate == admiral) {
                    return List.of(admiral);
                }
            }
            return List.of();
        }

        @Override
        public boolean includes(Admiral candidate) {
            return candidate == admiral;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof AdmiralScope that && this.admiral == that.admiral;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(admiral);
        }

        @Override
        public String toString() {
            String name = admiral.getName();
            return name != null ? name : "";
        }
    }

    /**
     * Combo-box model exposing targeted single-item refresh notifications for
     * in-place Admiral renames.
     */
    private static final class UsageScopeComboBoxModel extends DefaultComboBoxModel<UsageScope> {

        @Serial
        private static final long serialVersionUID = 1L;

        private void replaceAll(List<UsageScope> items, UsageScope selectedScope) {
            if (matchesElements(items)) {
                if (getSelectedItem() != selectedScope) {
                    setSelectedItem(selectedScope);
                }
                return;
            }
            removeAllElements();
            for (UsageScope item : items) {
                addElement(item);
            }
            setSelectedItem(selectedScope);
        }

        private boolean matchesElements(List<UsageScope> items) {
            if (getSize() != items.size()) {
                return false;
            }
            for (int index = 0; index < items.size(); index++) {
                if (getElementAt(index) != items.get(index)) {
                    return false;
                }
            }
            return true;
        }

        private void notifyItemChanged(int index) {
            fireContentsChanged(this, index, index);
        }
    }

    private final class DefaultSortAction extends AbstractAction {

        @Serial
        private static final long serialVersionUID = 2591067670029290567L;

        /**
         * Creates the established Default control action.
         */
        public DefaultSortAction() {
            super(LabelDefaultSort);
            putValue(SHORT_DESCRIPTION, DescDefaultSort);
        }

        /**
         * Applies the player's control choice on the event-dispatch thread.
         */
        @Override
        public void actionPerformed(ActionEvent e) {
            if (disposed) {
                return;
            }
            pnlShips.orderBy(ShipUsageSortOrder.Default);
        }
    }

    private final class MostUsedAction extends AbstractAction {

        @Serial
        private static final long serialVersionUID = -8939959467353282880L;

        /**
         * Creates the established Most Used control action.
         */
        public MostUsedAction() {
            super(LabelMostUsed);
            putValue(SHORT_DESCRIPTION, DescMostUsed);
        }

        /**
         * Applies the player's control choice on the event-dispatch thread.
         */
        @Override
        public void actionPerformed(ActionEvent e) {
            if (disposed) {
                return;
            }
            pnlShips.orderBy(ShipUsageSortOrder.MostUsed);
        }
    }

    private final class LeastUsedAction extends AbstractAction {

        @Serial
        private static final long serialVersionUID = -4791903586696391645L;

        /**
         * Creates the established Least Used control action.
         */
        public LeastUsedAction() {
            super(LabelLeastUsed);
            putValue(SHORT_DESCRIPTION, DescLeastUsed);
        }

        /**
         * Applies the player's control choice on the event-dispatch thread.
         */
        @Override
        public void actionPerformed(ActionEvent e) {
            if (disposed) {
                return;
            }
            pnlShips.orderBy(ShipUsageSortOrder.LeastUsed);
        }
    }

    private final class ClearUsageDataAction extends AbstractAction {

        @Serial
        private static final long serialVersionUID = -2506691204971648770L;

        /**
         * Creates the established Clear usage data control action.
         */
        public ClearUsageDataAction() {
            super(LabelClearUsageData);
            putValue(SHORT_DESCRIPTION, DescClearUsageData);
        }

        /**
         * Confirms and clears usage history for the exact captured scope on the
         * event-dispatch thread.
         */
        @Override
        public void actionPerformed(ActionEvent e) {
            if (disposed) {
                return;
            }
            UsageScope targetedScope = selectedScope();
            if (!clearUsageConfirmation.confirm(targetedScope.label()) || disposed) {
                return;
            }
            // Suppress this panel's PROP_USAGE handler across the loop so
            // multi-Admiral clears coalesce into one local presentScope while
            // other open panels still receive live PROP_USAGE notifications.
            clearingUsage = true;
            try {
                for (Admiral admiral : targetedScope.resolve(admirals)) {
                    admiral.clearUsage();
                }
            } finally {
                clearingUsage = false;
            }
            // A synchronous PROP_USAGE listener may dispose this panel during the loop.
            if (disposed) {
                return;
            }
            UsageScope activeScope = reconcileScopes(selectedScope());
            presentScope(activeScope);
        }
    }

    private final class ShipViewAction implements ActionListener {

        /**
         * Applies the player's control choice on the event-dispatch thread.
         */
        @Override
        public void actionPerformed(ActionEvent e) {
            if (disposed || suppressingSelectionEvents) {
                return;
            }
            presentScope(selectedScope());
        }

    }

}
