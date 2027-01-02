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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun dueLabel(due: Long, now: Long): String {
    if (due <= now) return "Due now"
    if (due - now < 3_600_000) return "In ${(due - now + 59_999) / 60_000} min"
    val stamp = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
    return stamp.format(DateTimeFormatter.ofPattern(if (stamp.toLocalDate() == LocalDate.now()) "HH:mm" else "MMM d"))
}

@Composable fun Library(model: Study, add: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<Card?>(null) }
    val focus = LocalFocusManager.current
    val buzz = feedback()
    val deck = remember(model.cards, model.lang) { model.library }
    val againCount = remember(deck) { deck.count { !it.known && it.weak } }
    var onlyAgain by rememberSaveable(model.lang) { mutableStateOf(false) }
    LaunchedEffect(againCount) { if (againCount == 0) onlyAgain = false }
    val snippets = model.passages.filter { it.lang == model.lang }
    val reader = snippets.firstOrNull { it.id == model.reading }
    if (model.snippetsTab && reader != null) {
        key(reader.id) { ReadSnippet(model, reader) }
        return
    }
    val filtered = remember(query, deck, onlyAgain) { deck.libraryCards(query, onlyAgain && againCount > 0) }
    BackHandler(query.isNotEmpty() || onlyAgain) {
        if (query.isNotEmpty()) query = "" else onlyAgain = false
        focus.clearFocus()
    }
    Column(Modifier.fillMaxSize()) {
        TextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true,
            placeholder = { Text(if (model.snippetsTab) "Search snippets" else "Search words or meanings", color = Muted, fontSize = 15.sp) },
            leadingIcon = { Glyph(Mark.SEARCH, Muted, 20) },
            trailingIcon = if (query.isEmpty()) null else {
                { Tool(Mark.CROSS, "Clear") { query = "" } }
            },
            shape = RoundedCornerShape(17.dp),
            colors = TextFieldDefaults.colors(focusedContainerColor = Panel, unfocusedContainerColor = Panel,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { buzz(Touch.TICK); focus.clearFocus() }))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun Filter(name: String, count: Int, again: Boolean, passages: Boolean = false) {
                val active = model.snippetsTab == passages && (passages || onlyAgain == again)
                Row(Modifier.clip(CircleShape).background(if (active) Rose.copy(.19f) else Panel)
                    .semantics { this.selected = active }
                    .press(touch = Touch.TICK) {
                        if (model.snippetsTab != passages) query = ""
                        model.snippetsTab = passages
                        onlyAgain = again
                        focus.clearFocus()
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, color = if (active) Rose else Muted, fontSize = 14.sp, fontWeight = Heavy)
                    Text("$count", color = if (active) Rose else Muted, fontSize = 13.sp)
                }
            }
            Filter("All", deck.size, false)
            if (againCount > 0) Filter("Again", againCount, true)
            Filter("Snippets", snippets.size, false, true)
        }
        if (model.snippetsTab) SnippetList(model, snippets, query)
        else if (filtered.isEmpty()) {
            if (query.isBlank()) Action("Add a word", Modifier.padding(top = 10.dp), click = add)
            else Text("No matches", Modifier.padding(top = 14.dp), color = Muted)
        } else key(onlyAgain, query) {
            LazyColumn(contentPadding = PaddingValues(bottom = 12.dp)) {
                items(filtered, key = { it.id }) { card ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 85.dp)
                        .press(touch = Touch.TICK) { selected = card.id; focus.clearFocus() }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (card.image != null) {
                            Picture(card.image, Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)), thumbnail = true)
                            Spacer(Modifier.width(14.dp))
                        }
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(card.word, color = Ink, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = Heavy)
                            Text(card.shortAnswer(), color = Muted, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(if (card.known) "Known" else dueLabel(card.forward.due, model.clock), color = if (!card.known && card.forward.due <= model.clock) Mint else Muted,
                            fontSize = 13.sp, fontWeight = Heavy)
                    }
                    if (card.id != filtered.last().id) HorizontalDivider(color = Muted.copy(.11f))
                }
            }
        }
    }
    selected?.let { id ->
        val card = model.cards.find { it.id == id } ?: return@let
        Dialog(onDismissRequest = { selected = null }) {
            var editing by rememberSaveable(id) { mutableStateOf(false) }
            val speak = LocalSpeak.current
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(26.dp))
                .verticalScroll(rememberScrollState()).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (card.local) "My card" else "Linked card", Modifier.weight(1f), color = Muted)
                    if (!editing) {
                        Tool(Mark.AUDIO, "Pronounce", Rose) { speak(card.word, card.lang) }
                        CardActions(card, edit = { editing = true }, editLocal = { edit = card; selected = null })
                    }
                    Tool(Mark.CROSS, "Close") { selected = null }
                }
                Heading(card.word)
                if (editing) EditMeaning(card) { editing = false }
                else Text(card.shortAnswer(), color = Rose, fontSize = 22.sp, fontWeight = Heavy, modifier = Modifier.padding(top = 7.dp))
                PictureStatus(card)
                if (!editing && card.image != null) Picture(card.image, Modifier.padding(top = 15.dp))
                Example(card, Rose)
                Notes(card)
                Spacer(Modifier.height(22.dp))
                if (card.known) Text("Known", color = Mint) else Column {
                    Text("Review · ${dueLabel(card.forward.due, model.clock)}", color = Mint)
                    Text("Reverse · ${dueLabel(card.reverse.due, model.clock)}", color = Lilac)
                }
            }
        }
    }
    edit?.let { Editor(it) { edit = null } }
}

