/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.shipfilter;

import javafx.scene.Parent;

import java.util.List;
import java.util.function.Consumer;

/**
 * Test-only bridge allowing visual verification harnesses in sibling test
 * packages to mount the exact production {@link ShipFilterViews} modal dialog
 * content panes without widening production visibility seams.
 */
public final class ShipFilterDialogTestAccess {

    private ShipFilterDialogTestAccess() {
    }

    /** Builds the production Add Ships dialog content pane. */
    public static <E, O> Parent buildAddDialogContent(
            ShipFilterView<E, O> view,
            Consumer<List<E>> onAccept,
            Runnable onCancel) {
        return ShipFilterViews.buildSelectionDialogContent(view, ShipFilterViews.DialogKind.ADD, onAccept, onCancel);
    }

    /** Builds the production Remove Roster Cards dialog content pane. */
    public static <E, O> Parent buildRemoveDialogContent(
            ShipFilterView<E, O> view,
            Consumer<List<E>> onAccept,
            Runnable onCancel) {
        return ShipFilterViews.buildSelectionDialogContent(view, ShipFilterViews.DialogKind.REMOVE, onAccept, onCancel);
    }
}
