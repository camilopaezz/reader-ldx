package co.camilo.readerldx.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import co.camilo.readerldx.ui.theme.DarkColors
import co.camilo.readerldx.ui.theme.LightColors
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderThemeTest {
    private fun contrast(a: Color, b: Color): Float {
        val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
        return (high + .05f) / (low + .05f)
    }

    @Test
    fun `chrome text is readable on every page color`() {
        for (theme in ReaderTheme.entries) {
            val c = theme.chrome(if (theme.dark) DarkColors else LightColors)
            val surfaces = listOf(
                c.surface, c.surfaceContainerLowest, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh, c.surfaceContainerHighest,
            )
            val pairs = surfaces.flatMap { s -> listOf(c.onSurface to s, c.onSurfaceVariant to s, c.primary to s) } + listOf(
                c.onPrimary to c.primary, c.onPrimaryContainer to c.primaryContainer,
                c.onSecondaryContainer to c.secondaryContainer, c.inverseOnSurface to c.inverseSurface, c.inversePrimary to c.inverseSurface,
            )
            for ((text, surface) in pairs) {
                val ratio = contrast(text, surface)
                assertTrue("$theme: $text on $surface is $ratio", ratio >= 4.5f)
            }
        }
    }
}
