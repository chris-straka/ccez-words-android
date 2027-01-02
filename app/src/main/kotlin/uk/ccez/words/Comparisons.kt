package uk.ccez.words

data class WordPair(val term: String, val meaning: String)
data class ComparisonKey(val lang: String, val target: String, val word: String, val meaning: String, val form: String)
data class ComparisonsForCard(
    val key: ComparisonKey, val trap: WordPair?, val sound: WordPair?,
)

internal fun Card.comparisonKey() = ComparisonKey(lang, target, word.trim(), meaning.trim(), form.trim().ifBlank { word.trim() })
internal fun Card.syncedNotes() = comparisons?.takeIf { it.key == comparisonKey() }

// Mirror comparisons.tsv in Words for Mac. Match complete spellings, including accents.
private object Comparisons {
    private val traps = mutableMapOf<Triple<String, String, String>, WordPair>()
    private val sounds = mutableMapOf<String, WordPair>()

    init {
        val stream = checkNotNull(Card::class.java.getResourceAsStream("/comparisons.tsv"))
        stream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.isBlank() || line.startsWith('#')) continue
                val fields = line.split('\t')
                val (kind, language, word, gloss, contrast) = fields
                when (kind) {
                    "false" -> for (meaning in gloss.split('|')) {
                        traps[Triple(language, word.normalize(), meaning.normalize())] = WordPair(contrast, fields[5])
                    }
                    "sound" -> {
                        require(language == "fr")
                        sounds[word.normalize()] = WordPair(contrast, fields[5])
                        sounds[contrast.normalize()] = WordPair(word, gloss)
                    }
                    else -> error("Unexpected comparison type")
                }
            }
        }
    }

    private fun String.bare(language: String): String {
        val text = withoutArticle(language).normalize()
        return if (language == "en") text.removePrefix("to ") else text
    }

    fun trap(card: Card): WordPair? {
        if (card.target != "en" || card.lang !in setOf("fr", "de")) return null
        val term = card.word.bare(card.lang)
        return card.meaning.split(',', ';', '/', '；').firstNotNullOfOrNull {
            traps[Triple(card.lang, term, it.bare("en"))]
        }
    }

    fun sound(card: Card): WordPair? {
        if (card.target != "en" || card.lang != "fr") return null
        // A conjugated form in the prompt can sound different from the headword.
        val source = card.reviewExample()
        val term = source?.focusRange()?.let { source.line.substring(it) } ?: card.word
        return sounds[term.bare("fr")]
    }
}

// Strip only the leading article. Keep the original spelling and case.
internal fun String.withoutArticle(language: String): String {
    val text = trim()
    val articles = when (language) {
        "fr" -> listOf("le ", "la ", "les ", "un ", "une ", "des ", "l’", "l'")
        "de" -> listOf("der ", "die ", "das ", "ein ", "eine ")
        "en" -> listOf("the ", "a ", "an ")
        else -> return text
    }
    val prefix = articles.firstOrNull { text.startsWith(it, ignoreCase = true) } ?: return text
    return text.drop(prefix.length).ifBlank { text }
}

internal fun Card.usageNote(): WordPair? = Comparisons.trap(this) ?: syncedNotes()?.trap
internal fun Card.soundNote(): WordPair? = Comparisons.sound(this) ?: syncedNotes()?.sound

internal data class ComparisonRow(val term: String, val label: String, val gloss: String, val original: Boolean = false) {
    val text get() = "$label → $gloss"

    fun question(card: Card) = if (original) "How do I use “$term” ($gloss)? Give me a short example."
        else "How is “$term” ($gloss) different from “${card.word}”? Give me a short example."

    fun inDeck(cards: List<Card>, lang: String) = original || cards.any {
        it.lang == lang && (it.word.normalize() == term.normalize() ||
            term == term.withoutArticle(lang) && it.word.withoutArticle(lang).normalize() == term.normalize())
    }
}

internal fun Card.openers() = comparisonRows().map { rows -> rows.joinToString("\n") { it.text } }

// The sound pair goes together. Give the false friend its own bubble
// without repeating the saved sense when both comparisons are present.
internal fun Card.comparisonRows(): List<List<ComparisonRow>> = buildList {
    val trap = usageNote()
    val sound = soundNote()
    if (trap == null && sound == null) return@buildList
    // Keep articles when shortening would merge distinct words like der See and die See.
    val terms = listOfNotNull(word, sound?.term, trap?.meaning)
    fun distinctTerm(term: String): String {
        val short = term.withoutArticle(lang)
        val ambiguous = terms.any { it != term && it.withoutArticle(lang).equals(short, ignoreCase = true) }
        return if (ambiguous) term else short
    }
    fun label(term: String): String {
        val text = distinctTerm(term)
        return if (lang == "fr") text.replaceFirstChar { it.uppercaseChar() } else text
    }
    fun row(term: String, gloss: String) = ComparisonRow(distinctTerm(term), label(term), gloss.withoutArticle(target))
    val spoken = form.withoutArticle(lang)
    var sourceTerm = label(word)
    if (sound != null && spoken.isNotEmpty() && !spoken.equals(word.withoutArticle(lang), ignoreCase = true)) {
        sourceTerm += " ($spoken)"
    }
    val source = ComparisonRow(word, sourceTerm, shortAnswer().withoutArticle(target), original = true)
    if (sound != null) add(listOf(source, row(sound.term, sound.meaning)))
    if (trap != null) {
        // The false friend arrives in the opposite language direction.
        val equivalent = row(trap.meaning, trap.term)
        add(if (sound == null) listOf(source, equivalent) else listOf(equivalent))
    }
}
