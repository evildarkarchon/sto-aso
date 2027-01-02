/*******************************************************************************
 * Copyright (C) 2015, 2019, 2026 Dave Kor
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
package com.kor.admiralty.ui.resources;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Canonical plain-text UI copy and labels organized by JavaFX presentation area
 * using {@code GLOSSARY.md} domain terminology.
 */
public final class Strings {

    public static final String Empty = "";
    private static final String VERSION_RESOURCE = "version.properties";
    private static final String FALLBACK_VERSION = "unknown";
    private static final String VERSION = loadVersion();

    private Strings() {
    }

    /**
     * Returns the application version reported by JAR {@code Implementation-Version}
     * metadata, falling back to the generated classpath {@code version.properties}
     * resource so exploded IDE and {@code ./gradlew run} launches never receive {@code null}.
     *
     * @return non-null application version string
     */
    public static String Version() {
        return VERSION;
    }

    private static String loadVersion() {
        Package pkg = Strings.class.getPackage();
        String implementationVersion = pkg == null ? null : pkg.getImplementationVersion();
        return resolveVersion(implementationVersion, Strings.class.getResourceAsStream(VERSION_RESOURCE));
    }

    static String resolveVersion(String implementationVersion, InputStream propertiesStream) {
        if (implementationVersion != null && !implementationVersion.isBlank()) {
            closeQuietly(propertiesStream);
            return implementationVersion.trim();
        }
        if (propertiesStream != null) {
            try (InputStream stream = propertiesStream;
                    Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                Properties properties = new Properties();
                properties.load(reader);
                String resourceVersion = properties.getProperty("version");
                if (resourceVersion != null && !resourceVersion.isBlank()) {
                    return resourceVersion.trim();
                }
            } catch (IOException | IllegalArgumentException ignored) {
                // Fall back to a non-null sentinel if the resource cannot be read.
            }
        }
        return FALLBACK_VERSION;
    }

