# Single-caller UI helpers and `ui.renderers` seam — design decisions

Confirmed in the Round 2 architecture review on 2027-01-02 for Candidate 06 of
`docs/reviews/Architecture review for sto-aso 2.html` (*Internalize
single-caller UI helpers and close `ui.renderers` fields*, tracked under spec
`#90` and implementation tickets `#91`, `#92`, and `#93`).

Domain terms follow `GLOSSARY.md`. Architecture terms follow `/codebase-design`:
module, interface, implementation, depth, seam, adapter, leverage, and locality.

## Problem and evidence

Single-caller Swing helper types lived outside or above their sole callers as
public, largely untested modules, while concrete list renderers exposed internal
Swing component fields and redundant entry points:

- `com.kor.admiralty.ui.components` held three public classes whose sole callers
  lived in other packages: `JColumnList` and `JListComponentAdapter` served only
  `ShipFilterView` for **Starship Trait** lists, and `ExceptionDialog` served
  only `DesktopLaunch`. `JListComponentAdapter` exposed a `protected` list
  field, and neither **Starship Trait** list helper had direct tests for
  cell-height recalculation on resize or visibility changes.
- `ExceptionDialog` embedded layout, stack-trace formatting, and expand/collapse
  toggling directly inside a `JDialog` subclass. Because Gradle executes JUnit
  in headless AWT mode (`-Djava.awt.headless=true`), instantiating `JDialog`
  threw `HeadlessException`, leaving `ExceptionDialog` with zero headless unit
  tests. In addition, `ExceptionDialog` left its stack-trace `JTextArea`
  editable, set a fixed `100 x 100` preferred size directly on `exceptionTextArea`
  instead of its enclosing `JScrollPane` (clipping vertical and horizontal
  scrolling on long stack traces), invoked an overridable `public void setupUI()`
  from its constructor, allocated and immediately discarded an initial
  `new JScrollPane()`, retained an unused three-argument constructor, left its
  `PrintWriter` unclosed, and omitted event-dispatch-thread and null-argument
  validation.
- `com.kor.admiralty.ui.ShipDetailsPanel` was public even though its sole
  production caller was `ShipFilterView` inside
  `com.kor.admiralty.ui.shipfilter`. It exposed nine `protected JLabel` fields
  (read directly by cross-package tests), initialized labels with leftover
  design-time placeholder defaults (`"Cruiser"`, `Tier 1`, `Common`, `"Ability"`,
  `"30m"`) that `ShipFilterView` immediately overwrote, lacked event-thread
  confinement, and had no direct unit tests.
- Inside `com.kor.admiralty.ui.renderers`, `BasicShipCellRenderer` and
  `CustomHTMLEditorKit` were `public` despite having zero references outside
  `ui.renderers`, and `CustomHTMLEditorKit` carried an unused no-arg constructor
  plus unused default-stylesheet accessors. `ShipCellRenderer` and
  `StarshipTraitCellRenderer` duplicated `BasicShipCellRenderer.setShip(Ship)`;
  outside `ui.renderers`, `setShip` was called only by
  `AssignmentPanel.clearShipCards()` with `null`, which behaves identically to
  `setRosterCard(null)`. `UsageCountCellRenderer` declared an unused
  `setUsageRow(ShipUsageRow)` method. All three concrete Swing panel renderers
  (`ShipCellRenderer`, `StarshipTraitCellRenderer`, `UsageCountCellRenderer`)
  were non-`final` and exposed `protected` component fields inspected directly
  by tests rather than through the public Swing component tree.
- `Strings.ShipDetailsPanel` retained unused placeholder constants
  (`DefaultShipName`, `DefaultSpecialAbility`) and `Strings.ExceptionDialog`
  retained four unused legacy error-format constants (`ErrorReading`,
  `ErrorNoMD5`, `ErrorMalformedUrl`, `ErrorInitJAXB`).

## Ship Filter presentation helpers (`ui.shipfilter`)

Move **Ship Filter**'s single-caller Swing helpers privately into
`com.kor.admiralty.ui.shipfilter` so the **Ship Filter** module owns its full
presentation implementation with high locality and no cross-package leaks:

