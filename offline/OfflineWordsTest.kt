package uk.ccez.words.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

fun main() = runBlocking {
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
    check(boundedHint { "book" } == "book")
    check(boundedHint { throw SecurityException() } == null)
    check(boundedHint(20) { awaitCancellation() } == null)
    withTimeout(5000) {
        val started = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        val lookup = async {
            boundedHint {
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
