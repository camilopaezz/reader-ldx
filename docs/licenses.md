# Third-party licenses

readerldx is GPL-3.0-or-later (`LICENSE`). It bundles or links the following.

## Libraries

| Component | License |
| --- | --- |
| Readium Kotlin toolkit 3.4 (`readium-shared`, `readium-streamer`) | BSD-3-Clause |
| Haze | Apache-2.0 |
| Jsoup | MIT |
| AndroidX, Jetpack Compose, Material 3, Kotlin, kotlinx | Apache-2.0 |
| desugar_jdk_libs | GPL-2.0 with Classpath Exception |
| [Morfologik 2.2.0](https://github.com/morfologik/morfologik-stemming) (stemming and FSA) | [BSD-3-Clause](../app/src/main/resources/morphology/Morfologik-LICENSE.txt) |

## Dictionary morphology

The English and Spanish databases in [morphology](../app/src/main/resources/morphology) are adapted from Michal Měchura’s [Lemmatization Lists](https://github.com/michmech/lemmatization-lists/tree/943c9d5f04ed714d9a76970fdb00437e94bb9afb). Both the source lists and the compiled databases are available under the [Open Database License 1.0](../app/src/main/resources/morphology/ODbL-1.0.txt). The databases contain word forms and lemmas. Readers supply their own StarDict definitions.

Normal builds use the checked-in databases. To regenerate them on Linux with JDK 21, Bash, curl and sha256sum, run `tools/morphology/rebuild.sh` from the repository root. The script downloads checksum-pinned inputs, normalizes case, apostrophes and Unicode, groups lemmas by word form, compiles Morfologik automata and verifies every mapping before writing each database.

## Fonts

All bundled fonts are under the SIL Open Font License 1.1 (full text: `LICENSES/OFL-1.1.txt`). Reserved font names are kept intact; the files are unmodified.

| Font | Files in `app/src/main/res/font` | Copyright |
| --- | --- | --- |
| Literata (variable) | `literata*.ttf` | The Literata Project Authors |
| Source Serif 4 (variable) | `sourceserif*.ttf` | Adobe, Reserved Font Name "Source" |
| Atkinson Hyperlegible | `atkinson_*.ttf` | Braille Institute of America |
| OpenDyslexic | `opendyslexic_*.otf` | Abbie Gonzalez, Reserved Font Name "OpenDyslexic" |
| Adwaita Sans (app chrome) | `adwaita_sans_*.ttf` | The Inter Project Authors, GNOME |