- **Collapse `JColumnList` and `JListComponentAdapter` into `TraitColumnList<E>`**:
  - Replace both public classes in `com.kor.admiralty.ui.components` with one
    package-private `final class TraitColumnList<E> extends JList<E>` inside
    `com.kor.admiralty.ui.shipfilter`:

```java
final class TraitColumnList<E> extends JList<E> {
    TraitColumnList(ListModel<E> model);

    @Override
    public boolean getScrollableTracksViewportWidth();

    void recalculateCellHeightsOn(Component container);
}
```

  - Uses Java 25 pre-`super` validation to enforce
    `Swing.requireEventDispatchThread(...)` (`IllegalStateException`) and
    `Objects.requireNonNull(model, "model")` (`NullPointerException`) before
    `super(model)` runs (avoiding `JList`'s `IllegalArgumentException` on null
    models).
  - Overrides `getScrollableTracksViewportWidth()` to return `true` so wrapped
    HTML **Starship Trait** descriptions fit within the scroll viewport width
    without horizontal scrollbars, and attaches one private `ComponentAdapter`
    to itself cycling `setFixedCellHeight(10)` then `setFixedCellHeight(-1)` on
    `componentResized` and `componentShown`.
  - Exposes package-private `recalculateCellHeightsOn(Component container)`
    (validating EDT and non-null `container`) so `ShipFilterView` registers the
    same recalculator on itself for the `ROSTER_TRAITS` presentation without
    exposing `ComponentAdapter` or `setFixedCellHeight` mechanics.
  - Deletes `JColumnList.java` and `JListComponentAdapter.java`.
- **Internalize `ShipDetailsPanel` into `com.kor.admiralty.ui.shipfilter`**:
  - Relocate `ShipDetailsPanel` from `com.kor.admiralty.ui` into
    `com.kor.admiralty.ui.shipfilter` as a package-private
    `final class ShipDetailsPanel extends JPanel`.
  - Narrow all eleven fields (`artwork`, `pnlStats`, and the nine `JLabel`s) to
    `private final`.
  - Narrow `ShipDetailsPanel(ShipArtwork)` and `setShip(Ship)` to
    package-private, enforce `Swing.requireEventDispatchThread(...)` on both,
    validate non-null `artwork` before `super()`, and finish construction by
    calling `setShip(null)` so the panel always starts cleanly emptied (blank
    icon, empty text labels, `"0"` Eng/Tac/Sci stats) with zero placeholder
    defaults.
  - Preserve generic-only **Ship Artwork** lookup
    (`ShipArtwork.Presentation.GENERIC`) and exact layout so browsing
    **GameData** selection candidates remains offline and accurate.

## Internalized `ExceptionDialog`, headless `Content` seam, and `ui.components` retirement

Relocate `ExceptionDialog` privately beside its sole caller `DesktopLaunch` in
`com.kor.admiralty.ui`, introduce one narrow headless-testable panel seam, fix
its editability and scrolling defects, and permanently retire
`com.kor.admiralty.ui.components`:

```java
final class ExceptionDialog extends JDialog {
    ExceptionDialog(Window window, String errorLabelText, String errorDescription, Throwable cause);

    static final class Content extends JPanel {
        Content(
                String errorLabelText,
                String errorDescription,
                Throwable cause,
                Runnable onClose,
                Consumer<Boolean> onExpandedChanged);
    }
}
```

- **Closed `JDialog` shell (`com.kor.admiralty.ui.ExceptionDialog`)**:
  - Package-private `final class ExceptionDialog extends JDialog` with a single
    package-private four-argument constructor; deletes the unused
    three-argument constructor, overridable `public void setupUI()`, and wasted
    initial `new JScrollPane()`.
  - Uses Java 25 pre-`super` validation (mirroring `ShipUsageFrame`) to enforce
    `Swing.requireEventDispatchThread("construct ExceptionDialog")` and
    `Objects.requireNonNull` on `errorLabelText` and `cause` before calling
    `super(window)`, delegating `null` `errorDescription` normalization to
    `Content`.
  - Preserves exact dialog dimensions (`500 x 140` collapsed, `500 x 240`
    expanded), title (`Strings.ExceptionDialog.TitleError`), `DISPOSE_ON_CLOSE`,
    `setResizable(false)`, `OptionPane.errorIcon`, and button labels
    (`LabelOkay`, `LabelViewError`, `LabelHideError`), wiring `Content`'s
    `onClose` to `this::dispose` and `onExpandedChanged` to toggle dialog height
    between `140` and `240`.
