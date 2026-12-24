package co.camilo.readerldx.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionActionsTest {
    private fun perRow(room: Float, fontScale: Float = 1f) = selectionActionsPerRow(room, 6, labeled = fontScale < 1.3f, fontScale)

    @Test fun `one row where every label fits`() = assertEquals(6, perRow(355f))
    @Test fun `two rows on a narrow screen`() = assertEquals(3, perRow(304f))
    @Test fun `two rows when larger labels stop fitting`() = assertEquals(3, perRow(355f, 1.2f))
    @Test fun `icons alone go back to one row`() = assertEquals(6, perRow(304f, 1.5f))
    @Test fun `icons keep their touch target on the narrowest screens`() = assertEquals(3, perRow(264f, 1.5f))
}
