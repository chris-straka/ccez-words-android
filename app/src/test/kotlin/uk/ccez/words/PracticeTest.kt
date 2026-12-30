package uk.ccez.words

import org.junit.Assert.*
import org.junit.Test

class PracticeTest {
    private val source = Card("1", "fr", "déposer", "to drop off",
        "Je dois déposer Luc.", "I must drop Luc off.", "déposer", image = 4)
    private val pair = Practice("On va déposer ma sœur au parc.", "We’ll drop off my sister at the park.", "drop off")
    private val ready = source.copy(practice = pair)

    @Test fun bothDirectionsKeepTheSavedSenseAndSchedule() {
        val shown = ready.forReview()
        assertEquals("déposer", shown.line.substring(shown.focusRange()!!))
        assertEquals("drop off", shown.translation.substring(shown.reviewTranslation()!!.focus.single()))
        assertEquals(source.image, shown.image)
        assertEquals(source.forward, shown.forward)
        assertEquals(source.line, ready.line)
        assertNotEquals(source.exampleKey(), source.copy(meaning = "to file").exampleKey())
        assertNotEquals(source.exampleKey(), source.copy(line = "Autre phrase.").exampleKey())
        assertEquals(source.line, ready.copy(local = true).forReview().line)
        assertEquals(source.line, ready.copy(practice = pair.copy(focus = "place")).forReview().line)
    }

    @Test fun refreshNeverSwapsTheCurrentPromptOrItsAudio() {
        assertEquals(source.line, ready.keepVisible(source).forReview().line)
        assertEquals(pair.line, source.keepVisible(ready).forReview().line)
        assertNull(source.copy(meaning = "to file").keepVisible(ready).practice)
        val s = Session(Mode.DAILY, listOf(Round(ready)))
        assertEquals(pair.line, s.reviewCue(true)?.text)
        assertNull(s.copy(mode = Mode.REVERSE).reviewCue(true))
        assertEquals(pair.line, s.copy(mode = Mode.REVERSE, revealed = true).reviewCue(true)?.text)
    }
}
