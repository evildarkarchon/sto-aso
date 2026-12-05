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
package com.kor.admiralty.io;

import com.kor.admiralty.beans.*;
import com.kor.admiralty.enums.PlayerFaction;

import javax.xml.bind.JAXBContext;
import javax.xml.bind.JAXBException;
import javax.xml.bind.Marshaller;
import javax.xml.bind.Unmarshaller;
import javax.xml.bind.annotation.XmlAttribute;
import javax.xml.bind.annotation.XmlElement;
import javax.xml.bind.annotation.XmlRootElement;
import javax.xml.bind.annotation.XmlType;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.kor.admiralty.Globals.FILENAME_ADMIRALS;

/**
 * Persists Admirals XML without assuming a working directory.
 */
public final class AdmiralsStore {

    private static final Logger LOGGER = Logger.getLogger(AdmiralsStore.class.getName());

    private final JAXBContext jaxbContext;
    private final FileMover fileMover;

    /**
     * Builds the JAXB machinery eagerly so configuration failures surface during
     * application startup.
     *
     * @throws AdmiralsStoreException if the Admirals persistence machinery cannot
     *                                be initialized
     */
    public AdmiralsStore() throws AdmiralsStoreException {
        this(Files::move);
    }

    /**
     * Supplies the narrow file-move boundary used by atomic installation and
     * rollback tests.
     *
     * @param fileMover filesystem move operation used to install staged XML files
     * @throws AdmiralsStoreException if the Admirals persistence machinery cannot
     *                                be initialized
     */
    AdmiralsStore(FileMover fileMover) throws AdmiralsStoreException {
        this.fileMover = Objects.requireNonNull(fileMover, "fileMover");
        try {
            this.jaxbContext = JAXBContext.newInstance(PersistedAdmirals.class);
        } catch (JAXBException cause) {
            throw new AdmiralsStoreException("Unable to initialize Admirals XML persistence", cause);
        }
    }

    /**
     * Resolves the fixed Admirals filename without consulting process-global
     * filesystem state.
     */
    private static Path admiralsFile(Path directory) {
        return Objects.requireNonNull(directory, "directory").resolve(FILENAME_ADMIRALS);
    }

    /**
     * Restores lookup-ready runtime Admirals while repairing legacy Roster names
     * and reusable state.
     *
     * @param persisted unmarshalled historical XML values
     * @param gameData  reference data used to resolve every saved Ship name
     * @return fully initialized Admirals containing canonical Roster state
     */
    private static Admirals restore(PersistedAdmirals persisted, GameData gameData) {
        List<Admiral> restoredAdmirals = new ArrayList<Admiral>();
        for (PersistedAdmiral persistedAdmiral : persisted.getAdmirals()) {
            List<Ship> maintenance = canonicalReusableShips(persistedAdmiral.getMaintenance(), gameData);
            List<Ship> active = canonicalReusableShips(persistedAdmiral.getActive(), gameData);
            Set<Ship> maintenanceShips = new LinkedHashSet<Ship>(maintenance);
            // A legacy conflict is repaired conservatively so the reusable Ship is not made
            // deployable.
            active.removeIf(maintenanceShips::contains);

            Admiral admiral = Admiral.restore(
                    gameData,
                    persistedAdmiral.getName(),
                    persistedAdmiral.getFaction(),
                    active,
                    maintenance,
                    canonicalShips(persistedAdmiral.getOneTime(), gameData),
                    canonicalUsage(persistedAdmiral.getUsage(), gameData),
                    persistedAdmiral.getPrioritizeActive());
            restoredAdmirals.add(admiral);
        }
        return Admirals.restore(gameData, restoredAdmirals);
    }

    /**
     * Resolves saved reusable Ship names and preserves the first occurrence of each
     * canonical name.
     *
     * @param names    saved Active or Maintenance Ship names
     * @param gameData reference data used for case-insensitive and Renamed Ship
     *                 lookup
     * @return canonical known Ships without duplicates, in first-seen order
     */
    private static List<Ship> canonicalReusableShips(List<String> names, GameData gameData) {
        return new ArrayList<Ship>(new LinkedHashSet<Ship>(canonicalShips(names, gameData)));
    }

