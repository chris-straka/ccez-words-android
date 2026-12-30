package uk.ccez.words

import org.junit.Assert.*
import org.junit.Test

class SentenceSelectionTest {
    private val phrase = Card("phrase", "fr", "maux du béton", "ills of concrete",
        "Le rapport dénonce les maux du béton dans les infrastructures publiques.",
        "The report condemns the ills of concrete in public infrastructure.",
        hook = "phrase only", image = 42, forward = Schedule(800))
    private val concrete = Card("word", "fr", "béton", "concrete", known = true)
    private fun Card.select(text: String) = SentenceSelection(this, line.indexOf(text) until line.indexOf(text) + text.length)

    @Test fun individualWordNeverTakesThePhrasesMeaningOrStatus() {
        val word = phrase.select("béton")
        assertNull(word.savedCard(listOf(phrase)))
        assertNull(word.meaning(null))
        val saved = word.savedCard(listOf(phrase, concrete))
        assertEquals(concrete, saved)
        assertEquals("concrete", word.meaning(saved))
        assertTrue(saved!!.known)
        assertEquals(Card("", "fr", "béton", "concrete", phrase.line, phrase.translation), word.draft("concrete"))
        assertTrue(word.lesson("concrete").contains("maux du 【béton】"))
        assertFalse(word.lesson("concrete").contains("phrase only"))
    }

    @Test fun extendingToTheFullPhraseUsesItsActualTranslationAndIdentity() {
        val start = phrase.select("béton").span
        val other = phrase.select("maux").span
        val selection = SentenceSelection(phrase, selectRange(start, other)!!)
        assertEquals("maux du béton", selection.term)
        assertEquals("ills of concrete", selection.meaning(null))
        assertEquals(phrase, selection.savedCard(listOf(concrete, phrase)))
        assertTrue(selection.lesson(null).contains("【maux du béton】"))
        assertEquals(start, selectRange(selection.span, start))
    }

    @Test fun freshExampleUsesDisplayedSenseAndDoesNotCopyItToAnotherWord() {
        val practice = Practice("Elle a fait le point.", "She took stock.", "took stock")
        val card = Card("practice", "fr", "faire le point", "to review", form = "a fait le point",
            practice = practice).forReview()
        assertEquals("took stock", card.select("a fait le point").meaning(null))
        assertNull(card.select("point").meaning(null))
        assertEquals(practice.line, card.select("point").draft(null).line)
    }

    @Test fun onlyChooseASavedSenseWhenUnambiguous() {
        val word = phrase.select("béton")
        val others = listOf(concrete.copy(lang = "de"), concrete.copy(word = "beton", form = "beton"),
            concrete.copy(target = "es"), concrete.copy(id = "other", meaning = "solid"))
        assertEquals(concrete, word.savedCard(others + concrete))
        assertNull(phrase.copy(translation = "").select("béton").savedCard(others + concrete))
        assertNull(word.savedCard(others.dropLast(1)))
    }

    @Test fun grammarAnswersAndRepeatedSpellingsNeedTheirOwnLookup() {
        val card = questions.first().card
        assertNull(card.select(card.form).meaning(null))
        val repeated = concrete.copy(line = "Béton ou béton ?", translation = "Concrete or concrete?")
        val at = repeated.line.lastIndexOf("béton")
        val second = SentenceSelection(repeated, at until at + 5)
        assertNull(second.savedCard(listOf(repeated)))
        assertTrue(second.lesson(null).contains("Béton ou 【béton】"))
    }
}
