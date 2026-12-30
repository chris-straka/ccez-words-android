package uk.ccez.words

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun promptStyle(length: Int): TextStyle {
    val size = when {
        length > 90 -> 22
        length > 38 -> 26
        length > 15 -> 30
        else -> 36
    }
    return TextStyle(color = Ink, fontSize = size.sp, fontWeight = Heavy, lineHeight = (size + 7).sp)
}

@Composable internal fun EnglishSentence(line: String, ranges: List<IntRange>, tint: Color, prompt: Boolean) {
    val text = buildAnnotatedString {
        append(line)
        ranges.forEach { addStyle(SpanStyle(color = tint, fontWeight = FontWeight.Bold), it.first, it.last + 1) }
    }
    BasicText(text, Modifier.fillMaxWidth(), style = when {
        prompt -> promptStyle(line.length)
        ranges.isEmpty() -> TextStyle(color = Ink, fontSize = 19.sp, lineHeight = 25.sp)
        else -> TextStyle(color = Ink, fontSize = 23.sp, lineHeight = 30.sp)
    })
}

@Composable internal fun Sentence(
    card: Card, tint: Color, focus: IntRange?, large: Boolean = false,
    prompt: Boolean = false, selectable: Boolean = true,
) {
    val line = card.line
    val tokens = remember(line, card.lang) { snippetTokens(line, card.lang) }
    val buzz = feedback()
    var selection by remember(card.id, line, selectable) { mutableStateOf<IntRange?>(null) }
    val text = buildAnnotatedString {
        append(line)
        if (focus != null) addStyle(SpanStyle(color = tint, fontWeight = if (prompt) FontWeight.Bold else Heavy),
            focus.first, focus.last + 1)
        selection?.let { addStyle(SpanStyle(background = tint.copy(.28f)), it.first, it.last + 1) }
        if (selectable) tokens.forEach { range ->
            addLink(LinkAnnotation.Clickable("word-${range.first}") {
                buzz(Touch.TICK)
                selection = selectRange(selection, range)
            }, range.first, range.last + 1)
        }
    }
    BasicText(text, Modifier.fillMaxWidth(), style = if (prompt) promptStyle(line.length) else TextStyle(
        color = Ink, fontSize = if (large) 25.sp else 19.sp,
        fontWeight = if (large) Heavy else FontWeight.Normal,
        lineHeight = if (large) 31.sp else 26.sp))
    selection?.let { range ->
        key(card.id, line, range) {
            val selected = remember(card, range) { SentenceSelection(card, range) }
            SelectionRow(selected, tint) { selection = null }
        }
    }
}

@Composable private fun SelectionRow(selected: SentenceSelection, tint: Color, clear: () -> Unit) {
    val model = LocalStudy.current
    val saved = remember(selected, model.cards, model.canLearn) {
        selected.savedCard(model.cards, linked = model.canLearn)
    }
    val canAdd = if (model.canLearn) model.canSelect && selected.canSend else selected.canSave
    val local = remember(selected, saved) { selected.meaning(saved) }
    val lookup = model.canLookup && selected.lookupAllowed
    var meaning by remember(local) { mutableStateOf(local) }
    var loading by remember { mutableStateOf(local == null && lookup) }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var chat by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val requester = remember { BringIntoViewRequester() }
    val buzz = feedback()
    BackHandler(onBack = clear)
    suspend fun fetch(translate: Boolean) {
        loading = true
        val answer = try {
            withContext(Dispatchers.IO) { model.store.lookup(selected, translate) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        if (answer != null) meaning = answer
        else if (translate) model.error = "Translation unavailable"
        loading = false
    }
    LaunchedEffect(lookup, local) {
        if (lookup && local == null) fetch(translate = false) else loading = false
    }
    LaunchedEffect(meaning) { requester.bringIntoView() }

    fun changeStatus(known: Boolean) {
        val linked = model.canLearn
        val draft = selected.draft(meaning)
        if (!linked && saved == null && draft.meaning.isBlank()) {
            adding = true
            return
        }
        model.change({
            if (saved != null) toggleKnown(saved)
            else if (linked) learn(selected, known)
            else save(draft.lang, draft.word, draft.meaning, draft.line, draft.translation, null, known, draft.focusStart)
        }) {
            buzz(Touch.DONE)
            model.error = if (known) "Marked known" else "Added to learning"
        }
    }

    Row(Modifier.fillMaxWidth().bringIntoViewRequester(requester).padding(top = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .press("Options for ${selected.term}", Touch.TICK) { menu = true }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = tint, strokeWidth = 2.dp)
                else Text(meaning ?: "No translation", Modifier.weight(1f, fill = false),
                    color = if (meaning == null) Muted else tint, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = Heavy)
                Spacer(Modifier.width(6.dp))
                Glyph(Mark.DOWN, Muted, 16)
            }
            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = Raised) {
                @Composable fun Item(label: String, icon: Mark, enabled: Boolean = true, action: () -> Unit) {
                    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Glyph(icon, tint, 20) },
                        enabled = enabled && !model.busy, onClick = {
                            menu = false
                            buzz(Touch.SELECT)
                            action()
                        })
                }
                if (saved != null) {
                    Item(if (saved.known) "Known" else "Learning", Mark.CHECK, false) {}
                    if (saved.local || model.canAct) {
                        Item(if (saved.known) "Return to learning" else "Mark known",
                            if (saved.known) Mark.CARDS else Mark.CHECK) { changeStatus(!saved.known) }
                    }
                } else {
                    Item("Add to learning", Mark.CARDS, canAdd) { changeStatus(false) }
                    if (!model.canLearn || model.canSelect) {
                        Item("Mark known", Mark.CHECK, canAdd && (model.canSelect || meaning != null)) { changeStatus(true) }
                    }
                    if (lookup) Item("Translate in context", Mark.REVERSE, !loading) {
                        scope.launch { fetch(translate = true) }
                    }
                    if (meaning != null) Item("Edit before saving", Mark.WRITE, canAdd) { adding = true }
                }
            }
        }
        if (model.canAsk) Tool(Mark.CHAT, "Ask about ${selected.term}", tint) { chat = true }
        Tool(Mark.CROSS, "Clear selection", act = clear)
    }
    if (model.canAsk) SelectionChat(selected, meaning, chat, tint) { chat = false }
    if (adding) Editor(null, selected.draft(meaning), selection = selected) { adding = false }
}
