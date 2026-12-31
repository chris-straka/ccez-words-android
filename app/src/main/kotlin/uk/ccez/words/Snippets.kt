package uk.ccez.words

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun SnippetEditor(model: Study, initial: String) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    var lang by rememberSaveable(initial) { mutableStateOf(model.lang) }
    var choosing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val buzz = feedback()
    val count = text.codePointCount(0, text.length)
    fun close() { model.draft = null }
    Dialog(onDismissRequest = ::close) {
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(26.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Snippet", color = Ink, fontSize = 23.sp, fontWeight = Heavy, modifier = Modifier.weight(1f))
                Box {
                    TextButton(onClick = { buzz(Touch.TICK); choosing = true }) {
                        Text(language(lang))
                        Glyph(Mark.DOWN, Rose, 16)
                    }
                    DropdownMenu(choosing, onDismissRequest = { choosing = false },
                        modifier = Modifier.heightIn(max = 320.dp), containerColor = Panel) {
                        model.options.forEach { code ->
                            DropdownMenuItem(text = { Text(language(code)) },
                                onClick = { buzz(Touch.SELECT); lang = code; choosing = false })
                        }
                    }
                }
                Tool(Mark.CROSS, "Close", act = ::close)
            }
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().weight(1f, fill = false).focusRequester(focus),
                minLines = 5, maxLines = 12, shape = RoundedCornerShape(16.dp),
                placeholder = { Text("Paste or type a passage") }, isError = count > 8000)
            if (count > 7500) Text("$count / 8000", color = if (count > 8000) Rose else Muted)
            Action("Save snippet", enabled = text.isNotBlank() && count <= 8000 && !model.busy) {
                val passage = text.trim()
                model.language(lang)
                var id = ""
                model.change({ id = snippets.add(lang, passage) }) {
                    model.reading = id
                    close()
                }
            }
        }
        LaunchedEffect(Unit) { if (initial.isEmpty()) focus.requestFocus() }
    }
}

private fun Snippet.caption(linked: Boolean): String {
    val date = Instant.ofEpochMilli(saved).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d"))
    return listOfNotNull(date, if (marks.isEmpty()) null else "${marks.size} saved",
        if (linked && pending) "Sync pending" else null).joinToString("  ·  ")
}

@Composable internal fun SnippetList(model: Study, passages: List<Snippet>, query: String) {
    val focus = LocalFocusManager.current
    val results = remember(passages, query) { passages.filter { it.text.contains(query.trim(), ignoreCase = true) } }
    if (results.isEmpty()) {
        if (query.isBlank()) Action("Add a snippet", Modifier.padding(top = 10.dp)) { model.draft = "" }
        else Text("No matches", Modifier.padding(top = 14.dp), color = Muted)
        return
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(results, key = { it.id }) { snippet ->
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(19.dp)).press(touch = Touch.TICK) {
                focus.clearFocus()
                model.reading = snippet.id
            }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(snippet.text, maxLines = 3, overflow = TextOverflow.Ellipsis, color = Ink, fontSize = 17.sp, lineHeight = 24.sp)
                Text(snippet.caption(model.store.canSync), fontSize = 13.sp, color = Muted)
            }
        }
    }
}

@Composable internal fun ReadSnippet(model: Study, snippet: Snippet) {
    var selected by remember(snippet.id) { mutableStateOf<IntRange?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var local by remember { mutableStateOf(false) }
    val buzz = feedback()
    fun back() { model.reading = null }
    BackHandler { if (selected != null) selected = null else back() }
    val text = snippet.text
    val selection = selected
    val extract = remember(text, selection) { selection?.let { selectedText(text, it) } }
    val spans = remember(text, snippet.lang) { snippetTokens(text, snippet.lang) }
    val body = remember(snippet, selection) {
        buildAnnotatedString {
            append(text)
            for (range in snippet.marks) addStyle(SpanStyle(color = Rose, fontWeight = Heavy), range.first, range.last + 1)
            if (selection != null) addStyle(SpanStyle(background = Rose.copy(.28f)), selection.first, selection.last + 1)
            for (range in spans) addLink(LinkAnnotation.Clickable("word-${range.first}") {
                buzz(Touch.TICK)
                val next = selectRange(selected, range)
                selected = if (next != null && selectedText(text, next) == null) range else next
            }, range.first, range.last + 1)
        }
    }
    Column(Modifier.fillMaxSize().padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tool(Mark.BACK, "Back to snippets") { back() }
            Text(snippet.caption(model.store.canSync), Modifier.weight(1f), color = Muted, fontSize = 13.sp)
            Tool(Mark.DELETE, "Delete snippet") { deleting = true }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 14.dp)) {
            BasicText(body, style = TextStyle(color = Ink, fontSize = 21.sp, lineHeight = 32.sp))
        }
        if (selection != null) {
            val occurrence = remember(extract, snippet.lang) { extract?.selection(snippet.lang) }
            val preview = occurrence?.let { selectionPreview(it, null) }
            var chat by remember(selection) { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (preview?.pending == true) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Rose, strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(preview?.answer?.meaning ?: when {
                    occurrence == null -> "Select a shorter phrase"
                    preview?.pending == true -> ""
                    else -> "No translation"
                }, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = Rose, fontSize = 18.sp, fontWeight = Heavy)
                if (model.canAsk && occurrence != null) {
                    Tool(Mark.CHAT, "Ask about ${occurrence.term}", Rose) { chat = true }
                    SelectionChat(occurrence, preview?.answer?.meaning, chat, Rose) { chat = false }
                }
                Tool(Mark.CROSS, "Clear selection") { selected = null }
            }
            val saved = selection in snippet.marks
            val canLearn = extract != null && (!model.store.canSync || occurrence?.query() != null)
            Action(if (saved) "Saved" else "Add to learning", enabled = !saved && canLearn && !model.busy) {
                if (!model.store.canSync) local = true
                else model.change({ snippets.mark(snippet.id, selection, false, preview?.answer) }) { selected = null }
            }
            if (local && extract != null) {
                Editor(null, seed = extract, savedSpan = snippet.id to selection, preview = preview?.answer) { local = false; selected = null }
            }
        }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, containerColor = Panel,
        title = { Text("Delete snippet?") }, text = { Text("Saved words stay in your deck.") },
        confirmButton = { TextButton(onClick = {
            buzz(Touch.SELECT)
            model.change({ snippets.delete(snippet.id) }) { back() }
        }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
}
