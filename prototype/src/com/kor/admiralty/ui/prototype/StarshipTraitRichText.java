/*
 * THROWAWAY PROTOTYPE CODE (Wayfinder #112) — NOT FOR PRODUCTION MERGE.
 * Implements ADR-0004's CommonMark 0.33.0 -> immutable IR -> JavaFX TextFlow
 * pipeline with legacy space-less ATX heading normalization.
 */
package com.kor.admiralty.ui.prototype;

import com.kor.admiralty.beans.StarshipTrait;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Document;
import org.commonmark.node.Emphasis;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.ListItem;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.parser.Parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Parses {@link StarshipTrait} Markdown into a cached immutable IR and renders
 * native JavaFX {@link VBox}/{@link TextFlow}/{@link Text} nodes without WebView.
 */
public final class StarshipTraitRichText {

    private static final Parser PARSER = Parser.builder().build();
    private static final Pattern LEGACY_ATX_HEADING = Pattern.compile("(?m)^(#{1,6})(?=[^#\\s])");
    private static final Map<StarshipTrait, TraitDocument> CACHE = new ConcurrentHashMap<>();

    private StarshipTraitRichText() {
    }

    public record InlineSpan(String text, boolean bold, boolean italic, boolean code) {
    }

    public sealed interface Block permits HeadingBlock, ParagraphBlock, BulletItemBlock {
    }

    public record HeadingBlock(int level, List<InlineSpan> spans) implements Block {
    }

    public record ParagraphBlock(List<InlineSpan> spans) implements Block {
    }

    public record BulletItemBlock(List<InlineSpan> spans) implements Block {
    }

    public record TraitDocument(String title, String attributes, List<Block> blocks) {
    }

    public static TraitDocument parse(StarshipTrait trait) {
        if (trait == null || !trait.isPresent()) {
            return new TraitDocument("", "", List.of());
        }
        return CACHE.computeIfAbsent(trait, StarshipTraitRichText::compile);
    }

    private static TraitDocument compile(StarshipTrait trait) {
        if (!trait.hasDescription()) {
            return new TraitDocument(trait.name(), trait.attributes(), List.of());
        }
        String normalized = LEGACY_ATX_HEADING.matcher(trait.description()).replaceAll("$1 ");
        org.commonmark.node.Node root = PARSER.parse(normalized);
        List<Block> blocks = new ArrayList<>();
        if (root instanceof Document doc) {
            collectBlocks(doc.getFirstChild(), blocks);
        }
        return new TraitDocument(trait.name(), trait.attributes(), List.copyOf(blocks));
    }

    private static void collectBlocks(org.commonmark.node.Node node, List<Block> out) {
        for (org.commonmark.node.Node current = node; current != null; current = current.getNext()) {
            if (current instanceof Heading heading) {
                out.add(new HeadingBlock(heading.getLevel(), collectInlines(heading)));
            } else if (current instanceof Paragraph paragraph) {
                out.add(new ParagraphBlock(collectInlines(paragraph)));
            } else if (current instanceof BulletList || current instanceof OrderedList) {
                for (org.commonmark.node.Node item = current.getFirstChild(); item != null; item = item.getNext()) {
                    if (item instanceof ListItem listItem) {
                        List<InlineSpan> spans = new ArrayList<>();
                        for (org.commonmark.node.Node child = listItem.getFirstChild(); child != null; child = child.getNext()) {
                            if (!spans.isEmpty()) {
                                spans.add(new InlineSpan("\n", false, false, false));
                            }
                            spans.addAll(collectInlines(child));
                        }
                        if (!spans.isEmpty()) {
                            out.add(new BulletItemBlock(List.copyOf(spans)));
                        }
                    }
                }
            }
        }
    }

    private static List<InlineSpan> collectInlines(org.commonmark.node.Node container) {
        List<InlineSpan> spans = new ArrayList<>();
        InlineCollector collector = new InlineCollector(spans);
        container.accept(collector);
        return List.copyOf(spans);
    }

    private static final class InlineCollector extends AbstractVisitor {
        private final List<InlineSpan> out;
        private boolean bold;
        private boolean italic;

        private InlineCollector(List<InlineSpan> out) {
            this.out = out;
        }

        @Override
        public void visit(org.commonmark.node.Text text) {
            out.add(new InlineSpan(text.getLiteral(), bold, italic, false));
        }

        @Override
        public void visit(Code code) {
            out.add(new InlineSpan(code.getLiteral(), bold, italic, true));
        }

        @Override
        public void visit(Emphasis emphasis) {
            boolean prev = italic;
            italic = true;
            visitChildren(emphasis);
            italic = prev;
        }

        @Override
        public void visit(StrongEmphasis strongEmphasis) {
            boolean prev = bold;
            bold = true;
            visitChildren(strongEmphasis);
            bold = prev;
        }

        @Override
        public void visit(SoftLineBreak softLineBreak) {
            out.add(new InlineSpan(" ", bold, italic, false));
        }

        @Override
        public void visit(HardLineBreak hardLineBreak) {
            out.add(new InlineSpan("\n", bold, italic, false));
        }
    }

    /**
     * Renders a parsed {@link StarshipTrait} into native Fluent JavaFX nodes.
     */
    public static VBox render(StarshipTrait trait) {
        VBox box = new VBox(3);
        box.getStyleClass().add("trait-rich-text");
        TraitDocument doc = parse(trait);
        if (doc.title().isEmpty()) {
            return box;
        }

        TextFlow titleFlow = new TextFlow();
        titleFlow.getStyleClass().add("trait-title-flow");
        Text titleText = new Text(doc.title());
        titleText.getStyleClass().add("trait-title");
        titleFlow.getChildren().add(titleText);
        if (!doc.attributes().isEmpty()) {
            Text attrText = new Text("  (" + doc.attributes() + ")");
            attrText.getStyleClass().add("trait-attr");
            titleFlow.getChildren().add(attrText);
        }
        box.getChildren().add(titleFlow);

        for (Block block : doc.blocks()) {
            switch (block) {
                case HeadingBlock h -> {
                    TextFlow flow = buildTextFlow(h.spans(), "trait-heading");
                    VBox.setMargin(flow, new Insets(3, 0, 0, 0));
                    box.getChildren().add(flow);
                }
                case ParagraphBlock p -> {
                    TextFlow flow = buildTextFlow(p.spans(), "trait-body");
                    box.getChildren().add(flow);
                }
                case BulletItemBlock b -> {
                    Label bullet = new Label("•");
                    bullet.getStyleClass().add("trait-bullet-dot");
                    TextFlow flow = buildTextFlow(b.spans(), "trait-body");
                    HBox.setHgrow(flow, Priority.ALWAYS);
                    HBox row = new HBox(6, bullet, flow);
                    row.setPadding(new Insets(0, 0, 0, 6));
                    row.getStyleClass().add("trait-bullet-row");
                    box.getChildren().add(row);
                }
            }
        }
        return box;
    }

    private static TextFlow buildTextFlow(List<InlineSpan> spans, String baseStyleClass) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add(baseStyleClass + "-flow");
        for (InlineSpan span : spans) {
            Text text = new Text(span.text());
            text.getStyleClass().add(baseStyleClass);
            if (span.bold()) {
                text.getStyleClass().add("trait-bold");
            }
            if (span.italic()) {
                text.getStyleClass().add("trait-italic");
            }
            if (span.code()) {
                text.getStyleClass().add("trait-code");
            }
            flow.getChildren().add(text);
        }
        return flow;
    }
}
