/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.StarshipTrait;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Document;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * JavaFX-free CommonMark 0.33.0 parser producing a cached immutable rich-text IR
 * for {@link StarshipTrait} descriptions (ADR-0004, ADR-0009). Sole production
 * owner of {@code org.commonmark} imports.
 */
final class StarshipTraitMarkdown {

    private static final Parser PARSER = Parser.builder().build();
    private static final Pattern LEGACY_ATX_HEADING = Pattern.compile("(?m)^(#{1,6})(?=[^#\\s])");
    private static final TraitDocument EMPTY_DOCUMENT = new TraitDocument("", "", List.of());
    private static final Map<StarshipTrait, TraitDocument> CACHE = new ConcurrentHashMap<>();

    private StarshipTraitMarkdown() {
    }

    /**
     * One formatted inline run inside a heading, paragraph, or list item.
     *
     * @param text   non-null literal run text
     * @param bold   whether strong emphasis applies
     * @param italic whether emphasis applies
     * @param code   whether inline monospace code styling applies
     */
    record InlineSpan(String text, boolean bold, boolean italic, boolean code) {
        InlineSpan {
            Objects.requireNonNull(text, "text");
        }
    }

    /** Sealed block-level IR rendered sequentially by {@link StarshipTraitTextFlow}. */
    sealed interface Block permits HeadingBlock, ParagraphBlock, BulletItemBlock, OrderedItemBlock {
    }

    /** ATX or Setext heading block. */
    record HeadingBlock(int level, List<InlineSpan> spans) implements Block {
        HeadingBlock {
            spans = List.copyOf(Objects.requireNonNull(spans, "spans"));
        }
    }

    /** Body paragraph block. */
    record ParagraphBlock(List<InlineSpan> spans) implements Block {
        ParagraphBlock {
            spans = List.copyOf(Objects.requireNonNull(spans, "spans"));
        }
    }

    /** Unordered list item at zero-based nesting {@code depth}. */
    record BulletItemBlock(int depth, List<InlineSpan> spans) implements Block {
        BulletItemBlock {
            if (depth < 0) {
                throw new IllegalArgumentException("depth must be non-negative: " + depth);
            }
            spans = List.copyOf(Objects.requireNonNull(spans, "spans"));
        }
    }

    /** Ordered list item carrying its rendered 1-based item {@code number} and nesting {@code depth}. */
    record OrderedItemBlock(int number, int depth, List<InlineSpan> spans) implements Block {
        OrderedItemBlock {
            if (depth < 0) {
                throw new IllegalArgumentException("depth must be non-negative: " + depth);
            }
            spans = List.copyOf(Objects.requireNonNull(spans, "spans"));
        }
    }

    /** Cached immutable representation of one Starship Trait's title, attributes, and parsed body blocks. */
    record TraitDocument(String title, String attributes, List<Block> blocks) {
        TraitDocument {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(attributes, "attributes");
            blocks = List.copyOf(Objects.requireNonNull(blocks, "blocks"));
        }
    }

    /**
     * Parses and caches one canonical {@link StarshipTrait} into an immutable rich-text document.
     *
     * @param trait canonical Starship Trait, or {@code null}
     * @return immutable cached document (empty when trait is {@code null} or absent)
     */
    static TraitDocument parse(StarshipTrait trait) {
        if (trait == null || !trait.isPresent()) {
            return EMPTY_DOCUMENT;
        }
        return CACHE.computeIfAbsent(trait, StarshipTraitMarkdown::compile);
    }

    private static TraitDocument compile(StarshipTrait trait) {
        if (!trait.hasDescription()) {
            return new TraitDocument(trait.name(), trait.attributes(), List.of());
        }
        String normalized = LEGACY_ATX_HEADING.matcher(trait.description()).replaceAll("$1 ");
        Node root = PARSER.parse(normalized);
        List<Block> blocks = new ArrayList<>();
        if (root instanceof Document doc) {
            collectBlocks(doc.getFirstChild(), blocks, 0);
        }
        return new TraitDocument(trait.name(), trait.attributes(), blocks);
    }

    private static void collectBlocks(Node firstSibling, List<Block> out, int listDepth) {
        for (Node current = firstSibling; current != null; current = current.getNext()) {
            if (current instanceof Heading heading) {
                List<InlineSpan> spans = collectInlines(heading);
                if (!spans.isEmpty()) {
                    out.add(new HeadingBlock(heading.getLevel(), spans));
                }
            } else if (current instanceof Paragraph paragraph) {
                List<InlineSpan> spans = collectInlines(paragraph);
                if (!spans.isEmpty()) {
                    out.add(new ParagraphBlock(spans));
                }
            } else if (current instanceof BulletList bulletList) {
                collectBulletList(bulletList, out, listDepth);
            } else if (current instanceof OrderedList orderedList) {
                collectOrderedList(orderedList, out, listDepth);
            } else if (current instanceof BlockQuote quote) {
                collectBlocks(quote.getFirstChild(), out, listDepth);
            } else if (current instanceof FencedCodeBlock fenced) {
                String literal = fenced.getLiteral().stripTrailing();
                if (!literal.isEmpty()) {
                    out.add(new ParagraphBlock(List.of(new InlineSpan(literal, false, false, true))));
                }
            } else if (current instanceof IndentedCodeBlock indented) {
                String literal = indented.getLiteral().stripTrailing();
                if (!literal.isEmpty()) {
                    out.add(new ParagraphBlock(List.of(new InlineSpan(literal, false, false, true))));
                }
            }
        }
    }