- **Headless-testable content seam (`ExceptionDialog.Content`)**:
  - Package-private `static final class Content extends JPanel` enforcing EDT
    confinement and non-null `errorLabelText`, `cause`, `onClose`, and
    `onExpandedChanged`, normalizing `null` `errorDescription` to `""`.
  - Formats the stack trace via `StringWriter` with a try-with-resources closed
    `PrintWriter`, marks both `errorTextArea` and `exceptionTextArea` read-only
    (`setEditable(false)`), resets caret position to `0`, and moves the
    `100 x 100` preferred size off `exceptionTextArea` onto `exceptionScrollPane`
    (`JScrollPane`) so long multi-frame and nested-cause stack traces scroll
    smoothly instead of clipping.
  - Starts collapsed (`LabelViewError`, stack-trace `JScrollPane` unmounted)
    and toggles mount/unmount, button label (`LabelHideError` /
    `LabelViewError`), `revalidate()`/`repaint()`, and `onExpandedChanged`
    cleanly across repeated clicks; OK invokes `onClose`.
- **Permanent retirement of `com.kor.admiralty.ui.components`**:
  - Once `JColumnList`, `JListComponentAdapter`, and `ExceptionDialog` are
    removed or relocated, delete the empty `src/com/kor/admiralty/ui/components/`
    package directory completely.

## Closed `com.kor.admiralty.ui.renderers` surface and hierarchy

Close `com.kor.admiralty.ui.renderers` down to its four externally consumed
concrete renderers with zero exposed fields, zero `protected` members, and zero
redundant entry points:

- **Closed four-type public surface**: Only `ShipCellRenderer`,
  `StarshipTraitCellRenderer`, `UsageCountCellRenderer`, and
  `RosterCardCellRenderer` remain `public`; all four are `public final` with
  `private final` fields and zero `protected` constructors, methods, or fields.
- **Sealed package-private base class (`BasicShipCellRenderer`)**:
  - Narrowed to package-private
    `sealed abstract class BasicShipCellRenderer extends JPanel implements ListCellRenderer<Ship> permits ShipCellRenderer, StarshipTraitCellRenderer`.
  - Constructor and both `renderShip(...)` overloads tightened from `protected`
    to package-private.
  - Retired `BasicShipCellRenderer.setShip(Ship)`.
- **`ShipCellRenderer` and `AssignmentPanel` cleanup**:
  - Made `public final` with all five Swing fields (`pnlStats`, `lblEng`,
    `lblTac`, `lblSci`, `lblAbility`) narrowed to `private final`, constructor
    initialized via `renderShip(null, ShipArtwork.Presentation.GENERIC, true)`,
    duplicated `setShip(Ship)` deleted, and `renderShip(...)` narrowed to
    package-private.
  - Retains `public void setRosterCard(RosterCard)` as its embedded
    **Assignment** slot seam; `AssignmentPanel.clearShipCards()` now calls
    `setRosterCard(null)` on its three embedded `ShipCellRenderer` slots
    (identical empty-slot rendering).
- **`StarshipTraitCellRenderer` and folded `IsolatedStyleHTMLEditorKit`**:
  - Made `public final` with `lblStarshipTrait` narrowed to `private final`,
    constructor initialized via `renderShip(null, ShipArtwork.Presentation.GENERIC, true)`,
    duplicated `setShip(Ship)` deleted, `renderShip(...)` narrowed to
    package-private, and package-private `renderTraitHtml(StarshipTrait)`
    retained for compiled-HTML cache testing.
  - Deleted standalone public `CustomHTMLEditorKit` (along with its unused
    no-arg constructor and unused `getDefaultStyleSheet`/`setDefaultStyleSheet`
    methods) and folded stylesheet isolation into a `private static final`
    nested `IsolatedStyleHTMLEditorKit extends HTMLEditorKit` holding its
    non-null immutable `StyleSheet`, returning it from `getStyleSheet()`, and
    ignoring `setStyleSheet(StyleSheet)` writes so Swing's shared `AppContext`
    default stylesheet can never be mutated.
