/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.cards;

import com.kor.admiralty.beans.StarshipTrait;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.List;

/**
 * Thin JavaFX renderer converting cached {@link StarshipTraitMarkdown} IR into
 * native {@link VBox}/{@link TextFlow}/{@link Text} blocks. Rebuilds children
 * only when the displayed {@link StarshipTrait} changes (ADR-0004, ADR-0009).
 */
final class StarshipTraitTextFlow extends VBox {

    private static final double BASE_LIST_INDENT = 6.0;
    private static final double NESTED_LIST_INDENT_STEP = 16.0;

    private boolean initialized;
    private StarshipTrait renderedTrait;

    StarshipTraitTextFlow() {
        super(3);
        getStyleClass().add("trait-rich-text");
        setMinWidth(0);
    }

    /**
     * Renders {@code trait} into native JavaFX text flows, skipping node
     * reconstruction when the identical {@link StarshipTrait} is already shown.
     *
     * @param trait canonical Starship Trait, or {@code null}
     */
    void setTrait(StarshipTrait trait) {
        StarshipTrait target = trait == null ? StarshipTrait.none() : trait;
        if (initialized && target.equals(renderedTrait)) {
            return;
        }
        initialized = true;
        renderedTrait = target;
        getChildren().clear();

        StarshipTraitMarkdown.TraitDocument doc = StarshipTraitMarkdown.parse(target);
        if (doc.title().isEmpty()) {
            return;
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
        getChildren().add(titleFlow);

        for (StarshipTraitMarkdown.Block block : doc.blocks()) {
            switch (block) {
                case StarshipTraitMarkdown.HeadingBlock heading -> {
                    TextFlow flow = buildTextFlow(heading.spans(), "trait-heading");
                    VBox.setMargin(flow, new Insets(3, 0, 0, 0));
                    getChildren().add(flow);
                }
                case StarshipTraitMarkdown.ParagraphBlock paragraph -> {
                    getChildren().add(buildTextFlow(paragraph.spans(), "trait-body"));
                }
                case StarshipTraitMarkdown.BulletItemBlock bullet -> {
                    String glyph = bullet.depth() == 0 ? "\u2022" : "\u25E6";
                    getChildren().add(createListRow(glyph, bullet.depth(), bullet.spans(), "trait-bullet-row"));
                }
                case StarshipTraitMarkdown.OrderedItemBlock ordered -> {
                    getChildren().add(createListRow(
                            ordered.number() + ".",
                            ordered.depth(),
                            ordered.spans(),
                            "trait-ordered-row"));
                }
            }
        }
    }

    private static HBox createListRow(
            String markerText,
            int depth,
            List<StarshipTraitMarkdown.InlineSpan> spans,
            String rowStyleClass) {
        Label marker = new Label(markerText);
        marker.getStyleClass().add("trait-bullet-dot");
        marker.setMinWidth(Region.USE_PREF_SIZE);

        TextFlow flow = buildTextFlow(spans, "trait-body");
        flow.setMinWidth(0);
        HBox.setHgrow(flow, Priority.ALWAYS);

        HBox row = new HBox(6, marker, flow);
        row.setPadding(new Insets(0, 0, 0, BASE_LIST_INDENT + depth * NESTED_LIST_INDENT_STEP));
        row.getStyleClass().add(rowStyleClass);
        if (depth > 0) {
            row.getStyleClass().add("trait-nested-row");
        }
        return row;
    }

    private static TextFlow buildTextFlow(List<StarshipTraitMarkdown.InlineSpan> spans, String baseStyleClass) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add(baseStyleClass + "-flow");
        for (StarshipTraitMarkdown.InlineSpan span : spans) {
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
