package uk.ccez.words.client

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.ResultReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A provisional meaning. Only a server preview can supply a save guard or status. */
data class OfflineAnswer(val meaning: String, val word: String?, val source: String)

/** For an explicit tap outside private fields. Never send a provisional answer in a save. */
object OfflineWords {
    private const val AUTHORITY = "uk.ccez.words.lookup"
    private const val PACKAGE = "uk.ccez.words"
    private val signer = "68197af00801574d4f0aba3eaa8e9649c2ad3bc5f6070e718b096e80acfa9c08"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun trusted(app: Context): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val pm = app.packageManager
        @Suppress("DEPRECATION")
        val provider = pm.resolveContentProvider(AUTHORITY, 0) ?: return false
        if (provider.packageName != PACKAGE) return false
        val debug = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        return pm.hasSigningCertificate(PACKAGE, signer, PackageManager.CERT_INPUT_SHA256) ||
            (debug && pm.checkSignatures(app.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH)
    }

    fun available(context: Context): Boolean =
        try { trusted(context.applicationContext) } catch (_: Exception) { false }

    /** Signed readers can open an installed pack read-only. The caller closes the returned file. */
    suspend fun pack(context: Context, lang: String): ParcelFileDescriptor? {
        var opened: ParcelFileDescriptor? = null
        try {
            withContext(Dispatchers.IO) {
                val app = context.applicationContext
                if (!trusted(app)) return@withContext
                currentCoroutineContext().ensureActive()
                @Suppress("DEPRECATION")
                opened = app.contentResolver.call(Uri.parse("content://$AUTHORITY"),
                    "v1.pack", lang, Bundle.EMPTY)?.getParcelable("pack")
            }
            return opened.also { opened = null }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        } finally {
            // Cancellation can discard a successful IO result at the dispatcher boundary.
            opened?.close()
        }
    }

    suspend fun hint(context: Context, selection: Selection): String? = hint(context, selection, true)

    /** Set [prepare] to false when reacting to a correction. No download or remote lookup. */
    suspend fun hint(context: Context, selection: Selection, prepare: Boolean): String? =
        lookup(context, selection, prepare, resolve = false)?.meaning

    suspend fun local(context: Context, selection: Selection): OfflineAnswer? =
        lookup(context, selection, prepare = false, resolve = false)

    /** Call only after a temporary failure of an explicit preview. May use a network model. */
    suspend fun resolve(context: Context, selection: Selection): OfflineAnswer? =
        lookup(context, selection, prepare = false, resolve = true)

    /** Reconcile an earlier answer before replaying a queued edit. Never start inference. */
    suspend fun sync(context: Context, selection: Selection): OfflineAnswer? =
        lookup(context, selection, prepare = false, resolve = true, syncOnly = true)

    suspend fun fallback(context: Context, selection: Selection): String? =
        resolve(context, selection)?.meaning

    private suspend fun lookup(
        context: Context, selection: Selection, prepare: Boolean, resolve: Boolean, syncOnly: Boolean = false,
    ): OfflineAnswer? = boundedCall(if (resolve) 28_000 else 3_000) {
        val app = context.applicationContext
        if (!trusted(app)) return@boundedCall null
        val uri = Uri.parse("content://$AUTHORITY")
        app.contentResolver.acquireContentProviderClient(uri)?.use { client ->
            if (prepare) {
                currentCoroutineContext().ensureActive()
                client.call("v1.prepare", selection.lang, Bundle.EMPTY)
            }
            val answer = CompletableDeferred<OfflineAnswer?>()
            val receiver = object : ResultReceiver(null) {
                override fun onReceiveResult(code: Int, data: Bundle?) {
                    answer.complete(offlineAnswer(code, data?.getString("source"), data?.getString("meaning"),
                        data?.getString(if (resolve) "word" else "head"), resolve))
                }
            }
            val args = if (resolve) selection.extras() else Bundle().apply {
                putString("line", selection.sentence)
                putInt("start", selection.start)
                putInt("end", selection.start + selection.term.length)
                selection.translation?.let { putString("translation", it) }
                putBoolean("translate", false)
            }
            if (syncOnly) args.putBoolean("syncOnly", true)
            args.putParcelable("reply", receiver.remote())
            currentCoroutineContext().ensureActive()
            val method = if (resolve) "v2.resolve" else "v1.lookup"
            if (client.call(method, selection.lang, args)?.getBoolean("accepted") == true)
                answer.await()
            else null
        }
    }

