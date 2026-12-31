package uk.ccez.words

import java.io.IOException
import javax.net.ssl.SSLException

internal class LookupHttpError(val status: Int) : IOException("Words returned $status")

internal fun canTryFallback(error: Exception) = when (error) {
    is LookupHttpError -> error.status == 408 || error.status == 429 || error.status in 500..599
    is SSLException -> false
    else -> error is IOException
}

internal class ReadingToken(val key: String)
internal data class ReadingChange(val key: String, val invalidated: Boolean)

// Request identity is specific to one occurrence. A late reply must never
// put back a reading rejected on save, overwrite a correction, or cross a
// server change. Tokens hold only the digest, never the supplied sentence.
internal class ReadingRequests(
    private val read: (String) -> Definition?,
    private val write: (String, Definition?) -> Unit,
    private val changed: (ReadingChange) -> Unit,
) {
    private val pending = mutableMapOf<String, ReadingToken>()

    @Synchronized fun start(key: String): ReadingToken =
        ReadingToken(key).also { pending[key] = it }

    // Do not displace an in-flight explicit lookup with a background miss.
    @Synchronized fun refresh(key: String): ReadingToken? =
        if (key in pending) null else start(key)

    @Synchronized fun current(token: ReadingToken) = pending[token.key] === token

    @Synchronized fun reset() = pending.clear()

    @Synchronized fun finish(token: ReadingToken, answer: Definition?): Definition? {
        val key = token.key
        if (!current(token)) return read(key)
        pending.remove(key)
        if (answer?.verified != true) return answer
        if (answer.head.length !in 1..128 || answer.meaning.length !in 1..200 ||
            (answer.head + answer.meaning).any(Char::isISOControl)) return null
        val previous = read(key)
        if (previous == null || previous.head != answer.head || previous.meaning != answer.meaning) {
            write(key, answer)
            changed(ReadingChange(key, false))
        }
        return answer
    }

    @Synchronized fun invalidate(key: String, expected: Definition?): Boolean {
        val current = read(key)
        if (expected != null && (current == null || !expected.verified || expected.head != current.head ||
                expected.meaning != current.meaning)) return false
        pending.remove(key)
        if (current == null) return false
        write(key, null)
        changed(ReadingChange(key, true))
        return true
    }
}
