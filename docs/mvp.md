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
- Launch screen: a plain recent-books list (cover, title, author, progress); tap to resume, remove with undo. Launching the app with a book in progress goes straight back into it.
- No grid, sorting, search, details sheet or collections yet; the full library moves to post-MVP.

### Reader
- EPUB 2 and EPUB 3 (reflowable), parsed with the Readium Kotlin toolkit and rendered by our own native Compose renderer (see Native renderer below).
- Paginated with a slide turn (animation can be turned off).
- Tap zones: left edge back, right edge forward, center toggles chrome. Swipe turns. Volume keys turn pages (opt-in).
- Immersive: system bars hidden while reading, shown with chrome.
- Chrome on center tap:
  - top: back, book title (up to two lines), Aa, search;
  - bottom: chapter name, page x of y, progress slider with chapter ticks, Contents, Notebook and the bookmark toggle.
- A quiet progress line under the text cycles on tap between *time left in chapter*, *time left in book*, *page x of y*, *percent* and off.
- Slider, contents, notebook and search jumps leave a "back to page N" chip, shown with the controls, until the reader reads on a few pages. It works both ways: going back leaves a chip to the page the jump had reached. System Back undoes the jump once, then leaves the book.
- Reading speed is learned locally from page-turn timing and drives the time-left estimates. Time left in book leaves out the notes, index, bibliography, glossary and colophon the book declares (EPUB 3 landmarks or `epub:type`, EPUB 2 guide); a general "backmatter" or "appendix" label is not enough, since books put conclusions under them.
- Position saved continuously; reopening a book returns to the exact spot.

### Aa panel (typography)
- Themes: white, sepia, green, black. Follows system dark mode unless pinned.
- Font: bundled open fonts (Literata, Source Serif 4, Atkinson Hyperlegible, OpenDyslexic) plus the system serif and sans. Publisher-embedded fonts are not used yet.
- Size (stepped), line spacing (3), margins (3), alignment (left / justified), hyphenation.
- Orientation lock and keep-screen-on.
- Settings are global with an optional per-book override.

### Navigation and annotations
- Table of contents (nested), jumps from TOC and slider.
- Bookmarks.
- Text selection, within a page or over several (hold the drag past the last or first line to turn the page) → highlight in four colors, add a note, copy, share the quote as text or as an image card, search in book, look up.
- Notebook: per-book list of highlights, notes and bookmarks, filterable by type and color; tap to jump.
- Export a book's notebook as Markdown.
- Full-text search in book with result snippets and chapter names; case, accents and curly or straight quotes don't matter.

### Look up
- Selecting a word opens the "Look up" sheet under it; for a phrase, "Look up" in the menu does. It holds: the selection read aloud (system text-to-speech), offline dictionary entries, its optional Wikipedia summary, one "Ask AI" row, search in the book and on the web.
- Ask AI hands the selection, the passage around it and the book's title to an installed assistant app through Android's "process text" intent. The first pick becomes the default (changeable in Settings, or "Choose each time"); holding the row asks another app once.
- Import StarDict archives in Settings for offline lookup. No dictionary is bundled.
- Wikipedia summary (opt-in setting, off by default): fetched from Wikipedia's REST API in the book's language when a word is looked up, shown with the CC BY-SA credit.

### App
- Settings: default reading prefs, page-turn options, theme, about/licenses.
- Material 3 Expressive with Lumbre colors by default and optional Material You colors on Android 12+; glass control layer everywhere.
- TalkBack-usable library and reader, font scale up to 200 % in the app chrome.
- Network only for library servers the reader adds (see Remote libraries below) and the opt-in Wikipedia summary; nothing else goes online.
- Distribution: GitHub releases + F-Droid.

## Not in the MVP (ordered by likely next)

1. Full library: cover grid, "Continue reading" hero, sort, search, book details, collections.
2. Continuous scroll mode; publisher-embedded fonts.
3. Annotation sync over the Jellyfin plugin, and position sync with other servers (positions sync with Jellyfin, below): KOReader sync server (kosync) protocol, then WebDAV / Calibre content server. This is our answer to cross-device sync without an Amazon-style cloud.
4. Tags. (OPDS catalog browsing shipped as Remote libraries, below.)
5. "Page flip" peek view that browses without losing position.
6. PDF and comics (CBZ); fixed-layout EPUB.
7. DRM-free MOBI / AZW3 import (via libmobi or conversion).
8. Additional dictionary formats and translation.
9. Text-to-speech read-aloud.
10. Tablets / foldables two-page spread; e-ink device mode (no animations, full refresh).