- **`UsageCountCellRenderer`**:
  - Made `public final` with `shipRenderer` and `lblUsageCount` narrowed to
    `private final`, and deleted the unused `public void setUsageRow(ShipUsageRow)`
    method.

## `Strings` cleanup

- Deleted unused design-time placeholder constants
  `Strings.ShipDetailsPanel.DefaultShipName` and `DefaultSpecialAbility` while
  retaining `LabelMaintenance`, `LabelTier`, `LabelRarity`, `LabelShipStats`,
  and `LabelSpecialAbility`.
- Deleted unused legacy error constants `Strings.ExceptionDialog.ErrorReading`,
  `ErrorNoMD5`, `ErrorMalformedUrl`, and `ErrorInitJAXB` while retaining
  `TitleError`, `LabelOkay`, `LabelViewError`, `LabelHideError`, and
  `ErrorWriting` (used by `DesktopLaunch`).

## Relationship to prior design decisions, domain docs, and ADRs

- **Updates `docs/design/ship-filter-seam-decisions.md`**: `ShipDetailsPanel`
  and **Starship Trait** list mechanics (`TraitColumnList`) now live
  package-private inside `com.kor.admiralty.ui.shipfilter`; `ShipFilterView` no
  longer depends on `com.kor.admiralty.ui.ShipDetailsPanel` or
  `com.kor.admiralty.ui.components`.
- **Updates `docs/design/application-session-seam-decisions.md` and
  `docs/design/gamedata-seam-decisions.md`**: `ExceptionDialog` is now a
  package-private helper owned directly by `com.kor.admiralty.ui` beside
  `DesktopLaunch`, with a headless-testable `Content` seam, read-only stack
  trace, and scrollable details pane.
- **Updates `docs/design/gamedata-ingestion-seam-decisions.md`**:
  `StarshipTraitCellRenderer` now owns stylesheet isolation privately through
  `IsolatedStyleHTMLEditorKit` rather than standalone `CustomHTMLEditorKit`.
- **Updates `docs/design/domain-enums-seam-decisions.md`**:
  `BasicShipCellRenderer` is now package-private `sealed abstract`, and
  `BasicShipCellRendererTest` exercises `Rarity` colors and the `null`-**Ship**
  fallback through `ShipCellRenderer` rather than a test subclass.
- **Resolves deferred scope in
  `docs/design/admiral-workspace-projection-seam-decisions.md`**: Completes the
  `ShipDetailsPanel` cleanup explicitly deferred out of Candidate 05 (`#85`).
- **`GLOSSARY.md` and ADRs 0001–0003**: Remain unchanged. This work preserves
  ADRs 0001 (data directory beside executable), 0002 (Gradle Kotlin DSL build),
  and 0003 (stable live `ImageIcon` handles for **Ship Artwork**) with no
  conflicts, and introduces no new domain concept or hard-to-reverse
  architectural lock-in requiring an ADR.

## Scope boundaries

Deliberately out of scope for `#90`:

- Visual redesign of `ShipDetailsPanel`, `ExceptionDialog`, **Starship Trait**
  lists, or any cell renderer beyond fixing `ExceptionDialog`'s non-editable
  stack-trace area and `JScrollPane` preferred height.
- Changes to `ShipFilter`, `ShipFilters`, `ShipFilterView`'s public API, or
  `ShipFilterViews`'s named factory methods.
- Changes to `DesktopLaunch`'s error-reporting orchestration, `AppBootstrap`,
  `AppSession`, `Admirals`, **Roster**, **GameData**, or **Ship Artwork**
  acquisition/caching.
- Changes to other Round 2 architecture review candidates (such as
  `DataValidator`).
- Changes to `Strings.ShipSelectionPanel` or unrelated `Strings` namespaces.
- Changes to `GLOSSARY.md` or creating/reopening ADRs.

## Testing, architecture guardrails, and live Swing verification

`ArchitectureTest` permanently enforces all settled Candidate 06 seams:

