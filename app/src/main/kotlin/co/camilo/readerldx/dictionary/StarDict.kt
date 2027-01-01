package co.camilo.readerldx.dictionary

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.text.Normalizer
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.tukaani.xz.XZInputStream

internal enum class DictionaryFailure { TooLarge, AlreadyAdded, NoStorage, Unreadable, Other }

internal class DictionaryException(val reason: DictionaryFailure) : Exception(reason.name)

private const val MAX_ENTRIES = 5_000_000

/** A single StarDict package. Archive paths are only used to match siblings, never as output paths. */
internal fun unpackDictionary(source: InputStream, dir: File) {
    val input = source.buffered()
    input.mark(2)
    val magic = input.read() * 256 + input.read()
    input.reset()
    var base: String? = null
    var entries = 0
    val parts = listOf("ifo", "idx", "idx.gz", "dict", "dict.dz", "syn")
    fun extract(name: String, stream: InputStream) {
        require(++entries <= 4096)
        if ("__MACOSX/" in name || name.substringAfterLast('/').startsWith("._")) return
        val suffix = parts.find { name.endsWith(".$it") } ?: return
        val prefix = name.removeSuffix(".$suffix")
        require(base == null || base == prefix)
        base = prefix
        val file = dir.resolve(suffix.substringBefore('.'))
        require(!file.exists())
        val decoded = if (suffix.contains('.')) GZIPInputStream(stream) else stream
        val limit = when (file.name) {
            "ifo" -> 256 * 1024
            "dict" -> 1024 * 1024 * 1024
            else -> 128 * 1024 * 1024
        }
        file.outputStream().use { out ->
            val buf = ByteArray(32768)
            var total = 0
            while (true) {
                val n = decoded.read(buf)
                if (n < 0) break
                total += n
                if (total > limit) throw DictionaryException(DictionaryFailure.TooLarge)
                out.write(buf, 0, n)
            }
        }
    }
    if (magic == 0x504b) {
        ZipInputStream(input).use { zip ->
            while (true) extract((zip.nextEntry ?: break).name, zip)
        }
    } else {
        val decoded = when (magic) {
            0xfd37 -> XZInputStream(input, 65536)
            0x425a -> BZip2CompressorInputStream(input)
            0x1f8b -> GZIPInputStream(input)
            else -> error("Unknown archive")
        }
        TarArchiveInputStream(decoded).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                if (entry.isFile) extract(entry.name, tar)
            }
        }
    }
    require(listOf("ifo", "idx", "dict").all { dir.resolve(it).length() > 0 })
}

internal fun dictionaryKey(word: String) = Normalizer.normalize(word.trim().lowercase().replace('’', '\''), Normalizer.Form.NFC)

private fun DataInputStream.word(bytes: ByteArray): String {
    var n = 0
    while (true) {
        val b = readUnsignedByte()
        if (b == 0) break
        require(n < bytes.size)
        bytes[n++] = b.toByte()
    }
    require(n > 0)
    return dictionaryKey(String(bytes, 0, n, Charsets.UTF_8))
}

internal class StarDict(val dir: File) {
    private val info = dir.resolve("ifo").readLines().also {
        require(it.first().removePrefix("\uFEFF") == "StarDict's dict ifo file")
    }.associate { it.substringBefore('=') to it.substringAfter('=').trim() }
    val name = info.getValue("bookname").also { require(it.length in 1..512) }
    val count = info.getValue("wordcount").toInt()
    private val types = info["sametypesequence"].orEmpty()
    private val data = dir.resolve("dict")
    private val records = dir.resolve("records")
    val headwords = Headwords(dir)
    private val index = dir.resolve("index")

