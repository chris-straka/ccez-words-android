package uk.ccez.words

import org.junit.Assert.*
import org.junit.Test

class StudyTest {
    val card = Card("a", "fr", "épave", "wreck", "L’épave est rouillée.")
    @Test fun queueRespectsTimeAndDirection() {
        val past = card.copy(id = "b", forward = Schedule(5))
        val future = card.copy(id = "c", forward = Schedule(11))
        val deck = listOf(card, past, future)
        assertEquals(listOf(past, card), deck.eligible(Mode.DAILY, 10))
        assertEquals(deck, deck.eligible(Mode.REVERSE, 10))
        assertEquals(3, deck.eligible(Mode.DAILY, 11).size)
    }

    @Test fun gradingOneMeaningOrDirectionLeavesTheOthersAlone() {
        val second = card.copy(id = "b", meaning = "wrecked ship")
        val reviewed = card.updated(false, card.forward.next(Grade.AGAIN, 10), 10, Grade.AGAIN)
        assertEquals(600_010, reviewed.forward.due)
        assertEquals(Schedule(), reviewed.reverse)
        val back = reviewed.updated(true, reviewed.reverse.next(Grade.EASY, 10), 20, Grade.EASY)
        assertEquals(reviewed.forward, back.forward)
        assertEquals(345_600_010, back.reverse.due)
        assertEquals(10, back.reverse.good)
        assertEquals(13, back.reverse.easy)
        assertEquals(listOf(back), listOf(back, second).eligible(Mode.WEAK, 10))
        assertEquals(Schedule(), second.forward)
    }

    @Test fun blanksNeverSplitLongerWordsOrGuessBetweenMatches() {
        assertEquals(Gap("L’____ est rouillée.", "épave"), card.gap)
        assertNull(card.copy(word = "pa", form = "pa").gap)
        assertNull(card.copy(line = "épave, épave").gap)
        assertNull(card.copy(line = "épave.").gap)
        assertEquals("refondre", card.copy(line = "Il faut refondre le système.", form = "refondre").gap!!.missing)
        assertEquals("本", card.copy(line = "本を読む", form = "本").gap!!.missing)
    }

    @Test fun searchIsMorePermissiveThanGrading() {
        assertEquals("epave", "Épave".searchKey())
        assertEquals("l'épave", "  L’ÉPAVE ".normalize())
        assertNotEquals("epave", "Épave".normalize())
    }

    @Test fun questionsHaveTwoDistinctChoicesAndExamples() {
        assertEquals(40, questions.map { it.card.id }.distinct().size)
        for (q in questions) {
            assertNotEquals(q.answer.normalize(), q.distractor.normalize())
            assertTrue(q.reason.isNotBlank() && q.translation.isNotBlank())
            if (q.mode == Mode.GRAMMAR) {
                assertTrue(q.prompt.contains("____"))
                assertFalse(q.card.line.contains("____"))
                assertTrue(q.card.line.contains(q.answer))
            }
        }
    }
}
