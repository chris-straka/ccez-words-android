package uk.ccez.words

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.util.LruCache
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.Parcel
import android.os.ResultReceiver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

internal const val SOURCE = "uk.ccez.words.source"
// Public fingerprint of the optional companion that owns linked cards.
internal const val SIGNER = "ab1fc83b71bc0740ca41d31f65e35675ee38ff9550b45e8c2ecd1b423e229d57"
private val source = Uri.parse("content://$SOURCE/v1")

/** Local cards stay in this database. Linked cards have exactly one owner and one schedule. */
class DeckStore(private val app: Context) : SQLiteOpenHelper(app, "cards.db", null, 4) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE cards (
          id TEXT PRIMARY KEY, lang TEXT NOT NULL, word TEXT NOT NULL, answer TEXT NOT NULL,
          line TEXT NOT NULL, translation TEXT NOT NULL, saved INTEGER NOT NULL, reviewed INTEGER DEFAULT 0,
          weak INTEGER DEFAULT 0, due INTEGER DEFAULT 0, good INTEGER DEFAULT 1, easy INTEGER DEFAULT 4,
          backDue INTEGER DEFAULT 0, backGood INTEGER DEFAULT 1, backEasy INTEGER DEFAULT 4, known INTEGER NOT NULL DEFAULT 0,
          fsrs TEXT NOT NULL DEFAULT '', backFsrs TEXT NOT NULL DEFAULT '', backAt INTEGER NOT NULL DEFAULT 0,
          focusStart INTEGER NOT NULL DEFAULT -1)""")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE cards ADD COLUMN known INTEGER NOT NULL DEFAULT 0")
        if (old < 3) {
            db.execSQL("ALTER TABLE cards ADD COLUMN fsrs TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE cards ADD COLUMN backFsrs TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE cards ADD COLUMN backAt INTEGER NOT NULL DEFAULT 0")
        }
        if (old < 4) db.execSQL("ALTER TABLE cards ADD COLUMN focusStart INTEGER NOT NULL DEFAULT -1")
    }

    fun save(lang: String, word: String, answer: String, line: String, translation: String, edit: Card?,
             known: Boolean = false, start: Int = -1) {
        val record = ContentValues().apply {
            put("word", word.trim())
            put("answer", answer.trim())
            put("line", line.trim())
            put("focusStart", trimmedStart(line, start))
            put("translation", translation.trim())
            put("saved", System.currentTimeMillis())
        }
        require(word.isNotBlank() && answer.isNotBlank())
        if (edit == null) {
            record.put("known", known)
            record.put("id", "local:" + UUID.randomUUID())
            record.put("lang", lang)
            writableDatabase.insertOrThrow("cards", null, record)
        } else {
            require(edit.local)
            check(writableDatabase.update("cards", record, "id=? AND saved=?", arrayOf(edit.id, edit.saved.toString())) == 1)
        }
    }

    fun delete(card: Card) {
        require(card.local)
        check(writableDatabase.delete("cards", "id=? AND saved=?", arrayOf(card.id, card.saved.toString())) == 1)
    }

    @Suppress("DEPRECATION")
    private fun linked(): Boolean {
        val pm = app.packageManager
        val partner = pm.resolveContentProvider(SOURCE, 0) ?: return false
        val match = if (BuildConfig.DEBUG) {
            pm.checkSignatures(Process.myUid(), partner.applicationInfo.uid) == PackageManager.SIGNATURE_MATCH
        } else pm.hasSigningCertificate(partner.packageName, SIGNER.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
            PackageManager.CERT_INPUT_SHA256)
        check(match)
        return true
    }

    fun loadLocal(): List<Card> = buildList {
        readableDatabase.rawQuery("SELECT * FROM cards ORDER BY saved DESC", null).use { c ->
            while (c.moveToNext()) {
                add(Card(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5),
                    saved = c.getLong(6), reviewed = c.getLong(7), weak = c.getInt(8) != 0,
                    forward = Schedule(c.getLong(9), c.getInt(10), c.getInt(11), c.getLong(7), c.getString(16)),
                    reverse = Schedule(c.getLong(12), c.getInt(13), c.getInt(14), c.getLong(18), c.getString(17)),
                    local = true, known = c.getInt(15) != 0, focusStart = c.getInt(19)))
            }
        }
    }

    internal val introductions = Introductions(app)
    private val mirror = CompanionSync(app, source)
    internal val snippets = SnippetStore(app)
    @Volatile var canSync = false
        private set
    fun withComparisons(cards: List<Card>) = mirror.withComparisons(cards)
    fun sync(): Boolean = canSync && linked() && mirror.exchange(this)

    var canAct = false
        private set
    var canAsk = false
        private set
    var canLearn = false
        private set
    var canSelect = false
        private set
    internal val lookups = WordLookup.get(app)

    fun observe(onChange: () -> Unit): ContentObserver? {
        if (!runCatching { linked() }.getOrDefault(false)) return null
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        app.contentResolver.registerContentObserver(source, false, observer)
        return observer
    }

    suspend fun ask(lesson: String, history: List<String>, question: String): String? {
        if (!canAsk || !linked()) return null
        return requestText("v1.ask", question, "answer", Bundle().apply {
            putString("lesson", lesson)
            putStringArrayList("history", ArrayList(history.takeLast(8)))
        })
    }

    private suspend fun requestText(method: String, arg: String, field: String, args: Bundle): String? {
        val result = CompletableDeferred<String?>()
        val callback = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                result.complete(resultData?.getString(field)?.trim()?.takeIf { it.isNotBlank() })
            }
        }
        // The other process cannot load classes defined by this application.
        args.putParcelable("reply", callback.remote())
        return app.contentResolver.acquireContentProviderClient(source)?.use { client ->
            if (client.call(method, arg, args)?.getBoolean("accepted") != true) return@use null
            withTimeoutOrNull(50_000) { result.await() }
        }
    }

    class Changed : Exception()

    private fun Card.request(action: String) = Bundle().apply {
        putString("action", action)
        putLong("saved", saved)
        putString("answer", meaning)
        putString("target", target)
        putBoolean("known", known)
    }

    private fun send(card: Card, data: Bundle) {
        check(!card.local && canAct && linked())
        if (app.contentResolver.call(source, "v1.action", card.id, data)?.getBoolean("ok") != true) throw Changed()
    }

    fun illustrate(card: Card) {
        if (card.needsPicture && !card.drawing) send(card, card.request("picture"))
    }

    fun toggleKnown(card: Card) {
        if (!card.local) return send(card, card.request("known"))
        val record = ContentValues().apply { put("known", !card.known) }
        if (writableDatabase.update("cards", record, "id=? AND saved=? AND known=?",
                arrayOf(card.id, card.saved.toString(), if (card.known) "1" else "0")) != 1) throw Changed()
    }

    fun editMeanings(card: Card, rows: List<Meaning>) {
        require(rows.size == 1 || rows.validSplit())
        val primary = rows.first().text.trim()
        require(primary.isNotEmpty())
        val extra = rows.drop(1)
        if (!card.local) return send(card, card.request("edit").apply {
            putString("primary", primary)
            putStringArrayList("more", ArrayList(extra.flatMap {
                listOf(it.text.trim(), it.example.trim(), it.translation.trim())
            }))
        })
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (extra.isNotEmpty()) {
                val existing = loadLocal().filter { it.lang == card.lang && it.id != card.id &&
                    it.word.normalize() == card.word.normalize() }.map { it.meaning.normalize() }
                if (rows.any { it.text.normalize() in existing }) throw AlreadySaved()
            }
            val record = ContentValues().apply { put("answer", primary) }
            if (db.update("cards", record, "id=? AND saved=? AND answer=?",
                    arrayOf(card.id, card.saved.toString(), card.meaning)) != 1) throw Changed()
            extra.forEach { save(card.lang, card.word, it.text, it.example, it.translation, null) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    suspend fun suggestions(card: Card): List<Meaning> {
        val result = CompletableDeferred<List<Meaning>>()
        val callback = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                val options = resultData?.getStringArrayList("options").orEmpty()
                result.complete(options.chunked(3).filter { it.size == 3 }.map { Meaning(it[0], it[1], it[2]) })
            }
        }
        check(!card.local && canAct && linked())
        return app.contentResolver.acquireContentProviderClient(source)?.use { client ->
            val data = card.request("suggest").apply { putParcelable("reply", callback.remote()) }
            if (client.call("v1.action", card.id, data)?.getBoolean("ok") != true) return@use emptyList()
            withTimeoutOrNull(50_000) { result.await() }
        }.orEmpty()
    }

    private fun ResultReceiver.remote(): ResultReceiver {
        val parcel = Parcel.obtain()
        return try {
            writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally { parcel.recycle() }
    }

    class AlreadySaved : Exception()

    class Queued : Exception()
    class PreviewChanged : Exception()

    internal fun learn(selection: SentenceSelection, known: Boolean = false, preview: Definition? = null) {
        check(canSelect && selection.canSend)
        try {
            val query = selection.query()
            sendLearning(selection.source.lang, selection.term, query?.sentence ?: selection.source.line,
                if (query == null) selection.english else query.translation.orEmpty(), selection = true) {
                putBoolean("known", known)
                putInt("start", query?.start ?: selection.span.first)
                if (preview?.guarded == true) {
                    putString("expectedWord", preview.head)
                    putString("expectedMeaning", preview.meaning)
                }
            }
        } catch (e: PreviewChanged) {
            if (preview?.verified == true) selection.query()?.let { lookups.invalidate(it, preview) }
            throw e
        }
    }

    // An explicit comparison is the only input with an intended gloss and no sentence.
    internal fun learnComparison(lang: String, term: String, gloss: String) {
        check(canSelect)
        sendLearning(lang, term, term, "") { putString("meaning", gloss) }
    }

    private fun sendLearning(lang: String, term: String, line: String, english: String, selection: Boolean = false, details: Bundle.() -> Unit) {
        check(linked())
        val response = app.contentResolver.call(source, "v1.learn", term, Bundle().apply {
            putString("lang", lang)
            putString("line", line)
            putString("translation", english)
            details()
        })
        if (response?.getBoolean("existing") == true) throw AlreadySaved()
        if (response?.getBoolean("conflict") == true) throw PreviewChanged()
        if (response?.getBoolean("queued") == true) {
            if (selection) throw Queued()
            return
        }
        check(response?.getBoolean("saved") == true)
    }

    fun loadLinked(): List<Card> = buildList {
        canAct = false
        canAsk = false
        canLearn = false
        canSelect = false
        if (!linked()) return@buildList
        checkNotNull(app.contentResolver.query(source.buildUpon().appendQueryParameter("known", "1").build(), null, null, null, null)).use { c ->
            canSync = c.extras.getBoolean("sync")
            canAct = c.extras.getBoolean("actions")
            canAsk = c.extras.getBoolean("ask")
            canLearn = c.extras.getBoolean("learn")
            canSelect = canLearn && c.extras.getBoolean("selection")
            lookups.discover(c.extras.getString("wordsServer"))
            fun text(name: String) = c.getString(c.getColumnIndexOrThrow(name)).orEmpty()
            fun time(name: String) = c.getLong(c.getColumnIndexOrThrow(name))
            fun number(name: String) = time(name).toInt()
            val modern = c.getColumnIndex("fsrs") >= 0
            val offset = c.getColumnIndex("focusStart")
            fun side(back: Boolean): Schedule {
                val due = time(if (back) "backDue" else "due")
                val good = number(if (back) "backGood" else "good")
                val easy = number(if (back) "backEasy" else "easy")
                if (!modern) return Schedule(due, good, easy, legacyProvider = true)
                return Schedule(due, good, easy, time(if (back) "backAt" else "reviewed"),
                    text(if (back) "backFsrs" else "fsrs"))
            }
            while (c.moveToNext()) {
                add(Card(text("key"), text("lang"), text("prompt"), text("answer"),
                    text("line"), text("translation"), text("form"), text("reading"), text("cue"),
                    text("hint"), text("title"), text("target"), time("picture").takeIf { it != 0L },
                    time("saved"), time("reviewed"), number("again") != 0,
                    side(false), side(true),
                    known = canAct && number("known") != 0, artState = if (canAct) text("artState") else "",
                    focusStart = if (offset >= 0) c.getInt(offset) else -1))
            }
        }
    }

    private val thumbnails = object : LruCache<Long, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }

    fun picture(id: Long, thumbnail: Boolean = false): Bitmap? {
        if (thumbnail) thumbnails.get(id)?.let { return it }
        val image = runCatching {
            if (!linked()) return null
            val options = BitmapFactory.Options().apply { inSampleSize = if (thumbnail) 4 else 1 }
            app.contentResolver.openInputStream(Uri.parse("content://$SOURCE/picture/$id"))
                ?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()
        if (thumbnail && image != null) thumbnails.put(id, image)
        return image
    }

    fun grade(card: Card, back: Boolean, grade: Grade, replacing: LastGrade?): LastGrade? {
        val result = writeGrade(card, back, grade, replacing) ?: return null
        if (replacing == null && card.schedule(back).isNew) {
            introductions.merge(listOf(System.currentTimeMillis()))
        }
        return result
    }

    private fun writeGrade(card: Card, back: Boolean, grade: Grade, replacing: LastGrade?): LastGrade? {
        val expected = replacing?.after ?: card
        val now = System.currentTimeMillis()
        if (card.local) {
            val next = card.schedule(back).next(grade, now)
            val field = if (back) "backDue" else "due"
            val record = ContentValues().apply {
                put(field, next.due)
                put(if (back) "backFsrs" else "fsrs", next.fsrs)
                if (back) put("backAt", next.at)
                put(if (back) "backGood" else "good", next.good)
                put(if (back) "backEasy" else "easy", next.easy)
                if (!back) {
                    put("weak", grade == Grade.AGAIN)
                    put("reviewed", now)
                }
            }
            val updated = writableDatabase.update("cards", record, "id=? AND saved=? AND answer=? AND known=0 AND $field=?",
                arrayOf(card.id, card.saved.toString(), card.meaning, expected.schedule(back).due.toString()))
            return if (updated == 1) LastGrade(grade, card.updated(back, next, now, grade)) else null
        }
        check(linked())
        val method = if (replacing == null) "v1.grade" else "v1.regrade"
        val response = app.contentResolver.call(source, method, card.id, Bundle().apply {
            putString("grade", grade.name)
            putLong("saved", card.saved)
            putLong("due", expected.schedule(back).due)
            putLong("reviewed", expected.reviewed)
            if (replacing != null) {
                putInt("priorDays", requireNotNull(replacing.priorDays))
                val original = card.schedule(back)
                putString("priorFsrs", original.fsrs)
                putLong("priorAt", original.answeredAt())
                putLong("priorDue", original.due)
            }
            if (back) putString("reverse", card.target)
        })?.takeIf { it.containsKey("due") } ?: return null
        val next = Schedule(response.getLong("due"), response.getInt("good"), response.getInt("easy"),
            response.getLong("at"), response.getString("fsrs").orEmpty(), !response.containsKey("fsrs"))
        return LastGrade(grade, card.updated(back, next, response.getLong("reviewed"), grade),
            response.getInt("priorDays", -1).takeIf { it >= 0 })
    }
}
