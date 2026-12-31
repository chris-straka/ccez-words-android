package uk.ccez.words

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.ResultReceiver
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import org.json.JSONObject
import uk.ccez.words.client.Selection
import uk.ccez.words.client.SelectionPrompt
import uk.ccez.words.client.UncertainSelection
import uk.ccez.words.client.WordsClient

internal object FallbackProvider {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(4))
    private val syncing = AtomicBoolean(false)
    // Serialize requests for the same occurrence, even across reader processes.
    private val locks = Array(32) { Any() }
    private fun lock(key: String) = locks[key.hashCode() and 31]

    fun publicKey() = Bundle().apply { putString("point", SelectionKeys.publicPoint()) }

    @Suppress("DEPRECATION")
    fun resolve(app: Context, lang: String, extras: Bundle): Bundle {
        val reply = extras.getParcelable<ResultReceiver>("reply") ?: return Bundle.EMPTY
        val query = runCatching {
            Selection(lang, requireNotNull(extras.getString("term")), requireNotNull(extras.getString("sentence")),
                extras.getInt("start", -1), extras.getString("translation")?.takeIf { it.isNotBlank() })
                .also { SelectionPrompt(it).input() }
        }.getOrNull() ?: return Bundle.EMPTY
        val syncOnly = extras.getBoolean("syncOnly")
        scope.launch {
            val lookup = WordLookup.get(app)
            val result = Bundle()
            try {
                val answer = synchronized(lock(query.cacheKey)) {
                    val cached = lookup.cached(query)
                    if (cached != null) return@synchronized if (syncOnly) lookup.revalidate(query) else cached
                    val token = lookup.start(query)
                    val response = try {
                        resolveLocked(app, lookup, query, syncOnly)
                    } catch (_: Exception) { null }
                    lookup.finish(token, response)
                } ?: if (syncOnly) null else lookup.packs.definition(query)
                if (answer != null) {
                    result.putString("word", answer.head)
                    result.putString("meaning", answer.meaning)
                    result.putString("source", if (answer.verified) "cache" else answer.source)
                }
            } finally {
                reply.send(if (result.isEmpty) 1 else 0, result)
            }
        }
        return Bundle().apply { putBoolean("accepted", true) }
    }

    // Called from an explicit Words tap only after a retryable origin failure.
    fun afterFailure(app: Context, query: LookupQuery): Definition? = synchronized(lock(query.cacheKey)) {
        val lookup = WordLookup.get(app)
        lookup.cached(query) ?: resolveLocked(app, lookup, query, false)
    }

    private fun resolveLocked(app: Context, lookup: WordLookup, query: LookupQuery, syncOnly: Boolean): Definition? {
        if (!lookup.online.value) return null
        val origin = lookup.server.value
        val outbox = origin?.let { DirectOutbox(app, it) }
        val pending = outbox?.read(query.cacheKey)
        if (pending != null) {
            return upload(origin, outbox, pending) ?: pending.answer
        }
        if (syncOnly) return origin?.let { fetchCached(it, query) }
        val content = runCatching { KeysRelay.complete(app, query) }.getOrNull()
        if (!lookup.online.value || lookup.server.value != origin) return null
        if (content != null) {
            // Only the pinned relay's callback can supply content. An app's
            // extras never become a model answer, a URL or signing input.
            try {
                val proof = SelectionProof.issue(query, content, System.currentTimeMillis(), SelectionKeys::sign)
                if (outbox != null) {
                    try { outbox.write(proof) } catch (_: Exception) { /* Try sending immediately. */ }
                    return upload(origin, outbox, proof) ?: proof.answer
                }
                return proof.answer
            } catch (_: UncertainSelection) {
                return null
            } catch (_: Exception) {
                // Malformed relay response or device key unavailable.
            }
        }
        if (origin == null) return null
        val local = request(origin + WordsClient.PATH + "/local", query.request().toString()) { it.readJson() }
        if (local.optString("source") != "local" || !local.optBoolean("provisional")) return null
        val checked = SelectionPrompt(query).parse(local.put("term", query.term).toString())
        return Definition(checked.word, checked.meaning, "local")
    }

    private fun fetchCached(origin: String, query: LookupQuery, body: JSONObject = query.request()): Definition? {
        val reply = request(origin + WordsClient.PATH + "/cached", body.toString()) { it.readJson() }
        val word = reply.getString("word")
        val meaning = reply.getString("meaning")
        if (word.length !in 1..128 || meaning.length !in 1..200 || (word + meaning).any(Char::isISOControl)) return null
        return Definition(word, meaning, "cache")
    }

    private fun upload(origin: String, outbox: DirectOutbox, proof: SelectionProof): Definition? {
        val confirmed = runCatching { fetchCached(origin, proof.selection, proof.request()) }.getOrNull()
        if (confirmed != null) outbox.remove(proof)
        return confirmed
    }

    // Only a previously signed reading can be imported. The guarded save
    // remains the final check if the receipt is unavailable or has expired.
    fun confirm(app: Context, origin: String, query: LookupQuery, expected: uk.ccez.words.client.Reading): Boolean =
        synchronized(lock(query.cacheKey)) {
            val box = DirectOutbox(app, origin)
            val proof = box.read(query.cacheKey) ?: return@synchronized true
            val answer = upload(origin, box, proof) ?: return@synchronized true
            answer.head == expected.word && answer.meaning == expected.meaning
        }

    /** Lifecycle triggers retry only encrypted receipts, never paid inference. */
    fun sync(app: Context) {
        if (!syncing.compareAndSet(false, true)) return
        scope.launch {
            try {
                val lookup = WordLookup.get(app)
                val origin = lookup.server.value ?: return@launch
                val box = DirectOutbox(app, origin)
                for (file in box.pending()) {
                    if (!lookup.online.value || lookup.server.value != origin) break
                    val ok = synchronized(lock(file.name)) {
                        val proof = box.read(file.name) ?: return@synchronized true
                        val token = lookup.start(proof.selection)
                        val response = upload(origin, box, proof)
                        lookup.finish(token, response)
                        response != null
                    }
                    if (!ok) break
                }
            } finally { syncing.set(false) }
        }
    }
}

private object KeysRelay {
    private val certificate = "449b9e3e085e083fdcf904e0f7ae84f9236665e888f0ca4a38dc2a5dbd372c3a"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val uri = Uri.parse("content://uk.ccez.keys.keyring")

    @Suppress("DEPRECATION")
    fun complete(app: Context, query: LookupQuery): String? {
        val pm = app.packageManager
        val pkg = pm.resolveContentProvider(uri.authority!!, 0)?.packageName
        if (pkg != "uk.ccez.keys" || !pm.hasSigningCertificate(pkg, certificate, PackageManager.CERT_INPUT_SHA256))
            return null
        val ready = CountDownLatch(1)
        var response: String? = null
        val callback = object : ResultReceiver(null) {
            override fun onReceiveResult(code: Int, data: Bundle?) {
                if (code == 0) response = data?.getString("content")
                ready.countDown()
            }
        }
        val parcel = Parcel.obtain()
        val receiver = try {
            callback.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally { parcel.recycle() }
        val extras = Bundle().apply {
            putString("term", query.term)
            putString("sentence", query.sentence)
            putInt("start", query.start)
            query.translation?.let { putString("translation", it) }
            putParcelable("reply", receiver)
        }
        app.contentResolver.acquireContentProviderClient(uri)?.use {
            if (it.call("v1.selection", query.lang, extras)?.getBoolean("accepted") != true) return null
            return if (ready.await(15, TimeUnit.SECONDS)) response else null
        }
        return null
    }
}