Never: a store, DRM removal, accounts, X-Ray/Word Wise clones that depend on proprietary data, analytics.

## Remote libraries (after the MVP)

Read from a server you run. **Jellyfin** is browsed through its own API. One protocol covers nearly every other self-hosted book server: **OPDS** (1.x Atom and 2.0 JSON).

| Server | Address |
| --- | --- |
| Kavita | the OPDS URL from Settings → 3rd party clients (holds an API key; no username) |
| Komga | `…/opds/v2/catalog` (or `/opds/v1.2/catalog`), Komga email and password |
| Calibre-Web, Calibre-Web Automated | `…/opds`, Basic sign-in |
| calibre content server | `…/opds`, Digest sign-in over http |
| BookLore / Grimmory | `…/api/v1/opds`, OPDS credentials from its settings |
| Jellyfin | the server's own address, such as `http://192.168.1.10:8096`, Jellyfin login. `…/opds` works too where the OPDS plugin is installed |
| Public catalogs | Project Gutenberg (one-tap add), any other OPDS feed |

Audiobookshelf has OPDS only through third-party add-ons.

**What it does:** add a server (address, username, password, optional name; Connect checks the address answers with a catalog). Browse folders (navigation feeds) and OPDS 2 groups, page through long lists, search (OpenSearch descriptions and OPDS 2 templates), open a book's sheet (cover, authors, edition, summary) and download its EPUB. Downloads go into the same content-hash library as imported files, so a book downloaded twice or also imported is one book. Catalog entries already on the device are marked. Non-EPUB files are listed with their format but can't be opened yet.

**How:** `remote/Opds.kt` parses both OPDS versions into one model (own parser on Jsoup and org.json rather than `readium-opds`, which mislabels folders whose first link is a thumbnail, and so the parser runs in JVM unit tests). `remote/Http.kt` is a small `HttpURLConnection` client: Basic auth up front, Digest on challenge, redirects followed by hand so credentials stay with the host the reader typed. `remote/Servers.kt` keeps servers in SharedPreferences with passwords encrypted under an Android Keystore AES-GCM key (a restored backup keeps the servers and asks for passwords again). `remote/RemoteLibrary.kt` caches feeds and covers and runs downloads in an app-wide scope so they survive leaving the screen. Cleartext http is allowed because home servers rarely have certificates; the editor warns when a password would cross the network unencrypted.

**Jellyfin:** an address without `opds` in it is first asked whether it is a Jellyfin (`/System/Info/Public`, no password). `remote/JellyfinClient.kt` signs in and keeps the token in memory; `remote/JellyfinCatalog.kt` turns Jellyfin's answers into the same `Feed`s OPDS gives, so one screen shows both: continue reading, libraries, authors, recently added, and search by title or author. Tested with Jellyfin 12. Book ids match the OPDS plugin's, so a library switched from `…/opds`, or added next to it with the same username, still knows what was downloaded.

**Position sync:** books downloaded from a Jellyfin with the [Lumbre Sync plugin](../jellyfin-plugin/README.md) keep their place across devices (`sync/`). The newest position wins; only turning pages dates one, so opening a book on a stale device changes nothing. The app asks for a newer position each time the book comes to the front and jumps there, with "back to page N" and the controls showing; it sends its own when the book leaves the screen, and a network-bound job sends what couldn't go. A position travels as chapter, block and character with the text it starts at: if that text isn't there it is searched for in the chapter, and failing that the percentage decides. Percentages count text, not pages, so they agree between screens.

**Next:** position sync with other servers. Komga's OPDS 2 feed links a Readium progression endpoint per book, the Jellyfin OPDS fork speaks OPDS Progression 1.0, and BookLore and Kavita speak the KOReader sync protocol (item 3 above).

## Technical baseline

