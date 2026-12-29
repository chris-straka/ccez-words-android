package uk.ccez.words

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun Sentence(card: Card, tint: Color, focus: IntRange?, large: Boolean = false) {
    val line = card.line
    val tokens = remember(line) { wordTokens.findAll(line).map { it.range }.toList() }
    val speak = LocalSpeak.current
    val buzz = feedback()
    var selection by remember(line) { mutableStateOf<IntRange?>(null) }
    var adding by remember { mutableStateOf(false) }
    val text = buildAnnotatedString {
        append(line)
        if (focus != null) addStyle(SpanStyle(color = tint, fontWeight = Heavy), focus.first, focus.last + 1)
        selection?.let { addStyle(SpanStyle(background = tint.copy(.28f)), it.first, it.last + 1) }
        tokens.forEach { range ->
            addLink(LinkAnnotation.Clickable("word-${range.first}") {
                buzz(Touch.TICK)
                selection = selectRange(selection, range)
            }, range.first, range.last + 1)
        }
    }
    BasicText(text, Modifier.fillMaxWidth(), style = TextStyle(
        color = Ink, fontSize = if (large) 25.sp else 19.sp,
        fontWeight = if (large) FontWeight.SemiBold else FontWeight.Normal,
        lineHeight = if (large) 31.sp else 26.sp))
    selection?.let { range ->
        val term = line.substring(range)
        val requester = remember { BringIntoViewRequester() }
        LaunchedEffect(range) { requester.bringIntoView() }
        Row(Modifier.fillMaxWidth().bringIntoViewRequester(requester).padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(Mark.AUDIO, "Read example", tint) { speak(line, card.lang) }
            Text("+ $term", Modifier.weight(1f).press("Add $term", enabled = term.length <= 160) { adding = true }
                .padding(vertical = 12.dp), color = tint, fontWeight = Heavy, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Tool(Mark.CROSS, "Clear selection") { selection = null }
        }
        if (adding) Editor(null, card.copy(word = term, translation = card.translation.takeIf { card.target == "en" }.orEmpty())) {
            adding = false
            selection = null
        }
    }
}
