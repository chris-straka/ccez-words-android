package uk.ccez.words

import org.junit.Assert.*
import org.junit.Test

class SnippetsTest {
    @Test fun sameWordInDifferentSentences() {
        val text = "Le bus arrive. 🚲 Le bus repart."
        val words = snippetTokens(text, "fr")
        val selection = selectRange(words[3], words[4])!!
        assertEquals(Extract("Le bus", "🚲 Le bus repart.", 3), selectedText(text, selection))
        assertNull(selectedText(text, words.first().first..words.last().last))
        assertNull(selectedText(text, 15..15))
    }
    @Test fun noSpacesRequired() {
        val text = "在学校。"
        val words = snippetTokens(text, "zh")
        assertEquals(Extract("学校", text, 1), selectedText(text, selectRange(words[2], words[1])!!))
    }
}
