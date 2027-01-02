/*******************************************************************************
 * Copyright (C) 2015, 2026 Dave Kor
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
package com.kor.admiralty.beans;

import com.kor.admiralty.enums.Role;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Immutable value object representing a Ship's Special Ability text, its parse
 * classification, and its Solver scoring semantics.
 */
public final class SpecialAbility {

    /** Classification produced when parsing Special Ability text. */
    public enum ParseStatus {
        /** Absent or blank Special Ability text with no scoring effect. */
        NONE,
        /** Recognized Special Ability with at least one scoring-active clause. */
        ACTIVE,
        /** Recognized Special Ability whose clauses do not affect Solver scoring. */
        INERT,
        /** Non-blank Special Ability text that did not match any known pattern. */
        UNRECOGNIZED
    }

    private static final SpecialAbility NONE = new SpecialAbility("", ParseStatus.NONE, List.of());

    private static final Pattern IGNORE_EVENTS_PATTERN = Pattern.compile(
            "Ignores? +\\+/\\- +(ENG|TAC|SCI) +from +Events?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IGNORE_ALL_EVENT_MODIFIERS_PATTERN = Pattern.compile(
            "Ignores? +ALL +Event +Modifiers( +\\(Not +Small +Craft\\))?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CRITICAL_RATING_PATTERN = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)x +Critical +Rating +from +(All +Stats|Events?|ENG|TAC|SCI)"
                    + "(?: +(?:or|and) +(ENG|TAC|SCI))?( +\\(Not +Small +Craft\\))?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MAINTENANCE_PATTERN = Pattern.compile(
            "\\-(\\d+)\\% +Maintenance +per +(?:(Ship|Any +Ship|EngShip|TacShip|SciShip)"
                    + "(?: +(?:or|and) +(EngShip|TacShip|SciShip))?)( +\\(Not +Small +Craft\\))?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WHEN_ALONE_PATTERN = Pattern.compile(
            "\\+(\\d+) +(All(?: +Stats)?|ENG|TAC|SCI)(?: +and +(ENG|TAC|SCI))? +when +Alone",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PER_SHIP_PATTERN = Pattern.compile(
            "\\+(\\d+) +(All Stats|ENG|TAC|SCI)(?: +and +(ENG|TAC|SCI))? +(?:per|from) +"
                    + "(Any Ship|EngShip|TacShip|SciShip)(?: +(?:or|and) +(EngShip|TacShip|SciShip))?"
                    + "( +\\(Not Small Craft\\))?",
            Pattern.CASE_INSENSITIVE);

    private final String description;
    private final ParseStatus parseStatus;
    private final List<Clause> clauses;
    private final boolean hasActiveClauses;

    private SpecialAbility(String description, ParseStatus parseStatus, List<Clause> clauses) {
        this.description = description;
        this.parseStatus = parseStatus;
        this.clauses = clauses;
        this.hasActiveClauses = parseStatus == ParseStatus.ACTIVE;
    }

    /**
     * Returns the shared empty Special Ability singleton.
     *
     * @return immutable empty Special Ability with {@link ParseStatus#NONE}
     */
    public static SpecialAbility none() {
        return NONE;
    }

    /**
     * Parses Special Ability text without throwing on blank or unrecognized inputs.
     * {@code null} and blank strings return {@link #none()}; non-blank unrecognized
     * strings return a fresh immutable instance with {@link ParseStatus#UNRECOGNIZED}
     * preserving the trimmed text verbatim.
     *
     * @param text raw Special Ability text, or {@code null}
     * @return parsed immutable Special Ability
     */
    public static SpecialAbility parse(String text) {
        if (text == null) {
            return NONE;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return NONE;
        }

        Clause singleClause = parseSingleClause(trimmed);
        if (singleClause != null) {
            ParseStatus status = singleClause.isActive() ? ParseStatus.ACTIVE : ParseStatus.INERT;
            return new SpecialAbility(trimmed, status, List.of(singleClause));
        }

        if (trimmed.contains("and")) {
            String[] parts = trimmed.split("and");
            if (parts.length == 2) {
                Clause first = parseSingleClause(parts[0].trim());
                if (first != null) {
                    Clause second = parseSingleClause(parts[1].trim());
                    if (second != null) {
                        ParseStatus status = (first.isActive() || second.isActive())
                                ? ParseStatus.ACTIVE
                                : ParseStatus.INERT;
                        return new SpecialAbility(trimmed, status, List.of(first, second));
                    }
                }
            }
        }

        return new SpecialAbility(trimmed, ParseStatus.UNRECOGNIZED, List.of());
    }

    /**
     * Parses Special Ability text and requires it to match a recognized active or
     * inert pattern.
     *
     * @param text raw Special Ability text; must not be {@code null}
     * @return parsed immutable Special Ability with {@link ParseStatus#ACTIVE} or
     *         {@link ParseStatus#INERT}
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is blank or unrecognized
     */
    public static SpecialAbility parseStrict(String text) {
        Objects.requireNonNull(text, "text");
        SpecialAbility ability = parse(text);
        if (ability.parseStatus == ParseStatus.NONE || ability.parseStatus == ParseStatus.UNRECOGNIZED) {
            throw new IllegalArgumentException("Unrecognized Special Ability: \"" + text + "\"");
        }
        return ability;
    }

    /**
     * Returns the canonical trimmed Special Ability description text, or {@code ""}
     * for {@link #none()}.
     *
     * @return non-null description text
     */
    public String description() {
        return description;
    }

    /**
     * Returns the parse classification for this Special Ability.
     *
     * @return non-null parse status
     */
    public ParseStatus parseStatus() {
        return parseStatus;
    }

    @Override
    public String toString() {
        return description;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SpecialAbility that)) {
            return false;
        }
        return parseStatus == that.parseStatus
                && description.equals(that.description)
                && clauses.equals(that.clauses);
    }

    @Override
    public int hashCode() {
        return Objects.hash(description, parseStatus, clauses);
    }

    /**
     * Compares two Special Abilities deterministically in an order consistent
     * with {@link #equals(Object)} without making {@link SpecialAbility}
     * implement {@link Comparable}.
     *
     * @param left  first Special Ability; must not be {@code null}
     * @param right second Special Ability; must not be {@code null}
     * @return negative, zero, or positive integer per {@link java.util.Comparator#compare}
     * @throws NullPointerException if either argument is {@code null}
     */
    static int compareDeterministic(SpecialAbility left, SpecialAbility right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        if (left == right) {
            return 0;
        }
        int compare = left.parseStatus.compareTo(right.parseStatus);
        if (compare != 0) {
            return compare;
        }
        compare = left.description.compareTo(right.description);
        if (compare != 0) {
            return compare;
        }
        int sharedLength = Math.min(left.clauses.size(), right.clauses.size());
        for (int index = 0; index < sharedLength; index++) {
            compare = compareClause(left.clauses.get(index), right.clauses.get(index));
            if (compare != 0) {
                return compare;
            }
        }
        return Integer.compare(left.clauses.size(), right.clauses.size());
    }

    private static int compareClause(Clause left, Clause right) {
        int compare = Integer.compare(clauseKindOrdinal(left), clauseKindOrdinal(right));
        if (compare != 0) {
            return compare;
        }
        return switch (left) {
            case PerAnyShipClause l -> {
                PerAnyShipClause r = (PerAnyShipClause) right;
                compare = Integer.compare(l.eng(), r.eng());
                if (compare != 0) {
                    yield compare;
                }
                compare = Integer.compare(l.tac(), r.tac());
                if (compare != 0) {
                    yield compare;
                }
                compare = Integer.compare(l.sci(), r.sci());
                if (compare != 0) {
                    yield compare;
                }
                yield Boolean.compare(l.notSmallCraft(), r.notSmallCraft());
            }
            case PerShipCategoryClause l -> {
                PerShipCategoryClause r = (PerShipCategoryClause) right;
                compare = Integer.compare(l.eng(), r.eng());
                if (compare != 0) {
                    yield compare;
                }
                compare = Integer.compare(l.tac(), r.tac());
                if (compare != 0) {
                    yield compare;
                }
                compare = Integer.compare(l.sci(), r.sci());
                if (compare != 0) {
                    yield compare;
                }
                compare = compareNullableRole(l.firstRole(), r.firstRole());
                if (compare != 0) {
                    yield compare;
                }
                yield compareNullableRole(l.secondRole(), r.secondRole());
            }
            case WhenAloneClause l -> {
                WhenAloneClause r = (WhenAloneClause) right;
                compare = Integer.compare(l.eng(), r.eng());
                if (compare != 0) {
                    yield compare;
                }
                compare = Integer.compare(l.tac(), r.tac());
                if (compare != 0) {
                    yield compare;
                }
                yield Integer.compare(l.sci(), r.sci());
            }
            case IgnoreEventsClause l -> {
                IgnoreEventsClause r = (IgnoreEventsClause) right;
                compare = Boolean.compare(l.ignoreEng(), r.ignoreEng());
                if (compare != 0) {
                    yield compare;
                }
                compare = Boolean.compare(l.ignoreTac(), r.ignoreTac());
                if (compare != 0) {
                    yield compare;
                }
                compare = Boolean.compare(l.ignoreSci(), r.ignoreSci());
                if (compare != 0) {
                    yield compare;
                }
                yield Boolean.compare(l.notSmallCraft(), r.notSmallCraft());
            }
            case CriticalRatingClause l -> {
                CriticalRatingClause r = (CriticalRatingClause) right;
                compare = Double.compare(l.eventMultiplier(), r.eventMultiplier());
                if (compare != 0) {
                    yield compare;
                }
                compare = Double.compare(l.engMultiplier(), r.engMultiplier());
                if (compare != 0) {
                    yield compare;
                }
                compare = Double.compare(l.tacMultiplier(), r.tacMultiplier());
                if (compare != 0) {
                    yield compare;
                }
                compare = Double.compare(l.sciMultiplier(), r.sciMultiplier());
                if (compare != 0) {
                    yield compare;
                }
                yield Boolean.compare(l.notSmallCraft(), r.notSmallCraft());
            }
            case MaintenanceClause l -> {
                MaintenanceClause r = (MaintenanceClause) right;
                compare = Double.compare(l.reduction(), r.reduction());
                if (compare != 0) {
                    yield compare;
                }
                compare = Boolean.compare(l.anyShip(), r.anyShip());
                if (compare != 0) {
                    yield compare;
                }
                compare = Boolean.compare(l.notSmallCraft(), r.notSmallCraft());
                if (compare != 0) {
                    yield compare;
                }
                compare = compareNullableRole(l.firstRole(), r.firstRole());
                if (compare != 0) {
                    yield compare;
                }
                yield compareNullableRole(l.secondRole(), r.secondRole());
            }
        };
    }

    private static int clauseKindOrdinal(Clause clause) {
        return switch (clause) {
            case PerAnyShipClause _ -> 0;
            case PerShipCategoryClause _ -> 1;
            case WhenAloneClause _ -> 2;
            case IgnoreEventsClause _ -> 3;
            case CriticalRatingClause _ -> 4;
            case MaintenanceClause _ -> 5;
        };
    }

    private static int compareNullableRole(Role left, Role right) {
        if (left == right) {
            return 0;
        }
        if (left == null) {
            return -1;
        }
        if (right == null) {
            return 1;
        }
        return left.compareTo(right);
    }

    /**
     * Combines recognized or empty Special Abilities left-to-right into one
     * compound Special Ability.
     *
     * @param first first operand; must not be {@code null} or {@link ParseStatus#UNRECOGNIZED}
     * @param rest  additional operands; array and elements must not be {@code null} or
     *              {@link ParseStatus#UNRECOGNIZED}
     * @return immutable combined Special Ability
     * @throws NullPointerException     if {@code first}, {@code rest}, or any element is {@code null}
     * @throws IllegalArgumentException if any operand has {@link ParseStatus#UNRECOGNIZED}
     */
    static SpecialAbility compound(SpecialAbility first, SpecialAbility... rest) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(rest, "rest");
        if (first.parseStatus == ParseStatus.UNRECOGNIZED) {
            throw new IllegalArgumentException("Cannot compound unrecognized Special Ability: \""
                    + first.description + "\"");
        }
        for (SpecialAbility ability : rest) {
            Objects.requireNonNull(ability, "rest contains null");
            if (ability.parseStatus == ParseStatus.UNRECOGNIZED) {
                throw new IllegalArgumentException("Cannot compound unrecognized Special Ability: \""
                        + ability.description + "\"");
            }
        }
        if (rest.length == 0) {
            return first;
        }

        List<Clause> combinedClauses = new ArrayList<>(first.clauses.size() + rest.length);
        StringBuilder joinedDescription = new StringBuilder();
        boolean hasActive = false;
        boolean hasInert = false;

        combinedClauses.addAll(first.clauses);
        if (!first.description.isEmpty()) {
            joinedDescription.append(first.description);
        }
        if (first.parseStatus == ParseStatus.ACTIVE) {
            hasActive = true;
        } else if (first.parseStatus == ParseStatus.INERT) {
            hasInert = true;
        }

        for (SpecialAbility ability : rest) {
            combinedClauses.addAll(ability.clauses);
            if (!ability.description.isEmpty()) {
                if (!joinedDescription.isEmpty()) {
                    joinedDescription.append(" and ");
                }
                joinedDescription.append(ability.description);
            }
            if (ability.parseStatus == ParseStatus.ACTIVE) {
                hasActive = true;
            } else if (ability.parseStatus == ParseStatus.INERT) {
                hasInert = true;
            }
        }

        if (!hasActive && !hasInert) {
            return NONE;
        }
        ParseStatus status = hasActive ? ParseStatus.ACTIVE : ParseStatus.INERT;
        return new SpecialAbility(joinedDescription.toString(), status, List.copyOf(combinedClauses));
    }

    /**
     * Evaluates the Special Abilities of up to three selected Ships across all
     * three scoring phases in slot order ({@code ship1}, {@code ship2}, {@code ship3}).
     *
     * @param ship1 first slot Ship, or {@code null}
     * @param ship2 second slot Ship, or {@code null}
     * @param ship3 third slot Ship, or {@code null}
     * @return immutable aggregated scoring effects, or {@link Effects#IDENTITY}
     *         when no slot has active clauses
     */
    static Effects evaluate(Ship ship1, Ship ship2, Ship ship3) {
        SpecialAbility ability1 = ship1 != null ? ship1.getSpecialAbility() : null;
        SpecialAbility ability2 = ship2 != null ? ship2.getSpecialAbility() : null;
        SpecialAbility ability3 = ship3 != null ? ship3.getSpecialAbility() : null;

        boolean active1 = ability1 != null && ability1.hasActiveClauses;
        boolean active2 = ability2 != null && ability2.hasActiveClauses;
        boolean active3 = ability3 != null && ability3.hasActiveClauses;
        if (!active1 && !active2 && !active3) {
            return Effects.IDENTITY;
        }

        int bonusEng = 0;
        int bonusTac = 0;
        int bonusSci = 0;
        boolean ignoreEventEng = false;
        boolean ignoreEventTac = false;
        boolean ignoreEventSci = false;
        double eventCritMultiplier = 1.0d;
        double engCritMultiplier = 1.0d;
        double tacCritMultiplier = 1.0d;
        double sciCritMultiplier = 1.0d;

        int selectedShipCount = (ship1 != null ? 1 : 0)
                + (ship2 != null ? 1 : 0)
                + (ship3 != null ? 1 : 0);

        // Phase 1: Ship-pair effects in slot order (ship1, ship2, ship3).
        for (int slot = 0; slot < 3; slot++) {
            Ship source;
            SpecialAbility ability;
            Ship targetA;
            Ship targetB;
            if (slot == 0) {
                if (!active1) {
                    continue;
                }
                source = ship1;
                ability = ability1;
                targetA = ship2;
                targetB = ship3;
            } else if (slot == 1) {
                if (!active2) {
                    continue;
                }
                source = ship2;
                ability = ability2;
                targetA = ship1;
                targetB = ship3;
            } else {
                if (!active3) {
                    continue;
                }
                source = ship3;
                ability = ability3;
                targetA = ship1;
                targetB = ship2;
            }

            for (Clause clause : ability.clauses) {
                switch (clause) {
                    case PerAnyShipClause perAny -> {
                        if (matchesPerAnyShip(perAny, source, targetA)) {
                            bonusEng += perAny.eng();
                            bonusTac += perAny.tac();
                            bonusSci += perAny.sci();
                        }
                        if (matchesPerAnyShip(perAny, source, targetB)) {
                            bonusEng += perAny.eng();
                            bonusTac += perAny.tac();
                            bonusSci += perAny.sci();
                        }
                    }
                    case PerShipCategoryClause perCategory -> {
                        if (matchesPerShipCategory(perCategory, targetA)) {
                            bonusEng += perCategory.eng();
                            bonusTac += perCategory.tac();
                            bonusSci += perCategory.sci();
                        }
                        if (matchesPerShipCategory(perCategory, targetB)) {
                            bonusEng += perCategory.eng();
                            bonusTac += perCategory.tac();
                            bonusSci += perCategory.sci();
                        }
                    }
                    case WhenAloneClause _, IgnoreEventsClause _, CriticalRatingClause _, MaintenanceClause _ -> {
                    }
                }
            }
        }

        // Phase 2: Assignment-wide effects in slot order and left-to-right clause order.
        for (int slot = 0; slot < 3; slot++) {
            SpecialAbility ability = switch (slot) {
                case 0 -> active1 ? ability1 : null;
                case 1 -> active2 ? ability2 : null;
                default -> active3 ? ability3 : null;
            };
            if (ability == null) {
                continue;
            }
            for (Clause clause : ability.clauses) {
                if (clause instanceof WhenAloneClause whenAlone) {
                    if (selectedShipCount == 1) {
                        bonusEng += whenAlone.eng();
                        bonusTac += whenAlone.tac();
                        bonusSci += whenAlone.sci();
                    }
                } else if (clause instanceof IgnoreEventsClause ignoreEvents) {
                    // Preserve legacy last-writer-wins overwrite of all three ignore flags.
                    ignoreEventEng = ignoreEvents.ignoreEng();
                    ignoreEventTac = ignoreEvents.ignoreTac();
                    ignoreEventSci = ignoreEvents.ignoreSci();
                }
            }
        }

        // Phase 3: Critical rating multiplier deltas in slot order and left-to-right clause order.
        for (int slot = 0; slot < 3; slot++) {
            SpecialAbility ability = switch (slot) {
                case 0 -> active1 ? ability1 : null;
                case 1 -> active2 ? ability2 : null;
                default -> active3 ? ability3 : null;
            };
            if (ability == null) {
                continue;
            }
            for (Clause clause : ability.clauses) {
                if (clause instanceof CriticalRatingClause crit) {
                    eventCritMultiplier += crit.eventMultiplier() - 1.0d;
                    engCritMultiplier += crit.engMultiplier() - 1.0d;
                    tacCritMultiplier += crit.tacMultiplier() - 1.0d;
                    sciCritMultiplier += crit.sciMultiplier() - 1.0d;
                }
            }
        }

        return new Effects(
                bonusEng,
                bonusTac,
                bonusSci,
                ignoreEventEng,
                ignoreEventTac,
                ignoreEventSci,
                eventCritMultiplier,
                engCritMultiplier,
                tacCritMultiplier,
                sciCritMultiplier);
    }

    /** Aggregated scoring effects returned across the package-private Solver seam. */
    record Effects(
            int bonusEng,
            int bonusTac,
            int bonusSci,
            boolean ignoreEventEng,
            boolean ignoreEventTac,
            boolean ignoreEventSci,
            double eventCritMultiplier,
            double engCritMultiplier,
            double tacCritMultiplier,
            double sciCritMultiplier) {

        static final Effects IDENTITY = new Effects(0, 0, 0, false, false, false, 1.0d, 1.0d, 1.0d, 1.0d);
    }

    private static boolean matchesPerAnyShip(PerAnyShipClause clause, Ship source, Ship target) {
        if (target == null) {
            return false;
        }
        if (source.getRole() == Role.Smc) {
            // Small Craft sources skip Small Craft targets only when marked (Not Small Craft).
            return !(clause.notSmallCraft() && target.getRole() == Role.Smc);
        }
        // Standard Ship sources always skip Small Craft targets.
        return target.getRole() != Role.Smc;
    }

    private static boolean matchesPerShipCategory(PerShipCategoryClause clause, Ship target) {
        if (target == null) {
            return false;
        }
        Role targetRole = target.getRole();
        return targetRole == clause.firstRole()
                || (clause.secondRole() != null && targetRole == clause.secondRole());
    }

    private static Clause parseSingleClause(String text) {
        if (text.isEmpty()) {
            return null;
        }

        Matcher ignoreEvents = IGNORE_EVENTS_PATTERN.matcher(text);
        if (ignoreEvents.matches()) {
            return switch (ignoreEvents.group(1).toLowerCase(Locale.ROOT)) {
                case "eng" -> new IgnoreEventsClause(true, false, false, false);
                case "tac" -> new IgnoreEventsClause(false, true, false, false);
                case "sci" -> new IgnoreEventsClause(false, false, true, false);
                default -> null;
            };
        }

        Matcher ignoreAll = IGNORE_ALL_EVENT_MODIFIERS_PATTERN.matcher(text);
        if (ignoreAll.matches()) {
            boolean notSmallCraft = ignoreAll.group(1) != null;
            return new IgnoreEventsClause(true, true, true, notSmallCraft);
        }

        Matcher crit = CRITICAL_RATING_PATTERN.matcher(text);
        if (crit.matches()) {
            return buildCriticalRatingClause(crit);
        }

        Matcher maintenance = MAINTENANCE_PATTERN.matcher(text);
        if (maintenance.matches()) {
            return buildMaintenanceClause(maintenance);
        }

        Matcher whenAlone = WHEN_ALONE_PATTERN.matcher(text);
        if (whenAlone.matches()) {
            return buildWhenAloneClause(whenAlone);
        }

        Matcher perShip = PER_SHIP_PATTERN.matcher(text);
        if (perShip.matches()) {
            return buildPerShipClause(perShip);
        }

        return null;
    }

    private static Clause buildCriticalRatingClause(Matcher matcher) {
        double value = Double.parseDouble(matcher.group(1));
        String type1 = matcher.group(2).toLowerCase(Locale.ROOT);
        String type2 = matcher.group(3);
        boolean notSmallCraft = matcher.group(4) != null;

        double engValue = 1.0d;
        double tacValue = 1.0d;
        double sciValue = 1.0d;
        double eventValue = 1.0d;

        switch (type1) {
            case "eng" -> engValue = value;
            case "tac" -> tacValue = value;
            case "sci" -> sciValue = value;
            default -> {
                if (type1.startsWith("all")) {
                    engValue = value;
                    tacValue = value;
                    sciValue = value;
                } else if (type1.startsWith("event")) {
                    eventValue = value;
                }
            }
        }

        if (type2 != null) {
            switch (type2.toLowerCase(Locale.ROOT)) {
                case "eng" -> engValue = value;
                case "tac" -> tacValue = value;
                case "sci" -> sciValue = value;
                default -> {
                }
            }
        }

        return new CriticalRatingClause(eventValue, engValue, tacValue, sciValue, notSmallCraft);
    }

    private static Clause buildMaintenanceClause(Matcher matcher) {
        double reduction = Double.parseDouble(matcher.group(1)) / 100.0d;
        String type1 = matcher.group(2);
        String type2 = matcher.group(3);
        boolean notSmallCraft = matcher.group(4) != null;

        String lowerType1 = type1.toLowerCase(Locale.ROOT);
        if (lowerType1.equals("ship") || lowerType1.startsWith("any ")) {
            return new MaintenanceClause(reduction, true, notSmallCraft, null, null);
        }

        Role role1 = parseRole(type1);
        Role role2 = type2 == null ? null : parseRole(type2);
        return new MaintenanceClause(reduction, false, notSmallCraft, role1, role2);
    }

    private static Clause buildWhenAloneClause(Matcher matcher) {
        Integer parsed = parseIntOrNull(matcher.group(1));
        if (parsed == null) {
            return null;
        }
        int value = parsed;
        String type1 = matcher.group(2);
        String type2 = matcher.group(3);

        int engValue = 0;
        int tacValue = 0;
        int sciValue = 0;

        String lowerType1 = type1.toLowerCase(Locale.ROOT);
        switch (lowerType1) {
            case "eng" -> engValue = value;
            case "tac" -> tacValue = value;
            case "sci" -> sciValue = value;
            default -> {
                if (lowerType1.startsWith("all")) {
                    engValue = value;
                    tacValue = value;
                    sciValue = value;
                }
            }
        }

        if (type2 != null) {
            switch (type2.toLowerCase(Locale.ROOT)) {
                case "eng" -> engValue = value;
                case "tac" -> tacValue = value;
                case "sci" -> sciValue = value;
                default -> {
                }
            }
        }

        return new WhenAloneClause(engValue, tacValue, sciValue);
    }

    private static Clause buildPerShipClause(Matcher matcher) {
        Integer parsed = parseIntOrNull(matcher.group(1));
        if (parsed == null) {
            return null;
        }
        int value = parsed;
        String stat1 = matcher.group(2);
        String stat2 = matcher.group(3);
        String type1 = matcher.group(4);
        String type2 = matcher.group(5);
        boolean notSmallCraft = matcher.group(6) != null;

        int engValue = 0;
        int tacValue = 0;
        int sciValue = 0;

        switch (stat1.toLowerCase(Locale.ROOT)) {
            case "all stats" -> {
                engValue = value;
                tacValue = value;
                sciValue = value;
            }
            case "eng" -> engValue = value;
            case "tac" -> tacValue = value;
            case "sci" -> sciValue = value;
            default -> {
            }
        }

        if (stat2 != null) {
            switch (stat2.toLowerCase(Locale.ROOT)) {
                case "eng" -> engValue = value;
                case "tac" -> tacValue = value;
                case "sci" -> sciValue = value;
                default -> {
                }
            }
        }

        if (type1.equalsIgnoreCase("any ship")) {
            return new PerAnyShipClause(engValue, tacValue, sciValue, notSmallCraft);
        }

        Role role1 = parseRole(type1);
        Role role2 = type2 == null ? null : parseRole(type2);
        return new PerShipCategoryClause(engValue, tacValue, sciValue, role1, role2);
    }

    private static Integer parseIntOrNull(String digits) {
        try {
            return Integer.valueOf(digits);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Role parseRole(String text) {
        if (text == null) {
            return Role.None;
        }
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "engship" -> Role.Eng;
            case "tacship" -> Role.Tac;
            case "sciship" -> Role.Sci;
            default -> Role.None;
        };
    }

    private sealed interface Clause permits
            PerAnyShipClause,
            PerShipCategoryClause,
            WhenAloneClause,
            IgnoreEventsClause,
            CriticalRatingClause,
            MaintenanceClause {

        boolean isActive();
    }

    private record PerAnyShipClause(int eng, int tac, int sci, boolean notSmallCraft) implements Clause {
        @Override
        public boolean isActive() {
            return true;
        }
    }

    private record PerShipCategoryClause(int eng, int tac, int sci, Role firstRole, Role secondRole) implements Clause {
        @Override
        public boolean isActive() {
            return true;
        }
    }

    private record WhenAloneClause(int eng, int tac, int sci) implements Clause {
        @Override
        public boolean isActive() {
            return true;
        }
    }

    private record IgnoreEventsClause(
            boolean ignoreEng,
            boolean ignoreTac,
            boolean ignoreSci,
            boolean notSmallCraft) implements Clause {
        @Override
        public boolean isActive() {
            return true;
        }
    }

    private record CriticalRatingClause(
            double eventMultiplier,
            double engMultiplier,
            double tacMultiplier,
            double sciMultiplier,
            boolean notSmallCraft) implements Clause {
        @Override
        public boolean isActive() {
            return true;
        }
    }

    private record MaintenanceClause(
            double reduction,
            boolean anyShip,
            boolean notSmallCraft,
            Role firstRole,
            Role secondRole) implements Clause {
        @Override
        public boolean isActive() {
            return false;
        }
    }

}
