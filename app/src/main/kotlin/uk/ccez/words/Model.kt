package uk.ccez.words

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ceil

enum class Grade { AGAIN, GOOD, EASY }

data class Schedule(val due: Long = 0, val good: Int = 1, val easy: Int = 4,
                    val at: Long = 0, val fsrs: String = "", val legacyProvider: Boolean = false) {
    fun next(grade: Grade, now: Long) = WordsClock.answer(this, grade, now)

    fun intervals(now: Long) = if (legacyProvider)
        listOf(600_000L, good * 86_400_000L, easy * 86_400_000L) else WordsClock.intervals(this, now)

    // Grammar questions have their own local practice schedule.

    fun nextQuiz(grade: Grade, now: Long): Schedule {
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
    val local: Boolean = false, val known: Boolean = false, val artState: String = "",
    val comparisons: ComparisonsForCard? = null,
    val practice: Practice? = null,
    val focusStart: Int = -1,
    val groupKey: String? = null, val groupOrigin: String? = null,
    val companionId: String? = null, val companionSaved: Long = 0,
    // The label that the saved example demonstrates.
    val label: String = "",
) {
    val drawing get() = artState in listOf("Sending", "Making", "Queued", "Tomorrow")
    // A missing bitmap is a download retry. Both kinds of shared ID are already illustrated.
    val needsPicture get() = !local && !known && lang != target && image == null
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

enum class Mode {
    DAILY, ALL, REVERSE, GRAMMAR;
    val scheduled get() = this == DAILY || this == REVERSE
    val exercise get() = this == GRAMMAR
}

data class Question(
    val lang: String, val prompt: String, val answer: String,
    val distractor: String, val reason: String, val contrast: String, val translation: String,
    val example: String = prompt.replace("____", answer),
) {
    // Keep the existing preference keys across the navigation change.
    val id get() = "quiz:$lang:GRAMMAR:$prompt"
    val card get() = Card(id, lang, prompt, answer, line = example, translation = translation,
        form = answer)

    fun lesson(selected: String) = """
        ${language(lang)} Grammar
        Prompt: $prompt
        Learner chose: $selected
        Best match: $answer. $reason
        Other choice: $distractor. $contrast
        Example: $example
        English: $translation
    """.trimIndent()
}

// Only quiz questions use this local schedule. Linked vocabulary grades stay independent.
fun List<Question>.due(lang: String, times: Map<String, Schedule>, now: Long) =
    filter { it.lang == lang && (times[it.id]?.due ?: 0L) <= now }

fun List<Card>.eligible(mode: Mode, now: Long): List<Card> = when (mode) {
    Mode.DAILY, Mode.REVERSE -> dailyPlan(mode == Mode.REVERSE, now).cards
    Mode.ALL -> filterNot { it.known }
    Mode.GRAMMAR -> emptyList()
}

// Only the forward grade controls Again. A reverse review has its own schedule.
fun List<Card>.libraryCards(query: String, again: Boolean): List<Card> {
    val key = query.searchKey()
    val matches = filter { c ->
        (!again || (c.weak && !c.known)) && (key.isBlank() ||
            listOf(c.word, c.meaning, c.cue, c.line, c.translation).any { key in it.searchKey() })
    }
    return if (again) matches.sortedBy { it.forward.due } else matches.sortedBy { it.known }
}

data class Meaning(val text: String = "", val example: String = "", val translation: String = "")

fun String.initialMeanings(): List<Meaning> {
    val parts = split(';', '；').map { it.trim() }.filter { it.isNotEmpty() }
    return if (parts.size in 2..9) parts.map { Meaning(it) } else listOf(Meaning(this), Meaning())
}

fun List<Meaning>.validSplit(): Boolean {
    val unique = map { it.text.normalize().removePrefix("to ") }.toSet()
    return size in 2..9 && unique.size == size && all {
        it.text.isNotBlank() && it.text.length <= 1500 && (it.example.isNotBlank() || it.translation.isBlank())
    }
}

fun Card.contextLine(): String = cue.ifBlank { line }.trim().takeUnless {
    it.equals(word.trim(), true) || it.equals(translation.trim(), true) || it.equals(meaning.trim(), true)
}.orEmpty()

// A shorter cue can replace the example, but its translation may no longer apply.
internal fun Card.exampleCard(): Card? {
    val text = contextLine()
    return when {
        text.isBlank() -> null
        text == line -> this
        else -> copy(line = text, translation = if (text == line.trim()) translation else "",
            focusStart = if (text == line.trim()) trimmedStart(line, focusStart) else -1)
    }
}

internal fun Card.reviewExample(): Card? =
    exampleCard()?.takeIf { lang != target && it.focusRange() != null }

// Linked cards list interchangeable labels for one sense. Show the one that
// the example uses, as Tube does. Distinct senses have their own cards.
// Keep the original answer for edits, matching, sync and free-form local cards.
internal fun Card.shortAnswer(): String = when {
    local || target != "en" || line.isBlank() -> meaning
    label.isNotBlank() && label in meaning.split(',').map(String::trim) -> label
    else -> meaning.firstMeaning()
}

// Offline dictionaries list several senses. Ignore separators inside brackets.
internal fun String.firstMeaning(): String {
    var depth = 0
    val end = indexOfFirst {
        when (it) { '(', '[' -> depth++; ')', ']' -> depth-- }
        depth <= 0 && it in ",;；"
    }
    return if (end < 0) this else take(end).trim().ifBlank { this }
}

// A sentence can be a useful translation even when it can't be a precise reverse prompt.
internal data class ReviewTranslation(val text: String, val focus: List<IntRange>) {
    val canPrompt get() = focus.isNotEmpty()
}

internal fun Card.reviewTranslation(): ReviewTranslation? {
    if (translation.isBlank() || translation.trim().equals(line.trim(), ignoreCase = true)) return null
    val range = practice?.takeIf { it.line == line && it.translation == translation && it.focus.isNotBlank() }
        ?.let { p -> translation.indexOf(p.focus).takeIf { it >= 0 }?.let { it until it + p.focus.length } }
    val ranges = if (range != null) listOf(range) else if (target == "en") EnglishFocus.ranges(meaning, translation) else emptyList()
    if (ranges.isEmpty() && translation.trim().equals(meaning.trim(), ignoreCase = true)) return null
    return ReviewTranslation(translation, ranges)
}

internal fun trimmedStart(line: String, start: Int) =
    if (start < 0) -1 else (start - line.takeWhile { it.isWhitespace() }.length).coerceAtLeast(-1)

// Prefer the selected occurrence. Older cards only have the saved form.
internal fun Card.focusRange(): IntRange? {
    val continuous = lang == "zh" || lang == "ja" || lang == "th"
    for (term in listOf(form.trim(), word.trim()).distinct()) {
        if (term.isEmpty()) continue
        fun matches(start: Int): Boolean = continuous || (line.getOrNull(start - 1)?.isLetter() != true &&
            (line.getOrNull(start + term.length)?.isLetter() != true || (lang == "ko" && term == form)))
        if (focusStart >= 0 && line.startsWith(term, focusStart, ignoreCase = true) && matches(focusStart))
            return focusStart until focusStart + term.length
        var start = line.indexOf(term, ignoreCase = true)
        while (start >= 0) {
            val end = start + term.length
            if (matches(start)) return start until end
            start = line.indexOf(term, end, ignoreCase = true)
        }
    }
    return null
}

fun String.normalize() = Normalizer.normalize(trim().lowercase(Locale.ROOT), Normalizer.Form.NFC)
    .replace('’', '\'').replace(Regex("\\s+"), " ")
fun String.searchKey() = Normalizer.normalize(normalize(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace("œ", "oe").replace("ß", "ss")
fun language(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
val languages = listOf("fr", "de", "es", "it", "pt", "nl", "ja", "ko", "zh", "sv", "pl", "ru", "uk",
    "ar", "hi", "tr", "vi", "el", "da", "fi", "no", "he", "id", "en")

// Bound the optional example separately so long sentences cannot displace
// the selected sense or either comparison in the companion's lesson.
internal fun Card.chatLesson() = buildString {
    appendLine("Vocabulary review, no multiple-choice question. Explain this saved sense in context.")
    appendLine("${language(lang)}: ${word.take(160)}")
    appendLine("${language(target)} meaning: ${shortAnswer().take(560)}")
    openers().forEachIndexed { i, line ->
        val kind = if (i == 0 && soundNote() != null) "similar sound" else "false friend"
        appendLine("Your opening message ${i + 1} ($kind): ${line.take(300)}")
    }
    reviewExample()?.let {
        appendLine("Example: ${it.line.take(440)}")
        if (it.translation.isNotBlank()) appendLine("Translation: ${it.translation.take(440)}")
    }
}.trim().take(2500)
