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

import com.kor.admiralty.AppSession;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.ui.artwork.ShipArtwork;
import com.kor.admiralty.ui.resources.Images;
import com.kor.admiralty.ui.resources.Strings;
import com.kor.admiralty.ui.resources.Swing;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.Serial;
import java.util.Objects;
import java.util.function.Supplier;

import static com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.*;
import static com.kor.admiralty.ui.resources.Strings.Empty;

public class AdmiraltyConsole extends JFrame {

    @Serial
    private static final long serialVersionUID = 5802106751292695623L;
    private final Action actionAddAdmiral = new AddAdmiralAction();
    private final Action actionDeleteAdmiral = new DeleteAdmiralAction();
    private final ButtonGroup buttonGroup = new ButtonGroup();
    private final Action actionLeft = new LeftAction();
    private final Action actionCenter = new CenterAction();
    private final Action actionRight = new RightAction();
    private final Action actionStayOnTop = new StayOnTopAction();
    private final Action actionInfo = new InfoAction();
    private final Action actionUsage = new ShipStatsAction();
    private final JTabbedPane tabAdmirals;
    private final JButton btnDeleteAdmiral;
    private final JToggleButton tglbtnLeft;
    private final JToggleButton tglbtnCenter;
    private final JToggleButton tglbtnRight;
    private final JToggleButton tglbtnStayOnTop;
    private final JLabel lblWindow;
    private final JButton btnInfo;
    private final JButton btnUsage;
    private final JPanel contentPane;
    private final AdmiralWorkspaceHost workspaceHost;
    private final StatsWindowController statsWindow;

