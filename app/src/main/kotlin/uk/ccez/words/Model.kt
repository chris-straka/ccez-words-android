package uk.ccez.words

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ceil

enum class Grade { AGAIN, GOOD, EASY }

data class Schedule(val due: Long = 0, val good: Int = 1, val easy: Int = 4) {
    fun next(grade: Grade, now: Long): Schedule {
        val days = when (grade) {
            Grade.AGAIN -> return Schedule(now + 600_000)
            Grade.GOOD -> good
            Grade.EASY -> easy
        }
        return Schedule(now + 86_400_000L * days, ceil(days * 2.5).toInt(), ceil(days * 2.5 * 1.3).toInt())
    }
}

data class Card(
    val id: String, val lang: String, val word: String, val meaning: String,
    val line: String = "", val translation: String = "", val form: String = word,
    val reading: String = "", val cue: String = "", val hook: String = "", val title: String = "",
    val target: String = "en", val image: Long? = null, val saved: Long = 0, val reviewed: Long = 0,
    val weak: Boolean = false, val forward: Schedule = Schedule(), val reverse: Schedule = Schedule(),
    val local: Boolean = false,
) {
    fun schedule(back: Boolean) = if (back) reverse else forward
    fun updated(back: Boolean, schedule: Schedule, time: Long, grade: Grade) =
        if (back) copy(reverse = schedule)
        else copy(forward = schedule, reviewed = time, weak = grade == Grade.AGAIN)
}

// A second tap extends the selection, keeping punctuation between the words.
internal val wordTokens = Regex("""[\p{L}\p{M}\p{N}]+(?:['’\-][\p{L}\p{M}\p{N}]+)*""")
internal fun selectRange(start: IntRange?, tapped: IntRange): IntRange? = when {
    start == null -> tapped
    start == tapped -> null
    tapped.first in start -> tapped
    else -> minOf(start.first, tapped.first)..maxOf(start.last, tapped.last)
}

enum class Mode(val label: String) {
    DAILY("Daily review"), REVERSE("Reverse recall"),
    WEAK("Weak words"), FRIENDS("False friends"), GRAMMAR("Grammar");
    val scheduled get() = this == DAILY || this == REVERSE
    val exercise get() = this == FRIENDS || this == GRAMMAR
}

data class Question(
    val lang: String, val mode: Mode, val prompt: String, val answer: String,
    val distractor: String, val reason: String, val contrast: String, val translation: String,
    val example: String = prompt.replace("____", answer),
) {
    val id get() = "quiz:$lang:${mode.name}:$prompt"
    val card get() = Card(id, lang, prompt, answer, line = example, translation = translation,
        form = if (mode == Mode.GRAMMAR) answer else prompt.substringAfter(' '))

    fun lesson(selected: String) = """
        ${language(lang)} ${mode.label}
        Prompt: $prompt
        Learner chose: $selected
        Best match: $answer. $reason
        Other choice: $distractor. $contrast
        Example: $example
        English: $translation
    """.trimIndent()
}

// Only quiz questions use this local schedule. Linked vocabulary grades stay independent.
fun List<Question>.due(lang: String, mode: Mode, times: Map<String, Schedule>, now: Long) =
    filter { it.lang == lang && it.mode == mode && (times[it.id]?.due ?: 0L) <= now }

fun List<Card>.eligible(mode: Mode, now: Long): List<Card> = when (mode) {
    Mode.DAILY, Mode.REVERSE -> {
        val back = mode == Mode.REVERSE
        filter { it.schedule(back).due <= now }.sortedBy { it.schedule(back).due.takeIf { t -> t > 0 } ?: Long.MAX_VALUE }
    }
    Mode.WEAK -> filter { it.weak }
    else -> emptyList()
}

fun String.normalize() = Normalizer.normalize(trim().lowercase(Locale.ROOT), Normalizer.Form.NFC)
    .replace('’', '\'').replace(Regex("\\s+"), " ")
fun String.searchKey() = Normalizer.normalize(normalize(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace("œ", "oe").replace("ß", "ss")
fun language(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
val languages = listOf("fr", "de", "es", "it", "pt", "nl", "ja", "ko", "zh", "sv", "pl", "ru", "uk",
    "ar", "hi", "tr", "vi", "el", "da", "fi", "no", "he", "id", "en")
