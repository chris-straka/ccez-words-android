package uk.ccez.words

// Mirror comparisons.tsv in Words for Mac. Match complete spellings, including accents.
private object Comparisons {
    private val traps = mutableMapOf<Triple<String, String, String>, String>()
    private val sounds = mutableMapOf<String, String>()

    init {
        val stream = checkNotNull(Card::class.java.getResourceAsStream("/comparisons.tsv"))
        stream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.isBlank() || line.startsWith('#')) continue
                val fields = line.split('\t')
                val (kind, language, word, gloss, contrast) = fields
                when (kind) {
                    "false" -> for (meaning in gloss.split('|')) {
                        traps[Triple(language, word.normalize(), meaning.normalize())] = contrast
                    }
                    "sound" -> {
                        require(language == "fr")
                        sounds[word.normalize()] = "$contrast · ${fields[5]}"
                        sounds[contrast.normalize()] = "$word · $gloss"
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

    fun trap(card: Card): String? {
        if (card.target != "en" || card.lang !in setOf("fr", "de")) return null
        val term = card.word.bare(card.lang)
        return card.meaning.split(',', ';', '/', '；').firstNotNullOfOrNull {
            traps[Triple(card.lang, term, it.bare("en"))]
        }
    }

    fun sound(card: Card): String? {
        if (card.target != "en" || card.lang != "fr") return null
        // A conjugated form in the prompt can sound different from the headword.
        val source = card.reviewExample()
        val term = source?.focusRange()?.let { source.line.substring(it) } ?: card.word
        return sounds[term.bare("fr")]
    }
}

internal fun Card.usageNote(): String? = Comparisons.trap(this)
internal fun Card.soundNote(): String? = Comparisons.sound(this)
