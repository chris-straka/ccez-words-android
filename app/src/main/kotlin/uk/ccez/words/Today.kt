package uk.ccez.words

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun ReviewPicker(model: Study) {
    var open by remember { mutableStateOf(false) }
    val buzz = feedback()
    Box {
        Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
            .press("Review options", Touch.TICK, enabled = !model.busy) { open = true }
            .padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (model.reviewAll) "All cards" else "Today", Modifier.weight(1f, fill = false),
                fontSize = 30.sp, letterSpacing = (-.9).sp, fontWeight = Heavy,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(7.dp))
            Glyph(Mark.DOWN, Rose, 18)
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = Panel) {
            for (all in listOf(false, true)) {
                val selected = all == model.reviewAll
                val count = if (all) model.deck.size else model.available(Mode.DAILY)
                DropdownMenuItem(
                    text = { Text(if (all) "Review all" else "Due now", color = if (selected) Rose else Ink) },
                    leadingIcon = { if (selected) Glyph(Mark.CHECK, Rose, 19) else Spacer(Modifier.size(19.dp)) },
                    trailingIcon = { Text(count.toString(), color = Muted) },
                    onClick = {
                        open = false
                        buzz(Touch.SELECT)
                        model.navigate(Page.TODAY, all)
                    })
            }
        }
    }
}

@Composable fun ReviewPage(model: Study, mode: Mode, add: () -> Unit) {
    val session = model.session(mode)
    if (session != null) {
        SessionView(session)
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            mode == Mode.GRAMMAR && questions.none { it.lang == model.lang } ->
                Text("No grammar for ${language(model.lang)} yet", color = Muted)
            !mode.exercise && model.library.isEmpty() -> Action("Add a word", click = add)
            else -> {
                Glyph(Mark.CHECK, Mint, 38)
                Text("All caught up", Modifier.padding(top = 14.dp), fontSize = 27.sp, fontWeight = Heavy)
                model.nextReview(mode)?.let {
                    Text("Next review ${it.lowercase()}", Modifier.padding(top = 6.dp), color = Muted)
                }
                if (mode == Mode.DAILY && model.deck.isNotEmpty()) {
                    TextButton(onClick = { model.navigate(Page.TODAY, true) }) { Text("Review all") }
                }
            }
        }
    }
}
