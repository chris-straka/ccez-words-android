package uk.ccez.words

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Page(val label: String, val icon: Mark) {
    TODAY("Today", Mark.CARDS), REVERSE("Reverse", Mark.REVERSE),
    GRAMMAR("Grammar", Mark.GRAMMAR), LIBRARY("Library", Mark.BOOK)
}

data class Round(val card: Card, val quiz: Question? = null, val choices: List<String> = emptyList())

data class LastGrade(val grade: Grade, val after: Card, val priorDays: Int? = null) {
    fun matches(card: Card, back: Boolean) = !card.known && after.id == card.id && after.saved == card.saved &&
        after.meaning == card.meaning && after.target == card.target && after.schedule(back) == card.schedule(back) &&
        (back || after.reviewed == card.reviewed)
}

data class Session(val mode: Mode, val rounds: List<Round>, val index: Int = 0, val correct: Int = 0, val revealed: Boolean = false,
                   val choice: String = "", val last: LastGrade? = null, val correcting: Boolean = false) {
    // While correcting, keep the next card in the queue and show the original grading intervals.
    val current get() = rounds.getOrNull(if (correcting) index - 1 else index)
    val done get() = current == null
    val canGoBack get() = !revealed && mode.scheduled && index > 0 && last != null &&
        (last.after.local || last.after.groupKey != null || last.priorDays != null)
    fun previous() = if (canGoBack) copy(correcting = true, revealed = true) else this
    fun resume() = copy(correcting = false, revealed = false)
    fun graded(result: LastGrade): Session {
        val base = if (correcting) resume().copy(correct = correct - if (last?.grade == Grade.AGAIN) 0 else 1)
            else copy(index = index + 1, revealed = false)
        return base.copy(last = result, correct = base.correct + if (result.grade == Grade.AGAIN) 0 else 1)
    }
    fun step(right: Boolean) = copy(index = index + 1, revealed = false, choice = "", correct = correct + if (right) 1 else 0)
}

// One cue per visible card. Forward reveal, schedule updates and picture
// downloads keep the same cue. Distinct meanings can have identical text.
internal data class ReviewCue(val mode: Mode, val id: String, val lang: String, val text: String)

internal fun Session.reviewCue(enabled: Boolean): ReviewCue? {
    if (!enabled || correcting || mode.exercise || (mode == Mode.REVERSE && !revealed)) return null
    val card = current?.card ?: return null
    val text = card.forReview().reviewExample()?.line ?: card.word
    return ReviewCue(mode, card.id, card.lang, text)
}

internal fun List<Card>.reviewSession(mode: Mode, now: Long): Session? =
    eligible(mode, now).takeIf { it.isNotEmpty() }?.let { Session(mode, it.map(::Round)) }

