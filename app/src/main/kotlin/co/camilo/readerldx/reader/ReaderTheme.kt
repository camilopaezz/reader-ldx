package co.camilo.readerldx.reader

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.book.ReaderThemeChoice
import co.camilo.readerldx.ui.theme.GreenColors
import co.camilo.readerldx.ui.theme.SepiaColors
import co.camilo.readerldx.ui.theme.onBlackPage
import co.camilo.readerldx.ui.theme.onGrayPage
import co.camilo.readerldx.ui.theme.onWhitePage

/**
 * Page colors (override 1 in docs/android-design.md): data colors defined once here. The chrome's
 * color scheme follows the page too: see [chrome].
 */
enum class ReaderTheme(val label: String, val background: Color, val text: Color, val dark: Boolean) {
    White("White", Color(0xFFFFFFFF), Color(0xFF1C1B1A), false),
    Sepia("Sepia", Color(0xFFF4ECD8), Color(0xFF4A3B2C), false),
    Green("Green", Color(0xFFD5E8D4), Color(0xFF1F2E21), false),
    /** Dark without the glare of white on pure black, for dim rooms that aren't pitch dark. */
    Gray("Gray", Color(0xFF222222), Color(0xFFD9D6D0), true),
    Black("Black", Color(0xFF000000), Color(0xFFD4D2CE), true);

    /**
     * The chrome's colors on this page (override 10), given the [app]'s scheme in light or dark to match [dark].
     * Tinted papers have a whole scheme of their own; neutral ones keep the app's accents, Material You included.
     */
    fun chrome(app: ColorScheme): ColorScheme = when (this) {
        White -> app.onWhitePage()
        Sepia -> SepiaColors
        Green -> GreenColors
        Gray -> app.onGrayPage()
        Black -> app.onBlackPage()
    }

    val rule get() = text.copy(alpha = .3f)
    /** Link text, note calls above all: a quiet blue that keeps its contrast on every page color. */
    val link get() = when (this) {
        White -> Color(0xFF1F5AA8)
        Sepia -> Color(0xFF2E5A8C)
        Green -> Color(0xFF1D5287)
        Gray, Black -> Color(0xFF8AB4F0)
    }
    val selection get() = if (dark) Color(0x995B8FE8) else Color(0x553A78E0)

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
        fun resolve(choice: ReaderThemeChoice, systemDark: Boolean): ReaderTheme = when (choice) {
            ReaderThemeChoice.Auto -> if (systemDark) Black else White
            ReaderThemeChoice.White -> White
            ReaderThemeChoice.Sepia -> Sepia
            ReaderThemeChoice.Green -> Green
            ReaderThemeChoice.Gray -> Gray
            ReaderThemeChoice.Black -> Black
        }
    }
}
