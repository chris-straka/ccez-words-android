package uk.ccez.words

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
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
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

@Composable internal fun WordChat(card: Card, open: Boolean, connected: Boolean, close: () -> Unit) {
    val lesson = remember(card) { card.chatLesson() }
    Chat(card.word, lesson, open, close, Rose, word = true, connected = connected) {
        Text(card.meaning, Modifier.padding(start = 48.dp), color = Rose, fontWeight = Heavy, fontSize = 19.sp, lineHeight = 24.sp)
        ComparisonNotes(card)
        card.reviewExample()?.let { example ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(highlight(example.line, example.form, Rose), color = Ink, fontSize = 17.sp, lineHeight = 23.sp)
                if (example.translation.isNotBlank()) {
                    Text(example.translation, color = Muted, fontSize = 15.sp, lineHeight = 21.sp)
                }
            }
        }
    }
}

@Composable private fun Chat(
    title: String, lesson: String, open: Boolean, close: () -> Unit, tint: Color,
    word: Boolean = false, connected: Boolean = true, context: @Composable () -> Unit,
) {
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
        fun send() {
            val text = draft.trim()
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
                    draft = ""
                }
            }
        }
        val panel = if (word) Modifier.fillMaxSize().background(Night)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 18.dp, vertical = 10.dp)
        else Modifier.padding(14.dp).imePadding().fillMaxWidth().heightIn(max = 560.dp)
            .background(Panel, RoundedCornerShape(25.dp)).padding(16.dp)
        Column(panel) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (word) Tool(Mark.BACK, "Back", act = close)
                Text(title, Modifier.weight(1f), color = if (word) Ink else tint,
                    fontSize = if (word) 25.sp else 20.sp, fontWeight = Heavy, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (!word) Tool(Mark.CROSS, "Close", act = close)
            }
            Column(Modifier.weight(1f, fill = word).fillMaxWidth().verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                context()
                val messages = turns + listOfNotNull(pending)
                messages.forEachIndexed { i, line ->
                    val mine = i % 2 == 0
                    Text(line, Modifier.align(if (mine) Alignment.End else Alignment.Start)
                        .fillMaxWidth(if (mine) .86f else .95f)
                        .wrapContentWidth(if (mine) Alignment.End else Alignment.Start)
                        .background(if (mine) tint.copy(.13f) else Raised, RoundedCornerShape(16.dp))
                        .padding(12.dp), color = if (mine) tint else Ink, fontSize = 16.sp, lineHeight = 22.sp)
                }
                if (pending != null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = tint)
                if (failed) Text("Couldn’t reach chat. Try again.", color = Honey)
            }
            if (connected) OutlinedTextField(if (pending == null) draft else "", { if (it.length <= 1000) draft = it },
                Modifier.padding(top = 14.dp).fillMaxWidth().focusRequester(focus),
                singleLine = true, readOnly = pending != null, shape = RoundedCornerShape(20.dp),
                placeholder = { Text(if (turns.isEmpty()) "Ask a question" else "Follow-up") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                trailingIcon = {
                    Box(Modifier.size(48.dp).press("Send", touch = Touch.SILENT,
                        enabled = draft.isNotBlank() && pending == null) { send() }, Alignment.Center) {
                        Glyph(Mark.SEND, if (draft.isNotBlank() && pending == null) tint else Muted)
                    }
                })
        }
        LaunchedEffect(connected) { if (connected) focus.requestFocus() }
        LaunchedEffect(scroll.maxValue) {
            if (turns.isNotEmpty() || pending != null || failed) scroll.scrollTo(scroll.maxValue)
        }
    }
}

@Composable internal fun ComparisonNotes(card: Card) {
    val trap = remember(card) { card.usageNote() }
    val sound = remember(card) { card.soundNote() }
    if (trap == null && sound == null) return
    Column(Modifier.fillMaxWidth()
        .background(Panel, RoundedCornerShape(16.dp))
        .padding(horizontal = 14.dp)) {
        if (trap != null) ComparisonLine(Mark.COMPARE, "False friend", trap, Honey)
        if (trap != null && sound != null) HorizontalDivider(color = Ink.copy(alpha = .09f))
        if (sound != null) ComparisonLine(Mark.WAVE, "Sounds like", sound, Sky)
    }
}

@Composable private fun ComparisonLine(icon: Mark, label: String, pair: WordPair, tint: Color) {
    Row(Modifier.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, tint, 20)
        Column(Modifier.padding(start = 12.dp)) {
            Text(label, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = Heavy, color = tint)
            Text(buildAnnotatedString {
                withStyle(SpanStyle(color = Ink, fontWeight = Heavy)) { append(pair.term) }
                withStyle(SpanStyle(color = Muted.copy(alpha = .8f))) { append("  →  ") }
                append(pair.meaning)
            }, color = Muted, fontSize = 17.sp, lineHeight = 23.sp)
        }
    }
}
