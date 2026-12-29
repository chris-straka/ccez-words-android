package uk.ccez.words

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun dueLabel(due: Long, now: Long): String {
    if (due <= now) return "Due now"
    val stamp = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
    return stamp.format(DateTimeFormatter.ofPattern(if (stamp.toLocalDate() == LocalDate.now()) "HH:mm" else "MMM d"))
}

@Composable fun EmptyToday(add: () -> Unit) {
    val model = LocalStudy.current
    val next = model.deck.minOfOrNull { it.forward.due }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(28.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(68.dp).background(Mint.copy(.12f), CircleShape), Alignment.Center) {
                Glyph(if (next == null) Mark.CARDS else Mark.CHECK, Mint, 32)
            }
            Text(if (next == null) "Start a deck" else "All caught up", color = Ink, fontWeight = Heavy, fontSize = 29.sp)
            if (next != null) Text("Next review · ${dueLabel(next, model.clock)}", color = Muted, fontSize = 17.sp)
            if (next == null) Action("Add a word", click = add)
            else Action("Practice", fill = Mint) { model.page = Page.PRACTICE }
        }
        val options = listOf(Mode.REVERSE, Mode.FRIENDS, Mode.GRAMMAR).filter { model.available(it) > 0 }
        if (options.isNotEmpty()) {
            Text("Quick practice", color = Muted, fontSize = 16.sp, fontWeight = Heavy)
            options.take(2).forEach { DrillRow(it, model.available(it)) }
        }
    }
}

@Composable fun Practice(model: Study) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Today" to model.count, "Due" to model.available(Mode.DAILY), "In deck" to model.deck.size).forEach { (text, value) ->
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("$value", color = Ink, fontSize = 27.sp, fontWeight = Heavy)
                    Text(text, color = Muted, fontSize = 14.sp)
                }
            }
        }
        listOf(Mode.REVERSE, Mode.WEAK, Mode.FRIENDS, Mode.GRAMMAR).forEach { mode ->
            val n = model.available(mode)
            if (!mode.exercise || n > 0 || model.nextReview(mode) != null) DrillRow(mode, n)
        }
    }
}

@Composable fun DrillRow(mode: Mode, n: Int) {
    val model = LocalStudy.current
    val tint = if (n == 0) Muted else mode.color
    val subtitle = when (mode) {
        Mode.REVERSE -> if (n == 0) "Nothing due" else "$n due"
        Mode.WEAK -> if (n == 0) "No misses" else "$n marked Again"
        else -> model.nextReview(mode) ?: "$n due"
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Panel)
        .press(enabled = n > 0) { model.start(mode) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        Box(Modifier.size(46.dp).background(tint.copy(.13f), RoundedCornerShape(15.dp)), Alignment.Center) {
            Glyph(mode.icon, tint)
        }
        Column(Modifier.weight(1f)) {
            Text(mode.label, fontSize = 18.sp, fontWeight = Heavy, color = if (n > 0) Ink else Muted)
            Text(subtitle, fontSize = 14.sp, color = Muted)
        }
        if (n > 0) Glyph(Mark.FORWARD, Muted, 18)
    }
}