    /**
     * Creates the primary Admiralty Console frame from an opened
     * {@link AppSession} on the Swing event-dispatch thread.
     *
     * @param session opened application session owning GameData, Admirals,
     *                persistence, and Ship Artwork
     * @throws IllegalStateException if constructed outside the Swing event-dispatch
     *                               thread or if {@code session} is already closed
     * @throws NullPointerException  if {@code session} is null
     */
    public AdmiraltyConsole(AppSession session) {
        Swing.requireEventDispatchThread("construct AdmiraltyConsole");
        Objects.requireNonNull(session, "session");
        Admirals admirals = session.admirals();
        ShipArtwork shipArtwork = session.shipArtwork();
        super();
        this.statsWindow = new StatsWindowController(() -> adaptStatsFrame(new ShipUsageFrame(admirals, shipArtwork)));

        setTitle(Title);
        setIconImage(Images.IMG_ASO);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                statsWindow.dispose();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                statsWindow.dispose();
            }
        });
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(640, 480);

        contentPane = new JPanel();
        contentPane.setBorder(new EmptyBorder(5, 5, 5, 5));
        contentPane.setLayout(new BorderLayout(0, 0));
        setContentPane(contentPane);

        JToolBar toolBar = new JToolBar();
        toolBar.setFloatable(false);
        contentPane.add(toolBar, BorderLayout.NORTH);

        btnInfo = new JButton(actionInfo);
        toolBar.add(btnInfo);

        JButton btnAddAdmiral = new JButton(actionAddAdmiral);
        toolBar.add(btnAddAdmiral);

        btnDeleteAdmiral = new JButton(actionDeleteAdmiral);
        toolBar.add(btnDeleteAdmiral);

        btnUsage = new JButton(actionUsage);
        toolBar.add(btnUsage);

        toolBar.add(Box.createHorizontalGlue());

        lblWindow = new JLabel(LabelWindowPosition);
        toolBar.add(lblWindow);

        tglbtnLeft = new JToggleButton(actionLeft);
        buttonGroup.add(tglbtnLeft);
        toolBar.add(tglbtnLeft);

        tglbtnCenter = new JToggleButton(actionCenter);
        buttonGroup.add(tglbtnCenter);
        toolBar.add(tglbtnCenter);

        tglbtnRight = new JToggleButton(actionRight);
        buttonGroup.add(tglbtnRight);
        toolBar.add(tglbtnRight);

        tglbtnStayOnTop = new JToggleButton(actionStayOnTop);
        toolBar.add(tglbtnStayOnTop);

        tabAdmirals = new JTabbedPane(JTabbedPane.LEFT);
        contentPane.add(tabAdmirals, BorderLayout.CENTER);

        actionCenter.actionPerformed(null);
        workspaceHost = createWorkspaceHost(tabAdmirals, session);
    }

    /**
     * Launches the primary Admiralty Console window through the shared mutating
     * desktop session coordinator so Admirals changes persist and session-owned
     * resources close when the window closes.
     *
     * @param args ignored command-line arguments
     */
    static void main(String[] args) {
        DesktopLaunch.launchMutating(AdmiraltyConsole::new);
    }

    /**
     * Creates the production Admiral-tab host from the opened application
     * session without widening {@link AdmiralWorkspaceHost}'s domain constructors.
     *
     * @param tabs    outer Admiral tab container owned by this frame
     * @param session opened application session supplying domain dependencies
     * @return host constructing the behaviorally complete Admiral workspaces
     * @throws NullPointerException  if {@code tabs} or {@code session} is null
     * @throws IllegalStateException if {@code session} is closed or called off the Swing event thread
     */
    static AdmiralWorkspaceHost createWorkspaceHost(JTabbedPane tabs, AppSession session) {
        Swing.requireEventDispatchThread("construct Admiral workspace tabs");
        Objects.requireNonNull(tabs, "tabs");
        Objects.requireNonNull(session, "session");
        return new AdmiralWorkspaceHost(
                tabs,
                session.admirals(),
                session.gameData(),
                session.admiralsStore(),
                session.dataDirectory(),
                session.shipArtwork());
    }

    /**
     * Disposes any lazily created Ship Usage child window before releasing this
     * frame's native window resources.
     */
    @Override
    public void dispose() {
        try {
            statsWindow.dispose();
        } finally {
            super.dispose();
        }
    }

    /**
     * Adapts a production {@link ShipUsageFrame} to the console's child-window
     * lifecycle boundary without coupling {@link ShipUsageFrame} to this class.
     */
    private static StatsWindow adaptStatsFrame(ShipUsageFrame frame) {
        return new StatsWindow() {
            @Override
            public void toggleVisibility() {
                frame.toggleVisibility();
            }

            @Override
            public void dispose() {
                frame.dispose();
            }
        };
    }

    /**
     * Minimal child-window operations required by the console's Ship Stats
     * toggle and teardown lifecycle.
     */
    interface StatsWindow {

        /** Toggles the child window's visibility directly on the EDT. */
        void toggleVisibility();

        /** Disposes the child window and releases its native resources. */
        void dispose();
    }

    /**
     * Lazily creates at most one child Ship Usage window on first click,
     * toggles it directly on the EDT, and disposes it at most once on console
     * close or programmatic disposal.
     */
    static final class StatsWindowController {

        private final Supplier<StatsWindow> factory;
        private final Object lock = new Object();
        private StatsWindow child;
        private boolean disposed;

        StatsWindowController(Supplier<StatsWindow> factory) {
            this.factory = Objects.requireNonNull(factory, "factory");
        }

        /**
         * Lazily creates the child window on first invocation and toggles its
         * visibility directly on the Swing event-dispatch thread. Calling after
         * {@link #dispose()} is a no-op so no unowned child frame can be created.
         *
         * @throws IllegalStateException if invoked outside the Swing event-dispatch thread
         */
        void toggle() {
            Swing.requireEventDispatchThread("toggle Ship Usage window");
            StatsWindow target;
            synchronized (lock) {
                if (disposed) {
                    return;
                }
                target = child;
            }
            if (target == null) {
                StatsWindow created = Objects.requireNonNull(factory.get(), "statsWindow");
                boolean disposeCreated = false;
                synchronized (lock) {
                    if (disposed) {
                        disposeCreated = true;
                    } else if (child == null) {
                        child = created;
                        target = created;
                    } else {
                        disposeCreated = true;
                        target = child;
                    }
                }
                if (disposeCreated) {
                    created.dispose();
                    if (target == null) {
                        return;
                    }
                }
            }
            target.toggleVisibility();
        }

        /**
         * Permanently marks this controller disposed and disposes the child
         * window if it was created, leaving repeated calls and unopened
         * controllers as no-ops.
         */
        void dispose() {
            StatsWindow current;
            synchronized (lock) {
                disposed = true;
                current = child;
                child = null;
            }
            if (current != null) {
                current.dispose();
            }
        }
    }

    private class AddAdmiralAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = 7270481036042791758L;

        public AddAdmiralAction() {
            super(LabelAdmiral, Images.ICON_ADD);
            putValue(SHORT_DESCRIPTION, LabelCreateAdmiral);
        }

        public void actionPerformed(ActionEvent e) {
            workspaceHost.addAdmiral();
        }
    }

    private class DeleteAdmiralAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = -5415290655392916478L;

        public DeleteAdmiralAction() {
            super(LabelAdmiral, Images.ICON_REMOVE);
            putValue(SHORT_DESCRIPTION, LabelDeleteAdmiral);
        }

        public void actionPerformed(ActionEvent e) {
            workspaceHost.deleteSelectedAdmiral();
        }
    }

    private class LeftAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = -3473188421024690575L;

        public LeftAction() {
            super(Empty, Images.ICON_LHS);
            putValue(SHORT_DESCRIPTION, DescLHS);
            putValue(MNEMONIC_KEY, KeyEvent.VK_L);
        }

        public void actionPerformed(ActionEvent e) {
            setExtendedState(JFrame.MAXIMIZED_BOTH);
            Dimension screen = getSize();
            setExtendedState(JFrame.NORMAL);
            int w = (int) (screen.getWidth() * 0.5);
            int h = (int) (screen.getHeight());
            setSize(w, h);
            setLocation(0, 0);
        }
    }

    private class CenterAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = 9150512791467638511L;

        public CenterAction() {
            super(Empty, Images.ICON_CTR);
            putValue(SHORT_DESCRIPTION, DescCTR);
            putValue(MNEMONIC_KEY, KeyEvent.VK_C);
        }

        public void actionPerformed(ActionEvent e) {
            setExtendedState(JFrame.NORMAL);
            Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
            int w = (int) (screen.getWidth() * 0.8);
            int h = (int) (screen.getHeight() * 0.8);
            int x = (int) ((screen.getWidth() - w) / 2);
            int y = (int) ((screen.getHeight() - h) / 2);
            setSize(w, h);
            setLocation(x, y);
        }
    }

    private class RightAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = 5495029836130381804L;

        public RightAction() {
            super(Empty, Images.ICON_RHS);
            putValue(SHORT_DESCRIPTION, DescRHS);
            putValue(MNEMONIC_KEY, KeyEvent.VK_R);
        }

        public void actionPerformed(ActionEvent e) {
            setExtendedState(JFrame.MAXIMIZED_BOTH);
            Dimension screen = getSize();
            setExtendedState(JFrame.NORMAL);
            int w = (int) (screen.getWidth() * 0.5);
            int h = (int) (screen.getHeight());
            setSize(w, h);
            setLocation(w, 0);
        }
    }

    private class StayOnTopAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = -4586643308522585265L;

        public StayOnTopAction() {
            super(Empty, Images.ICON_PIN);
            putValue(SHORT_DESCRIPTION, DescStayOnTop);
            putValue(MNEMONIC_KEY, KeyEvent.VK_S);
        }

        public void actionPerformed(ActionEvent e) {
            AdmiraltyConsole.this.setAlwaysOnTop(tglbtnStayOnTop.isSelected());
        }
    }

    private class InfoAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = 8645438505116441090L;

        public InfoAction() {
            super(LabelAbout, Images.ICON_INFO);
            putValue(SHORT_DESCRIPTION, DescInfo);
        }

        public void actionPerformed(ActionEvent e) {
            String version = Strings.Version();
            String message = String.format(MsgVersionInfo, version);
            JOptionPane.showMessageDialog(AdmiraltyConsole.this, message, DescInfo, JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private class ShipStatsAction extends AbstractAction {
        @Serial
        private static final long serialVersionUID = 2346493909669345790L;

        public ShipStatsAction() {
            super(LabelShipStats, Images.ICON_CHART);
            putValue(SHORT_DESCRIPTION, DescShipStats);
        }

        public void actionPerformed(ActionEvent e) {
            statsWindow.toggle();
        }
    }
}
