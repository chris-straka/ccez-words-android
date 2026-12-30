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
        assertEquals(Card("", "fr", "béton", "concrete", phrase.line, phrase.translation,
            focusStart = phrase.line.indexOf("béton")), word.draft("concrete"))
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

    @Test fun aSingleSavedHomographCanStillBeTheWrongCard() {
        val pound = Card("currency", "fr", "la livre", "pound", "La livre a chuté.", "The pound fell.")
        val book = Card("book", "fr", "le livre", "book", form = "livre", known = true)
        assertNull(pound.select("livre").savedCard(listOf(pound, book)))
        assertNull(pound.select("livre").savedCard(listOf(book.copy(word = "livre"))))
        assertNull(pound.copy(translation = "").select("livre").savedCard(listOf(book)))
        assertEquals(book, phrase.copy(line = "Un livre est là.", translation = "A book is there.")
            .select("livre").savedCard(listOf(book)))
    }

    @Test fun newCardKeepsTheExactOccurrenceAndIgnoresAStalePosition() {
        val line = "Il livre le livre."
        val source = phrase.copy(line = line, translation = "He delivers the book.")
        val start = line.lastIndexOf("livre")
        val selection = SentenceSelection(source, start until start + 5)
        val book = selection.draft("book").copy(id = "book")
        assertEquals(selection.span, book.focusRange())
        assertEquals(book, selection.savedCard(listOf(book)))
        assertNull(source.select("livre").savedCard(listOf(book)))
        assertEquals(3..7, book.copy(focusStart = 100).focusRange())
        assertEquals(selection.span, book.copy(line = "  $line", focusStart = start + 2).exampleCard()!!.focusRange())
        assertEquals(-1, book.copy(cue = "C’est un livre.").exampleCard()!!.focusStart)
        assertEquals(-1, book.copy(practice = Practice("Le livre est là.", "The book is there.", "book"))
            .forReview().focusStart)
    }

    @Test fun linkedTapsNeverToggleAnotherCardsSpellingOrNeedItsGloss() {
        val example = Card("other", "fr", "bien", "well", "🌱 Je me sens bien dans ce sens.", "")
        val noun = Card("noun", "fr", "sens", "meaning", known = true)
        val first = example.select("sens")
        assertNull(first.savedCard(listOf(noun), linked = true))
        assertNull(first.meaning(null))
        assertTrue(first.canSend)
        val long = "a".repeat(101)
        assertFalse(example.copy(line = long).select(long).canSend)
        assertEquals(example, example.select("bien").savedCard(listOf(example), linked = true))
        val uncertain = noun.copy(line = example.line)
        assertNull(uncertain.select("sens").savedCard(listOf(uncertain), linked = true))
        val at = example.line.lastIndexOf("sens")
        val saved = uncertain.copy(focusStart = at)
        assertNull(first.savedCard(listOf(saved), linked = true))
        assertEquals(saved, SentenceSelection(example, at until at + 4).savedCard(listOf(saved), linked = true))
    }

    @Test fun editsRetainTheTappedOccurrenceAndRejectAmbiguousRewrites() {
        val example = Card("other", "fr", "bien", "well", "🌱 Je me sens bien dans ce sens.", "")
        val at = example.line.lastIndexOf("sens")
        val second = SentenceSelection(example, at until at + 4)
        assertEquals(at, second.edited("sens", example.line, "new translation")!!.span.first)
        assertNull(second.edited("sens", "Hier, " + example.line, ""))
        assertNull(second.edited("sentir", example.line, ""))
        assertEquals(11, second.edited("sens", "🌱 Dans ce sens.", "")!!.span.first)
    }
}
