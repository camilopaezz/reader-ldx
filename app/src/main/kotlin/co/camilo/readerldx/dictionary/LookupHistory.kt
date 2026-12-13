package co.camilo.readerldx.dictionary

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

internal data class RecentLookup(val dictionaryId: String, val word: String)

internal fun List<RecentLookup>.withLookup(dictionaryId: String, word: String): List<RecentLookup> {
    val key = dictionaryKey(word)
    if (key.isEmpty()) return this
    return (listOf(RecentLookup(dictionaryId, key)) + filterNot { it.word == key }).take(20)
}

/** Updated on the UI thread. Store only the matched headword and the local dictionary ID. */
internal class LookupHistory(private val preferences: SharedPreferences) {
    private val entries = MutableStateFlow(load())
    val recent = entries.asStateFlow()

    private fun load(): List<RecentLookup> = runCatching {
        val rows = JSONArray(preferences.getString("history", "[]"))
        List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            RecentLookup(row.getString(0), row.getString(1))
        }
    }.getOrDefault(emptyList())

    fun record(id: String, word: String) = save(entries.value.withLookup(id, word))
    fun remove(item: RecentLookup) = save(entries.value - item)
    fun clear() = save(emptyList())

    private fun save(items: List<RecentLookup>) {
        if (items == entries.value) return
        val rows = JSONArray()
        items.forEach { rows.put(JSONArray().put(it.dictionaryId).put(it.word)) }
        preferences.edit().putString("history", rows.toString()).apply()
        entries.value = items
    }
}
