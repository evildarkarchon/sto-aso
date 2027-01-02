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
import com.kor.admiralty.enums.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Specifies Admiral-to-file behavior through the public AdmiralsStore seam.
 */
class AdmiralsStoreTest {

    @TempDir
    Path tempDir;

    /**
     * Creates one historical JAXB map entry for a usage fixture.
     */
    private static String usageEntry(String shipName, int count) {
        return "<entry><key>" + shipName + "</key><value>" + count + "</value></entry>";
    }

    /**
     * Projects canonical Ship names from immutable Roster cards.
     */
    private static List<String> cardNames(List<RosterCard> cards) {
        return cards.stream().map(card -> card.getShip().getName()).collect(Collectors.toList());
    }

    /**
     * Creates a Ship for an in-memory canonical-name lookup seam.
     *
     * @param name canonical Ship name
     * @return representative Ship with the requested name
     */
    private static Ship ship(String name) {
        return new Ship(
                ShipFaction.Federation,
                Tier.Tier6,
                Rarity.Epic,
                Role.Eng,
                name,
                50,
                50,
                50,
                SpecialAbility.none(),
                StarshipTrait.none());
    }

    /**
     * Lists directory entry names in sorted order so tests can verify temporary
     * staging and backup files are cleaned up.
     */
    private static List<String> directoryEntryNames(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    /**
     * Checks whether a move request included the specified copy option.
     */
    private static boolean hasOption(CopyOption[] options, CopyOption expected) {
        for (CopyOption option : options) {
            if (option == expected) {
                return true;
            }
        }
        return false;
    }

    /**
     * Verifies complete canonical Admiral state survives a directory-backed XML
     * round trip ready for lookup and leaves no temporary staging files behind.
     *
     * @throws IOException            if directory entries cannot be inspected
     * @throws AdmiralsStoreException if the store cannot initialize or persist
     *                                Admirals XML
     */
    @Test
    void admiralsRoundTripThroughXml() throws IOException, AdmiralsStoreException {
        Ship activeShip = ship("Active Ship");
        Ship maintenanceShip = ship("Maintenance Ship");
        Ship oneTimeShip = ship("One-Time Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(activeShip, maintenanceShip, oneTimeShip))
                .build();
        Admiral expected = Admiral.restore(
                gameData,
                "Round Trip Admiral",
                PlayerFaction.RomulanKDF,
                List.of(activeShip),
                List.of(maintenanceShip),
                List.of(oneTimeShip),
                Map.of(activeShip, 7),
                true);
        Admirals original = Admirals.restore(gameData, List.of(expected));
        AdmiralsStore store = new AdmiralsStore();

        store.save(tempDir, original);
        assertEquals(List.of("admirals.xml"), directoryEntryNames(tempDir));
        Admirals loaded = store.loadOrCreate(tempDir, gameData);

        assertEquals(1, loaded.getAdmirals().size());
        Admiral actual = loaded.getAdmirals().getFirst();
        assertEquals(expected.getName(), actual.getName());
        assertEquals(expected.getFaction(), actual.getFaction());
        assertEquals(
                cardNames(expected.getRoster().getActiveCardsInRosterOrder()),
                cardNames(actual.getRoster().getActiveCardsInRosterOrder()));
        assertEquals(
                cardNames(expected.getRoster().getMaintenanceCardsInRosterOrder()),
                cardNames(actual.getRoster().getMaintenanceCardsInRosterOrder()));
        assertEquals(
                cardNames(expected.getRoster().getOneTimeCardsInRosterOrder()),
                cardNames(actual.getRoster().getOneTimeCardsInRosterOrder()));
        assertEquals(expected.getUsageCounts(), actual.getUsageCounts());
        assertEquals(expected.getPrioritizeActive(), actual.getPrioritizeActive());
        assertEquals(List.of("Active Ship"), cardNames(actual.getRoster().getActiveCards()));
    }

    /**
     * Verifies loading supplies GameData before returning runtime Admirals and
     * canonicalizes persisted Ship names.
     *
     * @throws AdmiralsStoreException if the store cannot initialize or restore
     *                                Admirals XML
     * @throws IOException            if the historical XML fixture cannot be
     *                                written
     */
    @Test
    void loadRestoresAdmiralsReadyForShipLookup() throws AdmiralsStoreException, IOException {
        Ship canonicalShip = ship("Canonical Ship");
        GameData gameData = GameData.builder().ships(List.of(canonicalShip)).build();
        AdmiralsStore store = writeRosterFixture("<active>cAnOnIcAl sHiP</active>");

        Admirals loaded = store.loadOrCreate(tempDir, gameData);

        Admiral restoredAdmiral = loaded.getAdmirals().getFirst();
        assertEquals(List.of(canonicalShip.getName()), cardNames(restoredAdmiral.getRoster().getActiveCards()));
        assertSame(canonicalShip, restoredAdmiral.getRoster().getActiveCards().getFirst().getShip());
    }

    /**
     * Verifies restoration canonicalizes saved Roster names, drops unknown Ships,
     * collapses reusable
     * duplicates, and conservatively keeps conflicts in Maintenance.
     *
     * @throws AdmiralsStoreException if the store cannot initialize or restore
     *                                Admirals XML
     * @throws IOException            if the historical XML fixture cannot be
     *                                written
     */
    @Test
    void loadCanonicalizesRosterAndRepairsReusableConflicts() throws AdmiralsStoreException, IOException {
        Ship canonicalShip = ship("Canonical Ship");
        Ship conflictShip = ship("Conflict Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(canonicalShip, conflictShip))
                .renamedShips(Map.of("Former Canonical Ship", canonicalShip.getName()))
                .build();
        AdmiralsStore store = writeRosterFixture(
                "<active>cAnOnIcAl sHiP</active>"
                        + "<active>Former Canonical Ship</active>"
                        + "<active>Unknown Ship</active>"
                        + "<active>Conflict Ship</active>"
                        + "<maintenance>CONFLICT SHIP</maintenance>"
                        + "<maintenance>conflict ship</maintenance>"
                        + "<onetime>canonical ship</onetime>"
                        + "<onetime>FORMER CANONICAL SHIP</onetime>");

        Admiral restored = store.loadOrCreate(tempDir, gameData).getAdmirals().getFirst();

        assertEquals(List.of(canonicalShip.getName()), cardNames(restored.getRoster().getActiveCards()));
        assertEquals(List.of(conflictShip.getName()), cardNames(restored.getRoster().getMaintenanceCards()));
        assertEquals(
                List.of(canonicalShip.getName(), canonicalShip.getName()),
                cardNames(restored.getRoster().getOneTimeCards()));
    }

    /**
     * Verifies Renamed Ship and case-variant usage names sum under the canonical
     * Ship name.
     *
     * @throws IOException            if the historical XML fixture cannot be
     *                                written
     * @throws AdmiralsStoreException if the store cannot initialize, persist, or
     *                                restore Admirals XML
     */
    @Test
    void loadSumsRenamedAndCaseVariantUsageUnderCanonicalShipNames() throws AdmiralsStoreException, IOException {
        Ship canonicalShip = ship("Canonical Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(canonicalShip))
                .renamedShips(Map.of("Former Ship", canonicalShip.getName()))
                .build();
        AdmiralsStore store = writeAdmiralFixture(
                "<usage>"
                        + usageEntry("CANONICAL SHIP", 3)
                        + usageEntry("Former Ship", 4)
                        + usageEntry("Unknown Ship", 9)
                        + "</usage>");

        Admiral restored = store.loadOrCreate(tempDir, gameData).getAdmirals().getFirst();

        assertEquals(Map.of(canonicalShip.getName(), 7), restored.getUsageCounts());
    }

    /**
     * Verifies corrupt negative usage fails loading even when its Ship name would
     * otherwise be dropped.
     *
     * @throws IOException            if the corrupt historical XML fixture cannot
     *                                be written
     * @throws AdmiralsStoreException if fixture setup cannot initialize or persist
     *                                Admirals XML
     */
    @Test
    void loadRejectsNegativeUsageBeforeDroppingUnknownShips() throws AdmiralsStoreException, IOException {
        AdmiralsStore store = writeAdmiralFixture(
                "<usage>" + usageEntry("Unknown Ship", -1) + "</usage>");

        assertThrows(
                AdmiralsStoreException.class,
                () -> store.loadOrCreate(tempDir, GameData.builder().build()));
    }

    /**
     * Verifies summing historical names cannot wrap a canonical Ship's usage count.
     *
     * @throws IOException            if the overflowing historical XML fixture
     *                                cannot be written
     * @throws AdmiralsStoreException if fixture setup cannot initialize or persist
     *                                Admirals XML
     */
    @Test
    void loadRejectsCanonicalUsageOverflow() throws AdmiralsStoreException, IOException {
        Ship canonicalShip = ship("Canonical Ship");
        GameData gameData = GameData.builder()
                .ships(List.of(canonicalShip))
                .renamedShips(Map.of("Former Ship", canonicalShip.getName()))
                .build();
        AdmiralsStore store = writeAdmiralFixture(
                "<active>" + canonicalShip.getName() + "</active>"
                        + "<usage>"
                        + usageEntry(canonicalShip.getName(), Integer.MAX_VALUE)
                        + usageEntry("Former Ship", 1)
                        + "</usage>");

        AdmiralsStoreException failure = assertThrows(
                AdmiralsStoreException.class,
                () -> store.loadOrCreate(tempDir, gameData));

        assertInstanceOf(ArithmeticException.class, failure.getCause());
    }

    /**
     * Verifies first use persists and returns the standard one-Admiral default
     * container.
     *
     * @throws AdmiralsStoreException if the store cannot initialize or persist
     *                                default Admirals XML
     */
    @Test
    void loadOrCreateWritesDefaultAdmiralsOnFirstRun() throws AdmiralsStoreException {
        AdmiralsStore store = new AdmiralsStore();

        Admirals loaded = store.loadOrCreate(tempDir, GameData.builder().build());

        assertTrue(Files.isRegularFile(tempDir.resolve("admirals.xml")));
        assertEquals(1, loaded.getAdmirals().size());
        Admiral defaultAdmiral = loaded.getAdmirals().getFirst();
        assertEquals("New Admiral", defaultAdmiral.getName());
        assertTrue(defaultAdmiral.getRoster().getActiveCards().isEmpty());
    }

    /**
     * Keeps the first-run Admiral available when the selected location cannot
     * accept the initial XML write.
     *
     * @throws IOException            if the unwritable location cannot be prepared
     * @throws AdmiralsStoreException if the store cannot be initialized
     */
    @Test
    void firstRunKeepsDefaultAdmiralWhenInitialSaveFails() throws IOException, AdmiralsStoreException {
        Path unwritableLocation = Files.writeString(tempDir.resolve("unwritable-location"), "occupied");
        AdmiralsStore store = new AdmiralsStore();
        List<LogRecord> records = new ArrayList<>();
        Logger logger = Logger.getLogger(AdmiralsStore.class.getName());
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        Admirals loaded;
        try {
            loaded = store.loadOrCreate(unwritableLocation, GameData.builder().build());
        } finally {
            logger.removeHandler(handler);
        }

        assertEquals(1, loaded.getAdmirals().size());
        assertEquals("New Admiral", loaded.getAdmirals().getFirst().getName());
        assertEquals("occupied", Files.readString(unwritableLocation));
        assertFalse(Files.exists(unwritableLocation.resolve("admirals.xml")));
        assertEquals(1, records.size());
        assertEquals(Level.WARNING, records.getFirst().getLevel());
        assertInstanceOf(AdmiralsStoreException.class, records.getFirst().getThrown());
    }

    /**
     * Verifies malformed persisted XML fails fast through the store's checked load
     * contract.
     *
     * @throws IOException            if the corrupt fixture cannot be written or
     *                                reread
     * @throws AdmiralsStoreException if the store cannot initialize before
     *                                exercising its load contract
     */
    @Test
    void corruptAdmiralsXmlThrowsCheckedException() throws IOException, AdmiralsStoreException {
        Path corruptFile = tempDir.resolve("admirals.xml");
        Files.writeString(corruptFile, "<admirals><admiral>");
        AdmiralsStore store = new AdmiralsStore();

        AdmiralsStoreException failure = assertThrows(
                AdmiralsStoreException.class,
                () -> store.loadOrCreate(tempDir, GameData.builder().build()));
        assertInstanceOf(JAXBException.class, failure.getCause());
        assertEquals("<admirals><admiral>", Files.readString(corruptFile));
    }

    /**
     * Verifies a failed move preserves the existing Admirals XML bytes and leaves
     * no temporary staging or backup files behind.
     *
     * @throws IOException            if the persisted XML cannot be inspected
     * @throws AdmiralsStoreException if initial fixture setup fails
     */
    @Test
    void failedMovePreservesExistingXmlAndLeavesNoTemporaryFiles() throws IOException, AdmiralsStoreException {
        Ship originalShip = ship("Original Ship");
        Ship updatedShip = ship("Updated Ship");
        GameData gameData = GameData.builder().ships(List.of(originalShip, updatedShip)).build();
        Admirals original = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Original Admiral",
                        PlayerFaction.Federation,
                        List.of(originalShip),
                        List.of(),
                        List.of(),
                        Map.of(originalShip, 2),
                        true)));
        Admirals updated = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Updated Admiral",
                        PlayerFaction.Klingon,
                        List.of(updatedShip),
                        List.of(),
                        List.of(),
                        Map.of(updatedShip, 5),
                        false)));
        new AdmiralsStore().save(tempDir, original);
        Path targetFile = tempDir.resolve("admirals.xml");
        byte[] originalBytes = Files.readAllBytes(targetFile);

        AtomicFileReplacement.FileMover failingMover = (source, target, options) -> {
            throw new IOException("Simulated move failure");
        };
        AdmiralsStore failingStore = new AdmiralsStore(failingMover);

        AdmiralsStoreException failure = assertThrows(
                AdmiralsStoreException.class,
                () -> failingStore.save(tempDir, updated));
        assertInstanceOf(IOException.class, failure.getCause());
        assertArrayEquals(originalBytes, Files.readAllBytes(targetFile));
        assertEquals(List.of("admirals.xml"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies an AtomicMoveNotSupportedException falls back cleanly to backup and
     * non-atomic installation while removing temporary and backup files.
     *
     * @throws IOException            if directory entries cannot be inspected
     * @throws AdmiralsStoreException if saving or reloading fails
     */
    @Test
    void atomicMoveNotSupportedFallbackInstallsXmlAndCleansUp() throws IOException, AdmiralsStoreException {
        Ship originalShip = ship("Original Ship");
        Ship updatedShip = ship("Updated Ship");
        GameData gameData = GameData.builder().ships(List.of(originalShip, updatedShip)).build();
        Admirals original = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Original Admiral",
                        PlayerFaction.Federation,
                        List.of(originalShip),
                        List.of(),
                        List.of(),
                        Map.of(originalShip, 1),
                        true)));
        Admirals updated = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Fallback Admiral",
                        PlayerFaction.RomulanFed,
                        List.of(updatedShip),
                        List.of(),
                        List.of(),
                        Map.of(updatedShip, 4),
                        false)));
        new AdmiralsStore().save(tempDir, original);

        AtomicInteger atomicAttempts = new AtomicInteger();
        AtomicInteger fallbackAttempts = new AtomicInteger();
        AtomicFileReplacement.FileMover fallbackMover = (source, target, options) -> {
            if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                atomicAttempts.incrementAndGet();
                throw new AtomicMoveNotSupportedException(
                        source.toString(),
                        target.toString(),
                        "Simulated unsupported atomic move");
            }
            fallbackAttempts.incrementAndGet();
            Files.move(source, target, options);
        };
        AdmiralsStore fallbackStore = new AdmiralsStore(fallbackMover);

        fallbackStore.save(tempDir, updated);

        assertEquals(1, atomicAttempts.get());
        assertEquals(1, fallbackAttempts.get());
        assertEquals(List.of("admirals.xml"), directoryEntryNames(tempDir));
        Admiral reloaded = fallbackStore.loadOrCreate(tempDir, gameData).getAdmirals().getFirst();
        assertEquals("Fallback Admiral", reloaded.getName());
        assertEquals(PlayerFaction.RomulanFed, reloaded.getFaction());
        assertEquals(List.of(updatedShip.getName()), cardNames(reloaded.getRoster().getActiveCards()));
        assertEquals(Map.of(updatedShip.getName(), 4), reloaded.getUsageCounts());
        assertFalse(reloaded.getPrioritizeActive());
    }

    /**
     * Verifies a FileAlreadyExistsException from an atomic move falls back cleanly
     * to backup and non-atomic installation while removing temporary and backup
     * files.
     *
     * @throws IOException            if directory entries cannot be inspected
     * @throws AdmiralsStoreException if saving or reloading fails
     */
    @Test
    void fileAlreadyExistsFallbackInstallsXmlAndCleansUp() throws IOException, AdmiralsStoreException {
        Ship originalShip = ship("Original Ship");
        Ship replacedShip = ship("Replaced Ship");
        GameData gameData = GameData.builder().ships(List.of(originalShip, replacedShip)).build();
        Admirals original = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Original Admiral",
                        PlayerFaction.Federation,
                        List.of(originalShip),
                        List.of(),
                        List.of(),
                        Map.of(),
                        true)));
        Admirals replaced = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Replaced Admiral",
                        PlayerFaction.Klingon,
                        List.of(replacedShip),
                        List.of(),
                        List.of(),
                        Map.of(replacedShip, 3),
                        true)));
        new AdmiralsStore().save(tempDir, original);

        AtomicInteger atomicAttempts = new AtomicInteger();
        AtomicInteger fallbackAttempts = new AtomicInteger();
        AtomicFileReplacement.FileMover fallbackMover = (source, target, options) -> {
            if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                atomicAttempts.incrementAndGet();
                throw new FileAlreadyExistsException(target.toString());
            }
            fallbackAttempts.incrementAndGet();
            Files.move(source, target, options);
        };
        AdmiralsStore fallbackStore = new AdmiralsStore(fallbackMover);

        fallbackStore.save(tempDir, replaced);

        assertEquals(1, atomicAttempts.get());
        assertEquals(1, fallbackAttempts.get());
        assertEquals(List.of("admirals.xml"), directoryEntryNames(tempDir));
        Admiral reloaded = fallbackStore.loadOrCreate(tempDir, gameData).getAdmirals().getFirst();
        assertEquals("Replaced Admiral", reloaded.getName());
        assertEquals(PlayerFaction.Klingon, reloaded.getFaction());
        assertEquals(List.of(replacedShip.getName()), cardNames(reloaded.getRoster().getActiveCards()));
        assertEquals(Map.of(replacedShip.getName(), 3), reloaded.getUsageCounts());
    }

    /**
     * Verifies a failure during non-atomic fallback replacement restores the prior
     * Admirals XML bytes from the backup and cleans up all temporary and backup
     * files.
     *
     * @throws IOException            if the persisted XML or directory cannot be
     *                                inspected
     * @throws AdmiralsStoreException if initial fixture setup fails
     */
    @Test
    void nonAtomicFallbackMoveFailureRestoresPriorXmlAndCleansUp() throws IOException, AdmiralsStoreException {
        Ship originalShip = ship("Original Ship");
        Ship updatedShip = ship("Updated Ship");
        GameData gameData = GameData.builder().ships(List.of(originalShip, updatedShip)).build();
        Admirals original = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Original Admiral",
                        PlayerFaction.Federation,
                        List.of(originalShip),
                        List.of(),
                        List.of(),
                        Map.of(originalShip, 6),
                        true)));
        Admirals updated = Admirals.restore(
                gameData,
                List.of(Admiral.restore(
                        gameData,
                        "Updated Admiral",
                        PlayerFaction.RomulanKDF,
                        List.of(updatedShip),
                        List.of(),
                        List.of(),
                        Map.of(),
                        false)));
        new AdmiralsStore().save(tempDir, original);
        Path targetFile = tempDir.resolve("admirals.xml");
        byte[] originalBytes = Files.readAllBytes(targetFile);

        AtomicFileReplacement.FileMover failingFallbackMover = (source, target, options) -> {
            if (hasOption(options, StandardCopyOption.ATOMIC_MOVE)) {
                throw new AtomicMoveNotSupportedException(
                        source.toString(),
                        target.toString(),
                        "Simulated unsupported atomic move");
            }
            // Corrupt the live target before failing to prove rollback restores backup bytes.
            Files.writeString(target, "<corrupted-partial-write");
            throw new IOException("Simulated non-atomic move failure");
        };
        AdmiralsStore failingFallbackStore = new AdmiralsStore(failingFallbackMover);

        AdmiralsStoreException failure = assertThrows(
                AdmiralsStoreException.class,
                () -> failingFallbackStore.save(tempDir, updated));
        assertInstanceOf(IOException.class, failure.getCause());
        assertArrayEquals(originalBytes, Files.readAllBytes(targetFile));
        assertEquals(List.of("admirals.xml"), directoryEntryNames(tempDir));
    }

    /**
     * Verifies one shared AdmiralsStore handles concurrent saves and loads across
     * multiple threads without cross-thread Marshaller or Unmarshaller corruption.
     *
     * @throws Exception if any worker thread fails or times out
     */
    @Test
    void concurrentSavesAndLoadsOnSharedStorePreserveEachThreadsState() throws Exception {
        int workerCount = 8;
        int iterations = 15;
        List<Ship> ships = new ArrayList<Ship>(workerCount);
        for (int index = 0; index < workerCount; index++) {
            ships.add(ship("Concurrent Ship " + index));
        }
        GameData gameData = GameData.builder().ships(ships).build();
        AdmiralsStore sharedStore = new AdmiralsStore();
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        PlayerFaction[] factions = PlayerFaction.values();

        try (ExecutorService executor = Executors.newFixedThreadPool(workerCount)) {
            List<Future<?>> futures = new ArrayList<Future<?>>(workerCount);
            for (int workerIndex = 0; workerIndex < workerCount; workerIndex++) {
                final int workerId = workerIndex;
                final Path workerDir = Files.createDirectory(tempDir.resolve("worker-" + workerId));
                final Ship workerShip = ships.get(workerId);
                final PlayerFaction faction = factions[workerId % factions.length];
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    for (int iteration = 0; iteration < iterations; iteration++) {
                        String expectedName = "Admiral-" + workerId + "-" + iteration;
                        boolean prioritizeActive = (iteration % 2) == 0;
                        int expectedUsage = iteration + 1;
                        Admirals expected = Admirals.restore(
                                gameData,
                                List.of(Admiral.restore(
                                        gameData,
                                        expectedName,
                                        faction,
                                        List.of(workerShip),
                                        List.of(),
                                        List.of(),
                                        Map.of(workerShip, expectedUsage),
                                        prioritizeActive)));

                        sharedStore.save(workerDir, expected);
                        Admirals loaded = sharedStore.loadOrCreate(workerDir, gameData);

                        assertEquals(1, loaded.getAdmirals().size());
                        Admiral actual = loaded.getAdmirals().getFirst();
                        assertEquals(expectedName, actual.getName());
                        assertEquals(faction, actual.getFaction());
                        assertEquals(
                                List.of(workerShip.getName()),
                                cardNames(actual.getRoster().getActiveCards()));
                        assertEquals(Map.of(workerShip.getName(), expectedUsage), actual.getUsageCounts());
                        assertEquals(prioritizeActive, actual.getPrioritizeActive());
                    }
                    return null;
                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }
    }

    /**
     * Verifies a broken JAXB provider prevents store construction instead of
     * leaving unusable state behind.
     */
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void constructingStorePropagatesJaxbInitializationFailure() {
        String propertyName = JAXBContext.JAXB_CONTEXT_FACTORY;
        String previousFactory = System.getProperty(propertyName);
        try {
            System.setProperty(propertyName, "com.kor.admiralty.test.MissingJaxbContextFactory");

            AdmiralsStoreException failure = assertThrows(AdmiralsStoreException.class, AdmiralsStore::new);
            assertInstanceOf(JAXBException.class, failure.getCause());
        } finally {
            if (previousFactory == null) {
                System.clearProperty(propertyName);
            } else {
                System.setProperty(propertyName, previousFactory);
            }
        }
    }

    /**
     * Verifies constructing AdmiralsStore with a null FileMover fails fast with
     * NullPointerException.
     */
    @Test
    void constructorRejectsNullFileMover() {
        assertThrows(NullPointerException.class, () -> new AdmiralsStore((AtomicFileReplacement.FileMover) null));
    }

    /**
     * Verifies saving to a missing directory fails fast without creating the
     * directory tree.
     *
     * @throws IOException            if directory entries cannot be inspected
     * @throws AdmiralsStoreException if the store cannot be initialized
     */
    @Test
    void saveFailsFastOnMissingDirectoryWithoutCreatingIt() throws IOException, AdmiralsStoreException {
        AdmiralsStore store = new AdmiralsStore();
        Admirals admirals = new Admirals(GameData.builder().build());
        Path missingDirectory = tempDir.resolve("missing-admirals-dir");

        AdmiralsStoreException failure = assertThrows(
                AdmiralsStoreException.class,
                () -> store.save(missingDirectory, admirals));

        assertInstanceOf(NoSuchFileException.class, failure.getCause());
        assertFalse(Files.exists(missingDirectory));
        assertEquals(List.of(), directoryEntryNames(tempDir));
    }

    /**
     * Writes raw historical Roster elements without routing invalid pre-canonical
     * values through runtime Admiral.
     *
     * @param rosterElements repeated historical Active, Maintenance, and One-Time
     *                       elements
     * @return initialized store ready to restore the written fixture
     * @throws IOException            if the fixture cannot be written
     * @throws AdmiralsStoreException if the store cannot initialize
     */
    private AdmiralsStore writeRosterFixture(String rosterElements) throws IOException, AdmiralsStoreException {
        return writeAdmiralFixture(rosterElements + "<usage/>");
    }

    /**
     * Writes arbitrary historical Admiral child elements directly through the JAXB
     * wire format.
     *
     * @param admiralElements ordered child elements after name and faction
     * @return initialized store ready to restore the written fixture
     * @throws IOException            if the fixture cannot be written
     * @throws AdmiralsStoreException if the store cannot initialize
     */
    private AdmiralsStore writeAdmiralFixture(String admiralElements) throws IOException, AdmiralsStoreException {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<admirals><admiral prioritizeActive=\"true\">"
                + "<name>Historical Fixture Admiral</name><faction>Federation</faction>"
                + admiralElements
                + "</admiral></admirals>";
        Files.writeString(tempDir.resolve("admirals.xml"), xml);
        return new AdmiralsStore();
    }
}