    private static void collectBulletList(BulletList list, List<Block> out, int depth) {
        for (Node item = list.getFirstChild(); item != null; item = item.getNext()) {
            if (item instanceof ListItem listItem) {
                collectListItem(listItem, out, depth, -1);
            }
        }
    }

    private static void collectOrderedList(OrderedList list, List<Block> out, int depth) {
        Integer start = list.getMarkerStartNumber();
        int number = start == null ? 1 : start;
        for (Node item = list.getFirstChild(); item != null; item = item.getNext()) {
            if (item instanceof ListItem listItem) {
                collectListItem(listItem, out, depth, number);
                number++;
            }
        }
    }

    private static void collectListItem(ListItem listItem, List<Block> out, int depth, int orderedNumber) {
        List<InlineSpan> itemSpans = new ArrayList<>();
        boolean emittedItem = false;
        for (Node child = listItem.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof BulletList nestedBullet) {
                emittedItem = flushItemSpans(itemSpans, out, depth, orderedNumber, emittedItem);
                collectBulletList(nestedBullet, out, depth + 1);
            } else if (child instanceof OrderedList nestedOrdered) {
                emittedItem = flushItemSpans(itemSpans, out, depth, orderedNumber, emittedItem);
                collectOrderedList(nestedOrdered, out, depth + 1);
            } else {
                List<InlineSpan> childSpans = collectInlines(child);
                if (!childSpans.isEmpty()) {
                    if (!itemSpans.isEmpty()) {
                        itemSpans.add(new InlineSpan("\n", false, false, false));
                    }
                    itemSpans.addAll(childSpans);
                }
            }
        }
        flushItemSpans(itemSpans, out, depth, orderedNumber, emittedItem);
    }

    private static boolean flushItemSpans(
            List<InlineSpan> itemSpans,
            List<Block> out,
            int depth,
            int orderedNumber,
            boolean alreadyEmitted) {
        if (itemSpans.isEmpty()) {
            return alreadyEmitted;
        }
        if (alreadyEmitted) {
            out.add(new ParagraphBlock(itemSpans));
        } else if (orderedNumber >= 0) {
            out.add(new OrderedItemBlock(orderedNumber, depth, itemSpans));
        } else {
            out.add(new BulletItemBlock(depth, itemSpans));
        }
        itemSpans.clear();
        return true;
    }

    private static List<InlineSpan> collectInlines(Node container) {
        List<InlineSpan> spans = new ArrayList<>();
        container.accept(new InlineCollector(spans));
        return spans;
    }

    private static final class InlineCollector extends AbstractVisitor {
        private final List<InlineSpan> out;
        private boolean bold;
        private boolean italic;

        private InlineCollector(List<InlineSpan> out) {
            this.out = out;
        }

        @Override
        public void visit(Text text) {
            String literal = text.getLiteral();
            if (!literal.isEmpty()) {
                out.add(new InlineSpan(literal, bold, italic, false));
            }
        }

        @Override
        public void visit(Code code) {
            String literal = code.getLiteral();
            if (!literal.isEmpty()) {
                out.add(new InlineSpan(literal, bold, italic, true));
            }
        }

        @Override
        public void visit(Emphasis emphasis) {
            boolean previous = italic;
            italic = true;
            visitChildren(emphasis);
            italic = previous;
        }

        @Override
        public void visit(StrongEmphasis strongEmphasis) {
            boolean previous = bold;
            bold = true;
            visitChildren(strongEmphasis);
            bold = previous;
        }

        @Override
        public void visit(SoftLineBreak softLineBreak) {
            out.add(new InlineSpan(" ", bold, italic, false));
        }

        @Override
        public void visit(HardLineBreak hardLineBreak) {
            out.add(new InlineSpan("\n", bold, italic, false));
        }

        @Override
        public void visit(FencedCodeBlock fencedCodeBlock) {
            String literal = fencedCodeBlock.getLiteral().stripTrailing();
            if (!literal.isEmpty()) {
                out.add(new InlineSpan(literal, bold, italic, true));
            }
        }

        @Override
        public void visit(IndentedCodeBlock indentedCodeBlock) {
            String literal = indentedCodeBlock.getLiteral().stripTrailing();
            if (!literal.isEmpty()) {
                out.add(new InlineSpan(literal, bold, italic, true));
            }
        }
    }
}
