package uk.ccez.words

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class Snippet(val id: String, val lang: String, val text: String, val saved: Long,
                            val marks: Set<IntRange>, val pending: Boolean)
internal data class Extract(val term: String, val sentence: String)

internal fun snippetTokens(text: String, lang: String): List<IntRange> =
    (if (lang == "ja" || lang == "zh") Regex("""[\p{L}\p{N}]\p{M}*""") else wordTokens)
        .findAll(text).map { it.range }.toList()

internal fun selectedText(text: String, span: IntRange): Extract? {
    val value = WordsClock.selection(text, span.first, span.last + 1)
    return if (value.isEmpty()) null else Extract(value.substringBefore('\n'), value.substringAfter('\n', ""))
}

// Store the last acknowledged snapshot and pending operations together.
// Display pending operations over that snapshot, including during an exchange.
internal class SnippetStore(context: Context) {
    private val prefs = context.getSharedPreferences("snippets", Context.MODE_PRIVATE)
    private var cursor = prefs.getLong("cursor", 0)
    private val rows = JSONObject(prefs.getString("rows", "{}")!!)
    private val changes = JSONArray(prefs.getString("changes", "[]")!!)
    private val local = JSONObject(prefs.getString("local", "{}")!!)

    private fun persist() {
        prefs.edit().putLong("cursor", cursor).putString("rows", rows.toString())
            .putString("changes", changes.toString()).putString("local", local.toString()).apply()
    }
    private fun JSONObject.range() = getInt("start") until getInt("end")
    private fun JSONArray?.ranges(): Set<IntRange> =
        if (this == null) emptySet() else (0 until length()).mapTo(mutableSetOf()) { getJSONObject(it).range() }

    @Synchronized fun list(): List<Snippet> {
        val visible = mutableMapOf<String, Snippet>()
        fun put(item: JSONObject, pending: Boolean) {
            val id = item.getString("id")
            visible[id] = Snippet(id, item.getString("lang"), item.getString("text"), item.getLong("saved"),
                item.optJSONArray("marks").ranges() + local.optJSONArray(id).ranges(), pending)
        }
        rows.keys().forEach { put(rows.getJSONObject(it), false) }
        for (i in 0 until changes.length()) {
            val change = changes.getJSONObject(i)
            val id = change.getString("id")
            when (change.getString("op")) {
                "delete" -> visible.remove(id)
                "add" -> put(change, true)
                "learn" -> visible[id]?.let { visible[id] = it.copy(marks = it.marks + setOf(change.range()), pending = true) }
            }
        }
        return visible.values.sortedByDescending { it.saved }
    }

    @Synchronized fun add(lang: String, text: String): String {
        require(text.isNotBlank() && text.codePointCount(0, text.length) <= 8000)
        list().firstOrNull { it.lang == lang && it.text == text }?.let { return it.id }
        val id = UUID.randomUUID().toString()
        changes.put(JSONObject().put("op", "add").put("id", id).put("lang", lang)
            .put("text", text).put("saved", System.currentTimeMillis()))
        persist()
        return id
    }

    @Synchronized fun mark(id: String, span: IntRange, standalone: Boolean) {
        val mark = JSONObject().put("start", span.first).put("end", span.last + 1)
        // A manually created offline card already owns its schedule.
        if (standalone) local.put(id, (local.optJSONArray(id) ?: JSONArray()).put(mark))
        else changes.put(mark.put("op", "learn").put("id", id))
        persist()
    }

    @Synchronized fun delete(id: String) {
        local.remove(id)
        changes.put(JSONObject().put("op", "delete").put("id", id))
        persist()
    }
    @Synchronized fun request(): JSONObject {
        val batch = JSONArray()
        for (i in 0 until minOf(32, changes.length())) batch.put(changes.getJSONObject(i))
        return JSONObject().put("since", cursor).put("changes", batch)
    }
    @Synchronized fun merge(request: JSONObject, response: JSONObject): Boolean {
        val next = response.getLong("cursor")
        val sent = request.getJSONArray("changes").length()
        val items = response.getJSONArray("items")
        if (cursor == next && sent == 0 && items.length() == 0) return false
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val id = item.getString("id")
            if (item.getString("text").isEmpty()) { rows.remove(id); local.remove(id) }
            else rows.put(id, item)
        }
        repeat(sent) { changes.remove(0) }
        cursor = next
        persist()
        return true
    }
}
