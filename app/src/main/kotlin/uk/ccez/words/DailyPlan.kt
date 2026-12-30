package uk.ccez.words

import java.time.Instant
import java.time.ZoneId

internal const val DAILY_NEW = 20
internal fun startOfDay(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

internal fun nextDay(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

internal val Schedule.isNew get() = at == 0L && due == 0L

internal data class DailyPlan(val cards: List<Card>, val extra: Int = 0)

// One meaning per spelling in a language. A learning step for today's
// meaning remains eligible, even when no more new cards can be introduced.
internal fun List<Card>.dailyPlan(
    back: Boolean, now: Long, starts: Set<Long> = emptySet(), allowance: Int = DAILY_NEW,
): DailyPlan {
    val midnight = startOfDay(now)
    val today = starts.filter { it >= midnight }
    val lastNew = today.maxOrNull() ?: (midnight - 1)
    fun Card.key() = lang to word.normalize()
    val seen = mutableMapOf<Pair<String, String>, String>()
    for (card in this) {
        val at = maxOf(card.forward.at, card.reverse.at)
        if (at > 0 && at >= midnight) seen[card.key()] = card.id
    }
    val due = mutableListOf<Card>()
    val fresh = mutableListOf<Card>()
    var since = 0
    for (card in this) {
        val side = card.schedule(back)
        if (side.at > 0 && side.at > lastNew) since++
        if (card.known || side.due > now) continue
        if (side.isNew) fresh += card else due += card
    }
    fun offer(card: Card): Boolean {
        val key = card.key()
        if (seen.getOrPut(key) { card.id } != card.id) return false
        return true
    }
    val reviews = due.sortedBy { it.schedule(back).due }.filter(::offer)
    val available = fresh.filter(::offer)
    val count = (allowance - today.size).coerceIn(0, available.size)
    val queue = buildList {
        var index = 0
        for (i in 0 until count) {
            // Recompute the spacing after sync, with credit for the reviews
            // already answered since the last introduction.
            val gap = ((reviews.size - index + since) / (count - i + 1)).coerceAtLeast(1)
            repeat((gap - since).coerceIn(0, reviews.size - index)) { add(reviews[index++]) }
            add(available[i])
            since = 0
        }
        addAll(reviews.subList(index, reviews.size))
    }
    return DailyPlan(queue, minOf(5, available.size - count))
}
