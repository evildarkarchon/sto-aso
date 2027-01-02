/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

import javafx.stage.Window;

import java.util.List;

/**
 * Package-private modal selection seam enabling deterministic non-blocking tests
 * of {@link ShipFilterViews} dialog outcomes alongside production JavaFX modal stages.
 */
@FunctionalInterface
interface ShipFilterDialog {

    /**
     * Presents one configured Ship Filter selection view and returns the immutable
     * accepted entries in visible order, or an empty list if cancelled/closed.
     *
     * @param owner   owning JavaFX window, or {@code null}
     * @param content configured selection presentation
     * @param title   action-specific dialog title
     * @param kind    dialog action label and sizing profile
     * @param <E>     entry type
     * @param <O>     ordering type
     * @return immutable accepted entries or empty list
     */
    <E, O> List<E> show(
            Window owner,
            ShipFilterView<E, O> content,
            String title,
            ShipFilterViews.DialogKind kind);
}