class Study(app: Application) : AndroidViewModel(app) {
    val store = DeckStore(app)
    private val prefs = app.getSharedPreferences("session", 0)
    var lang by mutableStateOf(prefs.getString("language", null) ?: "fr")
        private set
    var page by mutableStateOf(Page.TODAY)
        private set
    var reviewAll by mutableStateOf(false)
        private set
    var cards by mutableStateOf(emptyList<Card>())
        private set
    var snippetsTab by mutableStateOf(false)
    internal var passages by mutableStateOf(emptyList<Snippet>())
        private set
    var reading by mutableStateOf<String?>(null)
    var draft by mutableStateOf<String?>(null)
    private val sessions = mutableStateMapOf<Mode, Session>()
    fun session(mode: Mode) = sessions[mode]
    fun modeFor(tab: Page): Mode? = when (tab) {
        Page.TODAY -> if (reviewAll) Mode.ALL else Mode.DAILY
        Page.REVERSE -> Mode.REVERSE
        Page.GRAMMAR -> Mode.GRAMMAR
        Page.LIBRARY -> null
    }
    private fun active(s: Session) = modeFor(page) == s.mode && sessions[s.mode] == s && !busy

    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
    var autoplay by mutableStateOf(prefs.getBoolean("autoplay", true))
    var haptics by mutableStateOf(prefs.getBoolean("haptic", true))
    var motion by mutableStateOf(prefs.getBoolean("motion", true))
    var limit by mutableIntStateOf(prefs.getInt("limit", 10).coerceIn(5, 10))
    var count by mutableIntStateOf(0)
    var clock by mutableLongStateOf(System.currentTimeMillis())
        private set
    private var starts by mutableStateOf(store.introductions.recent())
    private var allowance by mutableIntStateOf(DAILY_NEW)
    private var revision = 0
    var canLearn by mutableStateOf(false)
        private set
    var canSelect by mutableStateOf(false)
        private set
    var canAct by mutableStateOf(false)
        private set
    var canAsk by mutableStateOf(false)
        private set
    private val times = mutableStateMapOf<String, Schedule>().apply {
        questions.forEach { q ->
            if (prefs.contains(q.id)) this[q.id] = Schedule(prefs.getLong(q.id, 0), prefs.getInt(q.id + ".days", 1))
        }
    }
    fun answer(s: Session, choice: String) {
        val round = s.current ?: return
        val q = round.quiz ?: return
        if (!active(s) || s.choice.isNotEmpty() || choice !in round.choices) return
        sessions[s.mode] = s.copy(choice = choice)
        val correct = choice == q.answer
        val now = System.currentTimeMillis()
        val next = (times[q.id] ?: Schedule()).nextQuiz(if (correct) Grade.GOOD else Grade.AGAIN, now)
        times[q.id] = next
        prefs.edit().putLong(q.id, next.due).putInt(q.id + ".days", next.good).apply()
        clock = now
    }

    fun nextReview(mode: Mode): String? {
        val due = when (mode) {
            Mode.ALL -> return null
            Mode.GRAMMAR -> questions.filter { it.lang == lang }.minOfOrNull { times[it.id]?.due ?: 0L }
            else -> {
                val tomorrow = nextDay(clock)
                // Shown when the queue is empty. Deferred cards return at midnight.
                deck.minOfOrNull { it.schedule(mode == Mode.REVERSE).due.takeIf { due -> due > clock } ?: tomorrow }
            }
        } ?: return null
        if (due <= clock) return null
        val min = (due - clock + 59_999) / 60_000
        return when {
            min < 60 -> "In $min min"
            min < 24 * 60 -> "In ${(min + 59) / 60} hr"
            else -> "In ${(min + 1439) / 1440} d"
        }
    }

    val library get() = cards.filter { it.lang == lang }
    val deck get() = library.filterNot { it.known }
    val options get() = (cards.map { it.lang }.distinct() + passages.map { it.lang } + languages + lang).distinct()
    private fun today() = "$lang-${LocalDate.now()}"

    fun settings() {
        prefs.edit().putBoolean("haptic", haptics).putBoolean("motion", motion)
            .putBoolean("autoplay", autoplay).putInt("limit", limit).apply()
    }

    fun language(code: String) {
        if (busy) return
        reading = null
        lang = code
        prefs.edit().putString("language", code).apply()
        sessions.clear()
        reviewAll = false
        tick()
    }

    fun tick() {
        updateDay()
        count = prefs.getInt(today(), 0)
        val mode = modeFor(page) ?: return
        if (!busy && mode.scheduled) rebuild(mode)
        if (sessions[mode] == null) make(mode)?.let { sessions[mode] = it }
    }

    private fun updateDay() {
        clock = System.currentTimeMillis()
        starts = store.introductions.recent()
        allowance = if (prefs.getLong("bonusDay", -1) == startOfDay(clock))
            prefs.getInt("bonusLimit", DAILY_NEW) else DAILY_NEW
    }

