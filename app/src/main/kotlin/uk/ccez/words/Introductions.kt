package uk.ccez.words

import android.content.Context

// Persist first answers separately from the moving FSRS clock. Learning
// steps, corrections, and repeated companion syncs must not count twice.
internal class Introductions(app: Context) {
    private val prefs = app.getSharedPreferences("introductions", Context.MODE_PRIVATE)

    @Synchronized fun recent(): Set<Long> = prefs.getStringSet("times", null).orEmpty()
        .mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }

    @Synchronized fun merge(incoming: Collection<Long>): Boolean {
        val existing = recent()
        val cutoff = System.currentTimeMillis() - 48 * 3_600_000L
        val updated = (existing + incoming).filterTo(mutableSetOf()) { it >= cutoff }
        if (updated == existing) return false
        prefs.edit().putStringSet("times", updated.mapTo(mutableSetOf()) { it.toString() }).apply()
        return true
    }
}
