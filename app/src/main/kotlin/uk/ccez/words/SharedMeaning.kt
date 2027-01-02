package uk.ccez.words

import org.json.JSONArray
import org.json.JSONObject
import uk.ccez.words.client.Reading

/** A server group retains every sense, example and revision. A displayed card
 * is only a projection. Its ID is stable across source-app installs. */
internal class SharedMeaning(val json: JSONObject) {
    val key = json.getString("key")
    val lang = json.getString("lang")
    val word = json.getString("word")
    private val saved = json.getLong("saved")
    private val known get() = json.getString("status") == "known"
    private val rows = json.getJSONArray("cards").objects()
    val origins = json.optJSONArray("sources")?.objects()?.map { it.getString("id") }.orEmpty()

    init {
        require(key.isNotBlank() && lang.isNotBlank() && word.isNotBlank() && rows.isNotEmpty())
        require(json.getLong("rev") > 0 && json.getString("status") in setOf("known", "learning"))
    }

    private fun asCard(row: JSONObject): Card {
        val sid = row.getLong("sid")
        require(sid > 0 && row.getString("meaning").isNotBlank())
        val examples = row.getJSONArray("examples").objects()
        val example = examples.firstOrNull { !it.isNull("art") || !it.isNull("picture") } ?: examples.first()
        val image = when {
            !example.isNull("art") -> -example.getLong("art")
            !example.isNull("picture") -> example.getLong("picture")
            else -> null
        }
        val forward = row.getJSONObject("forward")
        return Card("words:$sid", lang, word, row.getString("meaning"), example.getString("line"),
            example.optString("translation"), example.optString("form").ifBlank { word },
            hook = if (example.isNull("hook")) "" else example.getString("hook"), image = image, saved = saved,
            reviewed = forward.getLong("at"), weak = forward.optString("grade") == "AGAIN",
            forward = forward.schedule(), reverse = row.getJSONObject("reverse").schedule(),
            known = known || row.optBoolean("known"), groupKey = key, label = example.optString("focus"))
    }

    fun cards() = rows.map(::asCard)

    // Always edit the exact sense the learner saw. A refresh may have
    // replaced its contents, even if it left the word untouched.
    private fun row(card: Card): JSONObject {
        val found = rows.singleOrNull { "words:${it.getLong("sid")}" == card.id }
        if (found == null || card.groupKey != key || card.saved != saved ||
            card.meaning != found.getString("meaning") || asCard(found).known != card.known) throw DeckStore.Changed()
        return found
    }

    fun answer(card: Card, back: Boolean, grade: Grade, replacing: LastGrade?, now: Long,
               queue: (PendingChange) -> Unit): LastGrade {
        val row = row(card)
        val current = asCard(row)
        val expected = (replacing?.after ?: card).schedule(back)
        if (current.known || current.schedule(back) != expected || (replacing == null && expected.due > now)) {
            throw DeckStore.Changed()
        }
        // The service stores forward clocks in seconds, reverse in milliseconds.
        // Corrections reuse the original basis and advance past the filed grade.
        val unit = if (back) 1L else 1000L
        val at = maxOf(now / unit * unit, expected.at + unit)
        val next = card.schedule(back).next(grade, at)
        val payload = JSONObject().put("id", card.id).put("saved", saved).put("meaning", card.meaning)
            .put("target", card.target).put("back", back).put("grade", grade.name)
            .put("expected", expected.side())
        if (replacing != null) payload.put("prior", card.schedule(back).side())
        queue(PendingChange("replay", JSONObject().put("at", now).put("answer", payload)))
        row.put(if (back) "reverse" else "forward", next.side().put("grade", grade.name))
        return LastGrade(grade, card.updated(back, next, at, grade))
    }

    private fun edit(changes: JSONArray, queue: (PendingChange) -> Unit) {
        val rev = json.getLong("rev")
        queue(PendingChange("edit", JSONObject().put("source", "words").put("lang", lang)
            .put("word", word).put("rev", rev).put("cards", changes)))
        json.put("rev", rev + 1)
    }

