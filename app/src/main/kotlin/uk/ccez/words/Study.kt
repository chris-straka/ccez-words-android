package uk.ccez.words

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Page { TODAY, PRACTICE, LIBRARY }

data class Round(val card: Card, val quiz: Question? = null, val choices: List<String> = emptyList())

data class Session(val mode: Mode, val rounds: List<Round>, val index: Int = 0, val correct: Int = 0) {
    val current get() = rounds.getOrNull(index)
    val done get() = current == null
    fun step(right: Boolean) = copy(index = index + 1, correct = correct + if (right) 1 else 0)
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
    val deck get() = cards.filter { it.lang == lang }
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
                    return s.copy(rounds = s.rounds.take(s.index) + next)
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

    fun available(mode: Mode): Int = if (mode.exercise) questions.count { it.lang == lang && it.mode == mode }
        else deck.eligible(mode, clock).size

    private fun make(mode: Mode): Session? {
        val rounds = if (mode.exercise) {
            questions.filter { it.lang == lang && it.mode == mode }.shuffled().map {
                Round(it.card, it, listOf(it.answer, it.distractor).shuffled())
            }
        } else {
            val pool = deck.eligible(mode, clock)
            (if (mode.scheduled) pool else pool.shuffled()).take(limit).map { Round(it) }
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
            } catch (_: Exception) {
                error = "Couldn’t save this card"
            } finally { busy = false }
        }
    }

    override fun onCleared() { store.close() }
}
