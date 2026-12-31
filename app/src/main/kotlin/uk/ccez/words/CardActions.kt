package uk.ccez.words

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable internal fun CardActions(
    card: Card, edit: () -> Unit, chatCard: Card = card, editLocal: (() -> Unit)? = null, pronounce: Boolean = false,
    revealed: Boolean = true,
) {
    val model = LocalStudy.current
    val editable = card.local || model.canAct
    val canChat = revealed && model.canAsk
    val offlineNotes = revealed && !model.canAsk && (card.usageNote() != null || card.soundNote() != null)
    if (!editable && !pronounce && !canChat && !offlineNotes) return
    val speak = LocalSpeak.current
    var open by remember { mutableStateOf(false) }
    var split by rememberSaveable { mutableStateOf(false) }
    val buzz = feedback()
    var chat by rememberSaveable(card.id, card.meaning) { mutableStateOf(false) }
    Row {
        if (canChat) Tool(Mark.CHAT, "Chat") { chat = true }
        if (editable || pronounce || offlineNotes) Tool(Mark.MORE, "Card options") { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = Raised) {
            @Composable fun Item(title: String, icon: Mark, enabled: Boolean = true, action: () -> Unit) {
                DropdownMenuItem(text = { Text(title) }, leadingIcon = { Glyph(icon, Rose, 21) },
                    enabled = enabled && !model.busy, onClick = {
                        open = false
                        buzz(Touch.SELECT)
                        action()
                    })
            }
            if (pronounce) Item("Pronounce", Mark.AUDIO) { speak(card.word, card.lang) }
            if (offlineNotes) Item("Comparisons", Mark.COMPARE) { chat = true }
            if (!editable) return@DropdownMenu
            if (card.groupKey == null || !card.known) Item("Edit translation", Mark.WRITE, action = edit)
            Item(if (card.known) "Return to learning" else "Mark known", Mark.CHECK) {
                model.change({ toggleKnown(card) }) {}
            }
            if (!card.known) {
                Item("Split into cards", Mark.CARDS) { split = true }
                if (card.needsPicture && (card.groupKey == null || card.companionId != null)) {
                    val label = if (card.drawing) "Making a picture…" else "Make a picture"
                    Item(label, Mark.IMAGE, !card.drawing) { model.change({ illustrate(card) }) {} }
                }
            }
            if (card.local && editLocal != null) Item("Edit card", Mark.BOOK, action = editLocal)
        }
    }
    if (revealed) key(card.id, card.meaning, card.target) {
        WordChat(chatCard, chat, model.canAsk) { chat = false }
    }
    if (split) SplitEditor(card) { split = false }
}

@Composable internal fun PictureStatus(card: Card) {
    if (!card.needsPicture || card.artState.isBlank()) return
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (card.drawing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        else Glyph(Mark.IMAGE, Muted, 18)
        Text(when (card.artState) {
            "Sending", "Making" -> "Making a picture…"
            "Queued", "Tomorrow" -> "Picture queued"
            "Offline" -> "Picture service offline"
            "NotSynced" -> "Word isn’t synced"
            else -> "Picture failed. Try again"
        }, color = Muted, fontSize = 14.sp)
    }
}

@Composable internal fun EditMeaning(card: Card, close: () -> Unit) {
    val model = LocalStudy.current
    val first = remember { FocusRequester() }
    var draft by rememberSaveable { mutableStateOf(card.meaning) }
    val buzz = feedback()
    val enabled = !model.busy && draft.isNotBlank()
    fun save() {
        if (enabled) {
            val meaning = Meaning(draft)
            model.change({ editMeanings(card, listOf(meaning)) }) {
                buzz(Touch.DONE)
                close()
            }
        }
    }
    BackHandler { if (!model.busy) close() }
    Column(Modifier.padding(top = 6.dp)) {
        OutlinedTextField(draft, { if (it.length <= 1500) draft = it },
            Modifier.fillMaxWidth().focusRequester(first), label = { Text("Translation") },
            shape = RoundedCornerShape(14.dp), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { buzz(Touch.TICK); close() }, enabled = !model.busy) { Text("Cancel") }
            TextButton(onClick = ::save, enabled = enabled) { Text("Save") }
        }
    }
    LaunchedEffect(Unit) { first.requestFocus() }
}

