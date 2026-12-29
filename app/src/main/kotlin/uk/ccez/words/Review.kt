package uk.ccez.words

import android.graphics.Bitmap
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun SessionView(session: Session) {
    val model = LocalStudy.current
    val mode = session.mode
    val ms = if (model.motion) 260 else 0
    val progress by animateFloatAsState(session.index.toFloat() / session.rounds.size, tween(ms), label = "progress")
    Column(Modifier.fillMaxSize().padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (mode == Mode.DAILY) "Daily review" else "${model.count} today", fontWeight = Heavy,
                fontSize = 15.sp, color = Muted, modifier = Modifier.weight(1f))
            Text("${minOf(session.index + 1, session.rounds.size)} / ${session.rounds.size}", color = mode.color,
                fontSize = 15.sp, fontWeight = Heavy)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            session.rounds.indices.forEach { i ->
                val ratio = (progress * session.rounds.size - i).coerceIn(0f, 1f)
                Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(
                    if (session.index == i) mode.color.copy(.45f) else Raised)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(mode.color))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        AnimatedContent(session, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentKey = { Triple(it.mode, it.index, it.current?.card?.id) },
            transitionSpec = {
                (slideInHorizontally(tween(ms)) { it / 4 } + fadeIn(tween(ms))) togetherWith
                    (slideOutHorizontally(tween(ms)) { -it / 4 } + fadeOut(tween(ms / 2)))
            }, label = "next card") { s ->
            val round = s.current
            if (round == null) Finished(s)
            else key(round.card.id, s.mode, s.index) { Review(s, round) }
        }
    }
}

