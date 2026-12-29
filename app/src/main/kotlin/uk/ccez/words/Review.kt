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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun SessionView(session: Session) {
    val model = LocalStudy.current
    val mode = session.mode
    val ms = if (model.motion) 260 else 0
    Column(Modifier.fillMaxSize().padding(top = 10.dp, bottom = 14.dp)) {
        if (session.mode.exercise) {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${model.count} today", fontWeight = Heavy, fontSize = 15.sp, color = Muted,
                    modifier = Modifier.weight(1f))
                Text("${minOf(session.index + 1, session.rounds.size)} / ${session.rounds.size}",
                    color = mode.color, fontSize = 14.sp, fontWeight = Heavy)
            }
        }
        AnimatedContent(session, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentKey = { Triple(it.mode, it.index, it.current?.card?.id) },
            transitionSpec = {
                (slideInHorizontally(tween(ms)) { it / 4 } + fadeIn(tween(ms))) togetherWith
                    (slideOutHorizontally(tween(ms)) { -it / 4 } + fadeOut(tween(ms / 2)))
            }, label = "next card") { s ->
            val round = s.current
            if (round == null) Finished(s)
            else key(round.card.id, s.mode, s.index) {
                if (round.quiz != null) Grammar(s, round, round.quiz) else Review(s, round)
            }
        }
    }
}

@Composable private fun Review(s: Session, round: Round) {
    val model = LocalStudy.current
    val card = round.card
    val back = s.mode == Mode.REVERSE
    val color = s.mode.color
    val speak = LocalSpeak.current
    val revealed = s.revealed
    var editing by rememberSaveable { mutableStateOf(false) }
    val ms = if (model.motion) 220 else 0
    val scroll = rememberScrollState()
    LaunchedEffect(revealed) { if (revealed) scroll.scrollTo(0) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val cardHeight = minOf(380.dp, maxHeight * .62f)
        val imageHeight = minOf(195.dp, maxHeight * .35f)
        val shape = RoundedCornerShape(28.dp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f, fill = false).fillMaxWidth()
                .then(if (!revealed && !editing) Modifier.press("Reveal answer") { model.reveal(s) } else Modifier)
                .clip(shape).background(Brush.verticalGradient(listOf(Panel, color.copy(.035f).compositeOver(Panel))))
                .border(1.dp, Ink.copy(.045f), shape)
                .verticalScroll(scroll).heightIn(min = cardHeight)
                .padding(horizontal = 18.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.Center) {
                // The image isn't requested until the answer is visible, even for reverse recall.
                if (revealed && !editing && card.image != null) {
                    Picture(card.image, Modifier.padding(bottom = 15.dp).heightIn(max = imageHeight))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Heading(if (back) card.meaning else card.word) }
                    if (!editing) {
                        if (!back || revealed) Tool(Mark.AUDIO, "Pronounce", color) { speak(card.word, card.lang) }
                        CardActions(card, edit = { model.reveal(s); editing = true })
                    }
                }
                if (editing) EditMeaning(card) { editing = false }
                else AnimatedVisibility(revealed, enter = expandVertically(tween(ms)) + fadeIn(tween(ms))) {
                    Column {
                        Text(if (back) card.word else card.meaning, color = color, fontSize = 23.sp,
                            lineHeight = 28.sp, fontWeight = Heavy)
                        if (card.reading.isNotBlank()) Text(card.reading, color = Muted, fontSize = 16.sp)
                    }
                }
                PictureStatus(card)
                if (!editing) {
                    if (!back || revealed) Example(card, color, revealed)
                    if (revealed) Notes(card, color)
                }
            }
            if (revealed && !editing) {
                if (s.mode == Mode.ALL) {
                    Action(if (s.index == s.rounds.lastIndex) "Finish" else "Next", fill = Raised) {
                        model.finish(s, false)
                    }
                } else Grades(s, card.schedule(back))
            }
        }
    }
}

