package uk.ccez.words

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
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

// Pairing can provision a fresh install. Changing a configured address is an
// explicit action in Settings, even when the requester is an authorized shell.
internal fun pairingOrigin(existing: String?, requested: String?): String? =
    wordsOrigin(requested)?.takeIf { existing == null || it == existing }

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
    // A validated direct reply can veto a changed save while awaiting import.
    val guarded get() = verified || source == "direct"
    val shown get() = if (source == "dictionary") meaning.firstMeaning() else meaning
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
        val code = http.responseCode
        if (code != 200 && !(code == 204 && body != null && url.endsWith("/words"))) throw LookupHttpError(code)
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

internal class WordLookup private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settings = app.getSharedPreferences("lookups", 0)
    private val answers = app.getSharedPreferences("definitions", 0)
    val packs = Dictionaries(app)
    val online = MutableStateFlow(settings.getBoolean("ai", true))
    val server = MutableStateFlow(origin())
    val manual get() = settings.getString("manual", "").orEmpty()
    private fun origin() = wordsOrigin(manual) ?: wordsOrigin(settings.getString("linked", null))

    val changes = MutableSharedFlow<ReadingChange>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val requests = ReadingRequests(::read, ::write) { change ->
        changes.tryEmit(change)
        scope.launch {
            app.contentResolver.notifyChange(Uri.parse("content://uk.ccez.words.lookup/reading"), null, 0)
        }
    }

    private fun applyOrigin() {
        val next = origin()
        if (next != server.value) {
            requests.reset()
            server.value = next
            refresh()
        }
    }

    @Synchronized fun discover(url: String?) {
        val valid = wordsOrigin(url) ?: return
        settings.edit().putString("linked", valid).apply()
        applyOrigin()
    }

    @Synchronized fun pair(url: String?): Boolean {
        val target = pairingOrigin(server.value, url) ?: return false
        if (server.value == null) {
            if (!settings.edit().putString("linked", target).commit()) return false
            applyOrigin()
        }
        return server.value == target
    }

    @Synchronized fun configure(url: String, enabled: Boolean) {
        require(url.isBlank() || wordsOrigin(url) != null)
        settings.edit().putString("manual", wordsOrigin(url)).putBoolean("ai", enabled).apply()
        val changed = online.value != enabled
        online.value = enabled
        if (changed) requests.reset()
        applyOrigin()
        if (changed) refresh()
    }

    // The keys are opaque hashes. Only the resolved head and gloss are kept,
    // never the example, question, status or schedule.
    private fun write(key: String, answer: Definition?) {
        if (answer == null) {
            answers.edit().remove(key).apply()
            return
        }
        val rows = answers.all
        val edit = answers.edit()
        if (rows.size >= 512) {
            rows.entries.sortedBy { it.value.toString().substringBefore('\n') }.take(64).forEach { edit.remove(it.key) }
        }
        edit.putString(key, "${System.currentTimeMillis()}\n${answer.head}\n${answer.meaning}").apply()
    }

    private fun read(key: String): Definition? {
        val row = answers.getString(key, null)?.split('\n', limit = 3) ?: return null
        return if (row.size == 3) Definition(row[1], row[2], "cache") else null
    }

    fun invalidate(query: LookupQuery, expected: Definition? = null) = requests.invalidate(query.cacheKey, expected)
    fun start(query: LookupQuery) = requests.start(query.cacheKey)
    fun finish(token: ReadingToken, answer: Definition?) = requests.finish(token, answer)
    fun cached(query: LookupQuery): Definition? = read(query.cacheKey)

    // A cache miss is intentionally terminal here. Neither a 404 from an
    // older server nor a reconnect is permission to start an inference.
    fun revalidate(query: LookupQuery): Definition? {
        val token = requests.refresh(query.cacheKey) ?: return cached(query)
        val answer = try {
            val origin = server.value
            if (origin == null || !online.value) null
            else {
                val hit = request(origin + WordsClient.PATH + "/cached", query.request().toString()) { it.readJson() }
                Definition(hit.getString("word"), hit.getString("meaning"), "cache")
            }
        } catch (_: Exception) { null }
        return finish(token, answer) ?: cached(query)
    }

    fun resolve(query: LookupQuery, allowFallback: Boolean = false, active: () -> Boolean = { true }): Definition? {
        val token = start(query)
        val origin = server.value
        if (origin == null || !online.value) return finish(token, null)
        val answer = try {
            val client = WordsClient { path, body -> request(origin + path, body.toString()) { it.readJson() } }
            val reading = client.preview(query)
            Definition(reading.word, reading.meaning, "ai")
        } catch (e: Exception) {
            if (allowFallback && foreground && active() && canTryFallback(e) && requests.current(token) && online.value) {
                try { FallbackProvider.afterFailure(app, query) } catch (_: Exception) { null }
            } else null
        }
        return finish(token, answer)
    }

    @Volatile private var foreground = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun resume() {
        foreground = true
        refresh()
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return
        if (networkCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var current = manager.activeNetwork
            override fun onLost(network: Network) {
                if (current == network) current = null
            }
            override fun onAvailable(network: Network) {
                if (network != current) {
                    current = network
                    refresh()
                }
            }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }.onSuccess { networkCallback = callback }
    }

    fun pause() {
        foreground = false
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            app.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) { /* Already unregistered. */ }
    }

    // Only currently visible selections listen. No timer or history scan.
    fun refresh() {
        if (!foreground) return
        refreshes.tryEmit(Unit)
        FallbackProvider.sync(app)
    }

    // Local entries render immediately, even if the server times out. Debounce
    // a second tap that extends the original selection into a phrase.
    fun preview(query: LookupQuery, fallback: Definition?, translate: Boolean, allowFallback: Boolean = false) = flow {
        val hit = cached(query)
        if (hit != null) {
            emit(hit)
            if (translate && online.value && server.value != null) {
                revalidate(query)?.takeIf { it != hit }?.let { emit(it) }
            }
            return@flow
        }
        val local = fallback ?: packs.definition(query)
        if (local != null) emit(local)
        if (translate && online.value && server.value != null) {
            kotlinx.coroutines.delay(350)
            if (allowFallback && !foreground) return@flow
            val owner = currentCoroutineContext()
            try {
                (cached(query) ?: resolve(query, allowFallback) { owner.isActive })?.let { emit(it) }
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
