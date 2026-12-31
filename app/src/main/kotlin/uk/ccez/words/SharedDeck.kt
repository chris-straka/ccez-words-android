package uk.ccez.words

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import uk.ccez.words.client.Reading
import uk.ccez.words.client.Selection
import uk.ccez.words.client.WordsClient

// An origin is part of every key. Changing the lookup address can neither
// send an old answer to a new service nor drop it from the original queue.
internal class SharedDeck(private val app: Context, private val store: DeckStore) {
    companion object {
        fun install(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE shared(origin TEXT, name TEXT, body TEXT NOT NULL, PRIMARY KEY(origin,name))")
            db.execSQL("""CREATE TABLE outbox(seq INTEGER PRIMARY KEY AUTOINCREMENT,
                origin TEXT NOT NULL, route TEXT NOT NULL, body TEXT NOT NULL, rejected INTEGER DEFAULT 0)""")
        }
    }

    private val db get() = store.writableDatabase

    private fun <T> write(block: SQLiteDatabase.() -> T): T = db.run {
        beginTransaction()
        try { block().also { setTransactionSuccessful() } } finally { endTransaction() }
    }

    fun snapshot(origin: String): List<SharedMeaning>? {
        val rows = mutableListOf<SharedMeaning>()
        var ready = false
        db.rawQuery("SELECT name,body FROM shared WHERE origin=?", arrayOf(origin)).use { c ->
            while (c.moveToNext()) {
                if (c.getString(0).isEmpty()) ready = true
                else rows.add(SharedMeaning(JSONObject(c.getString(1))))
            }
        }
        return rows.takeIf { ready }
    }

    fun queue(origin: String, change: PendingChange) {
        db.execSQL("INSERT INTO outbox(origin,route,body) VALUES(?,?,?)",
            arrayOf(origin, change.route, change.body.toString()))
    }

    fun <T> change(card: Card, block: (SharedMeaning, (PendingChange) -> Unit) -> T): T = write {
        val origin = card.groupOrigin?.takeIf { it == store.deckServer } ?: throw DeckStore.Changed()
        val key = requireNotNull(card.groupKey)
        val group = rawQuery("SELECT body FROM shared WHERE origin=? AND name=?", arrayOf(origin, key)).use { c ->
            if (!c.moveToFirst()) throw DeckStore.Changed()
            SharedMeaning(JSONObject(c.getString(0)))
        }
        val result = block(group) { queue(origin, it) }
        execSQL("UPDATE shared SET body=? WHERE origin=? AND name=?", arrayOf(group.json.toString(), origin, key))
        result
    }

    private fun remote(origin: String) = DeckTransport({ path, body ->
        request(origin + path, body) { stream ->
            if (path == "/words") "" else stream.deckText()
        }
    }) { query, expected ->
        FallbackProvider.confirm(app, origin, query, expected)
    }

    // Copy the queue before I/O. A concurrent grade or edit must not be
    // overwritten by an older server snapshot. Lost replies replay by receipt.
    @Synchronized fun sync(origin: String, transport: DeckTransport = remote(origin)): Boolean {
        val waiting = buildList {
            db.rawQuery("SELECT seq,route,body FROM outbox WHERE origin=? AND rejected=0 ORDER BY seq",
                arrayOf(origin)).use { c ->
                while (c.moveToNext()) add(c.getLong(0) to PendingChange(c.getString(1), JSONObject(c.getString(2))))
            }
        }
        val rejected = transport.send(waiting.map { it.second })
        for (i in rejected) {
            val change = waiting[i].second
            if (change.route == "selection" && origin == store.lookups.server.value) {
                val old = Reading.expected(change.body)
                if (old != null) store.lookups.invalidate(Selection.parse(change.body), Definition(old.word, old.meaning, "cache"))
            }
        }
        val groups = transport.groups()
        return write {
            // A failed read, parse, disk write or cancelled refresh leaves the
            // old snapshot and ALL unacknowledged requests intact.
            for (i in rejected) execSQL("UPDATE outbox SET rejected=1 WHERE seq=?", arrayOf(waiting[i].first))
            waiting.lastOrNull()?.let {
                execSQL("DELETE FROM outbox WHERE origin=? AND seq<=? AND rejected=0", arrayOf<Any>(origin, it.first))
            }
            val inFlight = rawQuery("SELECT 1 FROM outbox WHERE origin=? AND rejected=0 LIMIT 1", arrayOf(origin))
                .use { it.moveToFirst() }
            if (inFlight) return@write false
            val old = mutableMapOf<String,String>()
            rawQuery("SELECT name,body FROM shared WHERE origin=?", arrayOf(origin)).use { c ->
                while (c.moveToNext()) old[c.getString(0)] = c.getString(1)
            }
            val next = groups.associate { it.key to it.json.toString() } + ("" to "ready")
            if (next == old) return@write false
            for ((name, body) in next) if (old[name] != body) {
                execSQL("INSERT OR REPLACE INTO shared(origin,name,body) VALUES(?,?,?)", arrayOf(origin, name, body))
            }
            for (name in old.keys - next.keys) delete("shared", "origin=? AND name=?", arrayOf(origin, name))
            true
        }
    }

