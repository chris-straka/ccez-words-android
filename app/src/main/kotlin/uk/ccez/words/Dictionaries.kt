package uk.ccez.words

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun dictionaryFile(lang: String) = if (lang == "zh") "cedict.txt.gz" else "$lang.tsv.gz"

private const val MAX_BYTES = 64L * 1024 * 1024

// The verified Turkish release contains over 2.56 million rows. Keep the
// smaller row cap for user imports and the same byte cap for every source.
internal fun dictionaryFits(bytes: Long, lines: Int, verified: Boolean) =
    bytes <= 256L * 1024 * 1024 && lines <= if (verified) 3_000_000 else 2_500_000
internal data class DictionarySource(val file: String, val bytes: Long, val sha256: String) {
    fun valid(lang: String) = languageCode(lang) == lang && file == dictionaryFile(lang) &&
        bytes in 1..MAX_BYTES && sha256.matches(Regex("[0-9a-f]{64}"))
}

internal fun copyDictionary(input: InputStream, target: File, source: DictionarySource?) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    var total = 0L
    target.outputStream().use { file ->
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            check(total <= (source?.bytes ?: MAX_BYTES))
            digest.update(buffer, 0, count)
            file.write(buffer, 0, count)
        }
    }
    if (source != null) check(total == source.bytes && digest.digest().hex() == source.sha256)
}

// Check the compressed stream before asking the native packer to allocate
// memory for it. Never replace a working pack on a bad download or import.
internal fun installDictionary(root: File, lang: String, input: InputStream, source: DictionarySource?) {
    require(languageCode(lang) == lang && source?.valid(lang) != false)
    val stage = File(root, "staging")
    stage.mkdirs()
    val file = File(stage, dictionaryFile(lang))
    try {
        copyDictionary(input, file, source)
        GZIPInputStream(file.inputStream().buffered()).use { gzip ->
            val buffer = ByteArray(65536)
            var bytes = 0L
            var lines = 0
            while (true) {
                val count = gzip.read(buffer)
                if (count < 0) break
                bytes += count
                for (i in 0 until count) if (buffer[i] == 10.toByte()) lines++
                check(dictionaryFits(bytes, lines, source != null))
            }
        }
        check(WordsClock.install(stage.path, lang, file.path))
        val pack = File(stage, "$lang.pack")
        check(pack.length() > 20 && pack.renameTo(File(root, pack.name)))
    } finally { stage.deleteRecursively() }
}

internal enum class PackStatus { ABSENT, FETCHING, READY, FAILED, UPDATE_FAILED }

internal class Dictionaries(private val app: Context) {
    private val root = File(app.noBackupFilesDir, "dictionaries")
    private val prefs = app.getSharedPreferences("dictionaries", 0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val installs = Mutex()
    val states = MutableStateFlow<Map<String, PackStatus>>(emptyMap())

    private fun pack(lang: String) = File(root, "$lang.pack")
    fun status(lang: String) = states.value[lang] ?: if (pack(lang).isFile) PackStatus.READY else PackStatus.ABSENT

    // No client-supplied path. Existing readers retain the previous inode
    // across an atomic update until they release their read-only handle.
    fun open(lang: String): ParcelFileDescriptor? {
        if (languageCode(lang) != lang) return null
        return try { ParcelFileDescriptor.open(pack(lang), ParcelFileDescriptor.MODE_READ_ONLY) }
        catch (_: java.io.FileNotFoundException) { null }
    }

    private fun changed(lang: String) {
        app.contentResolver.notifyChange(Uri.parse("content://uk.ccez.words.lookup/pack/$lang"), null)
    }

    fun definition(q: LookupQuery): Definition? {
        if (!pack(q.lang).isFile) return null
        val result = WordsClock.definition(root.path, q.lang, q.term, q.translation.orEmpty())
        val gloss = result.substringAfter('\n', "").trim().take(300)
        return if (gloss.isBlank()) null else Definition(result.substringBefore('\n'), gloss, "dictionary")
    }

    fun available(lang: String, server: String?) =
        pack(lang).isFile || (server != null && !prefs.getBoolean("skip.$lang", false))

    @Synchronized fun prepare(tag: String, server: String?, force: Boolean = false) {
        val lang = languageCode(tag) ?: return
        if (server == null || status(lang) == PackStatus.FETCHING) return
        if (!force && (pack(lang).isFile || prefs.getBoolean("skip.$lang", false) ||
            System.currentTimeMillis() - prefs.getLong("attempt.$lang", 0) in 0L..300_000L)) return
        prefs.edit().putLong("attempt.$lang", System.currentTimeMillis()).apply()
        install(lang) {
            val index = request("$server/dictionary/sources.json") { it.readJson() }.getJSONObject(lang)
            val source = DictionarySource(index.getString("file"), index.getLong("bytes"), index.getString("sha256"))
            require(source.valid(lang))
            if (pack(lang).isFile && prefs.getString("sha.$lang", null) == source.sha256) return@install
            request("$server/dictionary/${source.file}") { installDictionary(root, lang, it, source) }
            prefs.edit().putString("sha.$lang", source.sha256).apply()
        }
    }

    @Synchronized fun importPack(tag: String, uri: Uri) {
        val lang = languageCode(tag) ?: return
        if (status(lang) == PackStatus.FETCHING) return
        install(lang) {
            checkNotNull(app.contentResolver.openInputStream(uri)).use { installDictionary(root, lang, it, null) }
            prefs.edit().remove("sha.$lang").apply()
        }
    }

    private fun install(lang: String, work: () -> Unit) {
        states.update { it + (lang to PackStatus.FETCHING) }
        scope.launch {
            val result = try {
                installs.withLock { work() }
                prefs.edit().remove("skip.$lang").apply()
                PackStatus.READY
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (pack(lang).isFile) PackStatus.UPDATE_FAILED else PackStatus.FAILED }
            states.update { it + (lang to result) }
            if (result == PackStatus.READY) changed(lang)
        }
    }

    @Synchronized fun remove(tag: String) {
        val lang = languageCode(tag) ?: return
        if (status(lang) == PackStatus.FETCHING || !pack(lang).delete()) return
        prefs.edit().putBoolean("skip.$lang", true).remove("sha.$lang").apply()
        states.update { it + (lang to PackStatus.ABSENT) }
        changed(lang)
    }
}
