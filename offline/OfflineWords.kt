package uk.ccez.words.client

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.os.ResultReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** Display-only help for an explicit tap outside private fields. Never use a hint in a save. */
object OfflineWords {
    private const val AUTHORITY = "uk.ccez.words.lookup"
    private const val PACKAGE = "uk.ccez.words"
    private val signer = "68197af00801574d4f0aba3eaa8e9649c2ad3bc5f6070e718b096e80acfa9c08"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    suspend fun hint(context: Context, selection: Selection): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        return boundedHint {
            val app = context.applicationContext
            val pm = app.packageManager
            @Suppress("DEPRECATION")
            val provider = pm.resolveContentProvider(AUTHORITY, 0) ?: return@boundedHint null
            if (provider.packageName != PACKAGE) return@boundedHint null
            val debug = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            if (!pm.hasSigningCertificate(PACKAGE, signer, PackageManager.CERT_INPUT_SHA256) &&
                !(debug && pm.checkSignatures(app.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH))
                return@boundedHint null

            val uri = Uri.parse("content://$AUTHORITY")
            app.contentResolver.acquireContentProviderClient(uri)?.use { client ->
                // Preparation only names the language. Words owns pack settings and the server.
                currentCoroutineContext().ensureActive()
                client.call("v1.prepare", selection.lang, Bundle.EMPTY)
                currentCoroutineContext().ensureActive()
                val answer = CompletableDeferred<String?>()
                val receiver = object : ResultReceiver(null) {
                    override fun onReceiveResult(code: Int, data: Bundle?) {
                        answer.complete(displayHint(code, data?.getString("source"), data?.getString("meaning")))
                    }
                }
                val args = Bundle().apply {
                    putString("line", selection.sentence)
                    putInt("start", selection.start)
                    putInt("end", selection.start + selection.term.length)
                    selection.translation?.let { putString("translation", it) }
                    putBoolean("translate", false)
                    putParcelable("reply", receiver.remote())
                }
                if (client.call("v1.lookup", selection.lang, args)?.getBoolean("accepted") == true)
                    answer.await()
                else null
            }
        }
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

internal fun displayHint(code: Int, source: String?, meaning: String?): String? =
    meaning?.trim()?.takeIf {
        code == 0 && (source == "cache" || source == "dictionary") &&
            it.length in 1..512 && it.none(Char::isISOControl)
    }

// Binder acquisition and call() can block even after cancellation. Bound the caller's
// wait separately and cancel the IO work, including when the selected word changes.
private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))

internal suspend fun boundedHint(timeoutMs: Long = 3000, lookup: suspend () -> String?): String? {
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
