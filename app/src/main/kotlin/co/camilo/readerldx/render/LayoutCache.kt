package co.camilo.readerldx.render

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32

/**
 * Every page of a book on disk, so the next open skips pagination. Binary and flat, because the whole book
 * is read before the first page shows: a long novel is thousands of pages, and as JSON they took longer to
 * read than the page took to draw.
 *
 * File: magic, CRC-32 of the rest, then the key and each chapter's pages. A file from another geometry, style
 * or renderer has another key; one cut short or damaged fails its checksum. Both read as no cache.
 */
internal object LayoutCache {
    private const val Magic = 0x4C424C31 // "LBL1"
    private const val HeaderBytes = 8
    private const val Text = 0
    private const val Image = 1
    private const val Rule = 2

    fun write(file: File, key: String, chapters: List<List<Page>>) {
        val body = ByteArrayOutputStream()
        DataOutputStream(body).run {
            string(key)
            writeInt(chapters.size)
            for (pages in chapters) {
                writeInt(pages.size)
                for (page in pages) {
                    writeInt(page.anchor.block); writeInt(page.anchor.char)
                    writeInt(page.end.block); writeInt(page.end.char)
                    writeInt(page.chars)
                    writeInt(page.items.size)
                    for (item in page.items) when (item) {
                        is TextItem -> {
                            writeByte(Text)
                            writeInt(item.block); writeInt(item.firstLine); writeInt(item.lastLine); writeInt(item.startChar); writeInt(item.endChar)
                            writeFloat(item.x); writeFloat(item.y)
                        }
                        is ImageItem -> {
                            writeByte(Image)
                            writeInt(item.block); string(item.src)
                            writeFloat(item.x); writeFloat(item.y); writeFloat(item.width); writeFloat(item.height)
                        }
                        is RuleItem -> { writeByte(Rule); writeFloat(item.y) }
                    }
                }
            }
        }
        val bytes = body.toByteArray()
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { out ->
            out.write(ByteBuffer.allocate(HeaderBytes).putInt(Magic).putInt(crc(bytes, 0)).array())
            out.write(bytes)
        }
        tmp.renameTo(file)
    }

    /** Each chapter's pages, or null when [file] is missing, damaged, or was laid out under another [key]. */
    fun read(file: File, key: String, chapterCount: Int): List<List<Page>>? {
        if (!file.exists()) return null
        val bytes = file.readBytes()
        if (bytes.size < HeaderBytes) return null
        val b = ByteBuffer.wrap(bytes)
        if (b.getInt() != Magic || b.getInt() != crc(bytes, HeaderBytes)) return null
        if (b.string() != key || b.getInt() != chapterCount) return null
        return List(chapterCount) { chapter ->
            List(b.getInt()) {
                val anchor = Anchor(chapter, b.getInt(), b.getInt())
                val end = Anchor(chapter, b.getInt(), b.getInt())
                val chars = b.getInt()
                val items = List(b.getInt()) {
                    when (b.get().toInt()) {
                        Text -> TextItem(b.getInt(), b.getInt(), b.getInt(), b.getInt(), b.getInt(), b.getFloat(), b.getFloat())
                        Image -> ImageItem(b.getInt(), b.string(), b.getFloat(), b.getFloat(), b.getFloat(), b.getFloat())
                        else -> RuleItem(b.getFloat())
                    }
                }
                Page(chapter, items, anchor, end, chars)
            }
        }
    }

    private fun DataOutputStream.string(s: String) {
        val utf8 = s.toByteArray()
        writeInt(utf8.size)
        write(utf8)
    }

    private fun ByteBuffer.string(): String {
        val length = getInt()
        return String(array(), position(), length, Charsets.UTF_8).also { position(position() + length) }
    }

    private fun crc(bytes: ByteArray, from: Int) = CRC32().apply { update(bytes, from, bytes.size - from) }.value.toInt()
}
