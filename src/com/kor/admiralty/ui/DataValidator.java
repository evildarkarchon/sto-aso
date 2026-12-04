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

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;

public class DataValidator extends JFrame {

    @Serial
    private static final long serialVersionUID = -8614776853165864718L;
    private static final String FOLDERNAME = "D:\\github\\sto-aso\\icons";
    private final GameData gameData;
    private final JPanel contentPane;
    private final JTabbedPane tabbedPane;
    private List<LoggingAction> actions;

    /**
     * Creates the standalone GameData validation window using the supplied
     * canonical reference data.
     *
     * @param gameData canonical GameData to validate
     * @throws NullPointerException if {@code gameData} is null
     */
    public DataValidator(GameData gameData) {
        this.gameData = Objects.requireNonNull(gameData, "gameData");
        super();
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setBounds(100, 100, 450, 300);
        contentPane = new JPanel();
        contentPane.setBorder(new EmptyBorder(5, 5, 5, 5));
        setContentPane(contentPane);
        contentPane.setLayout(new BorderLayout(0, 0));

        tabbedPane = new JTabbedPane(JTabbedPane.TOP);
        contentPane.add(tabbedPane, BorderLayout.CENTER);

        init();
    }

    /**
     * Launches the standalone GameData validation window through the shared
     * read-only desktop session coordinator.
     *
     * @param args ignored command-line arguments
     */
    static void main(String[] args) {
        DesktopLaunch.launchReadOnly(session -> new DataValidator(session.gameData()));
    }

    /**
     * Builds validation result tabs without constructing a native frame.
     *
     * @param gameData   canonical GameData to validate
     * @param iconFolder folder checked for Ship icon PNG files
     * @return populated validation tabs
     * @throws NullPointerException if either argument is null
     */
    static JTabbedPane validationTabs(GameData gameData, File iconFolder) {
        Objects.requireNonNull(gameData, "gameData");
        Objects.requireNonNull(iconFolder, "iconFolder");
        JTabbedPane tabs = new JTabbedPane(JTabbedPane.TOP);
        populateValidationTabs(tabs, gameData, iconFolder);
        return tabs;
    }

    public void init() {
        actions = populateValidationTabs(tabbedPane, gameData, new File(FOLDERNAME));
    }

    /**
     * Runs the GameData validation actions and adds one scrollable tab per
     * validation report to {@code targetTabs}.
     *
     * @param targetTabs tabbed pane receiving validation results
     * @param gameData   canonical GameData to validate
     * @param iconFolder folder checked for Ship icon PNG files
     * @return executed validation actions in tab order
     */
    private static List<LoggingAction> populateValidationTabs(
            JTabbedPane targetTabs,
            GameData gameData,
            File iconFolder) {
        List<LoggingAction> validationActions = new ArrayList<LoggingAction>();
        validationActions.add(new VerifyShipIconsAction(gameData, iconFolder));
        validationActions.add(new VerifyTraitsAction(gameData));

        for (LoggingAction action : validationActions) {
            action.actionPerformed(null);
            String name = (String) action.getValue(Action.NAME);
            JScrollPane scrollPane = new JScrollPane();
            JLabel label = new JLabel(action.toString());
            label.setVerticalAlignment(SwingConstants.TOP);
            scrollPane.setViewportView(label);
            targetTabs.addTab(name, null, scrollPane, null);
        }
        return validationActions;
    }

    private abstract static class LoggingAction extends AbstractAction implements Runnable {
        @Serial
        private static final long serialVersionUID = 6930278396074971674L;
        protected StringBuilder sb;

        public LoggingAction(String name) {
            super(name);
        }

        public final void actionPerformed(ActionEvent e) {
            sb = new StringBuilder();
            sb.append("<html>");
            try {
                run();
            } catch (Throwable cause) {
                log(cause);
            }
            sb.append("</html>");
        }

        protected void log(String message) {
            sb.append(String.format("<p>%s</p>", message));
        }

        protected void log(Throwable t) {
            log("Error: " + t.getMessage());
        }

        public String toString() {
            return sb.toString();
        }
    }

    private static class VerifyShipIconsAction extends LoggingAction {
        @Serial
        private static final long serialVersionUID = 8333590579621353835L;
        private final GameData gameData;
        private final File folder;

        public VerifyShipIconsAction(GameData gameData, File folder) {
            super("Missing Ship Icons");
            this.gameData = gameData;
            this.folder = folder;
        }

        public void run() {
            SortedSet<String> filenames = new TreeSet<String>();
            int counter = 0;
            for (Ship ship : gameData.ships()) {
                String name = ship.getName();
                String iconName = ship.getIconName();
                filenames.add(iconName);
                File iconFile = new File(folder, iconName);
                boolean hasIcon = iconFile.exists();

                if (!hasIcon) {
                    counter++;
                    log(String.format("%3d: %s\t%s", counter, name, iconName));
                }
            }
            if (counter == 0) {
                log("All ships have icons.");
            }

            counter = 0;
            for (File file : folder.listFiles()) {
                String filename = file.getName();
                if (!filename.endsWith(".png"))
                    continue;

                if (!filenames.contains(filename)) {
                    counter++;
                    log(file.getName());
                }
            }
            if (counter == 0) {
                log("All images are accounted for.");
            }
        }
    }

    private static class VerifyTraitsAction extends LoggingAction {
        @Serial
        private static final long serialVersionUID = 4847994585223344441L;
        private final GameData gameData;

        public VerifyTraitsAction(GameData gameData) {
            super("Missing Traits");
            this.gameData = gameData;
        }

        public void run() {
            int counter = 0;
            for (Ship ship : gameData.ships()) {
                boolean isTier6 = ship.getTier().equals(Tier.Tier6);
                boolean isEpic = ship.getRarity().equals(Rarity.Epic);
                boolean isFleet = ship.getName().toLowerCase().startsWith("fleet");
                boolean hasTrait = ship.hasTrait();
                if (!isTier6)
                    continue;
                if (isEpic)
                    continue;
                if (isFleet)
                    continue;
                if (!hasTrait) {
                    counter++;
                    log(String.format("Ship with no trait: %s", ship.getDisplayName()));
                }
            }
            if (counter == 0) {
                log("All T6 ships have traits.");
            }
        }
    }

}
