# Android design

This app follows the Android glass UI system: an opaque content layer and a floating glass control layer. This doc records how each screen maps onto it and every **override** of the system; an override here beats the system.

## Primitives

`app/src/main/kotlin/co/camilo/readerldx/ui/common/Glass.kt`: `GlassTokens`, `GlassScaffold` (content slot is the only `hazeSource`; controls are siblings), `GlassSurface`, `ScrollEdgeBand`, `FloatingHeader` (joined), `FloatingActionPanel`, `LocalBackdrop`, `LocalFloatingInsets`.

Theme: `ui/theme/Theme.kt` (fallback palette, shapes) and `ui/theme/Type.kt` (Adwaita Sans, token tracking).

Header shape: **Joined** (one capsule holding back icon and title).

## Screens

### Shelf (recent books, MVP stand-in for the library)

| Element | Layer | Recipe |
| --- | --- | --- |
| Large title "Reading" | content | Collapsing large title |
| Recent book rows | content | Segmented group (cover thumbnail as leading, progress as supporting line) |
| Open book button | control | Bottom dock, primary action "Open book" |
| Empty state | content | Quiet card + callout explaining where to get DRM-free books |

### Reader

| Element | Layer | Recipe |
| --- | --- | --- |
| Book page | content | Reader page (override below) |
| Top chrome (back, title, Aa, search, bookmark, more) | control | Floating header, joined, trailing action capsule |
| Bottom chrome (slider, progress line) | control | Action panel |
| "Back to page N" | control | Glass chip 12 dp above the bottom chrome |
| Aa panel | control | Frosted bottom sheet; options inside are segmented groups |
| Selection menu | control | Glass capsule above the selection; selected highlight color uses `secondaryContainer` ring |
| Look up | — | Hands off to installed dictionary apps (process text); no in-app card in the MVP |
| TOC / Notebook / Search results | content | Full screens with segmented groups |

### Settings

Segmented groups throughout; choices are radio rows.

## Overrides

1. **Reader page colors.** The page background and text come from the reader theme (white, sepia, green, black), not from `colorScheme`. They are data colors defined once in `ReaderTheme.kt`. While a book is open, the app's color scheme is derived from the reader theme (light scheme for white/sepia/green, dark for black) so the glass chrome matches the page.
2. **Reader chrome toggles instead of contracting.** In the reader, chrome is hidden by default and shown or hidden by a center tap, with the effects spec for alpha and the spatial spec for a short slide. It does not react to scroll direction. Scroll-edge bands are off in the reader.
3. **Reader typography.** Book text uses the reader's chosen font and size, not the app type scale; the app type scale still governs all chrome.
4. **Page turns don't bounce.** Tap-to-turn animates with `MotionScheme.standard().fastSpatialSpec()` instead of the expressive scheme, so a page never overshoots.
5. **Reader page margins.** Inside the safe area, ignoring bar visibility so the chrome never re-paginates: 28 dp horizontal, 24 dp top, 40 dp bottom (room for the M2 progress line). Constants in `reader/ReaderScreen.kt`.
6. **Tap zones.** The left and right 30 % of the page turn pages and the middle toggles chrome. While the chrome is visible, any tap on the page hides it.
