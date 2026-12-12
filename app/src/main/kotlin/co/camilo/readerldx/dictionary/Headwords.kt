package co.camilo.readerldx.dictionary

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.PriorityQueue

internal data class Neighborhood(val exact: String?, val before: List<String>, val after: List<String>)

// The imported records already contain normalized headwords and aliases. Keep only their
// offsets in alphabetical order, independently of the hash index used for definitions.
internal class Headwords(private val dir: File) {
    private val records = dir.resolve("records")
    private val offsets = dir.resolve("alphabet")

    @Synchronized
    fun nearby(query: String, radius: Int = 5): Neighborhood {
        if (!offsets.exists()) build()
        val target = dictionaryKey(query)
        RandomAccessFile(records, "r").use { rows ->
            RandomAccessFile(offsets, "r").use { table ->
                fun word(i: Int): String {
                    table.seek(i * 4L)
                    rows.seek(table.readInt().toLong())
                    return rows.readUTF()
                }
                val size = (table.length() / 4).toInt()
                var low = 0
                var high = size
                while (low < high) {
                    val mid = (low + high) ushr 1
                    if (word(mid) < target) low = mid + 1 else high = mid
                }
                val exact = target.takeIf { low < size && word(low) == target }
                val next = if (exact == null) low else low + 1
                return Neighborhood(exact, (maxOf(0, low - radius) until low).map(::word),
                    (next until minOf(size, next + radius)).map(::word))
            }
        }
    }

    private data class Entry(val word: String, val offset: Int)

    // Sort bounded runs so a large dictionary never needs millions of Strings on the heap.
    private fun build() {
        val work = dir.resolve("sorting")
        work.deleteRecursively()
        check(work.mkdir())
        val streams = mutableListOf<DataInputStream>()
        try {
            val runs = mutableListOf<File>()
            DataInputStream(records.inputStream().buffered()).use { input ->
                var offset = 0
                val length = records.length()
                while (offset < length) {
                    val start = offset
                    val entries = ArrayList<Entry>()
                    while (offset < length && offset - start < 4_000_000 && entries.size < 50000) {
                        input.mark(2)
                        val bytes = input.readUnsignedShort()
                        input.reset()
                        val word = input.readUTF()
                        input.readLong()
                        entries.add(Entry(word, offset))
                        offset += 10 + bytes
                    }
                    entries.sortBy { it.word }
                    val file = work.resolve(runs.size.toString())
                    DataOutputStream(file.outputStream().buffered()).use { out ->
                        for (entry in entries) {
                            out.writeInt(entry.offset)
                            out.writeUTF(entry.word)
                        }
                        out.writeInt(-1)
                    }
                    runs.add(file)
                }
            }
            val queue = PriorityQueue<Pair<Entry, DataInputStream>>(compareBy { it.first.word })
            fun advance(input: DataInputStream) {
                val offset = input.readInt()
                if (offset >= 0) queue.add(Entry(input.readUTF(), offset) to input)
            }
            for (file in runs) {
                val input = DataInputStream(file.inputStream().buffered())
                streams.add(input)
                advance(input)
            }
            val result = work.resolve("result")
            DataOutputStream(result.outputStream().buffered()).use { out ->
                var last: String? = null
                while (queue.isNotEmpty()) {
                    val (entry, input) = queue.remove()
                    if (entry.word != last) out.writeInt(entry.offset)
                    last = entry.word
                    advance(input)
                }
            }
            check(result.renameTo(offsets))
        } finally {
            streams.forEach { it.close() }
            work.deleteRecursively()
        }
    }
}
