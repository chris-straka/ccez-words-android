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

    @Test fun selectAWordOrExtendItInEitherDirection() {
        val text = "L’enfant traverse la rue."
        val words = wordTokens.findAll(text).map { it.range }.toList()
        assertEquals("L’enfant", text.substring(words.first()))
        assertEquals("rue", text.substring(selectRange(null, words.last())!!))
        assertEquals("la rue", text.substring(selectRange(words[2], words[3])!!))
        assertEquals("la rue", text.substring(selectRange(words[3], words[2])!!))
        assertNull(selectRange(words[1], words[1]))
    }

    @Test fun quizSchedulesAreIndependentAndRespectTheFullRound() {
        val all = questions.due("fr", Mode.FRIENDS, emptyMap(), 100)
        val times = all.associate { it.id to Schedule().next(if (it == all.first()) Grade.AGAIN else Grade.GOOD, 100) }
        assertTrue(questions.due("fr", Mode.FRIENDS, times, 600_099).isEmpty())
        assertEquals(listOf(all.first()), questions.due("fr", Mode.FRIENDS, times, 600_100))
        assertEquals(10, questions.due("fr", Mode.FRIENDS, times, 86_400_100).size)
        assertEquals(10, questions.due("de", Mode.FRIENDS, times, 101).size)
        assertEquals(10, questions.due("fr", Mode.GRAMMAR, times, 101).size)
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
            assertTrue(q.reason.isNotBlank() && q.contrast.isNotBlank())
            assertTrue(q.translation.isNotBlank() && q.example.isNotBlank())
            assertNotEquals(q.example, q.translation)
            assertNotEquals(q.reason, q.contrast)
            assertTrue(q.lesson(q.distractor).contains("Learner chose: " + q.distractor))
            if (q.mode == Mode.GRAMMAR) {
                assertTrue(q.prompt.contains("____"))
                assertFalse(q.card.line.contains("____"))
                assertTrue(q.card.line.contains(q.answer))
            }
        }
    }
}
