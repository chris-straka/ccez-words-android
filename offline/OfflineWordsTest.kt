package uk.ccez.words.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

fun main() = runBlocking {
    fun displayHint(code: Int, source: String?, meaning: String?) =
        offlineAnswer(code, source, meaning, null, resolve = false)?.meaning
    for (source in listOf("cache", "direct", "local", "dictionary")) {
        check(offlineAnswer(0, source, " concrete ", "béton", true) == OfflineAnswer("concrete", "béton", source))
    }
    check(offlineAnswer(0, "local", "concrete", null, false) == null)
    check(offlineAnswer(0, "direct", "concrete", null, false) == null)
    check(offlineAnswer(0, "direct", "concrete", null, true)?.word == null)
    check(offlineAnswer(0, "direct", "concrete", "line\nbreak", true)?.word == null)
    check(offlineAnswer(0, "direct", "a".repeat(513), null, true) == null)
    check(offlineAnswer(0, "unknown", "concrete", null, true) == null)
    check(offlineAnswer(1, "direct", "concrete", null, true) == null)
    check(displayHint(0, "cache", " concrete ") == "concrete")
    check(displayHint(0, "dictionary", "ills of concrete") == "ills of concrete")
    check(displayHint(1, "cache", "error") == null)
    check(displayHint(0, "ai", "unexpected") == null)
    check(displayHint(0, "dictionary", " ") == null)
    check(displayHint(0, "dictionary", "line\nbreak") == null)
    check(displayHint(0, "cache", null) == null)
    val line = "🌱 Il livre le livre."
    val tap = Selection("fr", "livre", line, line.lastIndexOf("livre"))
    check(tap.start == 15 && tap.start + tap.term.length == line.length - 1)
    check(runCatching { tap.copy(start = 14) }.isFailure)
    check(boundedCall<String> { "book" } == "book")
    check(boundedCall<String> { throw SecurityException() } == null)
    check(boundedCall<String>(20) { awaitCancellation() } == null)
    withTimeout(5000) {
        val started = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        val lookup = async {
            boundedCall<String> {
                started.complete(Unit)
                try { awaitCancellation() } finally { closed.complete(Unit) }
            }
        }
        started.await()
        lookup.cancelAndJoin()
        check(lookup.isCancelled)
        closed.await()
    }
    println("OfflineWords checks passed")
}
