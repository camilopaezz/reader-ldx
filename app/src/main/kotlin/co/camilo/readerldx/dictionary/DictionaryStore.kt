package co.camilo.readerldx.dictionary

import android.content.Context
import android.net.Uri
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class InstalledDictionary(val dictionary: StarDict, val enabled: Boolean = true) {
    val id get() = dictionary.dir.name
}

internal fun restoreDictionaries(files: List<StarDict>, order: List<String>, disabled: Set<String>): List<InstalledDictionary> {
    val rank = order.withIndex().associate { it.value to it.index }
    return files.map { InstalledDictionary(it, it.dir.name !in disabled) }
        .sortedWith(compareBy({ rank[it.id] ?: Int.MAX_VALUE }, { it.dictionary.name }))
}

/** Owned by the application so rotating or leaving Settings doesn't interrupt an import. */
internal class DictionaryStore(private val context: Context) {
    private val root = context.noBackupFilesDir.resolve("dictionaries")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preferences = context.getSharedPreferences("dictionaries", Context.MODE_PRIVATE)
    val history = LookupHistory(preferences)
    val installed = MutableStateFlow<List<InstalledDictionary>>(emptyList())
    val busy = MutableStateFlow(true)
    val failed = MutableStateFlow(false)

    init {
        scope.launch {
            root.resolve("pending").deleteRecursively()
            val files = root.listFiles().orEmpty().filter { it.name.startsWith("dict-") }
                .mapNotNull { runCatching { StarDict(it) }.getOrNull() }
            installed.value = restoreDictionaries(files, preferences.getString("order", "").orEmpty().split(','),
                preferences.getStringSet("disabled", emptySet()).orEmpty())
            busy.value = false
        }
    }

    private fun change(action: () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        failed.value = false
        scope.launch {
            try {
                action()
            } catch (_: Exception) {
                failed.value = true
            } finally {
                busy.value = false
            }
        }
    }

    private fun save(items: List<InstalledDictionary>) {
        preferences.edit()
            .putString("order", items.joinToString(",") { it.id })
            .putStringSet("disabled", items.filterNot { it.enabled }.map { it.id }.toSet())
            .apply()
        installed.value = items
    }

    fun setEnabled(item: InstalledDictionary, enabled: Boolean) {
        if (!busy.value) save(installed.value.map { if (it.id == item.id) it.copy(enabled = enabled) else it })
    }

    fun move(item: InstalledDictionary, delta: Int) {
        if (busy.value) return
        val items = installed.value.toMutableList()
        val from = items.indexOfFirst { it.id == item.id }
        val to = from + delta
        if (from < 0 || to !in items.indices) return
        items.add(to, items.removeAt(from))
        save(items)
    }

    fun add(uri: Uri) = change {
        val staging = root.resolve("pending")
        try {
            check(staging.mkdirs())
            checkNotNull(context.contentResolver.openInputStream(uri)).use { unpackDictionary(it, staging) }
            val candidate = StarDict(staging)
            require(installed.value.none { it.dictionary.name == candidate.name })
            candidate.buildIndex()
            val destination = root.resolve("dict-${UUID.randomUUID()}")
            check(staging.renameTo(destination))
            save(installed.value + InstalledDictionary(StarDict(destination)))
        } finally {
            staging.deleteRecursively()
        }
    }

    fun remove(dict: StarDict) = change {
        val pending = root.resolve("pending")
        check(dict.dir.renameTo(pending))
        save(installed.value.filterNot { it.dictionary == dict })
        check(pending.deleteRecursively())
    }
}

internal data class DictionaryResult(val name: String, val lines: List<DefinitionLine>?, val word: String, val baseForm: String? = null)

internal suspend fun definitions(
    dictionaries: List<InstalledDictionary>,
    text: String,
    fallback: String,
    language: String? = null,
) = withContext(Dispatchers.IO) {
    val query = text.trim().replace(Regex("\\s+"), " ")
    val forms by lazy { baseForms(fallback.ifEmpty { query }, language) }
    dictionaries.filter { it.enabled }.flatMap { item ->
        val dict = item.dictionary
        try {
            var word = query
            val hits = dict.lookup(query).ifEmpty {
                if (fallback.isNotEmpty() && fallback != query) {
                    word = fallback
                    dict.lookup(word)
                } else emptyList()
            }
            if (hits.isNotEmpty()) return@flatMap listOf(DictionaryResult(dict.name, hits, word))
            forms.mapNotNull { form ->
                val lines = dict.lookup(form)
                if (lines.isEmpty()) null else DictionaryResult(dict.name, lines, form, baseForm = form)
            }.distinctBy { it.lines }
        } catch (_: Exception) {
            listOf(DictionaryResult(dict.name, null, query))
        }
    }
}

private val LanguageCode = Regex("""\s*\(\s*[a-z]{2,3}\s*[-–]\s*[a-z]{2,3}\s*\)\s*$""", RegexOption.IGNORE_CASE)
private val DictionaryWord = Regex("""\s*\b(?:dictionary|dictionnaire|diccionario|dicionário|wörterbuch)\b""", RegexOption.IGNORE_CASE)
private val DictdPrefix = Regex("""^dictd_(?:www\.)?[\w.-]*?(?:dict\.org)_""")

/** A short label for a dictionary's bookname: drops the trailing (en-es) code and the word "dictionary". */
internal fun dictionaryTitle(name: String): String {
    DictdPrefix.find(name)?.let { prefix ->
        val rest = name.substring(prefix.range.last + 1)
        return if (rest.length <= 6) rest.uppercase() else rest
    }
    val short = name.replace(LanguageCode, "").replace(DictionaryWord, "")
        .replace(Regex("""\s+-\s+"""), "–").replace(Regex("""\s{2,}"""), " ").trim()
    return short.ifEmpty { name }
}
