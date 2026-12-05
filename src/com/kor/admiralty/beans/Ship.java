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

import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;

import java.util.Objects;

/**
 * Immutable canonical Ship reference model defining faction, tier, rarity,
 * role, stats, Special Ability, and Starship Trait.
 */
public final class Ship implements Comparable<Ship> {

    private final ShipFaction faction;
    private final Tier tier;
    private final Rarity rarity;
    private final Role role;
    private final String name;
    private final int eng;
    private final int tac;
    private final int sci;
    private final SpecialAbility ability;
    private final StarshipTrait trait;

    /**
     * Creates an immutable canonical Ship.
     *
     * @param faction Ship faction; must not be {@code null}
     * @param tier    Ship tier; must not be {@code null}
     * @param rarity  Ship rarity; must not be {@code null}
     * @param role    Ship role; must not be {@code null}
     * @param name    Ship name; must not be {@code null} or blank
     * @param eng     non-negative Engineering stat
     * @param tac     non-negative Tactical stat
     * @param sci     non-negative Science stat
     * @param ability parsed Special Ability; must not be {@code null}
     * @param trait   canonical Starship Trait; must not be {@code null}
     * @throws NullPointerException     if any reference argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank or any stat is negative
     */
    public Ship(
            ShipFaction faction,
            Tier tier,
            Rarity rarity,
            Role role,
            String name,
            int eng,
            int tac,
            int sci,
            SpecialAbility ability,
            StarshipTrait trait) {
        this.faction = Objects.requireNonNull(faction, "faction");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.rarity = Objects.requireNonNull(rarity, "rarity");
        this.role = Objects.requireNonNull(role, "role");
        String trimmedName = Objects.requireNonNull(name, "name").trim();
        if (trimmedName.isEmpty()) {
            throw new IllegalArgumentException("Ship name must not be blank");
        }
        if (eng < 0) {
            throw new IllegalArgumentException("eng must be non-negative; received " + eng);
        }
        if (tac < 0) {
            throw new IllegalArgumentException("tac must be non-negative; received " + tac);
        }
        if (sci < 0) {
            throw new IllegalArgumentException("sci must be non-negative; received " + sci);
        }
        this.name = trimmedName;
        this.eng = eng;
        this.tac = tac;
        this.sci = sci;
        this.ability = Objects.requireNonNull(ability, "ability");
        this.trait = Objects.requireNonNull(trait, "trait");
    }

    public ShipFaction getFaction() {
        return faction;
    }

    public Tier getTier() {
        return tier;
    }

    public Rarity getRarity() {
        return rarity;
    }

    public Role getRole() {
        return role;
    }

    public String getName() {
        return name;
    }

    /**
     * Derives the expected icon filename for this Ship using the historical
     * filename normalization rules.
     *
     * @return normalized PNG filename
     */
    public String getIconName() {
        return getName().replaceAll("[ \\-]", "_").replaceAll("^Fleet\\s", "").replaceAll("[\\.\\(\\)\\[\\]'\uFFFD]", "")
                + ".png";
    }

    public int getEng() {
        return eng;
    }

    public int getTac() {
        return tac;
    }

    public int getSci() {
        return sci;
    }

    public SpecialAbility getSpecialAbility() {
        return ability;
    }

    /**
     * Returns this Ship's Starship Trait, or {@link StarshipTrait#none()} when absent.
     *
     * @return non-null Starship Trait
     */
    public StarshipTrait getTrait() {
        return trait;
    }

    public boolean hasTrait() {
        return trait.isPresent();
    }

    /**
     * Compares Ships by primary order {@code (tier, rarity, role, name)}, then
     * deterministically breaks ties across all remaining canonical fields so
     * natural ordering is consistent with {@link #equals(Object)}.
     *
     * @param other Ship to compare against; must not be {@code null}
     * @return negative, zero, or positive integer per {@link Comparable#compareTo}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(Ship other) {
        Objects.requireNonNull(other, "other");
        int compare = tier.compareTo(other.tier);
        if (compare != 0) {
            return compare;
        }
        compare = rarity.compareTo(other.rarity);
        if (compare != 0) {
            return compare;
        }
        compare = role.compareTo(other.role);
        if (compare != 0) {
            return compare;
        }
        compare = name.compareTo(other.name);
        if (compare != 0) {
            return compare;
        }
        compare = faction.compareTo(other.faction);
        if (compare != 0) {
            return compare;
        }
        compare = Integer.compare(eng, other.eng);
        if (compare != 0) {
            return compare;
        }
        compare = Integer.compare(tac, other.tac);
        if (compare != 0) {
            return compare;
        }
        compare = Integer.compare(sci, other.sci);
        if (compare != 0) {
            return compare;
        }
        compare = SpecialAbility.compareDeterministic(ability, other.ability);
        if (compare != 0) {
            return compare;
        }
        return compareStarshipTrait(trait, other.trait);
    }

    private static int compareStarshipTrait(StarshipTrait left, StarshipTrait right) {
        int compare = left.name().compareTo(right.name());
        if (compare != 0) {
            return compare;
        }
        compare = left.attributes().compareTo(right.attributes());
        if (compare != 0) {
            return compare;
        }
        return left.description().compareTo(right.description());
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Ship other)) {
            return false;
        }
        return eng == other.eng
                && tac == other.tac
                && sci == other.sci
                && faction == other.faction
                && tier == other.tier
                && rarity == other.rarity
                && role == other.role
                && name.equals(other.name)
                && ability.equals(other.ability)
                && trait.equals(other.trait);
    }

    @Override
    public int hashCode() {
        return Objects.hash(faction, tier, rarity, role, name, eng, tac, sci, ability, trait);
    }

}
