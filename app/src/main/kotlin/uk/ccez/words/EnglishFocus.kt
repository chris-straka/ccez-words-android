package uk.ccez.words

// The companion supplies the exact source form, but only a gloss on the English side.
// Keep the short gloss if the example cannot be aligned unambiguously.
internal object EnglishFocus {
    private val tokens = Regex("""[\p{L}\p{M}\p{N}]+(?:['’][\p{L}\p{M}\p{N}]+)*""")
    private val separators = Regex("[,;/；]")
    private val particles = setOf("off", "down", "up", "out", "on", "over", "back", "away", "in", "through", "aside")
    private val pronouns = setOf("me", "you", "him", "her", "it", "us", "them", "this", "that")
    private val determiners = setOf("my", "your", "his", "her", "our", "their", "a", "an", "the", "this", "that")
    private val irregular = listOf("be am is are was were been being", "have has had", "do does did done",
        "go goes went gone", "get got gotten", "make made", "take took taken", "give gave given",
        "leave left", "keep kept", "hold held", "bring brought", "put putting", "set setting",
        "run ran running", "come came", "fall fell fallen", "see saw seen", "say said", "find found",
        "break broke broken", "lose lost", "cut cutting", "write wrote written", "stand stood",
        "shoot shot", "throw threw thrown", "build built", "withdraw withdrew withdrawn", "think thought",
        "understand understood", "forgive forgave forgiven", "win won winning", "speak spoke spoken")
        .associate { it.substringBefore(' ') to it.split(' ') }

    private fun matches(word: String, base: String): Boolean {
        if (word == base) return true
        if (base.length < 2 || base in setOf("to", "in", "of", "a", "an", "the", "and", "it")) return false
        if (word in irregular[base].orEmpty() || word == base + "s" || word == base + "es") return true
        if (base == "be") return false
        val stem = base.removeSuffix("e")
        if (word == stem + "ed" || word == stem + "ing" || word == base + "ing") return true
        if (base.endsWith('y') && word in listOf(base.dropLast(1) + "ied", base.dropLast(1) + "ies")) return true
        val doubled = base + base.last()
        return word == doubled + "ed" || word == doubled + "ing"
    }

    fun ranges(meaning: String, sentence: String): List<IntRange> {
        val words = tokens.findAll(sentence).toList()
        if (words.isEmpty()) return emptyList()
        val values = words.map { it.value.lowercase().replace('’', '\'') }
        val hits = mutableSetOf<List<IntRange>>()
        for (label in meaning.split(separators)) {
            val terms = tokens.findAll(label).map { it.value.lowercase().replace('’', '\'') }.toList()
            val verb = terms.firstOrNull() == "to" && terms.size >= 2 && terms[1] !in listOf("which", "whom", "what")
            val phrase = when {
                verb -> terms.drop(1).dropLastWhile { it == "something" || it == "someone" }
                terms.size > 1 && terms.first() in listOf("a", "an", "the") -> terms.drop(1)
                else -> terms
            }
            if (phrase.isEmpty() || phrase.size > words.size) continue
            val inflected = if (verb) 0 else phrase.lastIndex
            for (i in 0..words.size - phrase.size) {
                val last = i + phrase.lastIndex
                if (phrase.indices.all { k ->
                        if (k == inflected) matches(values[i + k], phrase[k]) else values[i + k] == phrase[k]
                    } && (i until last).all { k ->
                        sentence.substring(words[k].range.last + 1, words[k + 1].range.first).all { it.isWhitespace() || it == '-' }
                    }) {
                    hits.add(listOf(words[i].range.first..words[last].range.last))
                } else if (verb && phrase.size == 2 && phrase[1] in particles && matches(values[i], phrase[0])) {
                    // "drop you off" and "puts her bag down" have a separate object.
                    for (j in i + 2..minOf(i + 4, words.lastIndex)) {
                        if (values[j] != phrase[1]) continue
                        val objectStart = values[i + 1]
                        val allowed = if (j == i + 2) objectStart in pronouns || words[i + 1].value.first().isUpperCase()
                            else objectStart in determiners
                        if (allowed && (i until j).all { k ->
                                sentence.substring(words[k].range.last + 1, words[k + 1].range.first).isBlank()
                            })
                            hits.add(listOf(words[i].range, words[j].range))
                    }
                }
            }
        }
        // A longer synonym can contain a shorter one. Disjoint hits are ambiguous.
        val longest = hits.maxByOrNull { it.last().last - it.first().first } ?: return emptyList()
        return longest.takeIf { hits.all { hit ->
            hit.all { part -> longest.any { part.first in it && part.last in it } }
        } }.orEmpty()
    }
}
