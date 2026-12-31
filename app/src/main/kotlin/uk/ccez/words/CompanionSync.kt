package uk.ccez.words

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

// Existing reverse rows stored the next Good interval, not the answer time.
// Good is ceil(days * 2.5), which uniquely identifies the preceding interval.
internal fun Schedule.answeredAt(): Long {
    if (at > 0 || fsrs.isNotEmpty()) return at
    val days = good * 2L / 5L
    return (due - if (days == 0L) 600_000 else days * 86_400_000L).coerceAtLeast(0)
}

private fun Card.record(): JSONObject {
    fun Schedule.side(at: Long) = JSONObject().put("due", due).put("good", good).put("easy", easy).put("at", at).put("fsrs", fsrs)
    return JSONObject().put("id", id).put("lang", lang).put("target", target)
        .put("saved", saved).put("word", word).put("meaning", meaning).put("known", known)
        .put("line", line).put("translation", translation).put("form", form)
        .put("forward", forward.side(reviewed).put("grade", if (weak) "AGAIN" else ""))
        .put("reverse", reverse.side(reverse.answeredAt()))
}

// A signed companion may mirror local cards to the learner's other devices.
// File descriptors keep both payloads outside Binder's transaction buffer.
internal class CompanionSync(private val app: Context, private val source: Uri) {
    private var previous: Map<String, Card>? = null

    private val cache = app.getSharedPreferences("reviewComparisons", Context.MODE_PRIVATE)

    // Keep annotations separate from the grade outbox. An edit must never
    // inherit a note for a different sense, even while offline.
    fun withComparisons(cards: List<Card>): List<Card> {
        val byKey = runCatching { parseComparisons(JSONArray(cache.getString("items", "[]"))) }.getOrDefault(emptyMap())
        val practice = runCatching { parsePractice(JSONArray(cache.getString("practice", "[]"))) }.getOrDefault(emptyMap())
        return cards.map { card ->
            card.copy(comparisons = byKey[card.comparisonKey()],
                practice = if (card.local || card.known) null else practice[card.exampleKey()])
        }
    }

    private fun parsePractice(items: JSONArray) = buildMap<ExampleKey, Practice> {
        for (i in 0 until items.length()) {
            val row = items.getJSONObject(i)
            val word = row.getString("word").trim()
            val term = ComparisonKey(row.getString("lang"), "en", word, row.getString("meaning").trim(),
                row.getString("form").trim().ifBlank { word })
            val key = ExampleKey(term, row.getString("original"), row.getString("english"))
            val s = row.getJSONObject("sample")
            put(key, Practice(s.getString("line"), s.getString("translation"), s.getString("focus")))
        }
    }

    private fun parseComparisons(items: JSONArray) = buildMap {
        fun JSONObject.pair(name: String): WordPair? {
            val a = optJSONArray(name)?.takeIf { it.length() == 2 } ?: return null
            val term = a.optString(0).trim()
            val gloss = a.optString(1).trim()
            return if (term.isEmpty() || gloss.isEmpty()) null else WordPair(term, gloss)
        }
        for (i in 0 until items.length()) {
            val row = items.getJSONObject(i)
            val key = ComparisonKey(row.getString("lang"), row.getString("target"),
                row.getString("word"), row.getString("meaning"), row.getString("form"))
            val notes = row.getJSONObject("notes")
            put(key, ComparisonsForCard(key, notes.pair("trap"), notes.pair("sound")))
        }
    }

    private var lastOrigin: String? = null

    @Synchronized fun exchange(store: DeckStore, origin: String? = null): Boolean {
        val cards = store.loadLocal().associateBy { it.id }
        val old = previous.takeIf { lastOrigin == origin }
        val changes = JSONArray()
        for ((id, card) in cards) if (old?.get(id) != card) changes.put(card.record())
        val token = cache.getString("token", "")
        var changed = false
        val practiceToken = cache.getString("practiceToken", "")
        val passages = store.snippets.request()
        val body = JSONObject().put("snippets", passages).put("practiceToken", practiceToken).put("comparisonToken", token).put("full", old == null).put("cards", changes)
            .put("introductions", JSONArray(store.introductions.recent()))
            .put("removed", JSONArray(old?.keys.orEmpty() - cards.keys))
        val patches = run {
            val raw = if (origin != null) request("$origin/deck/local", body.toString()) {
                it.deckText()
            } else relay(body)
            if (raw.trimStart().startsWith("[")) JSONArray(raw) else {
                val response = JSONObject(raw)
                val grades = response.getJSONArray("patches")
                response.optJSONArray("introductions")?.let { list ->
                    if (store.introductions.merge(List(list.length()) { list.getLong(it) })) changed = true
                }
                response.optJSONObject("snippets")?.let { data ->
                    if (store.snippets.merge(passages, data)) changed = true
                }
                val version = response.optString("comparisonToken")
                response.optJSONArray("comparisons")?.let { items ->
                    if (version.isNotEmpty() && version != token && runCatching { parseComparisons(items) }.isSuccess) {
                        cache.edit().putString("items", items.toString()).putString("token", version).apply()
                        changed = true
                    }
                }
                val next = response.optString("practiceToken")
                response.optJSONArray("practice")?.let { items ->
                    if (next.isNotEmpty() && next != practiceToken && runCatching { parsePractice(items) }.isSuccess) {
                        cache.edit().putString("practice", items.toString()).putString("practiceToken", next).apply()
                        changed = true
                    }
                }
                grades
            }
        }
        lastOrigin = origin
        previous = cards
        if (patches.length() == 0) return changed
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            for (i in 0 until patches.length()) {
                val patch = patches.getJSONObject(i)
                val c = cards[patch.getString("id")] ?: continue
                if (c.saved != patch.getLong("saved") || c.known || c.target != patch.getString("target")) continue
                for (back in listOf(false, true)) {
                    val side = patch.getJSONObject(if (back) "reverse" else "forward")
                    val at = side.getLong("at")
                    if (at <= (if (back) c.reverse.answeredAt() else c.reviewed)) continue
                    val field = if (back) "backDue" else "due"
                    val update = ContentValues().apply {
                        put(field, side.getLong("due"))
                        put(if (back) "backFsrs" else "fsrs", side.optString("fsrs"))
                        if (back) put("backAt", at)
                        put(if (back) "backGood" else "good", side.getInt("good"))
                        put(if (back) "backEasy" else "easy", side.getInt("easy"))
                        if (!back) {
                            put("reviewed", at)
                            put("weak", side.getString("grade") == "AGAIN")
                        }
                    }
                    // Do not overwrite a grade made while the companion was working.
                    val rows = db.update("cards", update, "id=? AND saved=? AND answer=? AND known=0 AND $field=?",
                        arrayOf(c.id, c.saved.toString(), c.meaning, c.schedule(back).due.toString()))
                    if (rows == 1) changed = true
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return changed
    }

    private fun relay(body: JSONObject): String {
        val input = File.createTempFile("send", ".tmp", app.cacheDir)
        val output = File.createTempFile("receive", ".tmp", app.cacheDir)
        return try {
            input.writeText(body.toString())
            ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { request ->
                ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_WRITE_ONLY).use { reply ->
                    val extras = Bundle().apply { putParcelable("in", request); putParcelable("out", reply) }
                    check(app.contentResolver.call(source, "v1.sync", null, extras)?.getBoolean("ok") == true)
                }
            }
            output.readText()
        } finally {
            input.delete()
            output.delete()
        }
    }
}
