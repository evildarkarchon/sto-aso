/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.RosterCard;
import com.kor.admiralty.beans.RosterCardKind;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.ui.artwork.ShipArtwork;

import java.util.List;

/**
 * Centralizes canonical Roster card display text, Ship Artwork presentation
 * selection, faction label formatting, and STO rarity CSS style-class mapping.
 */
final class RosterCardPresentation {

    static final List<String> ALL_RARITY_STYLE_CLASSES = List.of(
            "rarity-common",
            "rarity-uncommon",
            "rarity-rare",
            "rarity-veryrare",
            "rarity-ultrarare",
            "rarity-epic");

    private RosterCardPresentation() {
    }

    /**
     * Returns the canonical display name for one immutable Roster card.
     *
     * @param card card to present, or {@code null} for an empty slot
     * @return reusable Ship name, {@code "(1x) "}-prefixed One-Time name, or {@code null}
     */
    static String displayName(RosterCard card) {
        if (card == null) {
            return null;
        }
        return card.getKind() == RosterCardKind.ONE_TIME
                ? "(1x) " + card.getShip().getName()
                : card.getShip().getName();
    }

    /**
     * Selects {@link ShipArtwork.Presentation#SPECIFIC} for reusable cards and
     * {@link ShipArtwork.Presentation#GENERIC} for One-Time or absent cards.
     *
     * @param card card to present, or {@code null} for an empty slot
     * @return presentation mode for the card kind
     */
    static ShipArtwork.Presentation artworkPresentation(RosterCard card) {
        return card != null && card.getKind() == RosterCardKind.REUSABLE
                ? ShipArtwork.Presentation.SPECIFIC
                : ShipArtwork.Presentation.GENERIC;
    }

    /**
     * Returns the UI-facing faction label, displaying {@code "Jem'Hadar"} for
     * {@link ShipFaction#JemHadar}.
     *
     * @param faction canonical Ship faction
     * @return human-readable faction label
     */
    static String factionLabel(ShipFaction faction) {
        if (faction == null) {
            return "";
        }
        return faction == ShipFaction.JemHadar ? "Jem'Hadar" : faction.toString();
    }

    /**
     * Maps a Ship rarity onto its Always-Dark STO card foreground style class.
     *
     * @param rarity canonical Ship rarity, or {@code null}
     * @return CSS style class name from {@code fluent-overrides.css}
     */
    static String rarityStyleClass(Rarity rarity) {
        if (rarity == null) {
            return "rarity-common";
        }
        return switch (rarity) {
            case Common, None -> "rarity-common";
            case Uncommon -> "rarity-uncommon";
            case Rare -> "rarity-rare";
            case VeryRare -> "rarity-veryrare";
            case UltraRare -> "rarity-ultrarare";
            case Epic -> "rarity-epic";
        };
    }
}
