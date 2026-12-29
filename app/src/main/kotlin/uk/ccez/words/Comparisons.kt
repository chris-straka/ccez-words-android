package uk.ccez.words

data class WordPair(val term: String, val meaning: String)
data class ComparisonKey(val lang: String, val target: String, val word: String, val meaning: String, val form: String)
data class ComparisonsForCard(
    val key: ComparisonKey, val trap: WordPair?, val sound: WordPair?,
    val trapText: String? = null, val soundText: String? = null,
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
        val text = normalize().replace('’', '\'')
        val prefix = when (language) {
            "fr" -> listOf("le ", "la ", "un ", "une ", "l'")
            "de" -> listOf("der ", "die ", "das ")
            else -> listOf("the ", "a ", "an ", "to ")
        }
        return prefix.firstOrNull(text::startsWith)?.let(text::removePrefix) ?: text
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

internal fun Card.usageNote(): WordPair? = Comparisons.trap(this) ?: syncedNotes()?.trap
internal fun Card.soundNote(): WordPair? = Comparisons.sound(this) ?: syncedNotes()?.sound

// Keep exactly the same opening messages on screen and in follow-up context.
// Older companions provide pairs without a prepared explanation.
internal fun Card.openers(): List<String> = buildList {
    val saved = syncedNotes()
    usageNote()?.let { pair ->
        val text = saved?.takeIf { it.trap == pair }?.trapText
        add(text ?: "Here, “$word” means “$meaning”. To say “${pair.term}”, use “${pair.meaning}”.")
    }
    soundNote()?.let { pair ->
        val text = saved?.takeIf { it.sound == pair }?.soundText
        val example = reviewExample()
        val spoken = example?.focusRange()?.let { example.line.substring(it) } ?: word
        add(text ?: "“$spoken” sounds like “${pair.term}”, which means “${pair.meaning}”.")
    }
}