@Composable fun Library(model: Study, add: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<Card?>(null) }
    val focus = LocalFocusManager.current
    val buzz = feedback()
    val filtered = remember(query, model.cards, model.lang) {
        val key = query.searchKey()
        model.deck.filter { key.isBlank() || listOf(it.word, it.meaning, it.cue, it.line, it.translation).any { t -> key in t.searchKey() } }
    }
    BackHandler(query.isNotBlank()) { query = ""; focus.clearFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 4.dp), singleLine = true,
            placeholder = { Text("Search words or meanings") }, leadingIcon = { Glyph(Mark.SEARCH, Muted, 20) },
            trailingIcon = { if (query.isNotBlank()) Tool(Mark.CROSS, "Clear") { query = "" } },
            shape = CircleShape, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { buzz(Touch.TICK); focus.clearFocus() }))
        Text("${filtered.size} cards", color = Muted, modifier = Modifier.padding(vertical = 14.dp), fontSize = 14.sp)
        if (filtered.isEmpty()) {
            if (query.isBlank()) Action("Add a word", click = add) else Text("No matches", color = Ink)
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(filtered, key = { it.id }) { card ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Panel)
                    .press(touch = Touch.TICK) { selected = card.id; focus.clearFocus() }.padding(15.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 9.dp)) {
                        Text(card.word, color = Ink, fontSize = 19.sp, fontWeight = Heavy)
                        Text(card.meaning, color = Muted, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (card.weak) Glyph(Mark.FIRE, Honey, 18)
                    else Text(dueLabel(card.forward.due, model.clock), color = if (card.forward.due <= model.clock) Mint else Muted,
                        fontSize = 13.sp)
                }
            }
        }
    }
    selected?.let { id ->
        val card = model.cards.find { it.id == id } ?: return@let
        Dialog(onDismissRequest = { selected = null }) {
            val speak = LocalSpeak.current
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(26.dp))
                .verticalScroll(rememberScrollState()).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (card.local) "My card" else "Linked card", Modifier.weight(1f), color = Muted)
                    if (card.local) Tool(Mark.WRITE, "Edit") { edit = card; selected = null }
                    Tool(Mark.AUDIO, "Pronounce", Rose) { speak(card.word, card.lang) }
                    Tool(Mark.CROSS, "Close") { selected = null }
                }
                Heading(card.word)
                Text(card.meaning, color = Rose, fontSize = 22.sp, fontWeight = Heavy, modifier = Modifier.padding(top = 7.dp))
                Details(card, card.word, Rose)
                Spacer(Modifier.height(22.dp))
                Text("Review · ${dueLabel(card.forward.due, model.clock)}", color = Mint)
                Text("Reverse · ${dueLabel(card.reverse.due, model.clock)}", color = Lilac)
            }
        }
    }
    edit?.let { Editor(it) { edit = null } }
}

@Composable fun Editor(card: Card?, from: Card? = null, close: () -> Unit) {
    val model = LocalStudy.current
    var word by rememberSaveable { mutableStateOf((card ?: from)?.word.orEmpty()) }
    var meaning by rememberSaveable { mutableStateOf(card?.meaning.orEmpty()) }
    var line by rememberSaveable { mutableStateOf((card ?: from)?.line.orEmpty()) }
    var translated by rememberSaveable { mutableStateOf((card ?: from)?.translation.orEmpty()) }
    var confirm by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val linked = from != null && model.canLearn
    val ready = !model.busy && word.isNotBlank() && meaning.isNotBlank() &&
        (!linked || (word.length <= 160 && word.any(Char::isLetter) && line.isNotBlank()))
    val buzz = feedback()
    fun save() {
        if (ready) {
            val lang = model.lang
            model.change({
                if (linked) learn(lang, word, meaning, line, translated)
                else save(lang, word, meaning, line, translated, card)
            }, close)
        }
    }
    Dialog(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(26.dp)).verticalScroll(rememberScrollState())
            .padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (linked) "Add to learning" else if (card == null) "Add a word" else "Edit card", color = Ink, fontSize = 23.sp,
                    fontWeight = Heavy, modifier = Modifier.weight(1f))
                if (card != null) Tool(Mark.DELETE, "Delete card") { confirm = true }
                Tool(Mark.CROSS, "Close") { close() }
            }
            @Composable fun Field(title: String, value: String, last: Boolean = false, modifier: Modifier = Modifier, set: (String) -> Unit) {
                OutlinedTextField(value, { if (it.length <= 1500) set(it) }, modifier.fillMaxWidth(),
                    label = { Text(title) }, shape = RoundedCornerShape(16.dp), singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = if (last) ImeAction.Done else ImeAction.Next),
                    keyboardActions = KeyboardActions(onDone = { buzz(Touch.DONE); save() }))
            }
            Field(language(model.lang), word, modifier = if (from == null) Modifier.focusRequester(first) else Modifier) { word = it }
            LaunchedEffect(Unit) { first.requestFocus() }
            Field("English meaning", meaning, modifier = if (from != null) Modifier.focusRequester(first) else Modifier) { meaning = it }
            Field("Example", line) { line = it }
            Field("Example translation", translated, true) { translated = it }
            Spacer(Modifier.height(5.dp))
            Action("Save", enabled = ready, touch = Touch.DONE) { save() }
        }
    }
    if (confirm && card != null) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Delete “${card.word}”?") },
        confirmButton = { TextButton(onClick = { buzz(Touch.SELECT); model.change({ delete(card) }, close) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}
