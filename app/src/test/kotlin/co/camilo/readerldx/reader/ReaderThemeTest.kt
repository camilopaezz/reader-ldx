package co.camilo.readerldx.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import co.camilo.readerldx.book.ReaderThemeChoice
import co.camilo.readerldx.ui.theme.DarkColors
import co.camilo.readerldx.ui.theme.LightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderThemeTest {
    private val AppPages = listOf(ReaderTheme.fromApp(LightColors, dark = false), ReaderTheme.fromApp(DarkColors, dark = true))

    private fun contrast(a: Color, b: Color): Float {
        val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
        return (high + .05f) / (low + .05f)
    }

    @Test
    fun `book text and links are readable on every page color`() {
        for (theme in ReaderTheme.Fixed + AppPages) for (ink in listOf(theme.text, theme.link)) {
            val ratio = contrast(ink, theme.background)
            assertTrue("$theme: $ink on ${theme.background} is $ratio", ratio >= 4.5f)
        }
    }

    @Test
    fun `the App page takes the app's colors, and Auto its brightness`() {
        val (light, dark) = AppPages
        assertEquals(LightColors.surface, light.background)
        assertEquals(LightColors.onSurface, light.text)
        assertEquals(LightColors, light.chrome(LightColors))
        for (page in AppPages) assertSame(page, ReaderTheme.resolve(ReaderThemeChoice.App, page))
        assertSame(ReaderTheme.White, ReaderTheme.resolve(ReaderThemeChoice.Auto, light))
        assertSame(ReaderTheme.Black, ReaderTheme.resolve(ReaderThemeChoice.Auto, dark))
        assertSame(ReaderTheme.Sepia, ReaderTheme.resolve(ReaderThemeChoice.Sepia, dark))
    }

    @Test
    fun `chrome text is readable on every page color`() {
        for (theme in ReaderTheme.Fixed + AppPages) {
            val c = theme.chrome(if (theme.dark) DarkColors else LightColors)
            val surfaces = listOf(
                c.surface, c.surfaceContainerLowest, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh, c.surfaceContainerHighest,
            )
            val pairs = surfaces.flatMap { s -> listOf(c.onSurface to s, c.onSurfaceVariant to s, c.primary to s) } + listOf(
                c.error to c.surfaceContainerHigh, c.onPrimary to c.primary, c.onPrimaryContainer to c.primaryContainer,
                c.onSecondaryContainer to c.secondaryContainer, c.inverseOnSurface to c.inverseSurface, c.inversePrimary to c.inverseSurface,
            )
            for ((text, surface) in pairs) {
                val ratio = contrast(text, surface)
                assertTrue("$theme: $text on $surface is $ratio", ratio >= 4.5f)
            }
        }
    }
}
