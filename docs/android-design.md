# Android design

This app follows the Android glass UI system: an opaque content layer and a floating glass control layer. This doc records how each screen maps onto it and every **override** of the system; an override here beats the system.

## Primitives

`app/src/main/kotlin/co/camilo/readerldx/ui/common/`:
- `Glass.kt`: `GlassTokens`, `GlassScaffold` (content slot is the only `hazeSource`; controls are siblings), `GlassSurface`, `ScrollEdgeBand`, `FloatingHeader` (joined), `FloatingSearchHeader`, `FloatingActionPanel`, `LocalBackdrop`, `LocalFloatingInsets`.
- `GlassSheet.kt`: frosted in-window bottom sheet over the same backdrop; turns solid while the keyboard is open so typed text stays legible.
- `SegmentedGroup.kt`: `SegmentedRow`, `segmentedRowShape`, `SegmentedSectionLabel`.

Theme: `ui/theme/Theme.kt` (fallback palette, shapes) and `ui/theme/Type.kt` (Adwaita Sans, token tracking).

Header shape: **Joined** (one capsule holding back icon and title).

## Screens

### Shelf (recent books, MVP stand-in for the library)

| Element | Layer | Recipe |
| --- | --- | --- |
| Large title "Reading" | content | Collapsing large title |
| Recent book rows | content | Segmented group (cover thumbnail as leading, progress as supporting line), remove button with undo snackbar |
| Settings button | control | Glass icon capsule, top end |
| Open book button | control | Bottom dock, primary action "Open book" |
| Empty state | content | Quiet card + callout explaining where to get DRM-free books |

### Reader

| Element | Layer | Recipe |
| --- | --- | --- |
| Book page | content | Reader page (override below) |
| Progress line (time left, page, percent) | content | Quiet label under the text in the page's text color at 55 %; tap cycles |
| Top chrome (back, title, Aa, search) | control | Floating header, joined, trailing action capsule; the title may take two lines |
| Bottom chrome (chapter, page, slider with chapter ticks on the track, Contents, Notebook, bookmark) | control | Action panel; buttons and labels stack at font scale ≥ 1.5 |
| "Back to page N" | control | Glass chip 12 dp above the bottom chrome; after a search jump it adds previous/next result |
| Aa panel | control | Glass sheet opening at half height (drag the handle to expand); theme swatches, size stepper, font cards in their own faces, segmented buttons for layout (radio rows at large scale), toggles |
| Selection menu | control | Glass panel above the selection with teardrop handles: color swatches and delete on top, labeled actions below; stays open after a color is picked; appears once the finger lifts, growing from the selection side (scale, no fade: half-transparent glass shows the page through the blur as doubled text), hidden while a handle or long-press drag is moving and until a closing sheet has slid away |
| Note editor | control | Glass sheet, solid while typing |
| Footnote | control | Glass sheet opened by tapping a note call: title "Footnote [n]", the note in the book's face, "Go to note" below a divider (jumps there with "Back to page N") |
| Look up sheet | control | Glass sheet at half height so the selected word stays in view; the word in the book's face with a read-aloud button, a compact Wikipedia card (opt-in, label and action on one line, license line), then 48 dp segmented rows: Ask AI (the default assistant; with no default, or on a long press, it unfolds in place into the installed apps and "Other app…"), search in the book, search the web; closing returns to the selection menu |
| Contents | content | Full-screen list, current chapter on `secondaryContainer`, page numbers trailing |
| Notebook | content | Filter chips (type, color), highlight cards, share and save as Markdown |
| Search | content | Floating search header; results as segmented rows with the match in bold |

### Libraries (OPDS servers)

| Element | Layer | Recipe |
| --- | --- | --- |
| Servers | content | Segmented group: library icon, name, host as supporting line, overflow with edit and remove (undo snackbar) |
| Empty state | content | Quiet card naming the servers that work, with an inline "Add Project Gutenberg" text action |
| Add library | control | Bottom dock, primary action |
| Server editor | control | Glass sheet, solid while typing: address with per-server hints, username, password with show toggle, optional name; a `tertiaryContainer` callout when a password would go over plain http; Connect checks the catalog before saving |

### Catalog

| Element | Layer | Recipe |
| --- | --- | --- |
| Header | control | Floating header, joined (feed title, server name at the root); search action capsule when the feed can be searched; opens a floating search header |
| Folders | content | Segmented group: folder icon, title, summary or item count, chevron |
| Groups (OPDS 2) | content | Section label per group; "See all" closes the group as its last row |
| Books | content | Segmented rows shaped like the shelf's: cover thumbnail, title, authors, edition when two share a title, then "On this device", a download bar, or "Not available as EPUB" |
| Book sheet | control | Glass sheet: cover, title, authors, edition; one action (Download and read / progress with Cancel / Read); summary with its paragraphs |
| Errors | content | Quiet card with Retry, and Edit library when sign-in failed |

The shelf's dock gains a 48 dp Libraries icon button beside "Open book"; the primary gives up width first, so the button stays in the dock at the largest text sizes.

### Settings

Floating header, joined. Segmented groups throughout: app theme as radio rows, reading and look-up options as switch rows, about with version and licenses.

## Overrides

1. **Reader page colors.** The page background and text come from the reader theme (white, sepia, green, black), not from `colorScheme`. They are data colors defined once in `ReaderTheme.kt`. While a book is open, the app's color scheme is derived from the reader theme (light scheme for white/sepia/green, dark for black) so the glass chrome matches the page.
2. **Reader chrome toggles instead of contracting.** In the reader, chrome is hidden by default and shown or hidden by a center tap, with the effects spec for alpha and the spatial spec for a short slide. It does not react to scroll direction. Scroll-edge bands are off in the reader.
3. **Reader typography.** Book text uses the reader's chosen font and size, not the app type scale; the app type scale still governs all chrome.
4. **Page turns don't bounce.** Tap-to-turn animates with `MotionScheme.standard().fastSpatialSpec()` instead of the expressive scheme, so a page never overshoots.
5. **Reader page margins.** Inside the safe area, ignoring bar visibility so the chrome never re-paginates: 16, 28 or 44 dp horizontal (the margins setting), 24 dp top, 40 dp bottom (room for the progress line). Constants in `render/ReaderStyle.kt` and `reader/ReaderScreen.kt`.
6. **Tap zones.** The left and right 30 % of the page turn pages and the middle toggles chrome. While the chrome is visible, any tap on the page hides it.
7. **Highlight colors.** Yellow, blue, pink and orange highlights are data colors per reader theme (`ReaderTheme.highlight`), tuned for contrast with that theme's text, not taken from `colorScheme`.
11. **Link color.** Links in book text, note calls above all, are drawn in a per-theme blue (`ReaderTheme.link`), a data color like the highlights, tuned for contrast with each page color rather than taken from `colorScheme`.
9. **Our own justification.** The renderer measures paragraphs left-aligned and spreads each justified line itself (`render/Justify.kt`), because the platform's justified layout reports unjustified character positions. Every line but a paragraph's last is justified.
10. **Sepia chrome scheme.** With the Sepia page, the chrome uses `SepiaColors` (from the paper and ink) instead of dynamic color.
8. **Sheets are glass, not modal.** The Aa panel, note editor, footnote and Look up sheet are `GlassSheet`s drawn in the reader window so the page stays visible and live behind them (a change of size reflows the page as you watch), instead of `ModalBottomSheet`. They slide in and out without fading, for the same reason as the selection menu. They close by tapping the page or dragging down (on the handle, or on content already at its top), never with a close button; a half-height sheet expands to full height on a swipe up from the handle or its content.
