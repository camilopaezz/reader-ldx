package co.camilo.readerldx.render

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import co.camilo.readerldx.R

/** Bundled open fonts for book text (all SIL OFL; see docs/licenses.md). */
enum class ReaderFont(val label: String) {
    Literata("Literata"),
    SourceSerif("Source Serif"),
    Atkinson("Atkinson Hyperlegible"),
    OpenDyslexic("OpenDyslexic"),
    SystemSerif("System serif"),
    SystemSans("System sans"),
}

object ReaderFonts {
    private fun variable(upright: Int, italic: Int) = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).flatMap { weight ->
            listOf(
                Font(upright, weight, FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))),
                Font(italic, weight, FontStyle.Italic, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight), FontVariation.italic(1f))),
            )
        },
    )

    private val literata by lazy { variable(R.font.literata, R.font.literata_italic) }
    private val sourceSerif by lazy { variable(R.font.sourceserif, R.font.sourceserif_italic) }
    private val atkinson by lazy {
        FontFamily(
            Font(R.font.atkinson_regular, FontWeight.Normal), Font(R.font.atkinson_italic, FontWeight.Normal, FontStyle.Italic),
            Font(R.font.atkinson_bold, FontWeight.Bold), Font(R.font.atkinson_bolditalic, FontWeight.Bold, FontStyle.Italic),
        )
    }
    private val openDyslexic by lazy {
        FontFamily(
            Font(R.font.opendyslexic_regular, FontWeight.Normal), Font(R.font.opendyslexic_italic, FontWeight.Normal, FontStyle.Italic),
            Font(R.font.opendyslexic_bold, FontWeight.Bold), Font(R.font.opendyslexic_bolditalic, FontWeight.Bold, FontStyle.Italic),
        )
    }

    fun family(font: ReaderFont): FontFamily = when (font) {
        ReaderFont.Literata -> literata
        ReaderFont.SourceSerif -> sourceSerif
        ReaderFont.Atkinson -> atkinson
        ReaderFont.OpenDyslexic -> openDyslexic
        ReaderFont.SystemSerif -> FontFamily.Serif
        ReaderFont.SystemSans -> FontFamily.SansSerif
    }
}
