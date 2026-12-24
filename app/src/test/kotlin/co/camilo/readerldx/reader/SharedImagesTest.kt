package co.camilo.readerldx.reader

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class SharedImagesTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)

    @Test fun `sharing again keeps recent images and removes day-old ones`() {
        val images = SharedImages(File(folder.root, "shared"))
        val old = images.save(bitmap)
        val recent = images.save(bitmap)
        assertNotEquals(old, recent)
        old.setLastModified(System.currentTimeMillis() - SharedImages.KeepMillis - 1000)
        val new = images.save(bitmap)
        assertFalse(old.exists())
        assertTrue(recent.exists() && new.exists())
    }

    @Test fun `cleaning before anything was shared does nothing`() = SharedImages(File(folder.root, "missing")).clean()

    @Test fun `a failed write leaves no file`() {
        val dir = File(folder.root, "shared")
        val broken = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { recycle() }
        assertThrows(Exception::class.java) { SharedImages(dir).save(broken) }
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test fun `the provider serves shared images and nothing else in the app`() {
        val authority = "${app.packageName}.shared"
        val uri = FileProvider.getUriForFile(app, authority, SharedImages(app).save(bitmap))
        assertEquals(8, app.contentResolver.openInputStream(uri)!!.use(BitmapFactory::decodeStream).width)
        assertEquals("image/png", app.contentResolver.getType(uri))
        for (private in listOf(File(app.filesDir, "books/a.epub"), File(app.cacheDir, "a.png")))
            assertThrows(IllegalArgumentException::class.java) { FileProvider.getUriForFile(app, authority, private) }
    }

    @Test fun `the picked app is granted the image`() {
        val uri = Uri.parse("content://co.camilo.readerldx.shared/shared/quote-1.png")
        val chooser = Intent.createChooser(imageIntent(uri), null)
        assertEquals(uri, chooser.clipData!!.getItemAt(0).uri)
        assertNotEquals(0, chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(uri, IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
    }
}
