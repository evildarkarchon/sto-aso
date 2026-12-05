/*******************************************************************************
 * Copyright (C) 2026 Dave Kor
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

import java.util.Objects;

/**
 * Immutable domain value representing a Ship's Starship Trait with its
 * canonical name, optional attributes, and optional Markdown description text.
 *
 * @param name        trimmed Starship Trait name, or {@code ""} when absent
 * @param attributes  trimmed trait attributes (such as {@code "Passive"}), or {@code ""}
 * @param description trimmed trait description with {@code \n} line breaks, or {@code ""}
 */
public record StarshipTrait(String name, String attributes, String description) {

    private static final StarshipTrait NONE = new StarshipTrait("", "", "");

    /**
     * Validates non-null components, trims whitespace, and enforces that
     * attributes or description cannot exist without a trait name.
     *
     * @throws NullPointerException     if any component is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank while
     *                                  {@code attributes} or {@code description} is non-blank
     */
    public StarshipTrait {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(attributes, "attributes");
        Objects.requireNonNull(description, "description");
        name = name.trim();
        attributes = attributes.trim();
        description = description.trim();
        if (name.isEmpty() && (!attributes.isEmpty() || !description.isEmpty())) {
            throw new IllegalArgumentException(
                    "StarshipTrait name must not be blank when attributes or description are present");
        }
    }

    /**
     * Returns the shared empty Starship Trait singleton so a Ship's trait is never
     * {@code null}.
     *
     * @return empty Starship Trait with all fields blank
     */
    public static StarshipTrait none() {
        return NONE;
    }

    /**
     * Creates a name-only Starship Trait for unresolved or description-less trait
     * names, returning {@link #none()} for {@code null} or blank input.
     *
     * @param name raw Starship Trait name, or {@code null}
     * @return name-only Starship Trait, or {@link #none()} when blank
     */
    public static StarshipTrait named(String name) {
        if (name == null) {
            return NONE;
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return NONE;
        }
        return new StarshipTrait(trimmed, "", "");
    }

    /**
     * Reports whether this value represents an actual Starship Trait rather than
     * {@link #none()}.
     *
     * @return {@code true} when {@link #name()} is non-empty
     */
    public boolean isPresent() {
        return !name.isEmpty();
    }

    /**
     * Reports whether this Starship Trait carries non-empty attribute metadata.
     *
     * @return {@code true} when {@link #attributes()} is non-empty
     */
    public boolean hasAttributes() {
        return !attributes.isEmpty();
    }

    /**
     * Reports whether this Starship Trait carries a non-empty description body.
     *
     * @return {@code true} when {@link #description()} is non-empty
     */
    public boolean hasDescription() {
        return !description.isEmpty();
    }
}
