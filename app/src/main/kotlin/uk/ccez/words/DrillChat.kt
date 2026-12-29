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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun DrillChat(quiz: Question, selected: String, open: Boolean, close: () -> Unit) {
    // Keep the thread while this question is on screen, even if the dialog is closed.
    val model = LocalStudy.current
    val scope = rememberCoroutineScope()
    var turns by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var draft by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    if (!open) return
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val buzz = feedback()
        val focus = remember { FocusRequester() }
        val scroll = rememberScrollState()
        val tint = Mode.GRAMMAR.color
        fun send() {
            val text = draft.trim()
            if (pending != null || text.isBlank()) return
            buzz(Touch.SELECT)
            pending = text
            failed = false
            scope.launch {
                val answer = try {
                    withContext(Dispatchers.IO) { model.store.ask(quiz.lesson(selected), turns, text) }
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
        Column(Modifier.padding(14.dp).imePadding().fillMaxWidth().heightIn(max = 560.dp)
            .background(Panel, RoundedCornerShape(25.dp)).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(quiz.answer, Modifier.weight(1f), color = tint, fontSize = 20.sp, fontWeight = Heavy)
                Tool(Mark.CROSS, "Close", act = close)
            }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(quiz.example, color = Ink, fontSize = 17.sp, lineHeight = 22.sp)
                Text(quiz.translation, color = Muted, fontSize = 15.sp, lineHeight = 20.sp)
                val messages = turns + listOfNotNull(pending)
                messages.forEachIndexed { i, line ->
                    val mine = i % 2 == 0
                    Text(line, Modifier.align(if (mine) Alignment.End else Alignment.Start)
                        .fillMaxWidth(if (mine) .86f else .95f)
                        .background(if (mine) tint.copy(.13f) else Raised, RoundedCornerShape(16.dp))
                        .padding(12.dp), color = if (mine) tint else Ink, fontSize = 16.sp, lineHeight = 22.sp)
                }
                if (pending != null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = tint)
                if (failed) Text("Couldn’t reach chat. Try again.", color = Honey)
            }
            OutlinedTextField(if (pending == null) draft else "", { if (it.length <= 1000) draft = it },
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
        LaunchedEffect(Unit) { focus.requestFocus() }
        LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    }
}
