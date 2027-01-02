package co.camilo.readerldx.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A chapter that opens with a big initial, as ePubLibre books do: `<span class="capitular">M</span>`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnlargedInitialTest {
    private val density = Density(2f)
    private val block = ChapterParser.parse(
        0, "c.xhtml",
        "<html><head><style>.capitular { font-size: 3em; float: left } .versalita { font-size: smaller }</style></head><body>" +
            "<p><span class=\"capitular\">M</span><span class=\"versalita\">UCHOS</span> años después, frente al pelotón de fusilamiento, " +
            "el coronel Aureliano Buendía había de recordar aquella tarde remota en que su padre lo llevó a conocer el hielo.</p></body></html>",
    ).blocks.single() as TextBlock

    private fun measure(forDrawing: Boolean) =
        Typesetter(ApplicationProvider.getApplicationContext(), PageGeometry(IntSize(700, 1600), density), ReaderStyle(), LocaleList("es"), forDrawing).measure(block)

    @Test fun theLineGrowsToShowItsText() {
        val box = measure(forDrawing = true)
        assertTrue(box is SetText)
        val normal = box.lineBottom(1) - box.lineTop(1)
        assertTrue(box.lineBottom(0) - box.lineTop(0) > normal)

        val bitmap = Bitmap.createBitmap(700, ceil(box.height).toInt(), Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(AndroidCanvas(bitmap)), Size(700f, box.height)) {
            box.draw(this, 0, box.lineCount - 1, Color.Black)
        }
        // Every letter of the first line leaves ink inside its own box.
        val text = block.text.text
        for (i in 0 until box.visibleEnd(0)) if (text[i].isLetter()) {
            val r = box.box(i)
            val inked = (r.left.toInt() until r.right.toInt()).any { x -> (r.top.toInt() until r.bottom.toInt()).any { y -> bitmap.getPixel(x, y) ushr 24 > 128 } }
            assertTrue("'${text[i]}' at $i is not drawn", inked)
        }
    }

    @Test fun paginationMeasuresTheLinesThatAreDrawn() {
        val paged = measure(forDrawing = false)
        val drawn = measure(forDrawing = true)
        assertEquals(drawn.lineCount, paged.lineCount)
        for (i in 0 until drawn.lineCount) assertEquals(drawn.lineBottom(i), paged.lineBottom(i), 0f)
    }

    @Test fun aPointFindsItsLineBelowTheTallOne() {
        val box = measure(forDrawing = true)
        for (i in 0 until box.lineCount) {
            val middle = (box.lineTop(i) + box.lineBottom(i)) / 2
            assertEquals(box.lineStart(i), box.offsetAt(Offset(0f, middle)))
        }
    }
}
