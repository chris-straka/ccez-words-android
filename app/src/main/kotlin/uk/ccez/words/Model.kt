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

    val gap: Gap? by lazy {
        val token = form.ifBlank { word }.trim()
        if (line.isBlank() || token.isEmpty() || token.equals(line.trim(), true)) return@lazy null
        val matches = Regex(Regex.escape(token), RegexOption.IGNORE_CASE).findAll(line).toList()
        val match = matches.singleOrNull() ?: return@lazy null
        val start = match.range.first
        val end = match.range.last + 1
        if (token.first().isLatin() && line.getOrNull(start - 1)?.isLetter() == true ||
            token.last().isLatin() && line.getOrNull(end)?.isLetter() == true) return@lazy null
        val blank = line.replaceRange(start, end, "____")
        if (blank.none(Char::isLetterOrDigit)) null else Gap(blank, match.value)
    }
}

private fun Char.isLatin() = Character.UnicodeScript.of(code) == Character.UnicodeScript.LATIN
data class Gap(val prompt: String, val missing: String)

enum class Mode(val label: String) {
    DAILY("Daily review"), REVERSE("Reverse recall"), GAP("Missing word"),
    LISTEN("Listening"), WEAK("Weak words"), FRIENDS("False friends"), GRAMMAR("Grammar");
    val scheduled get() = this == DAILY || this == REVERSE
    val exercise get() = this == FRIENDS || this == GRAMMAR
}

data class Question(
    val lang: String, val mode: Mode, val prompt: String, val answer: String,
    val distractor: String, val reason: String, val translation: String,
) {
    val card get() = Card("quiz:$lang:$prompt", lang, prompt, answer,
        line = if (mode == Mode.GRAMMAR) prompt.replace("____", answer) else prompt,
        translation = translation, hook = reason)
}

fun List<Card>.eligible(mode: Mode, now: Long): List<Card> = when (mode) {
    Mode.DAILY, Mode.REVERSE -> {
        val back = mode == Mode.REVERSE
        filter { it.schedule(back).due <= now }.sortedBy { it.schedule(back).due.takeIf { t -> t > 0 } ?: Long.MAX_VALUE }
    }
    Mode.WEAK -> filter { it.weak }
    Mode.GAP -> filter { it.gap != null }
    Mode.LISTEN -> this
    else -> emptyList()
}

fun String.normalize() = Normalizer.normalize(trim().lowercase(Locale.ROOT), Normalizer.Form.NFC)
    .replace('’', '\'').replace(Regex("\\s+"), " ")
fun String.searchKey() = Normalizer.normalize(normalize(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace("œ", "oe").replace("ß", "ss")
fun language(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
val languages = listOf("fr", "de", "es", "it", "pt", "nl", "ja", "ko", "zh", "sv", "pl", "ru", "uk",
    "ar", "hi", "tr", "vi", "el", "da", "fi", "no", "he", "id", "en")