@Composable private fun Review(s: Session, round: Round) {
    val model = LocalStudy.current
    val card = round.card
    val mode = s.mode
    val quiz = round.quiz
    val back = mode == Mode.REVERSE
    val answer = card.meaning
    val front = when (mode) {
        Mode.REVERSE -> card.meaning
        Mode.DAILY, Mode.WEAK -> card.cue.ifBlank { card.word }
        else -> card.word
    }
    var revealed by rememberSaveable { mutableStateOf(false) }
    var showChat by rememberSaveable { mutableStateOf(false) }
    var choicesReady by rememberSaveable { mutableStateOf(false) }
    if (quiz != null && !revealed && !choicesReady) LaunchedEffect(quiz.id) {
        delay(3_000)
        choicesReady = true
    }
    var input by rememberSaveable { mutableStateOf("") }
    val accurate = input == answer
    val speak = LocalSpeak.current
    val buzz = feedback()
    val speed = if (model.motion) 240 else 0
    val scroll = rememberScrollState()
    val fraction by animateFloatAsState(if (revealed) 1f else 0f, tween(speed), label = "reveal")
    LaunchedEffect(revealed) {
        if (revealed && scroll.value > 0) scroll.scrollTo(0)
    }
    val color = mode.color
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(30.dp))
            .background(Brush.verticalGradient(listOf(lerp(Panel, color, .055f), Panel)))
            .drawWithCache {
                val span = minOf(size.width * .40f, size.height * .30f)
                val origin = Offset(size.width - span * .26f, size.height - span * .31f)
                val radius = CornerRadius(span * .16f)
                onDrawBehind {
                    if (quiz == null && fraction < 1f) {
                        repeat(4) { i ->
                            rotate(-25f + i * 14 + fraction * 18f, origin) {
                                drawRoundRect(color.copy(alpha = .085f * (1f - fraction)),
                                    origin - Offset(span * .52f, span * .84f), Size(span, span * 1.35f), radius,
                                    style = Stroke(2.dp.toPx()))
                            }
                        }
                    }
                }
            }
            .then(if (!revealed && quiz == null) Modifier.press("Show answer") { revealed = true } else Modifier)
            .verticalScroll(scroll).padding(horizontal = 21.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Tag(when {
                    quiz != null && revealed -> if (accurate) "Correct" else "Best match"
                    quiz != null -> if (mode == Mode.GRAMMAR) "Choose the form" else "Choose the meaning"
                    back -> language(card.target) + " → " + language(card.lang)
                    else -> language(card.lang) + " → " + language(card.target)
                }, color)
                Spacer(Modifier.weight(1f))
                if (revealed && quiz != null && model.canAsk) Tool(Mark.CHAT, "Ask a question", color) { showChat = true }
                if ((!back || revealed) && (mode != Mode.GRAMMAR || revealed)) {
                    Tool(Mark.AUDIO, "Pronounce", color) {
                        speak(if (mode == Mode.GRAMMAR) card.line else card.word, card.lang)
                    }
                }
            }
            val inset = if (quiz == null && front.length < 64) 82f else 34f
            Spacer(Modifier.height((inset - fraction * (inset - 22f)).dp))
            if (mode == Mode.GRAMMAR && revealed) {
                val at = front.indexOf("____")
                Sentence(card, color, at until at + answer.length, large = true)
            } else if (revealed && front == card.line && front == card.cue) {
                val at = front.indexOf(card.form, ignoreCase = true)
                Sentence(card, color, if (at >= 0) at until at + card.form.length else null, large = true)
            } else Heading(front, if (front == card.cue) card.word else "", color)
            if (mode == Mode.GRAMMAR)
                Text(card.translation, Modifier.padding(top = 10.dp), color = Muted, fontSize = 17.sp, lineHeight = 24.sp)
            if (!revealed && quiz != null) {
                Spacer(Modifier.height(26.dp))
                if (!choicesReady) {
                    Action("Show choices", fill = Raised, touch = Touch.TICK) { choicesReady = true }
                } else {
                    Column {
                        round.choices.forEach { choice ->
                            Box(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                .background(Raised).press(touch = Touch.SILENT) {
                                    if (revealed) return@press
                                    input = choice
                                    revealed = true
                                    val correct = choice == answer
                                    model.answer(quiz, correct)
                                    buzz(if (correct) Touch.DONE else Touch.MISS)
                                }.padding(17.dp)) {
                                Text(choice, fontSize = 18.sp, fontWeight = Heavy, color = Ink)
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(revealed, enter = fadeIn(tween(speed)) + expandVertically(tween(speed)),
                exit = fadeOut(tween(0))) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    if (back) Text(card.word, color = color, fontWeight = Heavy, fontSize = 27.sp, lineHeight = 33.sp)
                    if (!back && mode != Mode.GRAMMAR) Text(card.meaning, color = color, fontWeight = Heavy, fontSize = 23.sp, lineHeight = 29.sp)
                    if (card.reading.isNotBlank()) Text(card.reading, color = Muted, fontSize = 16.sp)
                    if (mode != Mode.GRAMMAR) Details(card, front, color)
                    if (quiz != null) {
                        HorizontalDivider(Modifier.padding(vertical = 15.dp), color = Muted.copy(.17f))
                        Reason(if (mode == Mode.FRIENDS) "Why" else quiz.answer, quiz.reason, color)
                        Spacer(Modifier.height(12.dp))
                        Reason(if (accurate) quiz.distractor else "You chose “${quiz.distractor}”",
                            quiz.contrast, if (accurate) Muted else Honey)
                    }
                }
            }
        }
        if (!revealed && quiz == null) {
            Action("Show answer", fill = color) { revealed = true }
        } else if (revealed && mode.scheduled) {
            val schedule = card.schedule(back)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Grade.entries.forEach { grade ->
                    val name = when (grade) { Grade.AGAIN -> "Again"; Grade.GOOD -> "Good"; Grade.EASY -> "Easy" }
                    val tint = when (grade) { Grade.AGAIN -> Honey; Grade.GOOD -> Rose; Grade.EASY -> Mint }
                    val days = if (grade == Grade.GOOD) schedule.good else schedule.easy
                    val interval = if (grade == Grade.AGAIN) "10 min" else if (days == 1) "1 day" else "$days days"
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(tint.copy(.12f))
                        .press(touch = if (grade == Grade.AGAIN) Touch.SELECT else Touch.DONE, enabled = !model.busy) {
                            model.finish(s, grade != Grade.AGAIN, grade)
                        }.padding(vertical = 13.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Glyph(when (grade) { Grade.AGAIN -> Mark.AGAIN; Grade.GOOD -> Mark.CHECK; Grade.EASY -> Mark.EASY }, tint, 17)
                            Text(name, Modifier.padding(start = 4.dp), fontWeight = Heavy, fontSize = 16.sp, color = tint)
                        }
                        Text(interval, color = Muted, fontSize = 14.sp)
                    }
                }
            }
        } else if (revealed) {
            Action(if (s.index + 1 == s.rounds.size) "Finish" else "Next", fill = color, touch = Touch.DONE) {
                model.finish(s, if (mode == Mode.WEAK) true else accurate)
            }
        }
    }
    if (quiz != null && revealed && model.canAsk) {
        DrillChat(quiz, input, showChat) { showChat = false }
    }
}

