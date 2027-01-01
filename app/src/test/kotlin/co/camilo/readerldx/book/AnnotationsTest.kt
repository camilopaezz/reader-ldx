package co.camilo.readerldx.book

import android.app.Application
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.TextSpan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnnotationsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun aHighlightAcrossChaptersIsSavedInTheFormatThereAlwaysWas() {
        val file = File(folder.root, "a.json")
        file.writeText("""{"highlights":[{"id":"old","start":[0,3,5],"end":[0,4,2],"color":"Blue","text":"old","note":"kept","chapter":"One","created":1}],"bookmarks":[]}""")
        val store = AnnotationStore(file)
        val old = store.highlights.value.single()
        assertEquals(TextSpan(Anchor(0, 3, 5), Anchor(0, 4, 2)), old.span)

        val span = TextSpan(Anchor(0, 4, 0), Anchor(2, 1, 7))
        val merged = TextSpan(Anchor(0, 3, 5), Anchor(2, 1, 7))
        assertEquals(merged, store.reach(span))
        store.addHighlight(span, HighlightColor.Pink, "One") { "text" }
        val read = AnnotationStore(file).highlights.value.single()
        assertEquals(merged, read.span)
        assertEquals("kept", read.note)
    }

    @Test fun theNotebookWordsItsBookmarksInTheAppsLanguage() {
        val store = AnnotationStore(File(folder.root, "b.json"))
        store.addBookmark(Anchor(0, 1, 0), "Era el mejor de los tiempos", "Uno")
        assertEquals(
            "# Historia\n\n## Uno\n\n- Marcador: Era el mejor de los tiempos\n",
            store.toMarkdown("Historia", null) { "Marcador: $it" },
        )
    }
}
