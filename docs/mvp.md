# MVP scope

An open-source Android ebook reader whose **reading interactions** match the best commercial readers (tap zones, chrome on demand, typography panel, time-left estimates, highlights and notes), with no store, no account, and no DRM. Your files, your device.

We copy interaction patterns, not trade dress: no Kindle name or logo, no Bookerly or Ember fonts (Amazon-owned, not redistributable). The look is our own, built on the Android glass UI system (see `android-design.md`).

## Who it is for

A reader with DRM-free EPUBs (Standard Ebooks, Gutenberg, Humble, publishers who sell DRM-free, Calibre exports) who wants the polish of a commercial reader without its ecosystem.

## In the MVP

The reader is the product. Everything else exists only to get a book open and back to where you left off.

### Opening books (minimal)
- Open an EPUB from the system file picker, "Open with" from other apps, or share-to.
- Books are copied into app storage on open so positions and annotations survive.
- Launch screen: a plain recent-books list (cover, title, author, progress); tap to resume, swipe to remove. Launching the app with a book in progress goes straight back into it.
- No grid, sorting, search, details sheet or collections yet; the full library moves to post-MVP.

### Reader
- EPUB 2 and EPUB 3 (reflowable), parsed with the Readium Kotlin toolkit and rendered by our own native Compose renderer (see Native renderer below).
- Paginated (slide turn) and continuous scroll modes.
- Tap zones: left edge back, right edge forward, center toggles chrome. Swipe turns. Volume keys turn pages (opt-in).
- Immersive: system bars hidden while reading, shown with chrome.
- Chrome on center tap:
  - top: back, book title, Aa, search, bookmark toggle, more (TOC, notebook, book details);
  - bottom: progress slider with chapter ticks, and a progress line that cycles on tap between *time left in chapter*, *time left in book*, *page x of y*, and *percent*.
- Slider jumps leave a "back to page N" chip until the reader turns a page.
- Reading speed is learned locally from page-turn timing and drives the time-left estimates.
- Position saved continuously; reopening a book returns to the exact spot.

### Aa panel (typography)
- Themes: white, sepia, green, black. Follows system dark mode unless pinned.
- Font: publisher default plus bundled open fonts (Literata, Atkinson Hyperlegible, a serif and a sans with full Latin coverage, OpenDyslexic).
- Size (continuous steps), line spacing (3), margins (3), alignment (left / justified), hyphenation.
- Orientation lock and keep-screen-on.
- Settings are global with an optional per-book override.

### Navigation and annotations
- Table of contents (nested), jumps from TOC and slider.
- Bookmarks.
- Text selection → highlight in four colors, add a note, copy, share quote, search in book, look up.
- Notebook: per-book list of highlights, notes and bookmarks, filterable by type and color; tap to jump.
- Export a book's notebook as Markdown.
- Full-text search in book with result snippets and chapter names.

### Look up
- No bundled dictionary. "Look up" hands the selection to installed dictionary apps through Android's "process text" intent.
- Wikipedia lookup when online (opt-in setting, no tracking).

### App
- Settings: default reading prefs, page-turn options, theme, about/licenses.
- Material 3 Expressive with dynamic color; glass control layer everywhere.
- TalkBack-usable library and reader, font scale up to 200 % in the app chrome.
- No network permission needed except for the optional Wikipedia lookup.
- Distribution: GitHub releases + F-Droid.

## Not in the MVP (ordered by likely next)

1. Full library: cover grid, "Continue reading" hero, sort, search, book details, collections.
2. Position and annotation sync: KOReader sync server (kosync) protocol, then WebDAV / Calibre content server. This is our answer to cross-device sync without an Amazon-style cloud.
3. Tags; OPDS catalog browsing (Standard Ebooks, Gutenberg, Calibre).
4. "Page flip" peek view that browses without losing position.
5. PDF and comics (CBZ); fixed-layout EPUB.
6. DRM-free MOBI / AZW3 import (via libmobi or conversion).
7. More dictionaries (StarDict import), translation.
8. Text-to-speech read-aloud.
9. Tablets / foldables two-page spread; e-ink device mode (no animations, full refresh).

