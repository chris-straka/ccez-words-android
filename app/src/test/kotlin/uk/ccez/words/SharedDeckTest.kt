package uk.ccez.words

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SharedDeckTest {
    private val server = "https://example.test"
    private val now = 1_800_000_000_579L
    private fun example() = SharedMeaning(JSONObject("""{
        "key":"fr:voler", "lang":"fr", "word":"voler", "saved":42, "rev":3, "status":"learning",
        "sources":[{"id":"alias","sid":7}], "cards":[
            {"sid":7,"primary":true,"meaning":"fly","known":false,
             "examples":[{"form":"vole","line":"Il vole.","translation":"He flies.","focus":"flies"},
               {"form":"vole","line":"Elle vole.","translation":"She flies.","focus":"flies","art":21}],
             "forward":{"due":0,"at":0,"good":1,"easy":16},"reverse":{"due":0,"at":0,"good":1,"easy":16}},
            {"sid":8,"meaning":"steal","known":false,
             "examples":[{"form":"vole","line":"Il vole un livre.","translation":"He steals a book.","focus":"steals"}],
             "forward":{"due":0,"at":0,"good":1,"easy":16},"reverse":{"due":0,"at":0,"good":1,"easy":16}}
        ]}"""))

    @Test fun upgradeAddsContextOnceAndKeepsLegacyCardsAndLocalOnlySchedules() {
        val group = example()
        val abc = Card("abc", "fr", "voler", "fly", saved = 123, title = "Avant", forward = Schedule(555))
        val legacy = Card("other", "fr", "plier", "fold")
        val priorAlias = Card("alias", "fr", "voler", "fly away")
        val rows = combinedDeck(server, listOf(group), listOf(abc, priorAlias, legacy), mapOf("abc" to 7L))
        assertEquals(listOf("words:7", "words:8", "other"), rows.map { it.id })
        assertEquals("abc", rows[0].companionId)
        assertEquals(123L, rows[0].companionSaved)
        assertEquals(42L, rows[0].saved)
        assertEquals(-21L, rows[0].image)
        assertEquals(0L, rows[0].forward.due)
        assertEquals("Avant", rows[0].title)
        val independent = combinedDeck(server, listOf(group), emptyList(), emptyMap())
        assertEquals(rows.take(2).map { it.id }, independent.map { it.id })
        assertEquals(server, independent.first().groupOrigin)
        assertNull(independent.first().companionId)
    }

    @Test fun offlineReviewAndCorrectionSurviveRestartWithSeparateClocks() {
        val group = example()
        val card = group.cards().first()
        val queued = mutableListOf<PendingChange>()
        val forward = group.answer(card, false, Grade.GOOD, null, now, queued::add)
        assertTrue(Session(Mode.DAILY, listOf(Round(card))).graded(forward).canGoBack)
        val restored = SharedMeaning(JSONObject(group.json.toString()))
        val corrected = restored.answer(card, false, Grade.AGAIN, forward, now + 100, queued::add)
        assertEquals(now / 1000 * 1000 + 1000, corrected.after.reviewed)
        assertEquals(120000L, corrected.after.forward.due - corrected.after.reviewed)
        assertEquals(forward.after.forward.due, queued[1].body.getJSONObject("answer").getJSONObject("expected").getLong("due"))
        assertEquals(0L, queued[1].body.getJSONObject("answer").getJSONObject("prior").getLong("at"))
        val back = restored.answer(restored.cards().first(), true, Grade.EASY, null, now + 350, queued::add)
        assertEquals(now + 350, back.after.reverse.at)
        assertEquals(corrected.after.forward, back.after.forward)
        assertEquals(0L, restored.cards()[1].forward.due)
        assertThrows(DeckStore.Changed::class.java) {
            restored.answer(card, false, Grade.GOOD, null, now + 3000, queued::add)
        }
        assertEquals(3, queued.size)
    }

    @Test fun privateSelectionStateAndDictionaryHintsStayOutOfRequests() {
        val q = LookupQuery("fr", "sens", "Je sens le sens.", 11)
        val expected = Definition("sens", "sense", "direct")
        val first = selectedChange(q, false, expected, now)
        val unconfirmed = selectedChange(q, true, expected.copy(source = "dictionary"), now + 1)
        var count = 0
        val transport = DeckTransport({ path, text ->
            val j = JSONObject(text)
            assertEquals("/review/selection", path)
            assertFalse(j.has("direct"))
            assertEquals(11, j.getInt("start"))
            assertEquals("known", j.getString("status"))
            assertFalse(j.has("expectedWord"))
            assertEquals(now + 1, j.getLong("at"))
            count++
            """{"word":"sens","meaning":"sense","status":"known"}"""
        }) { query, reading ->
            assertEquals(q, query)
            assertEquals("sense", reading.meaning)
            false
        }
        assertEquals(setOf(0), transport.send(listOf(first, unconfirmed)))
        assertEquals(1, count)
    }

    @Test fun anUnclearSelectionDoesNotBlockLaterSaves() {
        val q = LookupQuery("fr", "sens", "Je sens le sens.", 11)
        val change = selectedChange(q, false, null, now)
        var requests = 0
        val transport = DeckTransport({ _, _ ->
            if (requests++ == 0) throw LookupHttpError(422)
            """{"word":"sens","meaning":"sense","status":"learning"}"""
        }) { _, _ -> false }
        assertEquals(setOf(0), transport.send(listOf(change, change)))
        assertEquals(2, requests)
    }

    @Test fun revisionBoundEditsAndWholeWordChangesStayOrdered() {
        val group = example()
        val queued = mutableListOf<PendingChange>()
        group.change(group.cards()[0], listOf(Meaning("take flight")), queued::add)
        assertEquals(3, queued[0].body.getInt("rev"))
        val changed = queued[0].body.getJSONArray("cards").getJSONObject(0)
        assertFalse(changed.has("forward"))
        assertEquals(2, changed.getJSONArray("examples").length())
        assertFalse(changed.getJSONArray("examples").getJSONObject(1).has("art"))
        group.toggle(group.cards()[0], now, queued::add)
        assertEquals(4, queued[1].body.getInt("rev"))
        assertFalse(group.cards()[1].known)
        group.toggle(group.cards()[1], now + 1, queued::add)
        assertTrue(group.cards().all { it.known })
        assertEquals("known", queued[2].body.getString("status"))
        group.toggle(group.cards()[0], now + 2, queued::add)
        assertEquals("learning", queued[3].body.getString("status"))
        assertEquals(listOf("edit", "edit", "status", "status", "edit"), queued.map { it.route })
    }

    @Test fun onlyCompleteReceiptsRetireTheBatch() {
        val pending = List(11) { PendingChange("replay", JSONObject().put("at", now + it)) }
        var rounds = 0
        val transport = DeckTransport({ path, body ->
            assertEquals("/deck/replay", path)
            val n = JSONArray(body).length()
            assertEquals(if (rounds++ == 0) 8 else 3, n)
            JSONArray(List(n) { it != 1 }).toString()
        }) { _, _ -> false }
        assertEquals(setOf(1, 9), transport.send(pending))
        assertThrows(IllegalStateException::class.java) {
            DeckTransport({ _, _ -> "[]" }) { _, _ -> false }.send(pending)
        }
        assertThrows(IOException::class.java) {
            DeckTransport({ _, _ -> throw IOException() }) { _, _ -> false }.send(pending)
        }
    }

    @Test fun invalidOrDuplicateGroupsCannotReplaceTheLastGoodDeck() {
        val row = example().json
        val response = JSONArray().put(row)
        val transport = DeckTransport({ path, _ ->
            assertEquals("/deck/study", path)
            response.toString()
        }) { _, _ -> false }
        assertEquals(2, transport.groups().single().cards().size)
        val second = example().json
        response.put(second)
        assertThrows(IllegalArgumentException::class.java) { transport.groups() }
        second.put("key", "fr:second")
        // Even distinct groups cannot reuse another meaning's stable ID.
        assertThrows(IllegalArgumentException::class.java) { transport.groups() }
        response.remove(1)
        row.getJSONArray("cards").getJSONObject(0).put("sid", 0)
        assertThrows(IllegalArgumentException::class.java) { transport.groups() }
    }
}
