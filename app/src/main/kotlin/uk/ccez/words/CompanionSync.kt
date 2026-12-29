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

    @Synchronized fun exchange(store: DeckStore): Boolean {
        val cards = store.loadLocal().associateBy { it.id }
        val old = previous
        val changes = JSONArray()
        for ((id, card) in cards) if (old?.get(id) != card) changes.put(card.record())
        val body = JSONObject().put("full", old == null).put("cards", changes)
            .put("removed", JSONArray(old?.keys.orEmpty() - cards.keys))
        val input = File.createTempFile("send", ".tmp", app.cacheDir)
        val output = File.createTempFile("receive", ".tmp", app.cacheDir)
        val patches = try {
            input.writeText(body.toString())
            ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { request ->
                ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_WRITE_ONLY).use { reply ->
                    val extras = Bundle().apply { putParcelable("in", request); putParcelable("out", reply) }
                    check(app.contentResolver.call(source, "v1.sync", null, extras)?.getBoolean("ok") == true)
                }
            }
            JSONArray(output.readText())
        } finally {
            input.delete()
            output.delete()
        }
        previous = cards
        if (patches.length() == 0) return false
        var changed = false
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
}
