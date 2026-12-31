package uk.ccez.words

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.ResultReceiver
import android.system.Os
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.lastOrNull

// No card, history, server URL or write access. Only callers signed by
// a trusted app key may ask for a definition or prepare the active language.
private val readers = listOf(
    SIGNER,
    "449b9e3e085e083fdcf904e0f7ae84f9236665e888f0ca4a38dc2a5dbd372c3a",
    "600a55874fdaec544bad1df821bccd0816adb04bbcbf470a325fe3951a439021",
    "2521bcf912fdd6f330df15c67c98edce259c70f8b0dad6797013063f7c0b9050",
    "561d6b27097a3fb9762b7f4c9c4274591b0985c0758742b861fb360f3509daa5",
    "0874cfb18081c6dd2849bbc847f16af9a6ca256a8562d86897ac2a496dce0864",
    "77c11e1b14dfaf3990e7e13af29cba12aa272a5b67beb1f2cb6aa5a17bf29910",
).map { hex -> hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray() }

class LookupProvider : ContentProvider() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onCreate() = true

    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val app = requireNotNull(context)
        val pm = app.packageManager
        val uid = Binder.getCallingUid()
        if (method == "v2.publicKey" && uid == 2000) return FallbackProvider.publicKey()
        if (method == "v2.pair") {
            if (uid != 2000) throw SecurityException("Pairing requires an authorized shell")
            return Bundle().apply { putBoolean("paired", WordLookup.get(app).pair(arg)) }
        }
        val trusted = if (BuildConfig.DEBUG)
            pm.checkSignatures(Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH
        else readers.any { pm.hasSigningCertificate(uid, it, PackageManager.CERT_INPUT_SHA256) }
        if (!trusted) throw SecurityException("Unrecognized reader")

        val lang = languageCode(arg.orEmpty()) ?: return Bundle.EMPTY
        if (method == "v2.resolve" && extras != null) return FallbackProvider.resolve(app, lang, extras)
        val lookup = WordLookup.get(app)
        val accepted = Bundle().apply { putBoolean("accepted", true) }
        if (method == "v1.prepare" || method == "v1.pack") {
            // All signed readers can open a generated, read-only language
            // pack. Only the actual linked provider can configure the server.
            if (method == "v1.pack") {
                val file = lookup.packs.open(lang) ?: return Bundle.EMPTY
                val stat = Os.fstat(file.fileDescriptor)
                return Bundle().apply {
                    putParcelable("pack", file)
                    putString("stamp", "${stat.st_ino}-${stat.st_mtime}-${stat.st_size}")
                }
            }
            val linked = pm.resolveContentProvider(SOURCE, 0)?.applicationInfo?.uid == uid &&
                (BuildConfig.DEBUG || pm.hasSigningCertificate(uid, readers.first(), PackageManager.CERT_INPUT_SHA256))
            if (linked) lookup.discover(extras?.getString("wordsServer"))
            accepted.putBoolean("sharedPack", true)
            val server = lookup.server.value
            lookup.packs.prepare(lang, server)
            accepted.putBoolean("accepted", lookup.packs.available(lang, server))
            return accepted
        }
        if (method == "v1.invalidate" && extras != null) {
            val query = try {
                LookupQuery(lang, extras.getString("term").orEmpty(), extras.getString("sentence").orEmpty(),
                    extras.getInt("start", -1), extras.getString("translation"))
            } catch (_: IllegalArgumentException) { return Bundle.EMPTY }
            val previous = Definition(extras.getString("expectedWord") ?: return Bundle.EMPTY,
                extras.getString("expectedMeaning") ?: return Bundle.EMPTY, "cache")
            accepted.putBoolean("accepted", lookup.invalidate(query, previous))
            return accepted
        }
        if (method != "v1.lookup" || extras == null) return Bundle.EMPTY
        val line = extras.getString("line").orEmpty()
        val translation = extras.getString("translation").orEmpty()
        val start = extras.getInt("start", -1)
        val end = extras.getInt("end", -1)
        if (line.length !in 1..8000 || translation.length > 8000 || start < 0 || end <= start ||
            end > line.length || line[start].isLowSurrogate() || line[end - 1].isHighSurrogate()) return Bundle.EMPTY
        val query = SentenceSelection(Card("", lang, "", "", line, translation), start until end).query()
            ?: return Bundle.EMPTY
        val reply = extras.getParcelable<ResultReceiver>("reply") ?: return Bundle.EMPTY
        val revalidate = extras.getBoolean("revalidate")
        val translate = !revalidate && extras.getBoolean("translate")
        scope.launch {
            val result = Bundle()
            try {
                if (revalidate) lookup.revalidate(query)
                lookup.preview(query, null, translate).lastOrNull()?.let {
                    result.putString("head", it.head)
                    result.putString("meaning", it.meaning)
                    result.putString("source", it.source)
                }
            } finally { reply.send(0, result) }
        }
        return accepted
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