@Composable private fun Grades(s: Session, schedule: Schedule) {
    val model = LocalStudy.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Grade.entries.forEach { grade ->
            val name = when (grade) { Grade.AGAIN -> "Again"; Grade.GOOD -> "Good"; Grade.EASY -> "Easy" }
            val days = if (grade == Grade.GOOD) schedule.good else schedule.easy
            val interval = if (grade == Grade.AGAIN) "10 min" else if (days == 1) "1 day" else "$days days"
            val accent = grade == Grade.GOOD
            Column(Modifier.weight(1f).clip(RoundedCornerShape(17.dp))
                .background(if (accent) s.mode.color.copy(.21f) else Raised)
                .press(touch = if (grade == Grade.AGAIN) Touch.SELECT else Touch.DONE, enabled = !model.busy) {
                    model.finish(s, grade != Grade.AGAIN, grade)
                }.padding(vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, fontWeight = Heavy, fontSize = 16.sp, color = if (accent) s.mode.color else Ink)
                Text(interval, color = Muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable private fun Grammar(s: Session, round: Round, quiz: Question) {
    val model = LocalStudy.current
    val speak = LocalSpeak.current
    val buzz = feedback()
    val color = s.mode.color
    val ms = if (model.motion) 210 else 0
    var showChat by rememberSaveable { mutableStateOf(false) }
    var choicesReady by rememberSaveable { mutableStateOf(false) }
    val input = s.choice
    val answered = input.isNotEmpty()
    val correct = input == quiz.answer
    val scroll = rememberScrollState()
    if (!answered && !choicesReady) LaunchedEffect(quiz.id) {
        delay(3_000)
        choicesReady = true
    }
    LaunchedEffect(answered) { if (answered) scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Panel)
            .verticalScroll(scroll).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tag(when { !answered -> "Choose the form"; correct -> "Correct"; else -> "Best match" }, color)
                Spacer(Modifier.weight(1f))
                if (answered) {
                    if (model.canAsk) Tool(Mark.CHAT, "Ask a question", color) { showChat = true }
                    Tool(Mark.AUDIO, "Pronounce", color) { speak(quiz.example, quiz.lang) }
                }
            }
            Spacer(Modifier.height(24.dp))
            if (answered) {
                val at = quiz.prompt.indexOf("____")
                Sentence(round.card, color, at until at + quiz.answer.length, large = true)
            } else Heading(quiz.prompt)
            Text(quiz.translation, Modifier.padding(top = 10.dp), color = Muted, fontSize = 17.sp, lineHeight = 24.sp)
            Spacer(Modifier.height(22.dp))
            if (!answered) {
                if (!choicesReady) Action("Show choices", fill = Raised, touch = Touch.TICK) { choicesReady = true }
                else round.choices.forEach { choice ->
                    Box(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(Raised).press(touch = Touch.SILENT) {
                            if (input.isNotEmpty()) return@press
                            val right = choice == quiz.answer
                            model.answer(s, choice)
                            buzz(if (right) Touch.DONE else Touch.MISS)
                        }.padding(17.dp)) {
                        Text(choice, fontSize = 18.sp, fontWeight = Heavy, color = Ink)
                    }
                }
            }
            AnimatedVisibility(answered, enter = fadeIn(tween(ms)) + expandVertically(tween(ms))) {
                Column {
                    HorizontalDivider(Modifier.padding(bottom = 15.dp), color = Muted.copy(.17f))
                    Reason(quiz.answer, quiz.reason, color)
                    Spacer(Modifier.height(12.dp))
                    Reason(if (correct) quiz.distractor else "You chose “${quiz.distractor}”",
                        quiz.contrast, if (correct) Muted else Honey)
                }
            }
        }
        if (answered) Action(if (s.index + 1 == s.rounds.size) "Finish" else "Next", fill = color, touch = Touch.DONE) {
            model.finish(s, correct)
        }
    }
    if (answered && model.canAsk) DrillChat(quiz, input, showChat) { showChat = false }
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
        else -> 39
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

@Composable internal fun Picture(id: Long, modifier: Modifier = Modifier, thumbnail: Boolean = false) {
    val store = LocalStudy.current.store
    key(id, thumbnail) {
        var failed by remember { mutableStateOf(false) }
        val image by produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.IO) { store.picture(id, thumbnail) }
            failed = value == null
        }
        val shape = if (thumbnail) modifier else modifier.fillMaxWidth().aspectRatio(16f / 9)
            .clip(RoundedCornerShape(19.dp))
        val motion = LocalStudy.current.motion
        val alpha by animateFloatAsState(if (image == null) 0f else 1f,
            tween(if (motion) 170 else 0), label = "illustration")
        if (!failed) Box(shape.background(Panel)) {
            image?.let { Image(it.asImageBitmap(), null, Modifier.matchParentSize(), alpha = alpha,
                contentScale = if (thumbnail || it.width * 10 >= it.height * 16) ContentScale.Crop else ContentScale.Fit) }
        }
    }
}

