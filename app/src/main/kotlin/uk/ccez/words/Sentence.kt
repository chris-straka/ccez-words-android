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

internal data class Preview(val answer: Definition?, val pending: Boolean = false)

@Composable internal fun selectionPreview(selected: SentenceSelection, saved: Card?): Preview {
    val model = LocalStudy.current
    val lookup = model.store.lookups
    val server by lookup.server.collectAsState()
    val online by lookup.online.collectAsState()
    val query = remember(selected) { selected.query() }
    val local = remember(selected, saved, model.cards) {
        // A matching spelling elsewhere can supply an offline gloss, never a
        // different card to grade or mark known.
        selected.meaning(saved ?: selected.savedCard(model.cards))?.let {
            Definition(selected.term, it, "deck")
        }
    }
    val exact = local != null && (selected.focus || saved?.line == selected.source.line)
    // Updating the example's translation underneath an open selection is
    // a cache refresh, not another user gesture.
    val tapped = remember(selected.source.id, selected.source.line, selected.span) { query.takeUnless { exact } }
    if (query == null || exact) return Preview(local)
    val packState by lookup.packs.states.collectAsState()
    val pack = packState[query.lang]
    val deck by rememberUpdatedState(local)
    var preview by remember(query) { mutableStateOf(Preview(local, true)) }
    LaunchedEffect(query) {
        val key = query.cacheKey
        // Only the tap can start paid work. A correction, resume, linked
        // edit, or reconnect can only read already resolved server answers.
        launch {
            lookup.refreshes.collect {
                withContext(Dispatchers.IO) { lookup.revalidate(query) }
            }
        }
        launch {
            lookup.changes.collect { event ->
                if (event.key != key) return@collect
                val latest = withContext(Dispatchers.IO) {
                    lookup.cached(query) ?: deck ?: lookup.packs.definition(query)
                }
                preview = Preview(latest)
                if (event.invalidated) withContext(Dispatchers.IO) { lookup.revalidate(query) }
            }
        }
        val explicit = query == tapped
        lookup.preview(query, local, online && explicit, allowFallback = true).collect { answer ->
            // A buffered response can arrive after a correction notification.
            val current = lookup.cached(query)
            val displayed = when {
                current != null && answer.head == current.head && answer.meaning == current.meaning -> answer
                current != null -> current
                answer.verified -> deck
                else -> answer
            }
            preview = Preview(displayed, displayed?.verified != true && online && explicit && server != null)
        }
        preview = preview.copy(pending = false)
        if (!explicit) withContext(Dispatchers.IO) { lookup.revalidate(query) }
    }
    // A first dictionary download can finish while a selection is open.
    // Re-read just the offline pack, without sending another preview.
    LaunchedEffect(query, pack) {
        if (pack == PackStatus.READY && preview.answer == null) {
            val entry = withContext(Dispatchers.IO) { lookup.packs.definition(query) }
            if (preview.answer == null) preview = preview.copy(answer = entry)
        }
    }
    return preview
}

@Composable private fun SelectionRow(selected: SentenceSelection, tint: Color, clear: () -> Unit) {
    val model = LocalStudy.current
    val saved = remember(selected, model.cards, model.canLearn) {
        selected.savedCard(model.cards, linked = model.canLearn)
    }
    val canAdd = if (model.canLearn) model.canSelect && selected.canSend else selected.canSave
    val preview = selectionPreview(selected, saved)
    val meaning = preview.answer?.meaning
    var menu by remember { mutableStateOf(false) }
    var chat by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    if (adding) LaunchedEffect(selected) {
        val key = selected.query()?.cacheKey
        model.store.lookups.changes.collect { event ->
            if (event.invalidated && event.key == key) adding = false
        }
    }
    val requester = remember { BringIntoViewRequester() }
    val buzz = feedback()
    BackHandler(onBack = clear)
    LaunchedEffect(meaning) { requester.bringIntoView() }

    fun changeStatus(known: Boolean) {
        val shown = preview.answer
        val linked = model.canLearn
        val draft = selected.draft(meaning)
        if (!linked && saved == null && draft.meaning.isBlank()) {
            adding = true
            return
        }
        model.change({
            if (saved != null) toggleKnown(saved)
            else if (linked) learn(selected, known, shown)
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
                if (preview.pending) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = tint, strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                if (!preview.pending || meaning != null) Text(meaning ?: "No translation", Modifier.weight(1f, fill = false),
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
                val origin = when (preview.answer?.source) {
                    "ai" -> "In context"
                    "direct" -> "AI preview"
                    "local" -> "Local model"
                    "cache" -> "In context · saved offline"
                    "dictionary" -> "Offline dictionary"
                    "deck" -> "From your deck"
                    else -> null
                }
                if (origin != null) Text(origin, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = Muted, fontSize = 13.sp)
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
                    if (meaning != null) Item("Edit before saving", Mark.WRITE, canAdd) { adding = true }
                }
            }
        }
        if (model.canAsk) Tool(Mark.CHAT, "Ask about ${selected.term}", tint) { chat = true }
        Tool(Mark.CROSS, "Clear selection", act = clear)
    }
    if (model.canAsk) SelectionChat(selected, meaning, chat, tint) { chat = false }
    if (adding) Editor(null, selected.draft(meaning), selection = selected, preview = preview.answer) { adding = false }
}