1. **Closed **Ship Filter** module and retired helpers**
   (`swingShipFilterImplementationStaysInsideItsModule`,
   `shipFilterModuleExposesOnlyItsNamedPublicSeams`,
   `shipFilterHelpersAreInternalizedAndRetiredHelpersRemainAbsent`): enforces
   deletion of `JColumnList`, `JListComponentAdapter`,
   `com.kor.admiralty.ui.ShipDetailsPanel`, and `Strings.ShipDetailsPanel`
   placeholders; locks `ui.shipfilter.ShipDetailsPanel` as package-private
   `final` `JPanel`; and locks `ui.shipfilter.TraitColumnList` as
   package-private `final` `JList` whose sole declared public method is
   `getScrollableTracksViewportWidth`.
2. **Closed `ui.renderers` surface and retired `CustomHTMLEditorKit`**
   (`uiRenderersExposesOnlyClosedFinalRenderersAndRetiresCustomHtmlEditorKit`):
   enforces the sole four `public final` renderers with `private final` fields,
   package-private `sealed abstract BasicShipCellRenderer` permitting only
   `ShipCellRenderer` and `StarshipTraitCellRenderer`, package-private
   `renderShip`, one `private static final` nested `HTMLEditorKit` on
   `StarshipTraitCellRenderer`, zero public/protected fields and zero protected
   constructors or methods across all `ui.renderers` classes and nested types,
   and permanent absence of `CustomHTMLEditorKit`, `setShip`, and `setUsageRow`.
3. **Internalized `ExceptionDialog` and permanent `ui.components` retirement**
   (`exceptionDialogIsInternalizedAndUiComponentsPackageIsRetired`): enforces
   deletion of `src/com/kor/admiralty/ui/components/` and unused
   `Strings.ExceptionDialog` constants, confines `ExceptionDialog` solely to
   `com.kor.admiralty.ui` (sole caller `DesktopLaunch`), locks its single
   four-argument package-private constructor without `setupUI()`, and locks
   `ExceptionDialog` (`JDialog`) and nested `static final Content` (`JPanel`)
   as package-private `final` types.

Headless JUnit behavioral coverage exercises every refactored seam directly:

- `ShipDetailsPanelTest` and `TraitColumnListTest` inside
  `com.kor.admiralty.ui.shipfilter` verify EDT/null guards, clean empty initial
  state, canonical **Ship** population with zero **Ship Artwork** acquisition
  requests, `setShip(null)` clearing, `getScrollableTracksViewportWidth()`, and
  `10 -> -1` `fixedCellHeight` recalculation on resize and visibility events
  both on the list and on attached owning containers.
- `ExceptionDialogTest` inside `com.kor.admiralty.ui` verifies pre-`super`
  EDT/null guards and `HeadlessException` reach on `ExceptionDialog`, plus full
  headless `ExceptionDialog.Content` behavior (error label, description and
  `null`-description normalization, nested-cause stack-trace formatting,
  non-editable description and trace areas, `100 x 100` preferred size on the
  enclosing `JScrollPane` rather than `JTextArea`, natural preferred height
  exceeding `100px` for multi-frame traces, View/Hide Error toggling and
  `onExpandedChanged` callbacks, OK `onClose` dismissal, and EDT/null guards).
- Updated `BasicShipCellRendererTest`, `StarshipTraitCellRendererTest`,
  `UsageCountCellRendererTest`, `ShipArtworkViewsTest`, `ShipUsagePanelTest`,
  and `ShipArtworkFilterLiveTest` assert exclusively through public renderer
  interfaces and the public Swing component hierarchy.

Live non-headless Swing smoke verification (`-Djava.awt.headless=false` on JDK
25, before/after captures in `docs/verification/issue-90/`) confirmed:

- `ExceptionDialog`: collapsed `500 x 140` <-> expanded `500 x 240`, read-only
  description and stack-trace text areas, active vertical/horizontal scrollbars
  scrolling smoothly through a 40-frame nested stack trace (replacing clipped
  non-scrolling output in `master`), and clean disposal on OK.
- `ShipDetailsPanel`: clean empty initial presentation (replacing design-time
  placeholders in `master`), accurate canonical **Ship** selection display with
  offline generic **Ship Artwork**, and full clearing back to `Images.ICON_BLANK`
  on deselection.
- `TraitColumnList`: `getScrollableTracksViewportWidth() == true`, disabled
  horizontal scrollbar, `10 -> -1` cell-height recalculation on window resize
  and `JTabbedPane` tab switches, and visually identical wrapped **Starship
  Trait** presentation before and after refactoring.