@Composable internal fun Editor(card: Card?, from: Card? = null, seed: Extract? = null,
                                savedSpan: Pair<String, IntRange>? = null, selection: SentenceSelection? = null,
                                preview: Definition? = null, close: () -> Unit) {
    val model = LocalStudy.current
    val shown = remember { preview }
    var word by rememberSaveable { mutableStateOf(seed?.term ?: (card ?: from)?.word.orEmpty()) }
    var meaning by rememberSaveable { mutableStateOf((card ?: from)?.meaning ?: shown?.meaning.orEmpty()) }
    var line by rememberSaveable { mutableStateOf(seed?.sentence ?: (card ?: from)?.line.orEmpty()) }
    var translated by rememberSaveable { mutableStateOf((card ?: from)?.translation.orEmpty()) }
    var confirm by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val linked = from != null && model.canLearn
    val occurrence = if (linked) selection?.edited(word, line, translated) else null
    val ready = !model.busy && word.isNotBlank() &&
        (if (linked) model.canSelect && occurrence != null else meaning.isNotBlank())
    val buzz = feedback()
    fun save() {
        if (ready) {
            val lang = (card ?: from)?.lang ?: model.lang
            val start = seed?.takeIf { it.term == word && it.sentence == line }?.start
                ?: (card ?: from)?.takeIf { word == it.word && line == it.line }?.focusStart ?: -1
            model.change({
                if (linked) {
                    val edited = checkNotNull(occurrence)
                    learn(edited, preview = shown?.takeIf { edited.query() == selection?.query() })
                } else {
                    save(lang, word, meaning, line, translated, card, start = start)
                    if (savedSpan != null && word == seed?.term) snippets.mark(savedSpan.first, savedSpan.second, true)
                }
            }) {
                buzz(Touch.DONE)
                close()
            }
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
                    keyboardActions = KeyboardActions(onDone = { save() }))
            }
            Field(language(model.lang), word, modifier = if (linked || (from == null && seed == null)) Modifier.focusRequester(first) else Modifier) { word = it }
            LaunchedEffect(Unit) { first.requestFocus() }
            if (!linked) Field("English meaning", meaning, modifier = if (from != null || seed != null) Modifier.focusRequester(first) else Modifier) { meaning = it }
            Field("Example", line) { line = it }
            Field("Example translation", translated, true) { translated = it }
            Spacer(Modifier.height(5.dp))
            Action("Save", enabled = ready, touch = Touch.SILENT) { save() }
        }
    }
    if (confirm && card != null) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Delete “${card.word}”?") },
        confirmButton = { TextButton(onClick = { buzz(Touch.SELECT); model.change({ delete(card) }, close) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}
