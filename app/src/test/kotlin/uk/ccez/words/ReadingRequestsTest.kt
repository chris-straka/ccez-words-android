package uk.ccez.words

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLPeerUnverifiedException
import org.junit.Assert.*
import org.junit.Test

class ReadingRequestsTest {
    private val saved = mutableMapOf<String, Definition>()
    private val changed = mutableListOf<ReadingChange>()
    private val requests = ReadingRequests(
        saved::get,
        { key, answer -> if (answer == null) saved.remove(key) else saved[key] = answer },
        { changed.add(it) },
    )
    private val old = Definition("sens", "sense", "ai")
    private val fixed = Definition("se sentir", "feel", "cache")

    @Test fun lateReplyCannotUndoAnExactCorrection() {
        val pending = requests.start("second")
        requests.finish(requests.start("first"), old)
        requests.finish(requests.start("second"), fixed)
        assertEquals(fixed, requests.finish(pending, old))
        assertEquals(mapOf("first" to old, "second" to fixed), saved)
        assertEquals(listOf(ReadingChange("first", false), ReadingChange("second", false)), changed)
    }

    @Test fun staleSaveConflictNeverDiscardsNewerPreview() {
        requests.finish(requests.start("a"), old)
        requests.finish(requests.start("a"), fixed)
        assertFalse(requests.invalidate("a", old))
        assertFalse(requests.invalidate("a", fixed.copy(source = "dictionary")))
        assertFalse(requests.invalidate("a", fixed.copy(meaning = "other")))
        assertFalse(requests.invalidate("a", fixed.copy(head = "other")))
        assertEquals(fixed, saved["a"])
        val stale = requests.start("a")
        assertTrue(requests.invalidate("a", fixed))
        assertNull(requests.finish(stale, old))
        assertNull(saved["a"])
        assertEquals(ReadingChange("a", true), changed.last())
    }

    @Test fun sameReadingAndBackgroundMissProduceNoObserverLoop() {
        val explicit = requests.start("a")
        assertNull(requests.refresh("a"))
        requests.finish(explicit, old)
        requests.finish(requests.refresh("a")!!, old.copy(source = "cache"))
        requests.finish(requests.refresh("a")!!, null)
        assertEquals(old, saved["a"])
        assertEquals(listOf(ReadingChange("a", false)), changed)
        requests.finish(requests.refresh("a")!!, fixed)
        assertEquals(fixed, saved["a"])
        assertEquals(2, changed.size)
    }

    @Test fun provisionalAnswersAreNeverSharedAsConfirmed() {
        for (source in listOf("direct", "local", "deck", "dictionary")) {
            val preview = old.copy(source = source)
            assertEquals(preview, requests.finish(requests.start("a"), preview))
        }
        val fromPriorServer = requests.start("a")
        requests.reset()
        assertNull(requests.finish(fromPriorServer, old))
        assertNull(requests.finish(requests.start("a"), old.copy(meaning = "a\nb")))
        assertTrue(saved.isEmpty())
        assertTrue(changed.isEmpty())
    }

    @Test fun noDirectCallOnAnAmbiguousReadingOrCertificateFailure() {
        for (code in listOf(400, 401, 403, 404, 409, 412, 422)) assertFalse(canTryFallback(LookupHttpError(code)))
        assertFalse(canTryFallback(SSLPeerUnverifiedException("no certificate")))
        assertFalse(canTryFallback(IllegalArgumentException()))
        for (code in listOf(408, 429, 500, 503, 504)) assertTrue(canTryFallback(LookupHttpError(code)))
        assertTrue(canTryFallback(UnknownHostException()))
        assertTrue(canTryFallback(SocketTimeoutException()))
    }

    @Test fun verifiedTurkishPackFitsWithoutRelaxingTheImportOrByteLimits() {
        assertTrue(dictionaryFits(240_254_653L, 2_560_580, true))
        assertFalse(dictionaryFits(240_254_653L, 2_560_580, false))
        assertFalse(dictionaryFits(256L * 1024 * 1024 + 1, 1, true))
        assertFalse(dictionaryFits(100, 3_000_001, true))
    }
}
