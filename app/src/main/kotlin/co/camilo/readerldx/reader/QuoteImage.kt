package co.camilo.readerldx.reader

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.core.content.FileProvider
import co.camilo.readerldx.BuildConfig
import co.camilo.readerldx.R
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.render.ReaderFonts
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Images handed to other apps, in the cache under the only folder the FileProvider serves. The other app may
 * read an image long after the share sheet closes, so files are removed by age: whenever another is shared and
 * whenever the app starts.
 */
internal class SharedImages(private val dir: File) {
    constructor(context: Context) : this(File(context.cacheDir, "shared"))

    /** Writes [bitmap] as a PNG. Leaves no half-written file behind. */
    fun save(bitmap: Bitmap): File {
        clean()
        dir.mkdirs()
        val file = File.createTempFile("quote-", ".png", dir)
        var saved = false
        try {
            saved = file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!saved) throw IOException("Couldn't encode the image")
        } finally {
            if (!saved) file.delete()
        }
        return file
    }

    fun clean(now: Long = System.currentTimeMillis()) {
        dir.listFiles()?.forEach { if (now - it.lastModified() >= KeepMillis) it.delete() }
    }

    companion object {
        val KeepMillis = TimeUnit.DAYS.toMillis(1)
    }
}

/** Draws [quote] on a card that looks like the page it came from and opens the share sheet with it. */
internal suspend fun shareQuoteImage(context: Context, controller: ReaderController, theme: ReaderTheme, quote: List<QuoteLine>, color: HighlightColor) {
    val book = controller.book.book
    val font = controller.style.font
    val locale = controller.book.content.locale?.firstOrNull()?.let { Locale.forLanguageTag(it.toLanguageTag()) } ?: Locale.getDefault()
    val shared = try {
        withContext(Dispatchers.Default) {
            val fonts = createFontFamilyResolver(context)
            fun face(weight: FontWeight) = fonts.resolve(ReaderFonts.family(font), weight).value as Typeface
            val layout = QuoteCard(
                quote, book.title, book.author, theme.background.toArgb(), theme.text.toArgb(), theme.swatch(color).toArgb(),
                face(FontWeight.Normal), face(FontWeight.SemiBold), locale,
            ).layout() ?: return@withContext null
            val bitmap = layout.draw()
            val file = try { withContext(Dispatchers.IO) { SharedImages(context).save(bitmap) } } finally { bitmap.recycle() }
            FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.shared", file) to layout.shortened
        }
    } catch (_: IOException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
    if (shared == null) {
        Toast.makeText(context, R.string.quote_image_failed, Toast.LENGTH_SHORT).show()
        return
    }
    val (uri, shortened) = shared
    if (shortened) Toast.makeText(context, R.string.quote_image_shortened, Toast.LENGTH_LONG).show()
    context.startActivity(Intent.createChooser(imageIntent(uri), null))
}

/** The clip carries the read permission to the app that is picked, and gives the share sheet its preview. */
internal fun imageIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    .apply { clipData = ClipData.newRawUri(null, uri) }