    private static void closeQuietly(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
                // Best-effort close when JAR metadata already supplied the version.
            }
        }
    }

    public static final class AdmiraltyConsole {

        public static final String Title = "STO Admiralty System Optimizer";
        public static final String LabelAdmiral = "Admiral";
        public static final String LabelAdmirals = "ADMIRALS";
        public static final String LabelReferenceAndAnalytics = "REFERENCE & ANALYTICS";
        public static final String LabelNewAdmiral = "New Admiral";
        public static final String LabelUnnamedAdmiral = "(Unnamed Admiral)";
        public static final String LabelCreateAdmiral = "Create a new admiral";
        public static final String LabelDeleteAdmiral = "Delete the current admiral";
        public static final String TitleConfirmDelete = "Delete Admiral Confirmation";
        public static final String MsgConfirmDeleteQuestion = "Are you sure you want to delete %s?";
        public static final String DescToggleSidebar = "Toggle Navigation Sidebar";
        public static final String DescStayOnTop = "Float this window above the STO game client";
        public static final String DescStayOnTopActive = "Stay on Top active — click to unpin";
        public static final String DescInfo = "About STO Admiralty System Optimizer";
        public static final String LabelAbout = "About";
        public static final String LabelShipUsage = "Ship Usage";
        public static final String DescShipUsage = "Show Ship Usage";
        public static final String LabelStarshipTraits = "Starship Traits";
        public static final String DescStarshipTraits = "Browse GameData Starship Traits";
        public static final String LabelThemeSystem = "System";
        public static final String LabelThemeLight = "Light";
        public static final String LabelThemeDark = "Dark";
        public static final String LabelOpenDataFolder = "Open Data Folder";
        public static final String LabelClose = "Close";
        public static final String AboutHeading = "Star Trek Online - Admiralty System Optimizer";
        public static final String AboutVersionLabel = "Version:";
        public static final String AboutAuthorLabel = "Written by:";
        public static final String AboutAuthor = "@intrinsical";
        public static final String AboutSummary =
                "This is a project of love written in my spare time. If you have any suggestions, feedback or bug "
                        + "reports, please send them to @intrinsical via Star Trek Online's in-game mail system.";
        public static final String AboutCredits =
                "A heartfelt thank you to the following good folks who have provided admiralty card information: "
                        + "@daBelgrave, thealexofevil (TrekBBS), pteal1979 (TrekBBS), LootCritter, "
                        + "@boredoftheworld, @UniversalSpartan.";
        public static final String AboutTrademarks =
                "Star Trek Online\u00AE is a registered trademark of Cryptic Studios Inc. Star Trek\u00AE, "
                        + "Star Trek: The Next Generation\u00AE, Star Trek: Deep Space Nine\u00AE, "
                        + "Star Trek: Voyager\u00AE, and Star Trek: Enterprise\u00AE are all registered trademarks "
                        + "of CBS Studios Inc. No copyright infringement is intended. Any copyrighted material is "
                        + "included under fair use principles.";
        public static final String TitleEmptyAdmirals = "No Admirals yet";
        public static final String LabelCreateFirstAdmiral = "Create Admiral";
        public static final String TitleError = "An unexpected error has occurred.";

        private AdmiraltyConsole() {
        }
    }

    public static final class ShipUsage {

        public static final String Title = "Ship Usage";
        public static final String LabelAllAdmirals = "All Admirals";
        public static final String LabelFederationAdmirals = "Federation Admirals";
        public static final String LabelKlingonAdmirals = "Klingon Admirals";
        public static final String LabelRomulanAdmirals = "Romulan Admirals";
        public static final String LabelJemHadarAdmirals = "Jem'Hadar Admirals";
        public static final String LabelAdmirals = "Scope";
        public static final String LabelSortBy = "Sort";
        public static final String LabelDefaultSort = "Default";
        public static final String LabelMostUsed = "Most Used";
        public static final String LabelLeastUsed = "Least Used";
        public static final String LabelClearUsageData = "Clear Data";
        public static final String DescDefaultSort = "Sort ships using Cryptic's ship sorting";
        public static final String DescMostUsed = "Sort ships from most used to least used";
        public static final String DescLeastUsed = "Sort ships from least used to most used";
        public static final String DescClearUsageData = "Clear all Ship Usage data";
        public static final String TitleClearUsageData = "Clear Ship Usage Data?";
        public static final String MsgClearUsageData =
                "Clear all Ship Usage data for %s?\nDoing this will set all Ship Usage counts to zero.";

        private ShipUsage() {
        }
    }

    public static final class AdmiralWorkspace {

        public static final String TabPrimary = "Primary Ships";
        public static final String TabOneTime = "One-Time Ships";
        public static final String TabAssignments = "Assignments";
        public static final String TabStarshipTraits = "Starship Traits";
        public static final String LabelName = "Name";
        public static final String LabelFaction = "Faction:";
        public static final String LabelShipPriority = "Prioritize:";
        public static final String LabelShip = "Ship";
        public static final String LabelAddShip = "Add Ship";
        public static final String LabelRemoveShip = "Remove Ship";
        public static final String LabelAddOneTimeShip = "Add One-Time Ship";
        public static final String LabelRemoveOneTimeShip = "Remove One-Time Ship";
        public static final String LabelExportShips = "Export";
        public static final String LabelImportShips = "Import";
        public static final String LabelActiveShips = "Active Ships";
        public static final String LabelMaintenanceShips = "Maintenance Ships";
        public static final String LabelOneTimeShips = "One-Time Ships";
        public static final String LabelNumAssignments = "Slots:";
        public static final String LabelPlanAssignments = "Plan";
        public static final String LabelClearAssignments = "Clear";
        public static final String LabelDeployShips = "Deploy Ships";
        public static final String LabelDeploymentPlans = "Select Deployment Plans";
        public static final String LabelPrev = "Prev";
        public static final String LabelBest = "Best";
        public static final String LabelNext = "Next";
        public static final String LabelNoSolutionBadge = "No solution";
        public static final String LabelStaleSolutionBadge = "Stale — Plan again";
        public static final String LabelDelete = "Delete";
        public static final String DescNumAssignments = "Set the number of assignments to plan for";
        public static final String DescAddActiveShips = "Add active ship(s) to this admiral's roster";
        public static final String DescRemoveActiveShips = "Remove active ship(s) from this admiral's roster";
        public static final String DescExportShips = "Export this admiral's ships to a file";
        public static final String DescImportShips = "Add ships from an exported ship list to this admiral's ship roster";
        public static final String DescAddOneTimeShips = "Add one-time ship(s) to this admiral's roster";
        public static final String DescRemoveOneTimeShips = "Remove one-time ship(s) from this admiral's roster";
        public static final String DescAllMaintenanceToActive = "Move visible maintenance ships to the active list";
        public static final String DescAllActiveToMaintenance = "Move visible active ships to the maintenance list";
        public static final String DescPlanAssignments = "Find the best ships to send on these assignments";
        public static final String DescClearAssignments = "Reset all assignments back to default values";
        public static final String DescMaintenanceToActive = "Move selected ship(s) to the active list";
        public static final String DescActiveToMaintenance = "Move selected ship(s) to the maintenance list";
        public static final String DescPrev = "Show the previous best solution";
        public static final String DescBest = "Show the best solution";
        public static final String DescNext = "Show the next best solution";
        public static final String DescDeployShips = "Deploy the ships";
        public static final String TitleNoSolution = "No Solution";
        public static final String MsgUnableToFindSolution =
                "Sorry, unable to find a solution for this set of assignments as they may be too similar.\n\n"
                        + "Please try again with either a smaller set of assignments or use different assignments.";
        public static final String MsgNoShipsToDeploy = "No ships to assign.";
        public static final String MsgExportSuccessful = "Ships have been exported to %s";
        public static final String MsgExportFailed = "Unable to export ships to %s";
        public static final String MsgImportSuccessful = "%d ships have been imported from %s";
        public static final String MsgNoImport = "No ships were imported from %s";
        public static final String MsgImportFailed = "Unable to import ships from %s";
        public static final String TitleAddActiveShips = "Add Active Ships";
        public static final String TitleRemoveShips = "Remove Ships";
        public static final String TitleExportShips = "Export ships to text file";
        public static final String TitleImportShips = "Import ships from text file";
        public static final String TitleAddOneTimeShips = "Add One-Time Ships";
        public static final String TitleRemoveOneTimeShips = "Remove One-Time Ships";
        public static final String TitleExportShip = "Export Ships";
        public static final String TitleImportShip = "Import Ships";

        private AdmiralWorkspace() {
        }
    }

    public static final class AssignmentEditor {

        public static final String LabelENG = "ENG";
        public static final String LabelTAC = "TAC";
        public static final String LabelSCI = "SCI";
        public static final String LabelCRIT = "CRIT";
        public static final String LabelCriticalChance = "Crit Chance:";
        public static final String LabelRequired = "Required";
        public static final String LabelEditNumbers = "Edit Required / Event Numbers";
        public static final String LabelNoTemplate = "None — Select Assignment Template";
        public static final String LabelNoEvent = "None — No Event";
        public static final String Percent = "%d%%";

        private AssignmentEditor() {
        }
    }

    public static final class ShipDetails {

        public static final String LabelMaintenance = "Maintenance";
        public static final String LabelTier = "Tier";
        public static final String LabelRarity = "Rarity";
        public static final String LabelShipStats = "Stats";
        public static final String LabelSpecialAbility = "Special Ability";
        public static final String LabelStarshipTrait = "Starship Trait";

        private ShipDetails() {
        }
    }

    public static final class ShipFilter {

        public static final String LabelOkay = "OK";
        public static final String LabelCancel = "Cancel";
        public static final String LabelSelectAll = "Select All";
        public static final String LabelResetFilter = "Reset Filter";
        public static final String LabelAll = "All";
        public static final String LabelNone = "None";
        public static final String LabelFaction = "Faction";
        public static final String LabelRole = "Role";
        public static final String LabelTier = "Tier";
        public static final String LabelRarity = "Rarity";
        public static final String LabelSortBy = "Sort By...";
        public static final String LabelEngineering = "Engineering";
        public static final String LabelTactical = "Tactical";
        public static final String LabelScience = "Science";
        public static final String LabelSmallCraft = "Small Craft";
        public static final String TitleFilter = "Filter Ships";

        private ShipFilter() {
        }
    }

    public static final class ErrorDialog {

        public static final String TitleError = "Error";
        public static final String LabelOkay = "OK";
        public static final String LabelErrorDetails = "Error Details";
        public static final String LabelCopyDetails = "Copy Details";
        public static final String LabelViewError = "View Error";
        public static final String LabelHideError = "Hide Error";
        public static final String ErrorWriting = "Error writing to %s";

        private ErrorDialog() {
        }
    }
}
