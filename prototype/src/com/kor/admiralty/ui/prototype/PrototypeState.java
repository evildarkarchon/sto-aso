/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Pure in-memory session state populated from real GameData CSVs (no disk writes).
 */
package com.kor.admiralty.ui.prototype;

import com.kor.admiralty.AppBootstrap;
import com.kor.admiralty.AppBootstrapException;
import com.kor.admiralty.beans.Admiral;
import com.kor.admiralty.beans.Admirals;
import com.kor.admiralty.beans.Assignment;
import com.kor.admiralty.beans.AssignmentTemplate;
import com.kor.admiralty.beans.CompositeSolution;
import com.kor.admiralty.beans.Event;
import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.enums.PlayerFaction;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.io.GameData;
import com.kor.admiralty.ui.artwork.PrototypeShipArtwork;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared in-memory state across all three structural prototype variants so
 * switching variants keeps the user's selected Admiral, theme, card polarity,
 * and edits intact.
 */
public final class PrototypeState {

    public enum Variant {
        A("Variant A", "Fluent Sidebar NavigationView",
                "Left collapsible AtlantaFX Sidebar (Admirals + Reference) + horizontal command bars + stacked Assignment cards"),
        B("Variant B", "Top Command Shell + Admiral Strip",
                "Titlebar top-level switcher + horizontal Admiral pill strip + side-by-side parallel Assignment columns"),
        C("Variant C", "Split Command Deck (Cockpit)",
                "Titlebar Admiral quick-switcher + persistent left Roster drawer beside live Assignments stage");

        private final String code;
        private final String title;
        private final String summary;

        Variant(String code, String title, String summary) {
            this.code = code;
            this.title = title;
            this.summary = summary;
        }

        public String code() {
            return code;
        }

        public String title() {
            return title;
        }

        public String summary() {
            return summary;
        }

        public Variant next() {
            Variant[] values = values();
            return values[(ordinal() + 1) % values.length];
        }

        public Variant previous() {
            Variant[] values = values();
            return values[(ordinal() - 1 + values.length) % values.length];
        }
    }

    public enum ThemeMode {
        SYSTEM("System"),
        LIGHT("Light"),
        DARK("Dark");

        private final String label;

        ThemeMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public ThemeMode next() {
            ThemeMode[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    public enum CardPolarity {
        ADAPTIVE("Theme-Adaptive"),
        ALWAYS_DARK("Always-Dark STO");

        private final String label;

        CardPolarity(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum AccentSource {
        OS_LIVE("Live OS"),
        FLUENT_BLUE("Fluent Blue");

        private final String label;

        AccentSource(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum ChromeMode {
        NATIVE_EXTENDED("Extended Native"),
        ATLANTAFX_CSD("AtlantaFX Fluent CSD");

        private final String label;

        ChromeMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum TopSection {
        ADMIRALS("Admirals"),
        STARSHIP_TRAITS("Starship Traits"),
        SHIP_USAGE("Ship Usage");

        private final String label;

        TopSection(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum AdmiralTab {
        PRIMARY_SHIPS("Primary Ships"),
        ONE_TIME_SHIPS("One-Time Ships"),
        ASSIGNMENTS("Assignments"),
        STARSHIP_TRAITS("Starship Traits");

        private final String label;

        AdmiralTab(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final GameData gameData;
    private final PrototypeShipArtwork artwork;
    private final Admirals admirals;
    private final ObservableList<Admiral> observableAdmirals;
    private final Map<Admiral, List<CompositeSolution>> cachedSolutions = new LinkedHashMap<>();
    private final Map<Admiral, Integer> cachedSolutionIndices = new LinkedHashMap<>();

    private final ObjectProperty<Variant> variant = new SimpleObjectProperty<>(Variant.A);
    private final ObjectProperty<ThemeMode> themeMode = new SimpleObjectProperty<>(ThemeMode.SYSTEM);
    private final ObjectProperty<CardPolarity> cardPolarity = new SimpleObjectProperty<>(CardPolarity.ADAPTIVE);
    private final ObjectProperty<AccentSource> accentSource = new SimpleObjectProperty<>(AccentSource.OS_LIVE);
    private final ObjectProperty<ChromeMode> chromeMode = new SimpleObjectProperty<>(ChromeMode.NATIVE_EXTENDED);
    private final BooleanProperty stayOnTop = new SimpleBooleanProperty(false);
    private final BooleanProperty compareCardsOpen = new SimpleBooleanProperty(false);
    private final ObjectProperty<TopSection> topSection = new SimpleObjectProperty<>(TopSection.ADMIRALS);
    private final ObjectProperty<Admiral> selectedAdmiral = new SimpleObjectProperty<>();
    private final ObjectProperty<AdmiralTab> admiralTab = new SimpleObjectProperty<>(AdmiralTab.ASSIGNMENTS);
    private final StringProperty lastActionStatus = new SimpleStringProperty("Ready — in-memory GameData loaded");
    private final StringProperty activeAccentReadout = new SimpleStringProperty("#0067C0");
    private final StringProperty effectiveSchemeReadout = new SimpleStringProperty("Light");
    private final List<Ship> rarityShowcaseShips;

    public PrototypeState() {
        try {
            this.gameData = AppBootstrap.forRuntime().loadGameData();
        } catch (AppBootstrapException e) {
            throw new IllegalStateException("Failed to load GameData from repo data/ directory", e);
        }
        this.artwork = new PrototypeShipArtwork();
        List<Admiral> seeded = createSampleAdmirals(gameData, artwork);
        this.admirals = Admirals.restore(gameData, seeded);
        this.observableAdmirals = FXCollections.observableArrayList(this.admirals.getAdmirals());
        this.selectedAdmiral.set(this.observableAdmirals.getFirst());
        this.rarityShowcaseShips = buildRarityShowcase(gameData, artwork);

        for (Admiral admiral : this.observableAdmirals) {
            solveFor(admiral);
        }
    }

    public GameData gameData() {
        return gameData;
    }

    public PrototypeShipArtwork artwork() {
        return artwork;
    }

    public Admirals admirals() {
        return admirals;
    }

    public ObservableList<Admiral> observableAdmirals() {
        return observableAdmirals;
    }

    public List<Ship> rarityShowcaseShips() {
        return rarityShowcaseShips;
    }

    public ObjectProperty<Variant> variantProperty() {
        return variant;
    }

    public Variant getVariant() {
        return variant.get();
    }

    public void setVariant(Variant value) {
        variant.set(value);
        setLastActionStatus("Switched to " + value.code() + ": " + value.title());
    }

    public ObjectProperty<ThemeMode> themeModeProperty() {
        return themeMode;
    }

    public ThemeMode getThemeMode() {
        return themeMode.get();
    }

    public void setThemeMode(ThemeMode value) {
        themeMode.set(value);
        setLastActionStatus("Theme mode -> " + value.label());
    }

    public ObjectProperty<CardPolarity> cardPolarityProperty() {
        return cardPolarity;
    }

    public CardPolarity getCardPolarity() {
        return cardPolarity.get();
    }

    public void setCardPolarity(CardPolarity value) {
        cardPolarity.set(value);
        setLastActionStatus("Ship cards -> " + value.label());
    }

    public ObjectProperty<AccentSource> accentSourceProperty() {
        return accentSource;
    }

    public AccentSource getAccentSource() {
        return accentSource.get();
    }

    public void setAccentSource(AccentSource value) {
        accentSource.set(value);
        setLastActionStatus("Accent source -> " + value.label());
    }

    public ObjectProperty<ChromeMode> chromeModeProperty() {
        return chromeMode;
    }

    public ChromeMode getChromeMode() {
        return chromeMode.get();
    }

    public void setChromeMode(ChromeMode value) {
        chromeMode.set(value);
        setLastActionStatus("Window chrome -> " + value.label());
    }

    public BooleanProperty stayOnTopProperty() {
        return stayOnTop;
    }

    public boolean isStayOnTop() {
        return stayOnTop.get();
    }

    public void setStayOnTop(boolean value) {
        stayOnTop.set(value);
        setLastActionStatus(value ? "Pinned: Stay on Top enabled" : "Unpinned: Stay on Top disabled");
    }

    public BooleanProperty compareCardsOpenProperty() {
        return compareCardsOpen;
    }

    public boolean isCompareCardsOpen() {
        return compareCardsOpen.get();
    }

    public void setCompareCardsOpen(boolean value) {
        compareCardsOpen.set(value);
        setLastActionStatus(value
                ? "Opened Side-by-Side Ship Card Polarity & Token Comparison"
                : "Closed Ship Card Comparison");
    }

    public ObjectProperty<TopSection> topSectionProperty() {
        return topSection;
    }

    public TopSection getTopSection() {
        return topSection.get();
    }

    public void setTopSection(TopSection value) {
        topSection.set(value);
        setLastActionStatus("Section -> " + value.label());
    }

    public ObjectProperty<Admiral> selectedAdmiralProperty() {
        return selectedAdmiral;
    }

    public Admiral getSelectedAdmiral() {
        return selectedAdmiral.get();
    }

    public void setSelectedAdmiral(Admiral value) {
        if (value != null) {
            selectedAdmiral.set(value);
            setLastActionStatus("Active Admiral -> " + value.getName());
        }
    }

    public ObjectProperty<AdmiralTab> admiralTabProperty() {
        return admiralTab;
    }

    public AdmiralTab getAdmiralTab() {
        return admiralTab.get();
    }

    public void setAdmiralTab(AdmiralTab value) {
        admiralTab.set(value);
        setLastActionStatus("Workspace tab -> " + value.label());
    }

    public StringProperty lastActionStatusProperty() {
        return lastActionStatus;
    }

    public void setLastActionStatus(String text) {
        lastActionStatus.set(text);
    }

    public StringProperty activeAccentReadoutProperty() {
        return activeAccentReadout;
    }

    public StringProperty effectiveSchemeReadoutProperty() {
        return effectiveSchemeReadout;
    }

    public List<CompositeSolution> solutionsFor(Admiral admiral) {
        return cachedSolutions.getOrDefault(admiral, List.of());
    }

    public int solutionIndexFor(Admiral admiral) {
        return cachedSolutionIndices.getOrDefault(admiral, -1);
    }

    public void setSolutionIndex(Admiral admiral, int index) {
        List<CompositeSolution> list = solutionsFor(admiral);
        if (index >= 0 && index < list.size()) {
            cachedSolutionIndices.put(admiral, index);
        }
    }

    public List<CompositeSolution> solveFor(Admiral admiral) {
        List<CompositeSolution> found = admiral.solveAssignments();
        cachedSolutions.put(admiral, found);
        cachedSolutionIndices.put(admiral, found.isEmpty() ? -1 : 0);
        return found;
    }

    public void clearSolutionsFor(Admiral admiral) {
        cachedSolutions.put(admiral, List.of());
        cachedSolutionIndices.put(admiral, -1);
    }

    public Admiral createNewAdmiral() {
        Admiral created = admirals.addAdmiral();
        created.setName("Admiral #" + (observableAdmirals.size() + 1));
        observableAdmirals.setAll(admirals.getAdmirals());
        selectedAdmiral.set(created);
        topSection.set(TopSection.ADMIRALS);
        setLastActionStatus("Created in-memory Admiral: " + created.getName());
        return created;
    }

    public void removeSelectedAdmiral() {
        Admiral target = selectedAdmiral.get();
        if (target == null || observableAdmirals.size() <= 1) {
            setLastActionStatus("Prototype retains at least one Admiral");
            return;
        }
        String name = target.getName();
        admirals.removeAdmiral(target);
        observableAdmirals.setAll(admirals.getAdmirals());
        selectedAdmiral.set(observableAdmirals.getFirst());
        setLastActionStatus("Removed in-memory Admiral: " + name);
    }

    private static List<Ship> buildRarityShowcase(GameData gameData, PrototypeShipArtwork artwork) {
        Map<Rarity, Ship> byRarity = new EnumMap<>(Rarity.class);
        List<Ship> all = new ArrayList<>(gameData.ships());
        all.sort(Comparator.comparing((Ship s) -> !artwork.hasBundledSpecificImage(s))
                .thenComparing((Ship s) -> !s.hasTrait())
                .thenComparing(Ship::getName));
        for (Ship ship : all) {
            if (ship.getRarity() != Rarity.None) {
                byRarity.putIfAbsent(ship.getRarity(), ship);
            }
        }
        // Ensure Enhanced Power Condensers is present in our trait showcase too.
        List<Ship> result = new ArrayList<>();
        for (Rarity r : List.of(Rarity.Common, Rarity.Uncommon, Rarity.Rare,
                Rarity.VeryRare, Rarity.UltraRare, Rarity.Epic)) {
            Ship pick = byRarity.get(r);
            if (pick != null) {
                result.add(pick);
            }
        }
        return List.copyOf(result);
    }

    private static List<Admiral> createSampleAdmirals(GameData gameData, PrototypeShipArtwork artwork) {
        List<Ship> allShips = new ArrayList<>(gameData.ships());
        allShips.sort(Comparator.comparing((Ship s) -> !artwork.hasBundledSpecificImage(s))
                .thenComparing(Ship::getRarity, Comparator.reverseOrder())
                .thenComparing(Ship::getName));

        Ship enhancedPowerShip = allShips.stream()
                .filter(s -> s.hasTrait() && "Enhanced Power Condensers".equalsIgnoreCase(s.getTrait().name()))
                .findFirst()
                .orElse(null);

        List<Ship> fedPool = filterForFaction(allShips, Set.of(ShipFaction.Federation, ShipFaction.Universal), 26);
        if (enhancedPowerShip != null && !fedPool.contains(enhancedPowerShip)) {
            fedPool.addFirst(enhancedPowerShip);
        }
        List<Ship> kdfPool = filterForFaction(allShips, Set.of(ShipFaction.Klingon, ShipFaction.Universal), 18);
        List<Ship> romPool = filterForFaction(allShips, Set.of(ShipFaction.Romulan, ShipFaction.Federation, ShipFaction.Universal), 16);
        List<Ship> jhPool = filterForFaction(allShips, Set.of(ShipFaction.JemHadar, ShipFaction.Federation, ShipFaction.Universal), 14);

        Admiral fed = buildAdmiral(gameData, "Admiral T'Vorel", PlayerFaction.Federation,
                fedPool.subList(0, Math.min(18, fedPool.size())),
                fedPool.subList(Math.min(18, fedPool.size()), Math.min(24, fedPool.size())),
                pickOneTime(allShips, 4),
                2, true);

        Admiral kdf = buildAdmiral(gameData, "General K'Vagh", PlayerFaction.Klingon,
                kdfPool.subList(0, Math.min(12, kdfPool.size())),
                kdfPool.subList(Math.min(12, kdfPool.size()), Math.min(17, kdfPool.size())),
                pickOneTime(allShips, 2),
                1, true);

        Admiral rom = buildAdmiral(gameData, "Subadmiral Sela", PlayerFaction.RomulanFed,
                romPool.subList(0, Math.min(11, romPool.size())),
                romPool.subList(Math.min(11, romPool.size()), Math.min(15, romPool.size())),
                pickOneTime(allShips, 3),
                3, false);

        Admiral jh = buildAdmiral(gameData, "First Dukan'Rex", PlayerFaction.JemHadarFed,
                jhPool.subList(0, Math.min(9, jhPool.size())),
                jhPool.subList(Math.min(9, jhPool.size()), Math.min(13, jhPool.size())),
                pickOneTime(allShips, 2),
                2, true);

        return List.of(fed, kdf, rom, jh);
    }

    private static List<Ship> filterForFaction(List<Ship> allShips, Set<ShipFaction> factions, int limit) {
        Set<Ship> picked = new LinkedHashSet<>();
        // First pick one of each rarity with bundled specific artwork so lists show full visual range.
        for (Rarity r : List.of(Rarity.Epic, Rarity.UltraRare, Rarity.VeryRare, Rarity.Rare, Rarity.Uncommon, Rarity.Common)) {
            allShips.stream()
                    .filter(s -> factions.contains(s.getFaction()) && s.getRarity() == r)
                    .findFirst()
                    .ifPresent(picked::add);
        }
        // Include trait-bearing ships for rich Starship Traits evaluation.
        for (Ship s : allShips) {
            if (picked.size() >= limit) {
                break;
            }
            if (factions.contains(s.getFaction()) && s.hasTrait()) {
                picked.add(s);
            }
        }
        for (Ship s : allShips) {
            if (picked.size() >= limit) {
                break;
            }
            if (factions.contains(s.getFaction())) {
                picked.add(s);
            }
        }
        return new ArrayList<>(picked);
    }

    private static List<Ship> pickOneTime(List<Ship> allShips, int count) {
        List<Ship> t6 = allShips.stream()
                .filter(s -> s.getRarity() == Rarity.UltraRare || s.getRarity() == Rarity.Epic)
                .limit(Math.max(1, count - 1))
                .toList();
        List<Ship> list = new ArrayList<>();
        if (!t6.isEmpty()) {
            // Repeat first ship twice to show "(2x)" One-Time card display cleanly.
            list.add(t6.getFirst());
            list.add(t6.getFirst());
        }
        for (int i = 1; i < t6.size(); i++) {
            list.add(t6.get(i));
        }
        return list;
    }

    private static Admiral buildAdmiral(
            GameData gameData,
            String name,
            PlayerFaction faction,
            List<Ship> active,
            List<Ship> maintenance,
            List<Ship> oneTime,
            int assignmentCount,
            boolean prioritizeActive) {
        Map<Ship, Integer> usage = new HashMap<>();
        int count = 42;
        for (Ship s : active) {
            usage.put(s, count);
            count = Math.max(2, count - 3);
        }
        for (Ship s : maintenance) {
            usage.put(s, Math.max(1, count));
            count = Math.max(1, count - 2);
        }
        Admiral admiral = Admiral.restore(gameData, name, faction, active, maintenance, oneTime, usage, prioritizeActive);
        admiral.setAssignmentCount(assignmentCount);

        List<AssignmentTemplate> templates = gameData.assignmentTemplates().stream()
                .filter(t -> (t.eng() + t.tac() + t.sci()) >= 40 && (t.eng() + t.tac() + t.sci()) <= 160)
                .limit(6)
                .toList();
        List<Event> events = gameData.events().stream().limit(4).toList();
        for (int i = 0; i < assignmentCount && i < templates.size(); i++) {
            AssignmentTemplate t = templates.get((i * 2) % templates.size());
            Assignment a = Assignment.empty().withRequirements(t.eng(), t.tac(), t.sci(), t.duration());
            if (!events.isEmpty() && i == 0) {
                Event e = events.getFirst();
                a = a.withEvent(e.eng(), e.tac(), e.sci(), e.critRate());
            }
            a = a.withTargetCritChance(i == 0 ? 20 : 10);
            admiral.setAssignment(i, a);
        }
        return admiral;
    }
}