@Composable private fun Reason(choice: String, text: String, tint: Color) {
    Text(choice, color = tint, fontWeight = Heavy, fontSize = 17.sp)
    Text(text, color = Ink, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 3.dp))
}

@Composable fun Heading(text: String, form: String = "", color: Color = Rose) {
    val size = when {
        text.length > 95 -> 22
        text.length > 38 -> 26
        text.length > 17 -> 31
        text.length > 12 -> 36
        else -> 42
    }
    Text(highlight(text, form, color), fontSize = size.sp, lineHeight = (size * 1.18f).sp,
        color = Ink, fontWeight = FontWeight.Bold, letterSpacing = (-.7).sp)
}

fun highlight(text: String, form: String, color: Color) = buildAnnotatedString {
    append(text)
    val at = text.indexOf(form, ignoreCase = true)
    if (form.isNotBlank() && at >= 0 && !text.equals(form, true))
        addStyle(SpanStyle(color = color, fontWeight = Heavy), at, at + form.length)
}

@Composable fun Details(card: Card, front: String, tint: Color) {
    val model = LocalStudy.current
    if (card.image != null) {
        val image by produceState<Bitmap?>(null, card.image) {
            value = withContext(Dispatchers.IO) { model.store.picture(card.image) }
        }
        image?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().padding(top = 15.dp)
                .heightIn(max = 176.dp).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
        }
    }
    if ((card.line.isNotBlank() && front != card.line) || card.translation.isNotBlank() || card.hook.isNotBlank() || card.title.isNotBlank()) {
        HorizontalDivider(Modifier.padding(vertical = 20.dp), color = Muted.copy(.17f))
    }
    if (card.line.isNotBlank() && front != card.line) {
        val at = card.line.indexOf(card.form, ignoreCase = true)
        Sentence(card, tint, if (at >= 0 && card.form.isNotEmpty()) at until at + card.form.length else null)
    }
    if (card.translation.isNotBlank()) {
        Text(card.translation, Modifier.padding(top = 7.dp), fontSize = 16.sp, lineHeight = 23.sp, color = Muted)
    }
    if (card.hook.isNotBlank()) Text(card.hook, Modifier.padding(top = 14.dp), color = Ink, fontSize = 16.sp, lineHeight = 23.sp)
    if (card.title.isNotBlank()) Text(card.title, Modifier.padding(top = 18.dp), color = Muted, fontSize = 13.sp)
}

@Composable private fun Finished(s: Session) {
    val model = LocalStudy.current
    val more = model.available(s.mode)
    val tint = s.mode.color
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(90.dp).background(tint.copy(.13f), CircleShape), Alignment.Center) { Glyph(Mark.CHECK, tint, 42) }
        Spacer(Modifier.height(22.dp))
        Text("Round complete", color = Ink, fontSize = 29.sp, fontWeight = Heavy)
        Text(when {
            s.mode.scheduled -> "${s.rounds.size} reviewed · $more due"
            s.mode == Mode.WEAK -> "${s.rounds.size} practiced"
            else -> "${s.correct} of ${s.rounds.size} correct"
        }, color = Muted, fontSize = 17.sp, modifier = Modifier.padding(top = 10.dp, bottom = 32.dp))
        model.nextReview(s.mode)?.let { Text("Next review ${it.lowercase()}", color = tint, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp)) }
        if (more > 0) Action(if (s.mode.scheduled || s.mode.exercise) "Next round" else "Practice again", fill = tint) { model.start(s.mode) }
        Spacer(Modifier.height(10.dp))
        Action("All drills", fill = Raised) { model.exit(); model.page = Page.PRACTICE }
    }
}
