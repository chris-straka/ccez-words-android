package uk.ccez.words

/** A review-only example. The library and edits always refer to the saved pair. */
data class Practice(val line: String, val translation: String, val focus: String)

internal data class ExampleKey(
    val term: ComparisonKey, val line: String, val translation: String,
)

internal fun Card.exampleKey() = ExampleKey(comparisonKey(), line, translation)

internal fun Card.forReview(): Card {
    val sample = practice ?: return this
    if (known || local || target != "en" || lang == target || sample.focus.isBlank() ||
        !sample.translation.contains(sample.focus)) return this
    val shown = copy(line = sample.line, translation = sample.translation, cue = "", hook = "", focusStart = -1)
    return shown.takeIf { it.reviewExample() != null } ?: this
}

// Background sync can prepare the next card. Keep the visible pair through
// reveal or correction, including when it opened on the original example.
internal fun Card.keepVisible(old: Card?): Card =
    if (old != null && id == old.id && saved == old.saved && exampleKey() == old.exampleKey())
        copy(practice = old.practice) else this
