package uk.ccez.words

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Page(val label: String) { TODAY("Today"), LIBRARY("Library") }

data class Round(val card: Card, val quiz: Question? = null, val choices: List<String> = emptyList())

data class Session(val mode: Mode, val rounds: List<Round>, val index: Int = 0, val correct: Int = 0, val revealed: Boolean = false) {
    val current get() = rounds.getOrNull(index)
    val done get() = current == null
    fun step(right: Boolean) = copy(index = index + 1, revealed = false, correct = correct + if (right) 1 else 0)
}

class Study(app: Application) : AndroidViewModel(app) {
    val store = DeckStore(app)
    private val prefs = app.getSharedPreferences("session", 0)
    var lang by mutableStateOf(prefs.getString("language", null) ?: "fr")
        private set
    var page by mutableStateOf(Page.TODAY)
    var cards by mutableStateOf(emptyList<Card>())
        private set
    var session by mutableStateOf<Session?>(null)
        private set
    var daily by mutableStateOf<Session?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
    var haptics by mutableStateOf(prefs.getBoolean("haptic", true))
    var motion by mutableStateOf(prefs.getBoolean("motion", true))
    var limit by mutableIntStateOf(prefs.getInt("limit", 10))
    var count by mutableIntStateOf(0)
    var clock by mutableLongStateOf(System.currentTimeMillis())
        private set
    private var revision = 0
    var canLearn by mutableStateOf(false)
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
    fun answer(q: Question, correct: Boolean) {
        val now = System.currentTimeMillis()
        val next = (times[q.id] ?: Schedule()).next(if (correct) Grade.GOOD else Grade.AGAIN, now)
        times[q.id] = next
        prefs.edit().putLong(q.id, next.due).putInt(q.id + ".days", next.good).apply()
        clock = now
    }

    fun nextReview(mode: Mode): String? {
        val due = when (mode) {
            Mode.GRAMMAR -> questions.filter { it.lang == lang }.minOfOrNull { times[it.id]?.due ?: 0L }
            else -> deck.minOfOrNull { it.schedule(mode == Mode.REVERSE).due }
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
    val options get() = (cards.map { it.lang }.distinct() + languages + lang).distinct()
    private fun today() = "$lang-${LocalDate.now()}"

    fun settings() {
        prefs.edit().putBoolean("haptic", haptics).putBoolean("motion", motion).putInt("limit", limit).apply()
    }

    fun language(code: String) {
        if (busy) return
        lang = code
        prefs.edit().putString("language", code).apply()
        session = null
        daily = null
        tick()
    }

    fun tick() {
        clock = System.currentTimeMillis()
        count = prefs.getInt(today(), 0)
        if (daily == null) daily = make(Mode.DAILY)
    }

    fun refresh() {
        if (busy) return
        val ticket = ++revision
        viewModelScope.launch {
            try {
                val local = withContext(Dispatchers.IO) { store.loadLocal() }
                val other = withContext(Dispatchers.IO) { runCatching { store.loadLinked() } }
                if (revision != ticket) return@launch
                canAct = other.isSuccess && store.canAct
                canAsk = other.isSuccess && store.canAsk
                canLearn = other.isSuccess && store.canLearn
                if (other.isFailure) error = "Linked cards unavailable"
                cards = (local + other.getOrDefault(emptyList())).sortedByDescending { it.saved }
                if (!prefs.contains("language") && cards.isNotEmpty()) {
                    language(cards.groupingBy { it.lang }.eachCount().maxBy { it.value }.key)
                }
                val now = System.currentTimeMillis()
                fun reconcile(s: Session?): Session? {
                    if (s == null || s.done || s.mode.exercise) return s
                    val candidates = deck.eligible(s.mode, now).associateBy { it.id }
                    val next = s.rounds.drop(s.index).mapNotNull { candidates[it.card.id]?.let(::Round) }
                    if (next.isEmpty()) return null
                    return s.copy(rounds = s.rounds.take(s.index) + next,
                        revealed = s.revealed && s.current?.card?.id == next.first().card.id)
                }
                daily = reconcile(daily)?.takeUnless { it.done && deck.eligible(Mode.DAILY, now).isNotEmpty() }
                session = reconcile(session)
                tick()
            } catch (_: Exception) {
                error = "Couldn’t load cards"
            } finally {
                if (ticket == revision) loading = false
            }
        }
    }

    fun available(mode: Mode): Int = if (mode.exercise) questions.due(lang, times, clock).size
        else deck.eligible(mode, clock).size

    private fun make(mode: Mode): Session? {
        val rounds = if (mode.exercise) {
            questions.due(lang, times, clock).shuffled().sortedBy { times[it.id]?.due ?: Long.MAX_VALUE }.map {
                Round(it.card, it, listOf(it.answer, it.distractor).shuffled())
            }
        } else {
            val pool = deck.eligible(mode, clock)
            pool.take(limit).map { Round(it) }
        }
        return if (rounds.isEmpty()) null else Session(mode, rounds.take(limit))
    }

    fun start(mode: Mode) {
        if (busy) return
        clock = System.currentTimeMillis()
        if (mode == Mode.DAILY) {
            page = Page.TODAY
            session = null
            daily = make(mode)
        } else session = make(mode)
    }

    fun reveal(s: Session) {
        if (s == (session ?: daily) && !busy) {
            if (session != null) session = s.copy(revealed = true) else daily = s.copy(revealed = true)
        }
    }

    fun exit() { if (!busy) session = null }

    fun finish(s: Session, right: Boolean, grade: Grade? = null) {
        if (busy || (session ?: daily) != s) return
        val card = s.current?.card ?: return
        if (s.mode.scheduled != (grade != null)) return
        revision++
        busy = true
        viewModelScope.launch {
            try {
                if (grade != null) {
                    val updated = withContext(Dispatchers.IO) { store.grade(card, s.mode == Mode.REVERSE, grade) }
                    if (updated == null) {
                        error = "Card changed. Reloading"
                        busy = false
                        refresh()
                        return@launch
                    }
                    cards = cards.map { if (it.id == card.id) updated else it }
                }
                val key = today()
                count = prefs.getInt(key, 0) + 1
                prefs.edit().putInt(key, count).apply()
                if (s.mode == Mode.DAILY) daily = s.step(right) else session = s.step(right)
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
                if (daily?.done == true) daily = null
                busy = false
                refresh()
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