    // Sort compact (hash, record position) pairs once. Lookups verify the full word on disk,
    // so collisions, homographs and StarDict's ASCII-only ordering are all harmless.
    fun buildIndex() {
        val idx = dir.resolve("idx")
        val syn = dir.resolve("syn")
        val aliases = info["synwordcount"]?.toInt() ?: 0
        require(count > 0 && aliases >= 0)
        if (count.toLong() + aliases > MAX_ENTRIES) throw DictionaryException(DictionaryFailure.TooLarge)
        require(idx.length() == info.getValue("idxfilesize").toLong() && idx.length() >= 10L * count)
        require(syn.length() >= 6L * aliases)
        val wide = when (info["idxoffsetbits"]) {
            null, "32" -> false
            "64" -> true
            else -> error("Invalid offset width")
        }
        val wordBuffer = ByteArray(1024)
        val sorted = LongArray(count + aliases)
        val targets = if (aliases > 0) LongArray(count) else null
        DataOutputStream(records.outputStream().buffered()).use { out ->
            fun record(i: Int, word: String, range: Long) {
                sorted[i] = (word.hashCode().toLong() shl 32) or out.size().toLong()
                out.writeUTF(word)
                out.writeLong(range)
            }
            DataInputStream(idx.inputStream().buffered()).use { input ->
                val length = data.length()
                repeat(count) { i ->
                    val word = input.word(wordBuffer)
                    val start = if (wide) input.readLong() else input.readInt().toLong()
                    val size = input.readInt()
                    require(size >= 0 && start in 0..(length - size))
                    val range = (start shl 32) or size.toLong()
                    targets?.set(i, range)
                    record(i, word, range)
                }
                require(input.read() == -1)
            }
            if (targets != null) DataInputStream(syn.inputStream().buffered()).use { input ->
                repeat(aliases) { i -> record(count + i, input.word(wordBuffer), targets[input.readInt()]) }
                require(input.read() == -1)
            }
        }
        sorted.sort()
        DataOutputStream(index.outputStream().buffered()).use { out -> sorted.forEach(out::writeLong) }
        idx.delete()
        syn.delete()
    }

    fun lookup(text: String): List<DefinitionLine> {
        val word = dictionaryKey(text)
        val hash = word.hashCode()
        val results = mutableListOf<List<DefinitionLine>>()
        RandomAccessFile(index, "r").use { table ->
            var low = 0L
            var high = table.length() / 8
            while (low < high) {
                val mid = (low + high) / 2
                table.seek(mid * 8)
                if (table.readInt() < hash) low = mid + 1 else high = mid
            }
            table.seek(low * 8)
            RandomAccessFile(records, "r").use { rows ->
                while (table.filePointer < table.length() && table.readInt() == hash && results.size < 12) {
                    rows.seek(table.readInt().toLong())
                    if (rows.readUTF() != word) continue
                    val start = rows.readInt()
                    val size = rows.readInt()
                    require(size <= 1_048_576)
                    val bytes = ByteArray(size)
                    RandomAccessFile(data, "r").use { it.seek(start.toLong()); it.readFully(bytes) }
                    val definition = decode(bytes, types)
                    if (definition.isNotEmpty()) results.add(definition)
                }
            }
        }
        return results.distinct().joinEntries()
    }
}

// With sametypesequence the last field occupies the rest of the entry, without a length or NUL.
private fun decode(bytes: ByteArray, types: String): List<DefinitionLine> {
    val input = ByteBuffer.wrap(bytes)
    val fields = mutableListOf<DefinitionLine>()
    var i = 0
    while (input.hasRemaining()) {
        val type = if (types.isEmpty()) input.get().toInt().toChar() else types[i++]
        val last = types.isNotEmpty() && i == types.length
        if (type in 'A'..'Z') {
            if (last) break
            val length = input.int
            require(length in 0..input.remaining())
            input.position(input.position() + length)
            continue
        }
        val start = input.position()
        if (last) input.position(input.limit())
        else while (input.hasRemaining() && bytes[input.position()] != 0.toByte()) input.get()
        val raw = String(bytes, start, input.position() - start, Charsets.UTF_8).trimEnd('\u0000')
        if (input.hasRemaining()) input.get()
        if (type != 'r') fields += definitionLines(raw, type)
    }
    return fields
}