    fun toggle(card: Card, now: Long, queue: (PendingChange) -> Unit) {
        val row = row(card)
        val whole = !card.known && rows.all { it === row || it.optBoolean("known") }
        if (whole != known) {
            val status = if (whole) "known" else "learning"
            queue(PendingChange("status", JSONObject().put("lang", lang).put("word", word).put("status", status)
                .put("at", now).put("from", "words-android")))
            json.put("status", status)
        }
        if (!whole && row.optBoolean("known") != !card.known) {
            row.put("known", !card.known)
            edit(JSONArray().put(row.patch()), queue)
        }
    }

    fun change(card: Card, meanings: List<Meaning>, queue: (PendingChange) -> Unit) {
        val row = row(card)
        if (known) throw DeckStore.Changed()
        val first = meanings.first().text.trim()
        val patch = JSONArray()
        if (first != card.meaning) {
            row.put("meaning", first)
            for (example in row.getJSONArray("examples").objects()) {
                example.remove("art")
                example.remove("picture")
                example.put("focus", first.substringBefore(','))
            }
            patch.put(row.patch())
        }
        for (extra in meanings.drop(1)) {
            if (rows.any { it.getString("meaning").normalize() == extra.text.normalize() }) throw DeckStore.AlreadySaved()
            val example = JSONObject().put("line", extra.example.trim().ifBlank { word })
                .put("translation", extra.translation.trim()).put("form", word)
                .put("focus", extra.text.trim().substringBefore(','))
            // The server allocates a stable ID before this new meaning becomes reviewable.
            patch.put(JSONObject().put("sid", 0).put("meaning", extra.text.trim())
                .put("examples", JSONArray().put(example)))
        }
        if (patch.length() > 0) edit(patch, queue)
    }
}

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }

private fun JSONObject.schedule() = Schedule(getLong("due"), getInt("good"), getInt("easy"),
    getLong("at"), optString("fsrs"))

internal fun Schedule.side(at: Long = this.at) = JSONObject().put("due", due).put("at", at).put("good", good)
    .put("easy", easy).put("fsrs", fsrs)

private fun JSONObject.patch() = JSONObject().put("sid", getLong("sid")).put("meaning", getString("meaning"))
    .put("known", optBoolean("known")).put("examples", getJSONArray("examples"))

internal data class PendingChange(val route: String, val body: JSONObject)

internal fun selectedChange(query: LookupQuery, known: Boolean, preview: Definition?, now: Long): PendingChange {
    val expected = preview?.takeIf { it.guarded }?.let { Reading(it.head, it.meaning, "new") }
    return PendingChange("selection", query.request(if (known) "known" else "learning", expected, now)
        .put("direct", preview?.source == "direct"))
}

// Stable sense IDs win. Older companions can contribute context only if
// exactly one card has the same language, headword, answer and direction.
internal fun combinedDeck(origin: String, groups: List<SharedMeaning>, companion: List<Card>,
                          ids: Map<String, Long>): List<Card> {
    val cards = groups.flatMap { group -> group.cards() }
    val knownIds = cards.mapTo(mutableSetOf()) { it.id }
    val sourceIds = groups.flatMapTo(mutableSetOf()) { it.origins }
    fun Card.signature() = listOf(lang, word.normalize(), meaning.normalize(), target)
    val bySense = companion.filter { it.id in ids }.associateBy { "words:${ids[it.id]}" }
    val older = companion.filterNot { it.id in ids }.groupBy { it.signature() }
    val signatures = cards.groupingBy { it.signature() }.eachCount()
    val linked = cards.map { card ->
        val old = bySense[card.id] ?: older[card.signature()]?.singleOrNull()
            ?.takeIf { signatures[card.signature()] == 1 }
        val equal = old?.takeIf { it.signature() == card.signature() }
        card.copy(groupOrigin = origin, companionId = equal?.id, companionSaved = equal?.saved ?: 0,
            title = equal?.title.orEmpty(), reading = equal?.reading.orEmpty(),
            artState = equal?.artState.orEmpty(), focusStart = equal?.takeIf { it.line == card.line && it.form == card.form }
                ?.focusStart ?: -1)
    }
    return linked + companion.filterNot { card ->
        card.target == "en" && (card.id in sourceIds || "words:${ids[card.id]}" in knownIds ||
            card.signature() in signatures)
    }
}