    private var sending = false
    private var queued = false
    fun sync() {
        if (sending) {
            queued = true
            return
        }
        sending = true
        viewModelScope.launch {
            try {
                do {
                    queued = false
                    // The database is the outbox. A failed call is retried on
                    // foreground, the next change or the next visible tick.
                    val changed = withContext(Dispatchers.IO) { runCatching { store.sync() }.getOrDefault(false) }
                    withContext(Dispatchers.IO) { runCatching { store.takeConflict() }.getOrNull() }?.let { error = it }
                    if (store.snippets.takeConflict()) error = "Meaning changed. Select the word again."
                    if (changed) {
                        while (busy) kotlinx.coroutines.delay(100)
                        refresh(fetch = false)
                    }
                } while (queued)
            } finally { sending = false }
        }
    }

    fun refresh(fetch: Boolean = true) {
        if (busy) return
        val ticket = ++revision
        viewModelScope.launch {
            try {
                val snippets = withContext(Dispatchers.IO) { store.snippets.list() }
                val local = withContext(Dispatchers.IO) { store.loadLocal() }
                val other = withContext(Dispatchers.IO) { runCatching { store.loadLinked() } }
                val annotated = withContext(Dispatchers.IO) {
                    store.withComparisons(local + other.getOrDefault(emptyList())).sortedByDescending { it.saved }
                }
                if (revision != ticket) return@launch
                canAct = other.isSuccess && store.canAct
                canAsk = other.isSuccess && store.canAsk
                canLearn = other.isSuccess && store.canLearn
                canSelect = other.isSuccess && store.canSelect
                if (other.isFailure) error = "Linked cards unavailable"
                passages = snippets
                cards = annotated
                if (!prefs.contains("language") && cards.isNotEmpty()) {
                    language(cards.groupingBy { it.lang }.eachCount().maxBy { it.value }.key)
                }
                sessions[Mode.ALL]?.takeUnless { it.done }?.let { s ->
                    val candidates = deck.associateBy { it.id }
                    val visible = s.current?.card
                    val next = s.rounds.drop(s.index).mapNotNull {
                        candidates[it.card.id]?.keepVisible(visible)?.let(::Round)
                    }
                    if (next.isEmpty()) sessions.remove(Mode.ALL)
                    else sessions[Mode.ALL] = s.copy(rounds = s.rounds.take(s.index) + next,
                        revealed = s.revealed && visible?.id == next.first().card.id)
                }
                tick()
                if (fetch) sync()
            } catch (_: Exception) {
                error = "Couldn’t load cards"
            } finally {
                if (ticket == revision) loading = false
            }
        }
    }

    internal fun plan(mode: Mode) = library.dailyPlan(mode == Mode.REVERSE, clock, starts, allowance)

    fun available(mode: Mode): Int = when {
        mode.exercise -> questions.due(lang, times, clock).size
        mode.scheduled -> plan(mode).cards.size
        else -> deck.size
    }

    fun extra(mode: Mode) = if (mode.scheduled) plan(mode).extra else 0

    fun learnMore(mode: Mode) {
        if (busy || !mode.scheduled || extra(mode) == 0) return
        val midnight = startOfDay(clock)
        allowance = maxOf(allowance, starts.count { it >= midnight }) + extra(mode)
        prefs.edit().putLong("bonusDay", midnight).putInt("bonusLimit", allowance).apply()
        if (mode == Mode.DAILY && reviewAll) navigate(Page.TODAY, false) else tick()
    }

    // Use current clocks on every grade, sync and day change. Pin the
    // visible example while it remains eligible and retain the undo stack.
    private fun rebuild(mode: Mode, pin: Boolean = true) {
        val s = sessions[mode] ?: return
        val last = s.last?.takeIf { result -> deck.any { result.matches(it, mode == Mode.REVERSE) } }
        val correcting = s.correcting && last != null
        val visible = if (pin) s.rounds.getOrNull(s.index)?.card else null
        val next = plan(mode).cards.toMutableList()
        val i = if (visible == null) -1 else next.indexOfFirst { it.id == visible.id }
        if (i >= 0) next.add(0, next.removeAt(i).keepVisible(visible))
        if (next.isEmpty() && s.index == 0 && !correcting) {
            sessions.remove(mode)
            return
        }
        sessions[mode] = s.copy(rounds = s.rounds.take(s.index) + next.map(::Round),
            last = last, correcting = correcting, revealed = correcting || (!s.correcting && s.revealed && i >= 0))
    }

