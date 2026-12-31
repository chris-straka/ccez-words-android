package uk.ccez.words

// Linked cards and local cards use the same opaque FSRS state. No network
// dependency for an answer or for a preview at the time of review.
internal object WordsClock {
    init { System.loadLibrary("words_scheduler") }

    external fun selection(text: String, start: Int, end: Int): String
    external fun install(root: String, lang: String, source: String): Boolean
    external fun definition(root: String, lang: String, term: String, translation: String): String
    private external fun step(state: String, at: Long, due: Long, now: Long, grade: String): String

    fun intervals(s: Schedule, now: Long): List<Long> =
        step(s.fsrs, s.answeredAt(), s.due, now, "").split('|').map(String::toLong)

    fun answer(s: Schedule, grade: Grade, now: Long): Schedule {
        val (delay, state) = step(s.fsrs, s.answeredAt(), s.due, now, grade.name).split('|', limit = 2)
        val next = Schedule(due = now + delay.toLong(), at = now, fsrs = state)
        val options = intervals(next, now)
        return next.copy(good = legacyDays(options[1]), easy = legacyDays(options[2]))
    }

    private fun legacyDays(ms: Long) = (ms / 86_400_000).coerceAtLeast(1).toInt()
}

internal fun intervalLabel(ms: Long) = when {
    ms < 86_400_000 -> "${ms / 60_000} min"
    ms == 86_400_000L -> "1 day"
    else -> "${ms / 86_400_000} days"
}