@Composable fun Example(card: Card, tint: Color, revealed: Boolean = true) {
    val line = card.contextLine()
    if (line.isBlank()) return
    val form = card.form.takeIf { it.isNotBlank() && line.contains(it, ignoreCase = true) } ?: card.word
    Spacer(Modifier.height(13.dp))
    if (revealed) {
        val at = line.indexOf(form, ignoreCase = true)
        val example = if (line == card.line) card else card.copy(line = line, translation = "")
        Sentence(example, tint, if (at >= 0 && form.isNotEmpty()) at until at + form.length else null)
        if (example.translation.isNotBlank()) {
            Text(example.translation, Modifier.padding(top = 7.dp), fontSize = 16.sp, lineHeight = 23.sp, color = Muted)
        }
    } else Text(highlight(line, form, tint), color = Ink, fontSize = 19.sp, lineHeight = 26.sp)
}

@Composable fun Notes(card: Card, tint: Color) {
    card.usageNote()?.let { note ->
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Glyph(Mark.COMPARE, tint, 19)
            Text(note.explanation, color = Ink, fontSize = 16.sp, lineHeight = 22.sp)
        }
    }
    if (card.hook.isNotBlank()) Text(card.hook, Modifier.padding(top = 14.dp), color = Ink, fontSize = 16.sp, lineHeight = 23.sp)
    if (card.title.isNotBlank()) Text(card.title, Modifier.padding(top = 14.dp), color = Muted, fontSize = 13.sp)
}

@Composable private fun Finished(s: Session) {
    val model = LocalStudy.current
    val more = model.available(s.mode)
    val tint = s.mode.color
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(90.dp).background(tint.copy(.13f), CircleShape), Alignment.Center) { Glyph(Mark.CHECK, tint, 42) }
        Spacer(Modifier.height(22.dp))
        Text(if (s.mode.exercise) "Round complete" else "Review complete", color = Ink, fontSize = 29.sp, fontWeight = Heavy)
        Text(when {
            s.mode == Mode.ALL -> "${s.rounds.size} reviewed"
            s.mode.scheduled -> "${s.rounds.size} reviewed · $more due"
            else -> "${s.correct} of ${s.rounds.size} correct"
        }, color = Muted, fontSize = 17.sp, modifier = Modifier.padding(top = 10.dp, bottom = 32.dp))
        model.nextReview(s.mode)?.let { Text("Next review ${it.lowercase()}", color = tint, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp)) }
        when {
            s.mode == Mode.ALL -> Action("Back to Today", fill = Raised) { model.navigate(Page.TODAY, false) }
            more > 0 -> Action(if (s.mode.exercise) "Next round" else "Continue", fill = tint) { model.restart(s.mode) }
            s.mode == Mode.DAILY && model.deck.isNotEmpty() ->
                Action("Review all", fill = Raised) { model.navigate(Page.TODAY, true) }
        }
    }
}
