package uk.ccez.words

import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun DrillChat(quiz: Question, selected: String, open: Boolean, close: () -> Unit) {
    Chat(quiz.answer, quiz.lesson(selected), open, close, Mode.GRAMMAR.color) {
        Text(quiz.example, color = Ink, fontSize = 17.sp, lineHeight = 22.sp)
        Text(quiz.translation, color = Muted, fontSize = 15.sp, lineHeight = 20.sp)
    }
}

@Composable internal fun SelectionChat(
    selection: SentenceSelection, meaning: String?, open: Boolean, tint: Color, close: () -> Unit,
) {
    val lesson = remember(selection, meaning) { selection.lesson(meaning) }
    Chat(selection.term, lesson, open, close, tint, subtitle = meaning.orEmpty()) {
        val example = buildAnnotatedString {
            append(selection.source.line)
            addStyle(SpanStyle(color = tint, fontWeight = Heavy), selection.span.first, selection.span.last + 1)
        }
        Text(example, color = Ink, fontSize = 17.sp, lineHeight = 23.sp)
        if (selection.source.translation.isNotBlank()) {
            Text(selection.source.translation, color = Muted, fontSize = 16.sp, lineHeight = 22.sp)
        }
    }
}

@Composable internal fun WordChat(card: Card, open: Boolean, connected: Boolean, close: () -> Unit) {
    val lesson = remember(card) { card.chatLesson() }
    val opening = remember(card) { card.comparisonRows() }
    var selected by remember(opening, open) { mutableStateOf<ComparisonRow?>(null) }
    val title = if (opening.isEmpty()) card.word else card.word.withoutArticle(card.lang)
    Chat(title, lesson, open, close, Rose, subtitle = if (opening.isEmpty()) card.shortAnswer() else "", connected = connected, comparing = selected != null) { ask ->
        if (opening.isNotEmpty()) ComparisonsInChat(card, opening, ask, selected) { selected = it }
        if (opening.isEmpty()) card.reviewExample()?.let { example ->
            Message(listOf(example.line, example.translation).filter(String::isNotBlank).joinToString("\n"))
        }
    }
}

