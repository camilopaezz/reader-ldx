package co.camilo.readerldx.book

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import co.camilo.readerldx.render.Anchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Sync takes the newest position, so what counts as new decides which device wins. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PositionDatesTest {
    private val store = BookStore(ApplicationProvider.getApplicationContext())
    private fun at(block: Int) = ReadingPosition(Anchor(0, block, 0), .1, "c.xhtml", "text")

    @Test fun openingABookForTheFirstTimeIsNoProgress() {
        store.savePosition("a", at(0))
        assertEquals(0, store.moved("a"))
        assertTrue(store.unsynced().isEmpty())
    }

    @Test fun stayingInPlaceKeepsItsDate() {
        store.adoptPosition("a", at(7), 1000)
        store.savePosition("a", at(7).copy(progression = .2))
        assertEquals(1000, store.moved("a"))
        assertEquals(.2, store.position("a")!!.progression, 0.0)
        assertTrue(store.unsynced().isEmpty())
    }

    @Test fun readingOnIsSentOnce() {
        store.adoptPosition("a", at(7), 1000)
        store.savePosition("a", at(8))
        val moved = store.moved("a")
        assertTrue(moved > 1000)
        assertEquals(listOf("a"), store.unsynced())
        // A page turned while the last one was being sent is still to send.
        store.setSynced("a", moved - 1)
        assertEquals(listOf("a"), store.unsynced())
        store.setSynced("a", moved)
        assertTrue(store.unsynced().isEmpty())
        assertEquals(at(8), store.position("a"))
    }
}
