package uk.ccez.words

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.json.JSONObject
import uk.ccez.words.client.Selection
import uk.ccez.words.client.WordsClient

// The endpoint is learned at runtime. A user-supplied origin always wins.
internal fun wordsOrigin(text: String?): String? {
    val origin = text?.trim()?.removeSuffix("/") ?: return null
    val uri = runCatching { URI(origin) }.getOrNull() ?: return null
    return origin.takeIf {
        uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
            uri.rawPath.isNullOrEmpty() && uri.rawQuery == null && uri.rawFragment == null &&
            (uri.port == -1 || uri.port in 1..65535)
    }
}

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
internal fun languageCode(tag: String): String? {
    val base = tag.substringBefore('-').substringBefore('_').lowercase()
    return when (base) {
        "iw" -> "he"
        "nb", "nn" -> "no"
        "in" -> "id"
        "ji" -> "yi"
        else -> base.takeIf { it.matches(Regex("[a-z]{2,3}")) }
    }
}

// Always mark the tapped occurrence. No guess from a dictionary or saved
// spelling is sent to the model. The server interprets start as UTF-16.
internal typealias LookupQuery = Selection

internal val Selection.cacheKey: String get() {
    val digest = MessageDigest.getInstance("SHA-256")
    for (part in listOf(lang, term, sentence, start.toString(), translation.orEmpty())) {
        digest.update(("${part.length}:" + part).toByteArray())
    }
    return digest.digest().hex()
}

internal fun SentenceSelection.query(): LookupQuery? {
    val lang = languageCode(source.lang) ?: return null
    if (!lookupAllowed || term.length > 100 || term.any(Char::isISOControl) || term != term.trim()) return null
    if (term.first().isLowSurrogate() || term.last().isHighSurrogate()) return null
    val line = source.line
    val left = (span.first - (1200 - term.length) / 2).coerceIn(0, (line.length - 1200).coerceAtLeast(0))
    val right = minOf(left + 1200, line.length)
    val start = if (line[left].isLowSurrogate()) left + 1 else left
    val end = if (line[right - 1].isHighSurrogate()) right - 1 else right
    return try {
        LookupQuery(lang, term, line.substring(start, end), span.first - start,
            english.takeIf { it.length <= 1200 && it.isNotBlank() })
    } catch (_: IllegalArgumentException) {
        // A shared snippet may contain reserved delimiters or invalid offsets.
        null
    }
}

internal data class Definition(val head: String, val meaning: String, val source: String) {
    val verified get() = source == "ai" || source == "cache"
}

internal fun <T> request(url: String, body: String? = null, read: (InputStream) -> T): T {
    val http = URL(url).openConnection() as HttpURLConnection
    try {
        http.instanceFollowRedirects = false
        http.connectTimeout = 3500
        http.readTimeout = 20000
        http.setRequestProperty("Accept-Encoding", "identity")
        if (body != null) {
            http.requestMethod = "POST"
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json")
            val bytes = body.toByteArray()
            http.setFixedLengthStreamingMode(bytes.size)
            http.outputStream.use { it.write(bytes) }
        }
        check(http.responseCode == 200)
        return http.inputStream.use(read)
    } finally { http.disconnect() }
}

internal fun InputStream.readJson(): JSONObject {
    val buffer = ByteArray(8192)
    val data = ByteArrayOutputStream()
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        check(data.size() + count <= 256 * 1024)
        data.write(buffer, 0, count)
    }
    return JSONObject(data.toString("UTF-8"))
}

internal class WordLookup private constructor(app: Context) {
    private val settings = app.getSharedPreferences("lookups", 0)
    private val answers = app.getSharedPreferences("definitions", 0)
    val packs = Dictionaries(app)
    val online = MutableStateFlow(settings.getBoolean("ai", true))
    val server = MutableStateFlow(origin())
    val manual get() = settings.getString("manual", "").orEmpty()
    private fun origin() = wordsOrigin(manual) ?: wordsOrigin(settings.getString("linked", null))

    fun discover(url: String?) {
        val valid = wordsOrigin(url) ?: return
        settings.edit().putString("linked", valid).apply()
        server.value = origin()
    }

    fun configure(url: String, enabled: Boolean) {
        require(url.isBlank() || wordsOrigin(url) != null)
        settings.edit().putString("manual", wordsOrigin(url)).putBoolean("ai", enabled).apply()
        online.value = enabled
        server.value = origin()
    }

    // The keys are opaque hashes. Only the resolved head and gloss are kept,
    // never the example, question, status or schedule.
    @Synchronized private fun remember(key: String, answer: Definition) {
        val rows = answers.all
        val edit = answers.edit()
        if (rows.size >= 512) {
            rows.entries.sortedBy { it.value.toString().substringBefore('\n') }.take(64).forEach { edit.remove(it.key) }
        }
        edit.putString(key, "${System.currentTimeMillis()}\n${answer.head}\n${answer.meaning}").apply()
    }

    val invalidated = MutableStateFlow(0)
    fun invalidate(query: LookupQuery) {
        answers.edit().remove(query.cacheKey).apply()
        invalidated.value++
    }

    fun cached(query: LookupQuery): Definition? {
        val row = answers.getString(query.cacheKey, null)?.split('\n', limit = 3) ?: return null
        return if (row.size == 3) Definition(row[1], row[2], "cache") else null
    }

    fun resolve(query: LookupQuery): Definition? {
        val origin = server.value ?: return null
        if (!online.value) return null
        val client = WordsClient { path, body -> request(origin + path, body.toString()) { it.readJson() } }
        val reading = client.preview(query)
        val head = reading.word
        val meaning = reading.meaning
        if (head.length !in 1..128 || meaning.length !in 1..200 || (head + meaning).any(Char::isISOControl)) return null
        return Definition(head, meaning, "ai").also { remember(query.cacheKey, it) }
    }

    // Local entries render immediately, even if the server times out. Debounce
    // a second tap that extends the original selection into a phrase.
    fun preview(query: LookupQuery, fallback: Definition?, translate: Boolean) = flow {
        val hit = cached(query)
        if (hit != null) {
            emit(hit)
            return@flow
        }
        val local = fallback ?: packs.definition(query)
        if (local != null) emit(local)
        if (translate && online.value && server.value != null) {
            kotlinx.coroutines.delay(350)
            try {
                (cached(query) ?: resolve(query))?.let { emit(it) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Keep any offline answer. */ }
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        @Volatile private var instance: WordLookup? = null
        fun get(context: Context): WordLookup = instance ?: synchronized(this) {
            instance ?: WordLookup(context.applicationContext).also { instance = it }
        }
    }
}