    /**
     * Resolves saved Ship names, dropping unknown entries while retaining known
     * multiplicity and order.
     *
     * @param names    saved Ship names
     * @param gameData reference data used for case-insensitive and Renamed Ship
     *                 lookup
     * @return canonical known Ships in saved order
     */
    private static List<Ship> canonicalShips(List<String> names, GameData gameData) {
        List<Ship> canonical = new ArrayList<Ship>();
        for (String name : names) {
            Ship ship = gameData.ship(name);
            if (ship != null) {
                canonical.add(ship);
            }
        }
        return canonical;
    }

    /**
     * Resolves historical usage keys and combines Renamed Ship and case-variant
     * names canonically.
     *
     * @param usage    saved usage counts keyed by current, case-varied, or Renamed
     *                 Ship names
     * @param gameData reference data used to resolve each key
     * @return known usage counts keyed by canonical Ship
     * @throws IllegalArgumentException if a saved count is null or negative
     * @throws ArithmeticException      if combined canonical counts exceed the
     *                                  integer range
     */
    private static Map<Ship, Integer> canonicalUsage(Map<String, Integer> usage, GameData gameData) {
        Map<Ship, Integer> canonical = new HashMap<Ship, Integer>();
        for (Map.Entry<String, Integer> entry : usage.entrySet()) {
            if (entry.getValue() == null || entry.getValue() < 0) {
                throw new IllegalArgumentException("Ship usage counts must be non-negative: " + entry.getKey());
            }
            Ship ship = gameData.ship(entry.getKey());
            if (ship != null) {
                int count = Math.addExact(canonical.getOrDefault(ship, 0), entry.getValue());
                canonical.put(ship, count);
            }
        }
        return canonical;
    }

    /**
     * Copies runtime Admiral state into the private values that define the
     * historical XML contract.
     *
     * @param admirals runtime container to translate without exposing its objects
     *                 to JAXB
     * @return wire values ready for marshalling
     */
    private static PersistedAdmirals persist(Admirals admirals) {
        List<PersistedAdmiral> persistedAdmirals = new ArrayList<PersistedAdmiral>();
        for (Admiral admiral : admirals.getAdmirals()) {
            PersistedAdmiral persistedAdmiral = new PersistedAdmiral();
            persistedAdmiral.setName(admiral.getName());
            persistedAdmiral.setFaction(admiral.getFaction());
            RosterView roster = admiral.getRoster();
            persistedAdmiral.setActive(cardNames(roster.getActiveCardsInRosterOrder()));
            persistedAdmiral.setMaintenance(cardNames(roster.getMaintenanceCardsInRosterOrder()));
            persistedAdmiral.setOneTime(cardNames(roster.getOneTimeCardsInRosterOrder()));
            persistedAdmiral.setUsage(new HashMap<String, Integer>(admiral.getUsageCounts()));
            persistedAdmiral.setPrioritizeActive(admiral.getPrioritizeActive());
            persistedAdmirals.add(persistedAdmiral);
        }

        PersistedAdmirals persisted = new PersistedAdmirals();
        persisted.setAdmirals(persistedAdmirals);
        return persisted;
    }

    /**
     * Projects canonical Ship names from immutable Roster cards for the historical
     * XML representation.
     *
     * @param cards cards in stable Roster order
     * @return mutable names owned by the private JAXB wire value
     */
    private static List<String> cardNames(Collection<RosterCard> cards) {
        List<String> names = new ArrayList<String>(cards.size());
        for (RosterCard card : cards) {
            names.add(card.getShip().getName());
        }
        return names;
    }

