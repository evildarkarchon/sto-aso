/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-JVM tests for {@link StarshipTraitMarkdown}'s CommonMark 0.33.0
 * parsing, space-less ATX heading normalization, 2-level nested bullet lists,
 * numbered ordered lists, inline code spans, literal underscore preservation,
 * and per-trait caching.
 */
class StarshipTraitMarkdownTest {

    @Test
    void nullAndEmptyTraitsReturnEmptyDocumentWithoutCachingNull() {
        StarshipTraitMarkdown.TraitDocument fromNull = StarshipTraitMarkdown.parse(null);
        StarshipTraitMarkdown.TraitDocument fromNone = StarshipTraitMarkdown.parse(StarshipTrait.none());

        assertAll(
                () -> assertEquals("", fromNull.title()),
                () -> assertEquals("", fromNull.attributes()),
                () -> assertEquals(List.of(), fromNull.blocks()),
                () -> assertEquals("", fromNone.title()),
                () -> assertEquals("", fromNone.attributes()),
                () -> assertEquals(List.of(), fromNone.blocks()));
    }

    @Test
    void rendersTitleAndAttributesDirectlyEvenWithoutDescription() {
        StarshipTrait nameOnly = StarshipTrait.named("Superweapon Ingenuity");
        StarshipTrait withAttributes = new StarshipTrait("Emergency Response", "Passive", "");

        StarshipTraitMarkdown.TraitDocument nameOnlyDoc = StarshipTraitMarkdown.parse(nameOnly);
        StarshipTraitMarkdown.TraitDocument attrDoc = StarshipTraitMarkdown.parse(withAttributes);

        assertAll(
                () -> assertEquals("Superweapon Ingenuity", nameOnlyDoc.title()),
                () -> assertEquals("", nameOnlyDoc.attributes()),
                () -> assertEquals(List.of(), nameOnlyDoc.blocks()),
                () -> assertEquals("Emergency Response", attrDoc.title()),
                () -> assertEquals("Passive", attrDoc.attributes()),
                () -> assertEquals(List.of(), attrDoc.blocks()));
    }

    @Test
    void normalizesLegacySpacelessAtxHeadingsLikeEnhancedPowerCondensers() {
        StarshipTrait trait = new StarshipTrait(
                "Enhanced Power Condensers",
                "",
                """
                Energy Siphon or Tachyon Beam: Self +Max Shield HP, +Max Power.

                ##Applies Enhanced Power Condensers:
                 * to self: +5 Max All Power Subsystems (does not stack with other Max increases) for 15 sec
                 * to self: +10% Maximum Shield Capacity for 15 sec
                 * Locks out Enhanced Power Condensers for 30 sec""");

        StarshipTraitMarkdown.TraitDocument doc = StarshipTraitMarkdown.parse(trait);

        assertEquals("Enhanced Power Condensers", doc.title());
        assertEquals(5, doc.blocks().size());

        var intro = assertInstanceOf(StarshipTraitMarkdown.ParagraphBlock.class, doc.blocks().get(0));
        assertEquals("Energy Siphon or Tachyon Beam: Self +Max Shield HP, +Max Power.", plainText(intro.spans()));

        var heading = assertInstanceOf(StarshipTraitMarkdown.HeadingBlock.class, doc.blocks().get(1));
        assertEquals(2, heading.level());
        assertEquals("Applies Enhanced Power Condensers:", plainText(heading.spans()));

        var firstBullet = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, doc.blocks().get(2));
        assertEquals(0, firstBullet.depth());
        assertTrue(plainText(firstBullet.spans()).contains("+5 Max All Power Subsystems"));

