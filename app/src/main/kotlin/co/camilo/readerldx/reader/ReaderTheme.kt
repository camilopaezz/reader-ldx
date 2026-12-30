package co.camilo.readerldx.reader

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.book.ReaderThemeChoice
import co.camilo.readerldx.ui.theme.GreenColors
import co.camilo.readerldx.ui.theme.SepiaColors
import co.camilo.readerldx.ui.theme.onBlackPage
import co.camilo.readerldx.ui.theme.onGrayPage
import co.camilo.readerldx.ui.theme.onWhitePage

/**
 * Page colors (override 1 in docs/android-design.md): data colors defined once here, except the App page's, which
 * come from the app's own color scheme ([fromApp]).
 */
class ReaderTheme private constructor(
    val name: String,
    val background: Color,
    val text: Color,
    val dark: Boolean,
    /** Link text, note calls above all: a quiet blue that keeps its contrast on every fixed page color. */
    val link: Color,
    val selection: Color = if (dark) Color(0x995B8FE8) else Color(0x553A78E0),
    /**
     * The chrome's colors on this page (override 10), given the app's scheme in light or dark to match [dark].
     * Tinted papers have a whole scheme of their own; neutral ones keep the app's accents, Material You included.
     */
    val chrome: (ColorScheme) -> ColorScheme,
) {
    val rule get() = text.copy(alpha = .3f)

    override fun toString() = name

    fun highlight(color: HighlightColor): Color = if (dark) when (color) {
        HighlightColor.Yellow -> Color(0x66B39B1A)
        HighlightColor.Blue -> Color(0x663C6FB0)
        HighlightColor.Pink -> Color(0x66B0446F)
        HighlightColor.Orange -> Color(0x66B8641E)
    } else when (color) {
        HighlightColor.Yellow -> Color(0x99FFD54F)
        HighlightColor.Blue -> Color(0x6699C4FF)
        HighlightColor.Pink -> Color(0x66FF9EC4)
        HighlightColor.Orange -> Color(0x80FFC285)
    }

    /** Solid swatch for pickers. */
    fun swatch(color: HighlightColor): Color = highlight(color).copy(alpha = 1f)

    companion object {
        val White = ReaderTheme("White", Color(0xFFFFFFFF), Color(0xFF1C1B1A), false, Color(0xFF1F5AA8)) { it.onWhitePage() }
        val Sepia = ReaderTheme("Sepia", Color(0xFFF4ECD8), Color(0xFF4A3B2C), false, Color(0xFF2E5A8C)) { SepiaColors }
        val Green = ReaderTheme("Green", Color(0xFFD5E8D4), Color(0xFF1F2E21), false, Color(0xFF1D5287)) { GreenColors }
        /** Dark without the glare of white on pure black, for dim rooms that aren't pitch dark. */
        val Gray = ReaderTheme("Gray", Color(0xFF222222), Color(0xFFD9D6D0), true, Color(0xFF8AB4F0)) { it.onGrayPage() }
        val Black = ReaderTheme("Black", Color(0xFF000000), Color(0xFFD4D2CE), true, Color(0xFF8AB4F0)) { it.onBlackPage() }

        /** Every page whose colors don't depend on the app's. */
        val Fixed = listOf(White, Sepia, Green, Gray, Black)

        /** The App page: the paper, ink and accent of the app around it, so the chrome needs no adapting. */
        fun fromApp(colors: ColorScheme, dark: Boolean) = ReaderTheme(
            "App", colors.surface, colors.onSurface, dark, link = colors.primary,
            selection = colors.primary.copy(alpha = if (dark) .4f else .25f),
        ) { it }

        fun resolve(choice: ReaderThemeChoice, appPage: ReaderTheme): ReaderTheme = when (choice) {
            ReaderThemeChoice.Auto -> if (appPage.dark) Black else White
            ReaderThemeChoice.App -> appPage
            ReaderThemeChoice.White -> White
            ReaderThemeChoice.Sepia -> Sepia
            ReaderThemeChoice.Green -> Green
            ReaderThemeChoice.Gray -> Gray
            ReaderThemeChoice.Black -> Black
        }
    }
}

/** The App page, for its swatch: inside the reader, `MaterialTheme` already holds the open page's colors. */
internal val LocalAppPage = compositionLocalOf<ReaderTheme> { error("No app page colors") }