| Choice | Decision |
| --- | --- |
| Name / package | Lumbre / `co.camilo.readerldx` |
| License | GPL-3.0-or-later |
| Language / UI | Kotlin, Jetpack Compose, Material 3 Expressive |
| Glass | `dev.chrisbanes.haze` per the glass UI system |
| EPUB parsing | Readium Kotlin toolkit 3.4 (`readium-shared` + `readium-streamer`, BSD-3): container, OPF, TOC, resources. No navigator, no WebView |
| EPUB rendering | Native: Jsoup → block model → paragraphs measured with Compose `TextMeasurer` → pages drawn on a `Canvas` |
| Toolchain | AGP 9.5, Gradle 9.9, Kotlin 2.4, compileSdk 37.1, Compose BOM 2026.12 |
| Storage | Books, covers and per-book annotation JSON in the app files dir; positions and settings in SharedPreferences; page layouts cached in one checksummed binary file per book, valid for one geometry and style. A database comes with the full library |
| Min / target SDK | 28 / latest; blur on API 31+, fallback tint below |
| Modules | One `app` module with packages `book` (storage, positions), `render` (parser, paginator, page drawing), `reader`, `shelf`, `ui`; split into Gradle modules when build time or boundaries call for it |
| CI | GitHub Actions: build and unit tests. Screenshot tests later |

## Native renderer

Each chapter's XHTML becomes a list of blocks (paragraphs, headings, quotes, list items, images, rules). Each paragraph is measured once at the page width; a page shows a window of its lines, so justification, indents and hyphenation stay exactly as measured. Positions are stored as chapter + block + character, so they survive font and size changes.

**Supported now:** p/div/section, h1–h6, blockquote, ul/ol/li, dl, pre, figure/figcaption, hr, br, img and SVG-wrapped cover images; em/i, strong/b, u, s, sup/sub, small, code; hyphenation in the book's language; orphan control; headings kept with the next lines; links (note calls open the note in a sheet over the page, other book links jump with "back to page N", web and mail links go to their app).

**Publisher CSS subset** (`render/Css.kt`): linked and embedded stylesheets plus inline `style`, matched with Jsoup selectors in specificity order (`@media` blocks other than print are read; other at-rules are skipped). Honoured properties: `display: none`, `text-align`, `text-indent`, `margin` / `margin-*` (top, bottom, left as indent), `font-size` (clamped 0.6–2.5 em), `font-style`, `font-weight`, `font-variant: small-caps`, `page-break-before` / `break-before`. Colors, fonts, line height and floats are ignored on purpose: the reader's own settings win. Paragraphs without a CSS indent get the conventional first-line indent after another paragraph.

**Not yet:** tables as grids, floats, SVG drawings, MathML, vertical and right-to-left text, hiding EPUB 3 footnote asides from the reading flow, publisher fonts.

## Risks (from M0)

1. **Glass over the page.** Resolved: the page is plain Compose content, and the glass header and panel blur it like any other screen.
2. **Pagination time.** Resolved in M1: the current chapter is paginated first and opens immediately (Pride and Prejudice: 0.25 s), the rest follows in parallel (864 pages in 3.1 s on the emulator), and the result is cached per geometry and style so the next open is instant. Since then the page being read shows before its chapter is finished, and only the blocks on it are measured; see [opening a book](performance/2026-12-23-book-open.md).
3. **Memory.** Resolved in M1: page lists hold only line ranges; paragraphs are measured for drawing only as pages show them (plus the next few pages), and kept for the eight most recent chapters.
4. **Page-turn feel.** The pager slide is smooth on the emulator; still to check on a mid-range physical device. Interactive page curl is not planned.
5. **CSS coverage.** The subset above covers headings, scene breaks and poetry indentation in Standard Ebooks and Gutenberg books. Books that lean on floats, tables or absolute positioning still render plainly.

## Milestones

| | Goal | Done when |
| --- | --- | --- |
| M0 ✅ | Native renderer spike, project skeleton, glass primitives in `ui/common`, theme aligned to the tokens | A test EPUB opens in a paginated page with glass chrome over it, screenshot reviewed light and dark |
| M1 ✅ | Reader core: progressive pagination + cache, layout memory window, file storage, open via "Open with" / share, tap zones, chrome, position persistence, recent list | Read a full novel without leaving the app; position survives process death and relaunch |
| M2 ✅ | Aa panel, themes, bundled fonts, publisher CSS subset, progress line, time left, slider with "back to page N" | Every typography change reflows without losing position; time left settles within a chapter |
| M3 ✅ | TOC, bookmarks, highlights, notes, notebook, search, look up (process-text handoff) | Every selection action works; notebook exports |
| M4 ✅ | Accessibility, polish, F-Droid metadata, 0.1 release | REVIEW.md checklist passes on the reader and every sheet |