@Composable private fun ComparisonsInChat(
    card: Card, groups: List<List<ComparisonRow>>, ask: ((String) -> Unit)?,
    selected: ComparisonRow?, select: (ComparisonRow?) -> Unit,
) {
    val model = LocalStudy.current
    val speak = LocalSpeak.current
    val buzz = feedback()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf<ComparisonRow?>(null) }
    var failed by remember { mutableStateOf<ComparisonRow?>(null) }
    val saved = remember { mutableStateListOf<ComparisonRow>() }
    for (rows in groups) {
        Column(Modifier.widthIn(max = 330.dp).background(Raised, RoundedCornerShape(19.dp, 19.dp, 19.dp, 4.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp)) {
            for (row in rows) {
                val active = row == selected
                val text = buildAnnotatedString {
                    append(row.text)
                    addStyle(SpanStyle(fontWeight = Heavy), 0, row.label.length)
                }
                Box(Modifier.heightIn(min = 48.dp).press { select(if (active) null else row) }
                    .padding(horizontal = 9.dp, vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
                    Text(text, color = if (active) Rose else Ink, fontSize = 16.sp, lineHeight = 23.sp)
                }
                if (active) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tool(Mark.AUDIO, "Pronounce ${row.label}", Rose) { speak(row.term, card.lang) }
                        if (ask != null) TextButton(onClick = { select(null); ask(row.question(card)) }) {
                            Text("Explain", color = Rose)
                        }
                        val exists = row in saved || row.inDeck(model.cards, card.lang)
                        if (!row.original) when {
                            exists -> Text("In deck", Modifier.padding(horizontal = 10.dp), color = Muted)
                            saving == row -> CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), color = Rose)
                            else -> TextButton(enabled = saving == null && !model.busy && (!model.canLearn || model.canSelect), onClick = {
                                buzz(Touch.SELECT)
                                saving = row
                                failed = null
                                val linked = model.canLearn
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            // A comparison has no example of its own. Never copy the source sentence.
                                            if (linked) model.store.learnComparison(card.lang, row.term, row.gloss)
                                            else model.store.save(card.lang, row.term, row.gloss, "", "", null)
                                        }
                                        saved.add(row)
                                        buzz(Touch.DONE)
                                        model.refresh()
                                    } catch (_: DeckStore.AlreadySaved) {
                                        saved.add(row)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        failed = row
                                        buzz(Touch.MISS)
                                    } finally { saving = null }
                                }
                            }) { Text(if (failed == row) "Retry save" else "Add", color = Rose) }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ColumnScope.Message(line: String, mine: Boolean = false, tint: Color = Rose) {
    val side = if (mine) Alignment.End else Alignment.Start
    val shape = RoundedCornerShape(19.dp, 19.dp, if (mine) 4.dp else 19.dp, if (mine) 19.dp else 4.dp)
    val text = remember(line, mine) {
        buildAnnotatedString {
            append(line)
            if (!mine) Regex("(?m)^[^\n]+?(?= → )|“[^”]+”").findAll(line).forEach {
                addStyle(SpanStyle(fontWeight = Heavy), it.range.first, it.range.last + 1)
            }
        }
    }
    Text(text, Modifier.align(side).fillMaxWidth(if (mine) .82f else .88f).wrapContentWidth(side)
        .background(if (mine) tint.copy(.18f) else Raised, shape)
        .padding(horizontal = 15.dp, vertical = 11.dp),
        color = if (mine) tint else Ink, fontSize = 16.sp, lineHeight = 23.sp)
}

// Our keyboard opens already listening in a field that asks for it. Its tick sends.
private const val LISTEN = "uk.ccez.keys.listen"

@Composable private fun Chat(
    title: String, lesson: String, open: Boolean, close: () -> Unit, tint: Color,
    subtitle: String? = null, connected: Boolean = true, comparing: Boolean = false,
    context: @Composable ColumnScope.(((String) -> Unit)?) -> Unit,
) {
    val word = subtitle != null
    // Keep the current conversation when returning from the dialog.
    val model = LocalStudy.current
    val scope = rememberCoroutineScope()
    var turns by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var draft by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    if (!open) return
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !word)) {
        val buzz = feedback()
        val focus = remember { FocusRequester() }
        val scroll = rememberScrollState()
        val phone = LocalContext.current
        val view = LocalView.current
        val keyboard = LocalSoftwareKeyboardController.current
        val dictates = remember {
            Settings.Secure.getString(phone.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                .orEmpty().startsWith("uk.ccez.keys/")
        }
        fun send(suggestion: String? = null) {
            val text = suggestion ?: draft.trim()
            if (!connected || pending != null || text.isBlank()) return
            buzz(Touch.SELECT)
            pending = text
            failed = false
            scope.launch {
                val answer = try {
                    withContext(Dispatchers.IO) { model.store.ask(lesson, turns, text) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { null }
                pending = null
                failed = answer == null
                if (answer != null) {
                    turns = ArrayList((turns + text + answer).takeLast(24))
                    if (suggestion == null) draft = ""
                }
            }
        }
        val panel = if (word) Modifier.fillMaxSize().background(Night)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 18.dp, vertical = 10.dp)
        else Modifier.padding(14.dp).imePadding().fillMaxWidth().heightIn(max = 560.dp)
            .background(Panel, RoundedCornerShape(25.dp)).padding(16.dp)
        Column(panel) {
            if (word) {
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.align(Alignment.CenterStart)) { Tool(Mark.BACK, "Back", act = close) }
                    Column(Modifier.padding(horizontal = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(title, color = Ink, fontSize = 20.sp, fontWeight = Heavy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!subtitle.isNullOrBlank()) {
                            Text(subtitle, color = Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(top = 8.dp), color = Ink.copy(.08f))
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = tint, fontSize = 20.sp, fontWeight = Heavy)
                Tool(Mark.CROSS, "Close", act = close)
            }
            Column(Modifier.weight(1f, fill = word).fillMaxWidth().verticalScroll(scroll)
                .padding(top = if (word) 18.dp else 0.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                context(if (connected && pending == null) { question -> send(question) } else null)
                val messages = turns + listOfNotNull(pending)
                messages.forEachIndexed { i, line ->
                    Message(line, mine = i % 2 == 0, tint = tint)
                }
                if (pending != null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = tint)
                if (failed) Text("Couldn’t reach chat. Try again.", color = Honey)
            }
            if (connected) TextField(if (pending == null) draft else "", { if (it.length <= 1000) draft = it },
                Modifier.padding(top = 14.dp).fillMaxWidth().focusRequester(focus),
                singleLine = true, readOnly = pending != null, shape = CircleShape,
                colors = TextFieldDefaults.colors(focusedContainerColor = Raised, unfocusedContainerColor = Raised,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = tint),
                placeholder = { Text(if (turns.isEmpty()) "Ask a question" else "Follow-up") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, platformImeOptions = PlatformImeOptions(LISTEN)),
                keyboardActions = KeyboardActions(onSend = { send() }),
                trailingIcon = {
                    if (dictates && draft.isBlank() && pending == null) Tool(Mark.MIC, "Dictate", tint) {
                        focus.requestFocus()
                        keyboard?.show()
                        // The keys may be up already. Showing them again changes nothing.
                        phone.getSystemService(InputMethodManager::class.java)?.sendAppPrivateCommand(view, LISTEN, null)
                    } else Box(Modifier.size(48.dp).press("Send", touch = Touch.SILENT,
                        enabled = draft.isNotBlank() && pending == null) { send() }, Alignment.Center) {
                        val ready = draft.isNotBlank() && pending == null
                        Box(Modifier.size(34.dp).background(if (ready) tint else Muted.copy(.17f), CircleShape),
                            Alignment.Center) { Glyph(Mark.UP, if (ready) Night else Muted, 20) }
                    }
                })
        }
        LaunchedEffect(connected) { if (connected) focus.requestFocus() }
        LaunchedEffect(scroll.maxValue, turns, pending, failed) {
            if (!comparing && (turns.isNotEmpty() || pending != null || failed)) scroll.scrollTo(scroll.maxValue)
        }
    }
}