    /**
     * Loads and canonically restores Admirals ready for immediate Ship lookup
     * through the supplied GameData.
     *
     * @param directory directory containing the Admirals XML file
     * @param gameData  reference data used to construct and canonicalize restored
     *                  Admirals
     * @return fully initialized persisted Admirals, or one default Admiral when the
     * file did not exist, even if its initial save fails
     * @throws AdmiralsStoreException if an existing file cannot be read or
     *                                completely restored
     * @throws NullPointerException   if {@code directory} or {@code gameData} is
     *                                null
     */
    public Admirals loadOrCreate(Path directory, GameData gameData) throws AdmiralsStoreException {
        Objects.requireNonNull(gameData, "gameData");
        Path file = admiralsFile(directory);
        if (Files.notExists(file)) {
            Admirals admirals = new Admirals(gameData);
            try {
                save(directory, admirals);
            } catch (AdmiralsStoreException cause) {
                // Bundled GameData can live in a read-only installation directory.
                LOGGER.log(Level.WARNING,
                        "Unable to save initial Admirals XML to " + file
                                + "; continuing with an in-memory Admiral. Changes may be lost.",
                        cause);
            }
            return admirals;
        }
        try {
            Unmarshaller unmarshaller = jaxbContext.createUnmarshaller();
            PersistedAdmirals persisted;
            try (InputStream input = Files.newInputStream(file)) {
                persisted = (PersistedAdmirals) unmarshaller.unmarshal(input);
            }
            return restore(persisted, gameData);
        } catch (JAXBException | IOException | RuntimeException cause) {
            throw new AdmiralsStoreException("Unable to read Admirals XML from " + file, cause);
        }
    }

    /**
     * Saves Admirals atomically to the configured filename in a caller-supplied
     * directory, falling back to backup-and-rollback replacement when atomic moves
     * are unavailable.
     *
     * @param directory directory that receives the Admirals XML file
     * @param admirals  Admirals container to persist
     * @throws AdmiralsStoreException if the container cannot be marshalled or
     *                                installed
     */
    public void save(Path directory, Admirals admirals) throws AdmiralsStoreException {
        Objects.requireNonNull(admirals, "admirals");
        Path target = admiralsFile(directory);
        Path stagingFile = null;
        Throwable failure = null;
        try {
            Marshaller marshaller = jaxbContext.createMarshaller();
            marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);
            stagingFile = Files.createTempFile(directory, ".admirals-", ".xml.tmp");
            try (OutputStream output = Files.newOutputStream(stagingFile)) {
                marshaller.marshal(persist(admirals), output);
            }
            try {
                fileMover.move(
                        stagingFile,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException unsupported) {
                installWithRollback(directory, stagingFile, target);
            }
        } catch (JAXBException | IOException cause) {
            AdmiralsStoreException storeFailure = new AdmiralsStoreException(
                    "Unable to write Admirals XML to " + target, cause);
            failure = storeFailure;
            throw storeFailure;
        } catch (RuntimeException | Error cause) {
            failure = cause;
            throw cause;
        } finally {
            if (stagingFile != null) {
                try {
                    Files.deleteIfExists(stagingFile);
                } catch (IOException cleanupFailure) {
                    if (failure != null) {
                        failure.addSuppressed(cleanupFailure);
                    } else {
                        LOGGER.log(Level.WARNING,
                                "Cannot remove staging Admirals XML file: " + stagingFile,
                                cleanupFailure);
                    }
                }
            }
        }
    }

