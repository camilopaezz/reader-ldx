<img src="assets/icon.svg" width="64" height="64" alt="">

# Lumbre

An open source Android reader for DRM-free EPUBs, built around the reading experience: tap zones, chrome only when you ask for it, a typography panel, time-left estimates learned from your own reading speed, highlights, notes, and full-text search. Browse and download from your own library server over OPDS (Kavita, Komga, Calibre-Web, calibre, BookLore, Jellyfin with its OPDS plugin). No store, no account, no analytics; the app goes online only to reach servers you add, for the opt-in Wikipedia summary, and, in the GitHub build, to look for a new version when it opens, which you can turn off in Settings.

## Features

- Native EPUB renderer (no WebView): Readium parses the book; our own Compose typesetter lays out and draws pages, honouring a subset of publisher CSS.
- Opens instantly on the current chapter and paginates the rest in the background; layouts are cached.
- Themes: white, sepia, green, black, or follow the system. Fonts: Literata, Source Serif 4, Atkinson Hyperlegible, OpenDyslexic, system serif and sans. Size, line spacing, margins, justification, hyphenation; settings per book if you want.
- Progress line under the text: time left in chapter or book, page, or percent. Slider with chapter ticks and "back to page N" after any jump, in both directions.
- Contents, bookmarks, highlights in four colors, notes, and a notebook you can filter and export as Markdown; share any quote as text or as an image card.
- Search the whole book. Look up words offline with imported StarDict dictionaries, in another app, or on Wikipedia.
- Volume-key page turns, orientation lock, keep screen on.
- In English and Spanish, following the system language or, on Android 13 and later, the one you pick for the app.
- Remote libraries: add any OPDS 1.x or 2.0 catalog, browse its folders and groups, search, and download EPUBs into the app. Basic and Digest sign-in; passwords are encrypted with the Android Keystore.

The scope and what comes next are in [docs/mvp.md](docs/mvp.md); the UI system and its overrides in [docs/android-design.md](docs/android-design.md).

## Offline dictionaries

Download a StarDict archive from [FreeDict](https://freedict.org/downloads/) or another source. In **Settings → Look up → Add dictionary**, select a single `.tar.xz`, `.tar.gz`, `.tar.bz2` or `.zip` archive. The reader keeps an offline copy and index. Use the switches to enable dictionaries and the ⋮ menu to reorder or remove them.

Long-press a word and its definition comes up by itself; for a phrase, tap **Look up**. The first matching dictionary shows a preview above Wikipedia. Tap a dictionary to expand or collapse it independently of the sheet. Lookup ignores case and tries the selection without surrounding punctuation. If a dictionary has no matching entry or synonym, the reader uses the EPUB language to try common English and Spanish base forms (for example, *running* → *run* or *hablaron* → *hablar*). Each card shows the matched base form beside the dictionary name. Ambiguous words can have multiple matches. The bundled [Morfologik data](docs/licenses.md#dictionary-morphology) works offline and covers a fixed list of word forms. Other languages and books without language metadata use exact lookup only. Dictionary images and audio are omitted.

## Building

Requires JDK 21 and the Android SDK with platform 37.1.

```sh
./gradlew :app:assembleGithubDebug        # app/build/outputs/apk/github/debug/app-github-debug.apk
./gradlew :app:testGithubDebugUnitTest
```

There are two flavors. `github` is the one on the releases page and can download its own updates (**Settings → Updates**): it checks the APK and saves it in Downloads, where you open it to install. On Android 9 the browser downloads it. `store` is for F-Droid and Google Play, which deliver updates themselves: it has no updater. Neither asks for permission to install packages.

Debug, preview and release builds install side by side, each with its own icon and name: Lumbre (brown) is the release, Lumbre preview is blue with a PREVIEW band, and Lumbre debug is green with a DEBUG band.

Signed APKs are on the [releases page](https://github.com/camilopaezz/reader-ldx/releases). To publish one, raise `versionCode` and set `versionName` in `app/build.gradle.kts`, add `docs/releases/v<version>.md`, and push the tag `v<version>`. The release workflow needs the `ANDROID_SIGNING_KEYSTORE` (base64), `ANDROID_SIGNING_STORE_PASSWORD`, `ANDROID_SIGNING_KEY_ALIAS` and `ANDROID_SIGNING_KEY_PASSWORD` secrets. Tags with a suffix such as `-beta.1` publish as prereleases. Installed copies find the release through the GitHub API: prereleases are offered only to people already on one, and the APK must keep the same signing key.

Minimum Android version: 9 (API 28). Glass blur needs Android 12; older versions get a tinted fallback.

## Where to get books

[Standard Ebooks](https://standardebooks.org), [Project Gutenberg](https://www.gutenberg.org), and any publisher or store that sells DRM-free EPUBs. Files exported from Calibre work too.

## License

GPL-3.0-or-later. Third-party components and fonts: [docs/licenses.md](docs/licenses.md).
