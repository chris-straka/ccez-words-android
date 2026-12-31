package uk.ccez.words

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WordLookupTest {
    @get:Rule val temp = TemporaryFolder()

    private fun selection(line: String, start: Int, english: String = ""): LookupQuery {
        val card = Card("", "fr", "phrase", "unrelated answer", line, english)
        return SentenceSelection(card, start until start + 4).query()!!
    }

    @Test fun previewsAreReadOnlyAndCacheKeysIdentifyTheExactUsage() {
        val line = "🎬 Je me sens bien. Quel sens ?"
        val first = selection(line, line.indexOf("sens"))
        val last = selection(line, line.lastIndexOf("sens"))
        assertNotEquals(first.cacheKey, last.cacheKey)
        assertNotEquals(last.cacheKey, last.copy(translation = "Which meaning?").cacheKey)
        assertNotEquals(last.cacheKey, last.copy(lang = "de").cacheKey)
        val body = last.request()
        assertEquals(line.lastIndexOf("sens"), body.getInt("start"))
        assertEquals("sens", body.getString("term"))
        assertEquals(line, body.getString("sentence"))
        assertEquals(setOf("lang", "term", "sentence", "start"), body.keys().asSequence().toSet())
        assertFalse(Definition("sens", "direction", "dictionary").verified)
        assertFalse(Definition("sens", "direction", "deck").verified)
        assertTrue(Definition("sens", "direction", "cache").verified)
    }

    @Test fun malformedAndMarkedPhrasesDoNotThrowOrSend() {
        for (text in listOf("a【b】c", "a】b", "a【b", "a\nb", "a|b", "a ".repeat(60))) {
            val card = Card("", "fr", "", "", text)
            assertNull(SentenceSelection(card, text.indices).query())
        }
        val text = "【béton】 et béton"
        val card = Card("", "fr", "", "", text)
        assertEquals("béton", SentenceSelection(card, 1..5).query()!!.term)
        assertNull(selectedText("a【b】c", 0..4)!!.selection("fr").query())
    }

    @Test fun longContextKeepsCorrectOccurrenceAndSurrogates() {
        val line = "🚲".repeat(855) + "a sens b" + "🎬".repeat(955)
        val query = selection(line, line.indexOf("sens"))
        assertTrue(query.sentence.length <= 1200)
        assertTrue(query.sentence.startsWith("sens", query.start))
        assertFalse(query.sentence.first().isLowSurrogate())
        assertFalse(query.sentence.last().isHighSurrogate())
    }

    @Test fun snippetUsesOnlyTheTappedSentenceAndServerOffsets() {
        val text = "Before. 🎬 Le sens du mot, je  me   sens bien. After."
        val i = text.lastIndexOf("sens")
        val q = selectedText(text, i until i + 4)!!.selection("fr").query()!!
        assertEquals("🎬 Le sens du mot, je me sens bien.", q.sentence)
        assertEquals(q.sentence.lastIndexOf("sens"), q.start)
        assertNull(q.translation)
        assertEquals(LookupQuery("fr", "béton", "béton", 0), selectedText("béton", 0..4)!!.selection("fr").query())
    }

    @Test fun rejectedSnippetBatchRetainsUnrelatedChanges() {
        fun mark() = JSONObject().put("op", "learn").put("expectedWord", "sens").put("expectedMeaning", "sense")
        val changes = JSONArray().put(JSONObject().put("op", "add")).put(mark())
            .put(JSONObject().put("op", "learn")).put(mark())
        assertEquals(listOf(3, 1), guardedMarks(changes, JSONArray("[1,3,1]")))
        for (invalid in listOf("[0]", "[2]", "[1,4]", "[-1]")) assertTrue(guardedMarks(changes, JSONArray(invalid)).isEmpty())
    }

    @Test fun pairingWorksBeforeFirstLaunchAndPreservesExistingServer() {
        val server = "https://example.org:8443"
        assertEquals(server, pairingOrigin(null, "$server/"))
        assertEquals(server, pairingOrigin(server, server))
        assertNull(pairingOrigin(server, "https://other.example.org"))
        assertNull(pairingOrigin(null, "http://example.org"))
        assertNull(pairingOrigin(null, "https://user@example.org"))
        assertNull(pairingOrigin(null, null))
    }

    @Test fun serverAndPackPathsStayConstrained() {
        assertEquals("https://example.org:8443", wordsOrigin("https://example.org:8443/"))
        for (url in listOf("http://example.org", "https://user@example.org", "https://example.org/a",
            "https://example.org?x", "https://example.org#file", "file:///tmp", "https://")) {
            assertNull(url, wordsOrigin(url))
        }
        assertNull(languageCode("../escape"))
        assertFalse(DictionarySource("../fr.tsv.gz", 10, "a".repeat(64)).valid("fr"))
        assertFalse(DictionarySource("fr.tsv.gz", 10, "a".repeat(64)).valid("de"))
        assertTrue(DictionarySource("cedict.txt.gz", 10, "a".repeat(64)).valid("zh"))
    }

    private fun zipped(text: String) = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(text.toByteArray()) }
    }.toByteArray()

    @Test fun inflectedTermsUseTheLemmasEnglishSense() {
        val root = temp.newFolder()
        val forms = listOf(
            "dénonce" to """["",[],[["dénoncer","inflection of dénoncer: first/third-person singular present indicative/subjunctive"]]]""",
            "dénoncer" to """["",[["verb","",["(transitive) to denounce","(transitive) to announce an end"]]],[]]""",
            "freinent" to """["",[],[["freiner","third-person plural present indicative/subjunctive of freiner"]]]""",
            "freiner" to """["",[["verb","",["to brake","(figuratively) to slow down"]]],[]]""",
        )
        val bytes = zipped(forms.joinToString("\n") { (word, data) -> "$word\t$data" })
        installDictionary(root, "fr", bytes.inputStream(), null)
        fun definition(term: String, line: String = "") = WordsClock.definition(root.path, "fr", term, line)
        assertEquals("dénoncer\nto denounce", definition("dénonce", "The report condemns these problems"))
        assertEquals("freiner\nto brake", definition("freinent"))
        assertEquals("freiner\nto slow down", definition("freinent", "They slow down progress"))
    }

    @Test fun verifiedPackWorksOfflineAndFailedUpdatesPreserveIt() {
        val root = temp.newFolder()
        val bytes = zipped("béton\t[\"\",[[\"noun\",\"m\",[\"cement\",\"concrete\"]]],[]]\n")
        val source = DictionarySource("fr.tsv.gz", bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes).hex())
        installDictionary(root, "fr", bytes.inputStream(), source)
        fun lookup() = WordsClock.definition(root.path, "fr", "béton", "The ills of concrete")
        assertEquals("béton\nconcrete", lookup())
        for (bad in listOf(source.copy(bytes = 1), source.copy(sha256 = "b".repeat(64)),
            source.copy(bytes = source.bytes + 1))) {
            assertThrows(IllegalStateException::class.java) { installDictionary(root, "fr", bytes.inputStream(), bad) }
            assertEquals("béton\nconcrete", lookup())
        }
        assertThrows(IllegalStateException::class.java) {
            installDictionary(root, "fr", zipped("empty").inputStream(), null)
        }
        assertEquals("béton\nconcrete", lookup())
        assertEquals("", WordsClock.definition(root.path, "de", "béton", ""))
    }
}