        var thirdBullet = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, doc.blocks().get(4));
        assertEquals(0, thirdBullet.depth());
        assertEquals("Locks out Enhanced Power Condensers for 30 sec", plainText(thirdBullet.spans()));
    }

    @Test
    void preservesBoldItalicNestedEmphasisAndInlineCodeSpans() {
        StarshipTrait trait = new StarshipTrait(
                "Inline Formatting Probe",
                "Passive",
                "Use **Beam: Overload**, *Cannon: Rapid Fire*, ***both***, and `Subsystem Power` buffs.");

        StarshipTraitMarkdown.TraitDocument doc = StarshipTraitMarkdown.parse(trait);

        assertEquals(1, doc.blocks().size());
        var paragraph = assertInstanceOf(StarshipTraitMarkdown.ParagraphBlock.class, doc.blocks().getFirst());
        assertEquals(
                List.of(
                        new StarshipTraitMarkdown.InlineSpan("Use ", false, false, false),
                        new StarshipTraitMarkdown.InlineSpan("Beam: Overload", true, false, false),
                        new StarshipTraitMarkdown.InlineSpan(", ", false, false, false),
                        new StarshipTraitMarkdown.InlineSpan("Cannon: Rapid Fire", false, true, false),
                        new StarshipTraitMarkdown.InlineSpan(", ", false, false, false),
                        new StarshipTraitMarkdown.InlineSpan("both", true, true, false),
                        new StarshipTraitMarkdown.InlineSpan(", and ", false, false, false),
                        new StarshipTraitMarkdown.InlineSpan("Subsystem Power", false, false, true),
                        new StarshipTraitMarkdown.InlineSpan(" buffs.", false, false, false)),
                paragraph.spans());
    }

    @Test
    void supportsTwoLevelNestedBulletListsLikeDelphicPhasing() {
        StarshipTrait delphicPhasing = new StarshipTrait(
                "Delphic Phasing",
                "",
                "Criticals grant +Energy Res, Delayed Immunity.\n\n"
                        + "When you critically hit gain 1 stack of **Partial Delphic Phasing** (once per 2 seconds):\n\n"
                        + " * Self+ +5 All Energy Damage Resistance Rating per stack of **Partial Delphic Phasing** for 15 sec (Max 10 stacks)\n\n"
                        + " * At 10 stacks of **Partial Delphic Phasing**:\n\n"
                        + "   * Self: Immunity to All Energy Damage for 5 sec\n\n"
                        + "   * Self: Clears all stacks of **Partial Delphic Phasing** and prevents new stacks for 45 sec");

        StarshipTraitMarkdown.TraitDocument doc = StarshipTraitMarkdown.parse(delphicPhasing);

        assertEquals(6, doc.blocks().size());
        assertInstanceOf(StarshipTraitMarkdown.ParagraphBlock.class, doc.blocks().get(0));
        assertInstanceOf(StarshipTraitMarkdown.ParagraphBlock.class, doc.blocks().get(1));

        var outer1 = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, doc.blocks().get(2));
        var outer2 = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, doc.blocks().get(3));
        var inner1 = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, doc.blocks().get(4));
        var inner2 = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, doc.blocks().get(5));

        assertAll(
                () -> assertEquals(0, outer1.depth()),
                () -> assertTrue(plainText(outer1.spans()).startsWith("Self+ +5 All Energy Damage Resistance Rating")),
                () -> assertEquals(0, outer2.depth()),
                () -> assertEquals("At 10 stacks of Partial Delphic Phasing:", plainText(outer2.spans())),
                () -> assertEquals(1, inner1.depth()),
                () -> assertEquals("Self: Immunity to All Energy Damage for 5 sec", plainText(inner1.spans())),
                () -> assertEquals(1, inner2.depth()),
                () -> assertEquals(
                        "Self: Clears all stacks of Partial Delphic Phasing and prevents new stacks for 45 sec",
                        plainText(inner2.spans())),
                () -> assertTrue(inner2.spans().stream()
                        .anyMatch(span -> span.bold() && "Partial Delphic Phasing".equals(span.text()))));
    }

    @Test
    void supportsNumberedOrderedListsWithDefaultAndCustomStartNumbers() {
        StarshipTrait ordered = new StarshipTrait(
                "Ordered Steps",
                "",
                """
                1. Activate **Emergency Power**
                2. Fire `Torpedo: Spread`
                   * Nested bullet under step two

                3. Resume at custom start
                4. Final step""");

        StarshipTraitMarkdown.TraitDocument doc = StarshipTraitMarkdown.parse(ordered);

        assertEquals(5, doc.blocks().size());
        var item1 = assertInstanceOf(StarshipTraitMarkdown.OrderedItemBlock.class, doc.blocks().get(0));
        var item2 = assertInstanceOf(StarshipTraitMarkdown.OrderedItemBlock.class, doc.blocks().get(1));
        var nested = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, doc.blocks().get(2));
        var item3 = assertInstanceOf(StarshipTraitMarkdown.OrderedItemBlock.class, doc.blocks().get(3));
        var item4 = assertInstanceOf(StarshipTraitMarkdown.OrderedItemBlock.class, doc.blocks().get(4));

        assertAll(
                () -> assertEquals(1, item1.number()),
                () -> assertEquals(0, item1.depth()),
                () -> assertEquals("Activate Emergency Power", plainText(item1.spans())),
                () -> assertEquals(2, item2.number()),
                () -> assertEquals(0, item2.depth()),
                () -> assertTrue(item2.spans().stream()
                        .anyMatch(span -> span.code() && "Torpedo: Spread".equals(span.text()))),
                () -> assertEquals(1, nested.depth()),
                () -> assertEquals("Nested bullet under step two", plainText(nested.spans())),
                () -> assertEquals(3, item3.number()),
                () -> assertEquals(0, item3.depth()),
                () -> assertEquals(4, item4.number()),
                () -> assertEquals(0, item4.depth()));
    }

    @Test
    void preservesLiteralUnderscorePlaceholdersAndCachesParsedDocumentPerTrait() {
        StarshipTrait trait = new StarshipTrait(
                "Frontal Assault",
                "",
                """
                +Shield Hardness, +Shield Regen when using Cannon Abilities

                 * +_ Shield Regen per sec to Front Arc

                 * Reduces Damage to Shields by _%""");

        StarshipTraitMarkdown.TraitDocument first = StarshipTraitMarkdown.parse(trait);
        StarshipTraitMarkdown.TraitDocument second = StarshipTraitMarkdown.parse(
                new StarshipTrait(trait.name(), trait.attributes(), trait.description()));

        assertSame(first, second, "Equal StarshipTrait values must share cached immutable IR");
        var bullet1 = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, first.blocks().get(1));
        var bullet2 = assertInstanceOf(StarshipTraitMarkdown.BulletItemBlock.class, first.blocks().get(2));
        assertAll(
                () -> assertEquals("+_ Shield Regen per sec to Front Arc", plainText(bullet1.spans())),
                () -> assertEquals("Reduces Damage to Shields by _%", plainText(bullet2.spans())),
                () -> assertTrue(bullet1.spans().stream().noneMatch(StarshipTraitMarkdown.InlineSpan::italic)),
                () -> assertTrue(bullet2.spans().stream().noneMatch(StarshipTraitMarkdown.InlineSpan::italic)));
    }

    @Test
    void parsesAllShippedGameDataStarshipTraitsCleanly() throws Exception {
        GameData shipped = GameData.load(Path.of("data"));
        List<StarshipTrait> traits = shipped.ships().stream()
                .filter(Ship::hasTrait)
                .map(Ship::getTrait)
                .distinct()
                .toList();
        assertFalse(traits.isEmpty(), "Expected shipped GameData to contain Starship Traits");

        boolean sawEnhancedPowerCondensersHeading = false;
        boolean sawDelphicPhasingNestedBullet = false;

        for (StarshipTrait trait : traits) {
            StarshipTraitMarkdown.TraitDocument doc = StarshipTraitMarkdown.parse(trait);
            assertEquals(trait.name(), doc.title());
            assertEquals(trait.attributes(), doc.attributes());
            if ("Enhanced Power Condensers".equals(trait.name())) {
                sawEnhancedPowerCondensersHeading = doc.blocks().stream()
                        .anyMatch(block -> block instanceof StarshipTraitMarkdown.HeadingBlock heading
                                && heading.level() == 2
                                && plainText(heading.spans()).contains("Applies Enhanced Power Condensers:"));
            }
            if ("Delphic Phasing".equals(trait.name())) {
                sawDelphicPhasingNestedBullet = doc.blocks().stream()
                        .anyMatch(block -> block instanceof StarshipTraitMarkdown.BulletItemBlock bullet
                                && bullet.depth() == 1);
            }
        }

        assertTrue(sawEnhancedPowerCondensersHeading,
                "Shipped Enhanced Power Condensers must normalize ##Applies into a level-2 heading");
        assertTrue(sawDelphicPhasingNestedBullet,
                "Shipped Delphic Phasing must produce depth-1 nested bullets");
    }

    private static String plainText(List<StarshipTraitMarkdown.InlineSpan> spans) {
        StringBuilder builder = new StringBuilder();
        for (StarshipTraitMarkdown.InlineSpan span : spans) {
            builder.append(span.text());
        }
        return builder.toString();
    }
}