    fun takeConflict(origin: String): String? = write {
        val route = rawQuery("SELECT route FROM outbox WHERE origin=? AND rejected=1 ORDER BY seq LIMIT 1",
            arrayOf(origin)).use { if (it.moveToFirst()) it.getString(0) else null } ?: return@write null
        execSQL("DELETE FROM outbox WHERE origin=? AND rejected=1 AND route=?", arrayOf(origin, route))
        when (route) {
            "selection" -> "Meaning changed. Select the word again."
            "replay" -> "Card changed. Review again."
            else -> "Card changed. Edit not saved."
        }
    }
}

internal class DeckTransport(
    private val post: (String, String) -> String,
    private val confirm: (Selection, Reading) -> Boolean,
) {
    fun groups(): List<SharedMeaning> {
        val rows = JSONArray(post("/deck/study", """{"all":true,"words":[]}""")).objects().map(::SharedMeaning)
        require(rows.map { it.key }.distinct().size == rows.size)
        val ids = mutableSetOf<String>()
        for (group in rows) for (card in group.cards()) require(ids.add(card.id))
        return rows
    }

    // Preserve action order, especially edits followed by grades. Only positive
    // receipts and explicit, terminal conflicts are safe to retire.
    fun send(changes: List<PendingChange>): Set<Int> = buildSet {
        var index = 0
        while (index < changes.size) {
            val (route, body) = changes[index]
            if (route == "replay") {
                val batch = JSONArray()
                while (batch.length() < 8 && changes.getOrNull(index + batch.length())?.route == "replay") {
                    batch.put(changes[index + batch.length()].body)
                }
                val reply = JSONArray(post("/deck/replay", batch.toString()))
                check(reply.length() == batch.length())
                for (i in 0 until batch.length()) if (!(reply.get(i) as Boolean)) add(index + i)
                index += batch.length()
                continue
            }
            try {
                when (route) {
                    "status" -> check(post("/words", JSONArray().put(body).toString()).isBlank())
                    "edit" -> {
                        val group = JSONObject(post("/deck/edit", body.toString()))
                        check(group.getString("lang") == body.getString("lang") &&
                            group.getString("word") == body.getString("word") && group.has("rev"))
                        if (group.optBoolean("conflict")) add(index)
                    }
                    "selection" -> {
                        val query = Selection.parse(body)
                        val expected = Reading.expected(body)
                        if (body.optBoolean("direct") && !confirm(query, requireNotNull(expected))) add(index)
                        else {
                            val client = WordsClient { path, request -> JSONObject(post(path, request.toString())) }
                            val saved = client.save(query, body.getString("status"), expected, body.getLong("at"))
                            if (saved.status != body.getString("status")) add(index)
                        }
                    }
                    else -> error("Unknown deck action")
                }
            } catch (e: LookupHttpError) {
                if (e.status == 409 || e.status == 400 ||
                    (route == "selection" && e.status == 422) || (route == "edit" && e.status == 404)) add(index) else throw e
            }
            index++
        }
    }
}

internal fun java.io.InputStream.deckText(): String {
    val output = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        check(output.size() + n <= 32 * 1024 * 1024)
        output.write(buf, 0, n)
    }
    return output.toString("UTF-8")
}
