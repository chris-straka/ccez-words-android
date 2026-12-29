package uk.ccez.words

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun Today(model: Study, add: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 480.dp || model.daily?.revealed == true
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                val daily = model.daily
                if (daily != null) SessionView(daily)
                else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    val next = model.nextReview(Mode.DAILY)
                    if (next == null && model.library.isEmpty()) {
                        Action("Add a word", click = add)
                    } else {
                        Glyph(Mark.CHECK, Mint, 38)
                        Text("All caught up", Modifier.padding(top = 14.dp), fontSize = 27.sp, fontWeight = Heavy)
                        if (next != null) Text("Next review ${next.lowercase()}", Modifier.padding(top = 6.dp), color = Muted)
                    }
                }
            }
            if (WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) == 0) Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = if (compact) 6.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val grammar = questions.any { it.lang == model.lang }
                if (model.deck.isNotEmpty()) DrillTile(model, Mode.REVERSE, compact || !grammar)
                if (grammar) DrillTile(model, Mode.GRAMMAR, compact || model.deck.isEmpty())
            }
        }
    }
}

@Composable private fun RowScope.DrillTile(model: Study, mode: Mode, compact: Boolean) {
    val next = model.nextReview(mode)
    val ready = next == null
    val modifier = Modifier.weight(1f).clip(RoundedCornerShape(19.dp)).background(Panel)
        .press(enabled = ready && !model.busy) { model.start(mode) }
    @Composable fun Label() {
        Column {
            Text(mode.label, fontSize = if (compact) 14.sp else 16.sp, lineHeight = 20.sp, fontWeight = Heavy, color = if (ready) Ink else Muted)
            if (next != null) Text(next, color = Muted, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
    if (compact) {
        Row(modifier.heightIn(min = 58.dp).padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Glyph(mode.icon, if (ready) Rose else Muted, 20)
            Label()
        }
    } else {
        Column(modifier.heightIn(min = 104.dp).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Glyph(mode.icon, if (ready) Rose else Muted, 26)
            Label()
        }
    }
}