    private fun make(mode: Mode): Session? {
        if (mode.scheduled) return plan(mode).cards.takeIf { it.isNotEmpty() }?.let { Session(mode, it.map(::Round)) }
        if (!mode.exercise) return deck.reviewSession(mode, clock)
        val rounds = questions.due(lang, times, clock).shuffled()
            .sortedBy { times[it.id]?.due ?: Long.MAX_VALUE }.take(limit).map {
                Round(it.card, it, listOf(it.answer, it.distractor).shuffled())
            }
        return rounds.takeIf { it.isNotEmpty() }?.let { Session(mode, it) }
    }

    fun navigate(tab: Page, all: Boolean = reviewAll) {
        if (busy) return
        if (tab == Page.TODAY && all && sessions[Mode.ALL]?.done == true) sessions.remove(Mode.ALL)
        page = tab
        reviewAll = all
        tick()
    }

    fun restart(mode: Mode) {
        if (busy || modeFor(page) != mode) return
        sessions.remove(mode)
        tick()
    }

    fun reveal(s: Session) {
        if (active(s)) sessions[s.mode] = s.copy(revealed = true)
    }

    fun previous(s: Session) {
        if (active(s)) sessions[s.mode] = s.previous()
    }

    fun resume(s: Session) {
        if (active(s) && s.correcting) sessions[s.mode] = s.resume()
    }

    fun finish(s: Session, right: Boolean, grade: Grade? = null, onGraded: () -> Unit = {}) {
        if (!active(s)) return
        val card = s.current?.card ?: return
        if (s.mode.scheduled != (grade != null)) return
        if (grade != null && !s.revealed) return
        if (s.correcting && s.last?.grade == grade) return resume(s)
        if (s.mode == Mode.ALL) {
            // A full-deck pass never writes a grade or changes a due date.
            if (s.revealed) sessions[s.mode] = s.step(false)
            return
        }
        revision++
        busy = true
        viewModelScope.launch {
            try {
                if (grade != null) {
                    val back = s.mode == Mode.REVERSE
                    val result = withContext(Dispatchers.IO) { store.grade(card, back, grade, s.last.takeIf { s.correcting }) }
                    if (result == null) {
                        error = "Card changed. Reloading"
                        busy = false
                        refresh()
                        return@launch
                    }
                    cards = cards.map {
                        if (it.id == card.id) it.updated(back, result.after.schedule(back), result.after.reviewed, grade) else it
                    }
                    sessions[s.mode] = s.graded(result)
                    onGraded()
                    updateDay()
                    rebuild(s.mode, pin = s.correcting)
                    if (card.local || card.groupKey != null || card.schedule(back).isNew) sync()
                } else sessions[s.mode] = s.step(right)
                if (!s.correcting) {
                    val key = today()
                    count = prefs.getInt(key, 0) + 1
                    prefs.edit().putInt(key, count).apply()
                }
                clock = System.currentTimeMillis()
            } catch (_: Exception) {
                error = "Couldn’t save. Try again"
            } finally {
                busy = false
            }
        }
    }

    fun change(work: DeckStore.() -> Unit, close: () -> Unit) {
        if (busy) return
        revision++
        busy = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.work() }
                close()
                busy = false
                refresh()
            } catch (_: DeckStore.Queued) {
                close()
                error = "Saved for sync"
            } catch (_: DeckStore.PreviewChanged) {
                error = "Meaning changed. Check the new translation."
            } catch (_: DeckStore.AlreadySaved) {
                error = "Already in your deck"
            } catch (_: DeckStore.Changed) {
                busy = false
                refresh()
                error = "Card changed or duplicate meaning"
            } catch (_: Exception) {
                error = "Couldn’t save this card"
            } finally { busy = false }
        }
    }

    override fun onCleared() { store.close() }
}