    /**
     * Installs the completed staging file non-atomically while retaining a
     * restorable prior Admirals XML file. If restoration itself fails, the prior
     * bytes remain at the sibling backup path.
     *
     * @param directory   directory holding the live Admirals XML file
     * @param stagingFile completed staged replacement file
     * @param target      live Admirals XML path
     * @throws IOException if installing the replacement fails
     */
    private void installWithRollback(Path directory, Path stagingFile, Path target) throws IOException {
        if (Files.notExists(target)) {
            fileMover.move(stagingFile, target, StandardCopyOption.REPLACE_EXISTING);
            return;
        }

        Path backup = Files.createTempFile(directory, ".admirals-", ".xml.bak");
        try {
            // Finish the backup before allowing a non-atomic provider to touch the live file.
            Files.copy(target, backup,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        } catch (IOException backupFailure) {
            try {
                Files.deleteIfExists(backup);
            } catch (IOException cleanupFailure) {
                backupFailure.addSuppressed(cleanupFailure);
            }
            throw backupFailure;
        }

        try {
            fileMover.move(stagingFile, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException installationFailure) {
            try {
                Files.copy(backup, target,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            } catch (IOException restorationFailure) {
                // Retain the sibling backup when even restoring known-good bytes is unavailable.
                installationFailure.addSuppressed(restorationFailure);
                throw installationFailure;
            }
            try {
                Files.deleteIfExists(backup);
            } catch (IOException cleanupFailure) {
                // A redundant backup is safer than obscuring the original installation failure.
                installationFailure.addSuppressed(cleanupFailure);
            }
            throw installationFailure;
        }

        try {
            Files.deleteIfExists(backup);
        } catch (IOException cleanupFailure) {
            // The newly installed file is valid; leftover rollback evidence is nonfatal.
            LOGGER.log(Level.WARNING,
                    "Cannot remove prior Admirals XML backup: " + backup,
                    cleanupFailure);
        }
    }

    /**
     * Moves a staged Admirals XML file using filesystem-provider semantics.
     */
    @FunctionalInterface
    interface FileMover {
        /**
         * Moves the staged file to the target location with the requested copy
         * options.
         *
         * @param source  staged file path
         * @param target  destination path
         * @param options provider move options
         * @throws IOException if the move fails
         */
        void move(Path source, Path target, CopyOption... options) throws IOException;
    }

    /**
     * Private root value that preserves the historical repeated {@code admiral}
     * element representation.
     */
    @XmlRootElement(name = "admirals")
    private static final class PersistedAdmirals {

        private List<PersistedAdmiral> admirals;

        /**
         * Supplies the historical one-Admiral default when an empty root is restored.
         */
        public PersistedAdmirals() {
            admirals = new ArrayList<PersistedAdmiral>();
            admirals.add(new PersistedAdmiral());
        }

        public List<PersistedAdmiral> getAdmirals() {
            return admirals;
        }

        @XmlElement(name = "admiral")
        public void setAdmirals(List<PersistedAdmiral> admirals) {
            this.admirals = admirals;
        }
    }

    /**
     * Private Admiral wire value whose JAXB metadata is the complete historical
     * child ordering contract.
     */
    @XmlType(propOrder = {"name", "faction", "active", "maintenance", "oneTime", "usage"})
    private static final class PersistedAdmiral {

        private String name;
        private PlayerFaction faction;
        private List<String> active;
        private List<String> maintenance;
        private List<String> oneTime;
        private Map<String, Integer> usage;
        private boolean prioritizeActive;

        /**
         * Initializes the same defaults historically supplied by the runtime Admiral
         * constructor.
         */
        public PersistedAdmiral() {
            name = "New Admiral";
            faction = PlayerFaction.Federation;
            active = new ArrayList<String>();
            maintenance = new ArrayList<String>();
            oneTime = new ArrayList<String>();
            usage = new HashMap<String, Integer>();
            prioritizeActive = true;
        }

        public String getName() {
            return name;
        }

        @XmlElement(name = "name", required = true)
        public void setName(String name) {
            this.name = name;
        }

        public PlayerFaction getFaction() {
            return faction;
        }

        @XmlElement(name = "faction", required = true)
        public void setFaction(PlayerFaction faction) {
            this.faction = faction;
        }

        public List<String> getActive() {
            return active;
        }

        @XmlElement(name = "active")
        public void setActive(List<String> active) {
            this.active = active;
        }

        public List<String> getMaintenance() {
            return maintenance;
        }

        @XmlElement(name = "maintenance")
        public void setMaintenance(List<String> maintenance) {
            this.maintenance = maintenance;
        }

        public List<String> getOneTime() {
            return oneTime;
        }

        @XmlElement(name = "onetime")
        public void setOneTime(List<String> oneTime) {
            this.oneTime = oneTime;
        }

        public Map<String, Integer> getUsage() {
            return usage;
        }

        @XmlElement(name = "usage")
        public void setUsage(Map<String, Integer> usage) {
            this.usage = usage;
        }

        public boolean getPrioritizeActive() {
            return prioritizeActive;
        }

        @XmlAttribute(name = "prioritizeActive")
        public void setPrioritizeActive(boolean prioritizeActive) {
            this.prioritizeActive = prioritizeActive;
        }
    }
}