Never: a store, DRM removal, accounts, X-Ray/Word Wise clones that depend on proprietary data, analytics.

## Technical baseline

| Choice | Decision |
| --- | --- |
| Name / package | readerldx / `co.camilo.readerldx` (working name) |
| License | GPL-3.0-or-later |
| Language / UI | Kotlin, Jetpack Compose, Material 3 Expressive |
| Glass | `dev.chrisbanes.haze` per the glass UI system |
| EPUB parsing | Readium Kotlin toolkit 3.4 (`readium-shared` + `readium-streamer`, BSD-3): container, OPF, TOC, resources. No navigator, no WebView |
| EPUB rendering | Native: Jsoup → block model → paragraphs measured with Compose `TextMeasurer` → pages drawn on a `Canvas` |
| Toolchain | AGP 9.5, Gradle 9.9, Kotlin 2.4, compileSdk 37.1, Compose BOM 2026.12 |
| Storage | Room for library, positions, annotations; DataStore for prefs; books in app files dir |
| Min / target SDK | 28 / latest; blur on API 31+, fallback tint below |
| Modules | One `app` module with packages `book` (storage, positions), `render` (parser, paginator, page drawing), `reader`, `shelf`, `ui`; split into Gradle modules when build time or boundaries call for it |
| CI | GitHub Actions: build, unit tests, screenshot tests on emulator |

## Native renderer

Each chapter's XHTML becomes a list of blocks (paragraphs, headings, quotes, list items, images, rules). Each paragraph is measured once at the page width; a page shows a window of its lines, so justification, indents and hyphenation stay exactly as measured. Positions are stored as chapter + block + character, so they survive font and size changes.

**Supported now:** p/div/section, h1–h6, blockquote, ul/ol/li, dl, pre, figure/figcaption, hr, br, img and SVG-wrapped cover images; em/i, strong/b, u, s, sup/sub, small, code; inline `text-align`, `font-style`, `font-weight`, `small-caps`; hyphenation in the book's language; orphan control; headings kept with the next lines.

**Not yet:** publisher stylesheets (classes, `text-indent`, margins, fonts), tables as grids, floats, SVG drawings, MathML, vertical and right-to-left text, footnote pop-ups. Body paragraphs use a first-line indent after another paragraph, by convention, until publisher CSS is applied.

## Risks (from M0)

1. **Glass over the page.** Resolved: the page is plain Compose content, and the glass header and panel blur it like any other screen.
2. **Pagination time.** The whole book is paginated on open, with chapters in parallel. Alice in Wonderland (15 chapters, 215 pages) takes 0.9 s warm and 4.1 s on the first cold open on the emulator. A long novel will be slower. M1 paginates the current chapter first, opens on it, finishes the rest in the background, and caches the result per geometry and style.
3. **Memory.** Every paragraph's layout is kept for the whole book. M1 keeps only nearby chapters' layouts and re-measures on demand.
4. **Page-turn feel.** The pager slide is smooth on the emulator; check on a mid-range device in M1. Interactive page curl is not planned.
5. **CSS coverage.** Books that rely on publisher CSS for meaning (poetry indentation, centered scene breaks by class) render plainly until the CSS subset lands (M2).

## Milestones

| | Goal | Done when |
| --- | --- | --- |
| M0 ✅ | Native renderer spike, project skeleton, glass primitives in `ui/common`, theme aligned to the tokens | A test EPUB opens in a paginated page with glass chrome over it, screenshot reviewed light and dark |
| M1 | Reader core: progressive pagination + cache, layout memory window, Room storage, open via "Open with" / share, tap zones, chrome, position persistence, recent list | Read a full novel without leaving the app; position survives process death and relaunch |
| M2 | Aa panel, themes, bundled fonts, publisher CSS subset, progress line, time left, slider with "back to page N" | Every typography change reflows without losing position; time left settles within a chapter |
| M3 | TOC, bookmarks, highlights, notes, notebook, search, look up (process-text handoff) | Every selection action works; notebook exports |
| M4 | Accessibility, polish, F-Droid metadata, 0.1 release | REVIEW.md checklist passes on the reader and every sheet |
