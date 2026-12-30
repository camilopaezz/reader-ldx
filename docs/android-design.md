# Android design

This app follows the Android glass UI system: an opaque content layer and a floating glass control layer. This doc records how each screen maps onto it and every **override** of the system; an override here beats the system.

## Identity

Lumbre uses a sunrise over an open book. The launcher and About share the same transparent mark, with amber (`#FF9549`) and paper (`#FFEDBF`) on dark brown (`#452416`). The launcher reserves one sixth of each edge for adaptive masking. About pairs the 48 dp circular mark with a Literata wordmark at the titleLarge size. The default interface uses cream and burnt orange in light mode, and warm brown and amber in dark mode. On Android 12 and later, the Material You colors switch applies the system palette to the app and, as accents, to the reader controls on the White, Gray and Black pages. It defaults to off and is independent of light and dark mode. The App page follows this palette too; the other page colors and the Sepia and Green controls stay fixed.

## Primitives

`app/src/main/kotlin/co/camilo/readerldx/ui/common/`:
- `PreparingBook.kt`: `PreparingBook`, the one sign that a book is on its way (see Preparing a book), and `AfterDelay`, which holds any other loading indicator back for 250 ms.
- `Glass.kt`: `GlassTokens`, `GlassInputScale`, `GlassEffectKey`, `GlassScaffold` (content slot is the only `hazeSource`; controls are siblings), `GlassSurface`, `ScrollEdgeBand` (gradient scrim, no blur), `LocalBlurAllowed`, `LocalGlassSolid` with `SolidWhileRunning`/`SolidWhileLeaving`, `FloatingHeader` (joined), `FloatingSearchHeader`, `FloatingActionPanel`, `DockPrimaryButton` (the dock's `primaryContainer` pill, used by the shelf and Libraries), `LocalBackdrop`, `LocalFloatingInsets`.
- `GlassSheet.kt`: frosted in-window bottom sheet over the same backdrop; turns solid while the keyboard is open so typed text stays legible.
- `SegmentedGroup.kt`: `SegmentedRow`, `segmentedRowShape`, `SegmentedSectionLabel`, `SegmentedFieldRow` (a field shaped as one segment of a group, label at the start and the value after it, stacked at font scale ≥ 1.5; for forms in sheets).
- `Motion.kt`: the shared transitions, all from `MaterialTheme.motionScheme` (spatial for slide and size, fast effects for alpha): `screenTransition` (screens fade while sliding an eighth of the width, from the end going deeper and from the start going back), `listItemMotion` (list rows fade in and out and slide to their new place), `crossfadeTransition` (one element's states crossfade while its size follows, clipped), `reveal`/`conceal` (a line unfolding into a column). `Morph`, `morph` and `morphContent`: controls that morph into their counterpart on the next screen (see Screen changes).

Buttons morph on press: every Material button passes the Expressive `shapes` (`ButtonDefaults.shapes()`, `IconButtonDefaults.shapes()`, `IconButtonDefaults.toggleableShapes()` for toggles), so its corners tighten while held and spring back on release. Standard icon and text buttons have no container, so only their pressed state layer changes shape. Clickable surfaces that act as buttons (the dock pills, a sheet's ✕) are built on these components instead of `Surface(onClick)`, so they morph too. The animated shape is read at draw time, so a press recomposes nothing beyond the pressed state.

Blur budget (measured in [`docs/performance/2026-12-15-glass-budget.md`](performance/2026-12-15-glass-budget.md)):
- **One switch.** `GlassScaffold` creates its backdrop with `rememberHazeState(blurEnabled = API ≥ 31 && LocalBlurAllowed)`. `LocalBlurAllowed` follows Settings → Appearance → Glass blur (on by default), provided once in `MainActivity`. Blur off, or below API 31, attaches no source and every `GlassSurface` draws its solid `surfaceContainerHigh` fill.
- **One source per screen.** The content slot is the only `hazeSource`, attached only while blur is on and something can sample it: not while the screen is covered (`LocalCovered`: the book under the dictionary), morphing, or drawn solid.
- **One effect per control.** `hazeEffect` appears only in `GlassSurface`, on the capsule itself, with `inputScale = GlassInputScale` and the `GlassEffectKey` semantics mark the glass effect test counts. No progressive blur, no effect on content.
- **Solid while fading.** Glass never fades through partial alpha (a half-transparent blur shows the sharp content through it as doubled text). Screen changes, the dictionary arriving over the book and the catalog's header crossfade wrap their glass in `SolidWhileRunning`; the jump chip and the selection menu grow in and draw solid during their short exit fade (`SolidWhileLeaving` for the menu; the chip stays glass when it slides with the panel); the reader chrome and sheets only slide.

Theme: `ui/theme/Theme.kt` (Lumbre palettes, shapes) and `ui/theme/Type.kt` (Adwaita Sans, token tracking).

Header shape: **Joined** (one capsule holding back icon and title).

## Screens

### Shelf (recent books, MVP stand-in for the library)

| Element | Layer | Recipe |
| --- | --- | --- |
| Large title "Reading" | content | Collapsing large title |
| Recent book rows | content | Segmented group (cover thumbnail as leading, progress as supporting line), remove button with undo snackbar |
| Dictionary and Settings | control | Shared glass icon capsule, top end |
| Open book button | control | Bottom dock, primary action "Open book" |
| Empty state | content | Quiet card + callout explaining where to get DRM-free books |

### Reader

| Element | Layer | Recipe |
| --- | --- | --- |
| Book page | content | Reader page (override below) |
| Progress line (time left, page, percent) | content | Quiet label under the text in the page's text color at 55 %; tap cycles |
| Top chrome (back, title, Aa, search) | control | Floating header, joined, trailing action capsule; the title may take two lines |
| Bottom chrome (chapter, page, slider with chapter ticks on the track, Contents, Notebook, bookmark) | control | Action panel; buttons and labels stack at font scale ≥ 1.5 |
| "Back to page N" | control | Glass chip 12 dp above the bottom chrome, shown only with it; tapping it swaps the two ends of the jump, and its arrow points back or forward through the book; after a search jump it adds previous/next result, which stay in the progress line's band when the chrome hides. Its motion is below (Jump chip motion) |
| Aa panel | control | Glass sheet opening at half height (drag the handle to expand); page color picker (Auto, App, Sepia and Black, with White, Green and Gray unfolding in place under More), size stepper, font cards in their own faces, segmented buttons for layout (radio rows at large scale), toggles |
| Selection menu | control | Glass panel above the selection with teardrop handles, one row of labeled actions: Highlight, Note, Copy, Share, and Look up while its sheet isn't showing (icons alone where the labels would not fit). Highlight marks the text at once in the last color used and swaps the row for a back arrow, the four colors and delete; Share swaps it for Text and Image (the quote as a card). Every level has the same width (up to 320 dp), so the glass never resizes; Back returns to the actions. An opened highlight shows its color as Highlight's icon and its note above the row; stays open after a color is picked; appears once the finger lifts, growing from the selection side (scale, no fade: half-transparent glass shows the page through the blur as doubled text), hidden while a handle or long-press drag is moving, while a page slides, and until a closing sheet has slid away. A selection can run over several pages (override 19): each page shows its own part of the tint, the menu sits by that part, and a handle only shows on the page that holds its end |
| Note editor | control | Glass sheet, solid while typing. Top bar "Add note"/"Edit note" with ✕ (discards) and Save; the quote under a rule in the highlight color, then the note in a card tinted 30 % toward that color. Dragging down saves the draft |
| Footnote | control | Glass sheet opened by tapping a note call: top bar title "Footnote [n]", the note in the book's face, "Go to note" below a divider (jumps there with "Back to page N") |
| Look up sheet | control | Glass sheet at two fifths of the screen, under the selection and its menu, which stay live above it (override 20). Selecting a single word opens it by itself; a passage or an opened highlight has Look up in the menu; the word centered in the book's face with the read-aloud button immediately to its left and no close button, one offline dictionary card (`surfaceContainerHighest`, so it stands off the glass; the first enabled match previews its first meaning under a one-line short name; expanding it shows the full entry and, below dividers, the other matches as name-only rows that unfold independently; resizing the sheet preserves each state), a compact Wikipedia card (opt-in, label and action on one line, license line), then 48 dp segmented rows: Ask AI (the default assistant; with no default, or on a long press, it unfolds in place into the installed apps and "Other app…"), search in the book, search the web. Swiping it down leaves the selection and its menu; tapping the page or Back closes all three |
| Contents | content | Full-screen list, current chapter on `secondaryContainer`, page numbers trailing |
| Notebook | content | Filter chips (type, color), highlight cards (their menu shares the quote as text or as an image), share and save as Markdown |
| Search | content | Floating search header; results as segmented rows with the match in bold |

### Libraries (OPDS servers)

| Element | Layer | Recipe |
| --- | --- | --- |
| Servers | content | Segmented group: library icon, name, host as supporting line, overflow with edit and remove (undo snackbar) |
| Empty state | content | Quiet card naming the servers that work, with an inline "Add Project Gutenberg" text action |
| Add library | control | Bottom dock, primary action |
| Server editor | control | Glass sheet, solid while typing. Top bar "Add library"/"Edit library" with ✕ and Connect (loading indicator while it checks the catalog). Address and optional name as one group of field rows, a footer, and "Where to find it", which unfolds per-server paths as footer lines. Sign-in rows (username, password with show toggle) unfold only when the server answers 401 (the address then gets a check and the cursor moves to the username) or the library already has a sign-in. A `tertiaryContainer` callout unfolds when a password would go over plain http. ✕, drag, scrim and Back cancel |

### Catalog

| Element | Layer | Recipe |
| --- | --- | --- |
| Header | control | Floating header, joined (feed title, server name at the root); search action capsule when the feed can be searched; opens a floating search header |
| Folders | content | Segmented group: folder icon, title, summary or item count, chevron |
| Groups (OPDS 2) | content | Section label per group; "See all" closes the group as its last row |
| Books | content | Segmented rows shaped like the shelf's: cover thumbnail, title, authors, edition when two share a title, then "On this device", a download bar, or "Not available as EPUB" |
| Book sheet | control | Glass sheet: cover, title, authors, edition; one action (Download and read / progress with Cancel / Read); summary with its paragraphs |
| Errors | content | Quiet card with Retry, and Edit library when sign-in failed |

Screen changes morph the controls, like toolbars in iOS. The top bar capsule (the shelf's icon capsule, every screen's joined header or search header) turns into the next screen's top bar capsule. The dock turns into the next screen's dock, and its primary pill into that dock's pill. A control only morphs when the next screen has a counterpart. Each glass capsule's bounds travel on the spatial spec (`sharedBounds` inside a `SharedTransitionLayout` around the screens). Its content keeps the size it has on its own screen and is clipped by the moving capsule, so titles never reflow mid-morph. The leaving capsule fades out on top while the entering one stays opaque and fades its content in, so the pair reads as one solid shape. Glass draws solid while a morph runs, because the overlay has no blur source. The reader and its panes sit outside the screens and don't morph. Cost, measured on a phone at 120 Hz: per-frame work is unchanged, but a morphing screen change runs about 0.5 s instead of about 0.2 s while the spring settles, so it draws about twice as many frames.

Lists on both screens start a group gap (24 dp) below the header, where Settings puts its first section label. Shelf, Settings, Libraries and Catalog change with `screenTransition`; the reader opens without one. Relaunching into a book holds the launch screen until the book is open, so the shelf never flashes by, and loading indicators only appear once a wait passes 250 ms. In the catalog, rows use `listItemMotion`, so opening a folder, searching and loading the next page fade rows across; the header title crossfades as its capsule resizes, the search header crossfades in, and a row's download bar gives way to "On this device". Covers fade in as they arrive; the book sheet's action crossfades between Download, progress and Read; the server editor unfolds its http warning and errors.

The shelf's dock gains a 48 dp Libraries icon button beside "Open book"; the primary gives up width first, so the button stays in the dock at the largest text sizes.

### Preparing a book

From asking for a book (Open book, another app, a shelf row, a catalog) until its first page shows, one capsule says "Preparing book…" beside a loading indicator, in the middle of the screen. `MainActivity` draws it above every screen, so it stays put while the shelf gives way to the reader, or while a book is added over an open one. It appears after 250 ms, fades on the fast effects spec and has no minimum time, so a quick book never shows it. A first page without words, such as a cover, counts as shown once its picture is in. It is a polite live region and lets the rest of the screen keep working. The reader's own indicators only cover later waits: a new font size, or a jump past what is laid out.

Whether it shows follows from the books being added or opened and from whether the open book has shown a page, so failing, leaving the book or opening another needs no clearing. A failure says why in the snackbar, over the open book if there is one.

### Dictionary

Open from the shelf or a Look up card. Back returns to the shelf or the original Look up sheet. In the sheet, each dictionary’s header row carries a short “Open” text action (announced as “Open dictionary”) beside its chevron, like the Wikipedia card’s action, so the action never takes a row of its own.

Jump chip motion (`reader/JumpChip.kt`): a jump grows it in; its ✕, reading on, a selection or a sheet fades it where it is, still saying what it said and taking no taps. With the chrome it slides as one with the progress panel, 12 dp above it all the way; both travel 84 dp further than the panel alone so the chip clears the screen. The results chip travels between the panel and the progress line's band on the panel's own animation, while its way back folds in or out. Label, arrow and "4 of 53" crossfade as the width follows; the position holds the width of the longest one, so the arrows stay put while stepping.

Motion: from the book, the dictionary slides in over the page like a deeper screen, and the book stays composed underneath (ignoring the keyboard), so Back returns to the same Look up sheet without a second lookup. In the sheet the card fades in over “Looking up”, and the other dictionaries and each nested entry unfold with `reveal`/`conceal`. On the dictionary screen, rows use `listItemMotion`; stepping to the previous or next entry slides it that way with `screenTransition`, and typing crossfades it while the previous entry stays up until the next one loads.

| Element | Layer | Recipe |
| --- | --- | --- |
| Search | control | Joined floating search header. Reader panes measure their headers and reserve space above the list with a solid capsule while typing or below 480 dp window height. |
| Dictionary name | content | Section label, or a menu button when several dictionaries are enabled |
| Entry | content | Content card with a headline word, previous and next text buttons, and the full definition. Buttons stack at font scale ≥ 1.5. |
| Recent lookups | content | Up to 20 distinct matched words, newest first, saved locally across books and standalone searches. Rows reopen the source dictionary. Disabled sources are hidden. Remove one with × or confirm Clear all. |
| Suggestions and nearby words | content | A blank search shows only recent lookups, if any. A partial word shows prefix matches in segmented rows. An exact match or a miss shows neighbors in alphabetical order. |
| Setup | content | Quiet card followed by the same dictionary controls as Settings |

### Settings

Floating header, joined. Segmented groups throughout: app theme as radio rows, Appearance (Material You colors and Glass blur, API 31+) as switch rows, reading and Wikipedia options as switch rows, dictionary switches with a menu to reorder or remove each dictionary, an archive picker, about with version and licenses.

## Overrides

1. **Reader page colors.** The page background and text come from the reader theme, not from the reader's own `colorScheme`. White, Sepia, Green, Gray and Black are data colors defined once in `ReaderTheme.kt`; Auto is White or Black by the app's brightness; App takes the outer app scheme's `surface`, `onSurface` and `primary` (paper, ink, links and selection), Material You included. The picker leads with four of them; while folded, More wears the chosen color if it is one it hides. While a book is open, the app's color scheme is derived from the reader theme (light scheme for white/sepia/green, dark for gray/black, the app's own for App, with the surfaces of override 10) so the glass chrome matches the page.
2. **Reader chrome toggles instead of contracting.** In the reader, chrome is hidden by default and shown or hidden by a center tap, with the effects spec for alpha and the spatial spec for a short slide. It does not react to scroll direction. Scroll-edge bands are off in the reader.
3. **Reader typography.** Book text uses the reader's chosen font and size, not the app type scale; the app type scale still governs all chrome.
4. **Page turns don't bounce.** Tap-to-turn animates with `MotionScheme.standard().fastSpatialSpec()` instead of the expressive scheme, so a page never overshoots.
5. **Reader page margins.** Inside the safe area, ignoring bar visibility so the chrome never re-paginates: 16, 28 or 44 dp horizontal (the margins setting), 24 dp top, 40 dp bottom (room for the progress line). Constants in `render/ReaderStyle.kt` and `reader/ReaderScreen.kt`.
6. **Tap zones.** The left and right 30 % of the page turn pages and the middle toggles chrome. While the chrome is visible, any tap on the page hides it.
7. **Highlight colors.** Yellow, blue, pink and orange highlights are data colors per reader theme (`ReaderTheme.highlight`), tuned for contrast with that theme's text, not taken from `colorScheme`.
11. **Link color.** Links in book text, note calls above all, are drawn in a per-theme blue (`ReaderTheme.link`), a data color like the highlights, tuned for contrast with each page color rather than taken from `colorScheme`. The App page uses the app's accent instead.
9. **Our own justification.** The renderer measures paragraphs left-aligned and spreads each justified line itself (`render/Justify.kt`), because the platform's justified layout reports unjustified character positions. Every line but a paragraph's last is justified.
10. **Chrome schemes per page color.** `ReaderTheme.chrome` fits the chrome to the page, so its surfaces never bring another paper's tint. Sepia and Green are tinted papers: they use whole schemes built from their paper and ink (`SepiaColors`, `GreenColors`) and ignore Material You. White, Gray and Black keep the app's accents (Lumbre or Material You) on neutral surfaces that step away from the page color (`onWhitePage`, `onGrayPage`, `onBlackPage`). App uses the app's scheme as it is.
8. **Sheets are glass, not modal.** The Aa panel, note editor, footnote and Look up sheet are `GlassSheet`s drawn in the reader window so the page stays visible and live behind them (a change of size reflows the page as you watch), instead of `ModalBottomSheet`. They slide in and out without fading, for the same reason as the selection menu. They close by tapping the page or dragging down (on the handle, or on content already at its top), or with the top bar's ✕ where present; a half-height sheet follows the finger up or down between half and full height (on the handle or its content) and, on release, settles at whichever a fling points to, else the nearer one.
12. **Text fields in sheets are wells.** `SegmentedFieldRow` fills with `surfaceContainerLowest` (white in light, deepest in dark) instead of a segmented row's `surfaceContainer`, which all but matches a glass sheet's tint in the light theme and left the fields invisible. Focus turns the fill `surfaceContainerHighest`; there is no outline or underline. The label column is 96 sp wide so it grows with the text.
13. **Sheets float inset with a top bar.** Every `GlassSheet` floats `GlassTokens.SheetInset` (8 dp) from the screen edges and above the keyboard, rounded on all corners (`shapes.extraLarge`), with content at `Gutter - SheetInset` inside. Look up uses its own centered heading under the handle. On other sheets the top bar holds a 40 dp tonal ✕ circle (`surfaceContainerHighest`) at the start, the title (`titleMedium`, a heading) and an optional filled confirm button at the end; at font scale ≥ 1.5 the title moves to its own line under the buttons. Confirming lives only in the top bar, never at the bottom of the form.
14. **Glass over text.** Sheets use the stronger `SheetTintAlpha` tint over book text. Edge bands are the system's gradient scrim without blur (opaque at the outer edge, 90 % at the middle).
15. **Reader effect count.** With the chrome open after a jump, the reader draws four effects (title capsule, action capsule, progress panel, "Back to page N" chip), one over the design limit of three. The page only moves under them during a page turn. Budget audit and measurements: [`docs/performance/2026-12-15-glass-budget.md`](performance/2026-12-15-glass-budget.md). Sheets and the progress panel are the large effects that get a measured review.
16. **Docks keep their labels.** The shelf and Libraries docks don't contract on scroll. Their primary pill morphs between screens, and `morphContent` lays its content out at its lookahead size, so an animated label would jump instead of resize. Contraction waits for a morph that follows a resizing pill.
17. **The preparing capsule is filled.** "Preparing book…" fills its glass with `primaryContainer`, like a contained loading indicator. It sits over shelf rows, book text and blank pages, outside any screen's backdrop, and the plain solid glass all but matches the shelf's rows.
18. **Quote cards look like the page.** The image shared from a quote (`reader/QuoteCard.kt`) is a picture, not a screen: it takes the reader theme's page and text colors, the book's font, and a rule in the highlight's color beside the quote, as in the note editor. Sizes are fixed pixels on a 1080 px wide image (`QuoteCardSize`), so the card is the same on every phone and ignores font scale. A short quote gets a square; type steps from 64 down to 40 px to stay within 4:5; after that the card grows up to 4096 px, and only a longer quote is shortened, at a word, with "…" on the card and a toast that says so. Right-to-left quotes put the rule and the attribution on the right. A book without an author shows its title alone. Note calls are left out of the image only (`reader/NoteCalls.kt`), since the note isn't there to read: links the book marks as calls, short linked markers that are also raised, and linked ones in square brackets ("[7]", as Project Gutenberg has them). A bracketed letter or a number from 1000 up goes only when its link names a note, since "[1984]" may be a year. A linked number with neither mark, raise nor brackets, a superscript without a link, and a selected note's own text and leading "[1]" stay. Line breaks follow the book (`reader/QuoteText.kt`): blocks the page sets at most 0.5 em apart follow each other line by line, and a larger gap, a heading, a picture or a new chapter keeps a blank line. Without a gap, a prose paragraph moves its first line in 1.5 em; otherwise the lines are verse, and the rest of one that wraps moves in 1.5 em, so what starts at the edge is always a new verse. A stanza of one line counts as verse when the lines beside it are and are set alike. A paragraph with line breaks of its own is a stanza and keeps a gap around it. Copied and shared text keeps a blank line between blocks. Samples: [`images/quote-cards.png`](images/quote-cards.png).
19. **Selecting across pages.** A drag (long press or handle) held for 0.6 s past the page's text, in the margin below the last line or above the first, turns one page with a haptic tick, and the selection takes in the first word there. It then waits until the finger is back over the text. Each hold turns one page: the finger has to come 24 dp back over the text before it can turn another. The side margins never turn, because lines end there; top and bottom also mean the same in either page direction. Chapter breaks are crossed like any other page. While the book is still being laid out, a hold waits for the page it needs. While part of a selection lies on another page, swiping turns pages and keeps it; one that fits its page still holds the page still. For TalkBack, each handle reads the word at its end and has actions to move it a word on or back and to extend to the next (or, for the start, previous) page.
20. **Look up shares the page.** Unlike the other sheets, Look up has no touch-catching layer behind it (`GlassSheet(modal = false)`), so the menu, the handles and the page keep working: a long press on another word looks that one up in the open sheet. It keeps the system bars hidden, since it comes up while reading. When it would cover the selected text, the page slides up just far enough (`ReaderController.lift`) and back down when the sheet goes; it holds still under a finger. Moving a handle onto more words closes the sheet, and lifting the finger on a single word brings it back. This puts two glass effects on a still page.
