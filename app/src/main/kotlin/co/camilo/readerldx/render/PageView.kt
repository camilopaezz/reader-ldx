package co.camilo.readerldx.render

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * Draws one page: each text slice is the measured paragraph translated and clipped to its line window.
 * Colors come from the reader theme at draw time, so a theme switch never re-paginates.
 */
@Composable
fun PageView(page: Page, content: BookContent, textColor: Color, ruleColor: Color, modifier: Modifier = Modifier) {
    val images = page.items.filterIsInstance<ImageSlice>()
    val bitmaps by produceState<Map<String, ImageBitmap>>(emptyMap(), page) {
        value = images.mapNotNull { slice -> content.image(slice.src)?.let { slice.src to it } }.toMap()
    }
    val spoken = remember(page) {
        page.items.filterIsInstance<TextSlice>().joinToString(" ") { slice ->
            slice.layout.layoutInput.text.text.substring(slice.layout.getLineStart(slice.firstLine), slice.layout.getLineEnd(slice.lastLine))
        }
    }
    Box(modifier.semantics { text = AnnotatedString(spoken) }) {
        Canvas(Modifier.fillMaxSize()) {
            for (item in page.items) when (item) {
                is TextSlice -> clipRect(top = item.y, bottom = item.y + item.height, left = -size.width, right = size.width * 2) {
                    translate(item.x, item.y - item.top) { drawText(item.layout, color = textColor) }
                }
                is ImageSlice -> bitmaps[item.src]?.let { bitmap ->
                    drawImage(
                        bitmap,
                        dstOffset = IntOffset(item.x.roundToInt(), item.y.roundToInt()),
                        dstSize = IntSize(item.width.roundToInt(), item.height.roundToInt()),
                    )
                }
                is RuleSlice -> drawLine(ruleColor, Offset(size.width * .4f, item.y), Offset(size.width * .6f, item.y), strokeWidth = density)
            }
        }
    }
}
