package uk.ccez.words

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Process
import java.util.UUID

private const val SOURCE = "uk.ccez.words.source"
// Public fingerprint of the optional companion that owns linked cards.
private const val SIGNER = "ab1fc83b71bc0740ca41d31f65e35675ee38ff9550b45e8c2ecd1b423e229d57"
private val source = Uri.parse("content://$SOURCE/v1")

/** Local cards stay in this database. Linked cards have exactly one owner and one schedule. */
class DeckStore(private val app: Context) : SQLiteOpenHelper(app, "cards.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE cards (
          id TEXT PRIMARY KEY, lang TEXT NOT NULL, word TEXT NOT NULL, answer TEXT NOT NULL,
          line TEXT NOT NULL, translation TEXT NOT NULL, saved INTEGER NOT NULL, reviewed INTEGER DEFAULT 0,
          weak INTEGER DEFAULT 0, due INTEGER DEFAULT 0, good INTEGER DEFAULT 1, easy INTEGER DEFAULT 4,
          backDue INTEGER DEFAULT 0, backGood INTEGER DEFAULT 1, backEasy INTEGER DEFAULT 4)""")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    fun save(lang: String, word: String, answer: String, line: String, translation: String, edit: Card?) {
        val record = ContentValues().apply {
            put("word", word.trim())
            put("answer", answer.trim())
            put("line", line.trim())
            put("translation", translation.trim())
            put("saved", System.currentTimeMillis())
        }
        require(word.isNotBlank() && answer.isNotBlank())
        if (edit == null) {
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
                    forward = Schedule(c.getLong(9), c.getInt(10), c.getInt(11)),
                    reverse = Schedule(c.getLong(12), c.getInt(13), c.getInt(14)), local = true))
            }
        }
    }

    fun loadLinked(): List<Card> = buildList {
        if (!linked()) return@buildList
        checkNotNull(app.contentResolver.query(source, null, null, null, null)).use { c ->
            fun text(name: String) = c.getString(c.getColumnIndexOrThrow(name)).orEmpty()
            fun time(name: String) = c.getLong(c.getColumnIndexOrThrow(name))
            fun number(name: String) = time(name).toInt()
            while (c.moveToNext()) {
                add(Card(text("key"), text("lang"), text("prompt"), text("answer"),
                    text("line"), text("translation"), text("form"), text("reading"), text("cue"),
                    text("hint"), text("title"), text("target"), time("picture").takeIf { it > 0 },
                    time("saved"), time("reviewed"), number("again") != 0,
                    Schedule(time("due"), number("good"), number("easy")),
                    Schedule(time("backDue"), number("backGood"), number("backEasy"))))
            }
        }
    }

    fun picture(id: Long) = runCatching {
        if (!linked()) null else app.contentResolver.openInputStream(Uri.parse("content://$SOURCE/picture/$id"))
            ?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    fun grade(card: Card, back: Boolean, grade: Grade): Card? {
        val prev = card.schedule(back)
        val now = System.currentTimeMillis()
        if (card.local) {
            val next = prev.next(grade, now)
            val field = if (back) "backDue" else "due"
            val record = ContentValues().apply {
                put(field, next.due)
                put(if (back) "backGood" else "good", next.good)
                put(if (back) "backEasy" else "easy", next.easy)
                if (!back) {
                    put("weak", grade == Grade.AGAIN)
                    put("reviewed", now)
                }
            }
            val updated = writableDatabase.update("cards", record, "id=? AND saved=? AND $field=?",
                arrayOf(card.id, card.saved.toString(), prev.due.toString()))
            return if (updated == 1) card.updated(back, next, now, grade) else null
        }
        check(linked())
        val response = app.contentResolver.call(source, "v1.grade", card.id, Bundle().apply {
            putString("grade", grade.name)
            putLong("saved", card.saved)
            putLong("due", prev.due)
            putLong("reviewed", card.reviewed)
            if (back) putString("reverse", card.target)
        })?.takeIf { it.containsKey("due") } ?: return null
        val next = Schedule(response.getLong("due"), response.getInt("good"), response.getInt("easy"))
        return card.updated(back, next, response.getLong("reviewed"), grade)
    }
}