    /** Compare and remove only the rejected pair after HTTP 409. */
    suspend fun invalidate(context: Context, selection: Selection, expected: Reading): Boolean =
        boundedCall(3_000) {
            val app = context.applicationContext
            if (!trusted(app)) return@boundedCall false
            val args = selection.extras().apply {
                putString("expectedWord", expected.word)
                putString("expectedMeaning", expected.meaning)
            }
            currentCoroutineContext().ensureActive()
            app.contentResolver.call(Uri.parse("content://$AUTHORITY"), "v1.invalidate",
                selection.lang, args)?.getBoolean("accepted")
        } == true

    /** Observe only while the sheet is open. A signal carries no text. Reread [local] on change. */
    fun observe(context: Context, onCorrection: () -> Unit): AutoCloseable {
        val app = context.applicationContext
        val inactive = AutoCloseable {}
        return try {
            if (!trusted(app)) return inactive
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                @Volatile var closed = false
                override fun onChange(selfChange: Boolean) {
                    if (!closed) onCorrection()
                }
            }
            val resolver = app.contentResolver
            resolver.registerContentObserver(Uri.parse("content://$AUTHORITY/reading"), true, observer)
            AutoCloseable {
                observer.closed = true
                try { resolver.unregisterContentObserver(observer) } catch (_: Exception) {}
            }
        } catch (_: Exception) { inactive }
    }

    private fun Selection.extras() = Bundle().apply {
        putString("term", term)
        putString("sentence", sentence)
        putInt("start", start)
        translation?.let { putString("translation", it) }
    }

    /** [start] counts UTF-16 units in [sentence]. A stale or invalid occurrence yields no hint. */
    suspend fun hint(
        context: Context, lang: String, term: String, sentence: String, start: Int, translation: String? = null,
    ): String? {
        val selection = try { Selection(lang, term, sentence, start, translation) }
        catch (_: IllegalArgumentException) { return null }
        return hint(context, selection)
    }
}

// A remote process cannot load our anonymous subclass. Send a framework receiver.
private fun ResultReceiver.remote(): ResultReceiver {
    val p = Parcel.obtain()
    return try {
        writeToParcel(p, 0)
        p.setDataPosition(0)
        ResultReceiver.CREATOR.createFromParcel(p)
    } finally { p.recycle() }
}

internal fun offlineAnswer(
    code: Int, source: String?, meaning: String?, word: String?, resolve: Boolean,
): OfflineAnswer? {
    if (code != 0 || source == null || meaning == null) return null
    if (source != "cache" && source != "dictionary" && !(resolve && (source == "local" || source == "direct"))) return null
    val gloss = meaning.trim()
    if (gloss.length !in 1..512 || gloss.any(Char::isISOControl)) return null
    val head = word?.trim()?.takeIf { it.length in 1..128 && it.none(Char::isISOControl) }
    return OfflineAnswer(gloss, head, source)
}

// Binder acquisition and call() can block even after cancellation. Bound the caller's
// wait separately and cancel the IO work, including when the selected word changes.
private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))

internal suspend fun <T> boundedCall(timeoutMs: Long = 3000, lookup: suspend () -> T?): T? {
    currentCoroutineContext().ensureActive()
    val work = calls.async { lookup() }
    return try {
        withTimeoutOrNull(timeoutMs) { work.await() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null // Optional app unavailable, untrusted or removed during the request.
    } finally { work.cancel() }
}