private val meaningSaver = androidx.compose.runtime.saveable.listSaver<List<Meaning>, String>(
    save = { list -> list.flatMap { listOf(it.text, it.example, it.translation) } },
    restore = { list -> list.chunked(3).map { Meaning(it[0], it[1], it[2]) } }
)

@Composable private fun SplitEditor(card: Card, close: () -> Unit) {
    val model = LocalStudy.current
    val buzz = feedback()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var rows by rememberSaveable(stateSaver = meaningSaver) { mutableStateOf(card.meaning.initialMeanings()) }
    var loading by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val existing = remember(model.cards, card) {
        model.cards.filter { it.id != card.id && it.lang == card.lang && it.word.normalize() == card.word.normalize() }
            .map { it.meaning.normalize().removePrefix("to ") }.toSet()
    }
    val duplicate = rows.any { it.text.normalize().removePrefix("to ") in existing }
    val ready = !duplicate && rows.validSplit() && !model.busy && !loading
    fun suggest() {
        buzz(Touch.SELECT)
        loading = true
        val before = rows
        scope.launch {
            val found = try { withContext(Dispatchers.IO) { model.store.suggestions(card) } }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            loading = false
            val keep = rows.filterIndexed { index, row -> index == 0 || row != Meaning() }
            val options = found.filter { next ->
                val key = next.text.normalize().removePrefix("to ")
                key !in existing && keep.none { it.text.normalize().removePrefix("to ") == key }
            }
            if (options.isEmpty()) notice = "No new meanings found"
            else if (before == rows) {
                rows = (keep + options).take(9)
                notice = ""
            }
        }
    }
    Dialog(onDismissRequest = { if (!model.busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(14.dp).imePadding().fillMaxWidth().heightIn(max = 690.dp)
            .background(Panel, RoundedCornerShape(25.dp)).padding(17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Split into cards", Modifier.weight(1f), color = Ink, fontSize = 22.sp, fontWeight = Heavy)
                Tool(Mark.CROSS, "Close") { if (!model.busy) close() }
            }
            Text(card.word, color = Rose, fontSize = 18.sp, fontWeight = Heavy)
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                rows.forEachIndexed { index, row ->
                    fun change(next: Meaning) {
                        rows = rows.toMutableList().apply { set(index, next) }
                        notice = ""
                    }
                    @Composable fun Field(label: String, value: String, set: (String) -> Unit) {
                        OutlinedTextField(value, { if (it.length <= 1500) set(it) }, Modifier.fillMaxWidth(),
                            label = { Text(label) }, shape = RoundedCornerShape(14.dp), maxLines = 4,
                            enabled = !model.busy)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (index == 0) "Keeps review history" else "New card", Modifier.weight(1f).padding(vertical = 9.dp),
                            color = Muted, fontSize = 14.sp)
                        if (index > 0) Tool(Mark.CROSS, "Remove meaning") { rows = rows.filterIndexed { i, _ -> i != index } }
                    }
                    Field("Translation", row.text) { change(row.copy(text = it)) }
                    if (index == 0) {
                        if (card.contextLine().isNotBlank()) Text(card.contextLine(), color = Muted, fontSize = 15.sp)
                    } else {
                        Field("Example", row.example) { change(row.copy(example = it)) }
                        Field("Example translation", row.translation) { change(row.copy(translation = it)) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (rows.size < 9) TextButton(onClick = {
                        buzz(Touch.TICK)
                        rows += Meaning()
                        scope.launch {
                            withFrameNanos { }
                            if (model.motion) scroll.animateScrollTo(scroll.maxValue)
                            else scroll.scrollTo(scroll.maxValue)
                        }
                    }) { Text("Add meaning") }
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else if (!card.local && (card.groupKey == null || card.companionId != null) && card.target == "en" && rows.size < 9)
                        TextButton(onClick = ::suggest) { Text("Suggest meanings") }
                }
            }
            val info = when {
                duplicate -> "Already in your deck"
                saving && !model.busy -> "Couldn’t split this card"
                else -> notice
            }
            if (info.isNotBlank()) Text(info, color = Honey, modifier = Modifier.padding(bottom = 6.dp))
            Action("Save ${rows.size} cards", enabled = ready, touch = Touch.SILENT) {
                val draft = rows
                saving = true
                model.change({ editMeanings(card, draft) }) {
                    buzz(Touch.DONE)
                    close()
                }
            }
        }
    }
}
