package co.camilo.readerldx.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionActionsTest {
    private fun labels(width: Float, fontScale: Float = 1f) = selectionLabelsFit(width, 5, fontScale)

    @Test fun `labels fit at the menu's full width`() = assertTrue(labels(320f))
    @Test fun `labels fit on the narrowest screens`() = assertTrue(labels(264f))
    @Test fun `larger labels still fit at full width`() = assertTrue(labels(320f, 1.2f))
    @Test fun `icons stand alone when larger labels stop fitting`() = assertFalse(labels(264f, 1.2f))
    @Test fun `icons stand alone with large text`() = assertFalse(labels(320f, 1.5f))
}
