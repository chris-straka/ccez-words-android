package uk.ccez.words

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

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
                val direction = if (targetState.correcting) -1 else 1
                (slideInHorizontally(tween(ms)) { direction * it / 4 } + fadeIn(tween(ms))) togetherWith
                    (slideOutHorizontally(tween(ms)) { -direction * it / 4 } + fadeOut(tween(ms / 2)))
            }, label = "next card") { s ->
            val round = s.current
            if (round == null) Finished(s)
            else key(round.card.id, s.mode, s.index) {
                if (round.quiz != null) Grammar(s, round, round.quiz) else Review(s, round)
            }
        }
    }
}

internal enum class Swipe(val grade: Grade?) {
    LEFT(Grade.AGAIN), RIGHT(Grade.EASY), VERTICAL(Grade.GOOD), BACK(null)
}

private val Grade.tint get() = when (this) {
    Grade.AGAIN -> Honey
    Grade.GOOD -> Rose
    Grade.EASY -> Mint
}

// Ease into the margins without moving the touch target or the grade buttons.
internal fun dragDistance(distance: Float, limit: Float): Float =
    limit * (distance / (abs(distance) + 2f * limit))

private class CardDrag {
    var offset by mutableStateOf(Offset.Zero)
    var grade by mutableStateOf<Grade?>(null)
    var settling: Job? = null
}

internal fun Session.swipe(dx: Float, dy: Float, threshold: Float): Swipe? {
    if (!mode.scheduled) return null
    if (!revealed) return if (canGoBack && dx >= threshold && dx > abs(dy)) Swipe.BACK else null
    return when {
        abs(dy) > abs(dx) && abs(dy) >= threshold -> Swipe.VERTICAL
        dx >= threshold -> Swipe.RIGHT
        dx <= -threshold -> Swipe.LEFT
        else -> null
    }
}

@Composable private fun Modifier.reviewSwipes(
    s: Session, scroll: ScrollState, drag: CardDrag? = null,
): Modifier {
    val model = LocalStudy.current
    val buzz = feedback()
    val scope = rememberCoroutineScope()
    if (!s.mode.scheduled || model.busy) return this
    return pointerInput(s, scroll) {
        val threshold = 64.dp.toPx()
        val side = 18.dp.toPx()
        val vertical = 10.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val canScrollUp = scroll.canScrollBackward
            val canScrollDown = scroll.canScrollForward
            var horizontal: Boolean? = null
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val delta = change.position - down.position
                    if (horizontal == null) {
                        if (delta.getDistance() <= viewConfiguration.touchSlop) {
                            if (!change.pressed) break
                            continue
                        }
                        horizontal = abs(delta.x) >= abs(delta.y)
                        // A drag that starts by scrolling can never turn into a grade.
                        if (!horizontal && (if (delta.y < 0) canScrollDown else canScrollUp)) break
                    }
                    change.consume()
                    val action = s.swipe(delta.x, delta.y, threshold)?.takeIf {
                        horizontal == (it != Swipe.VERTICAL)
                    }
                    if (drag != null && change.pressed) {
                        drag.grade = action?.grade
                        if (model.motion) {
                            drag.settling?.cancel()
                            drag.settling = null
                            drag.offset = when {
                                !s.revealed && (!s.canGoBack || !horizontal || delta.x < 0) -> Offset.Zero
                                horizontal -> Offset(dragDistance(delta.x, side), 0f)
                                else -> Offset(0f, dragDistance(delta.y, vertical))
                            }
                        }
                    }
                    if (!change.pressed) {
                        if (action == Swipe.BACK) {
                            buzz(Touch.TICK)
                            model.previous(s)
                        } else action?.grade?.let { grade ->
                            buzz(if (grade == Grade.AGAIN) Touch.SELECT else Touch.DONE)
                            model.finish(s, grade != Grade.AGAIN, grade)
                        }
                        break
                    }
                }
            } finally {
                if (drag != null) {
                    drag.grade = null
                    val start = drag.offset
                    if (start != Offset.Zero && drag.settling == null) {
                        drag.settling = scope.launch {
                            animate(1f, 0f, animationSpec = spring(dampingRatio = 1f, stiffness = 650f)) { value, _ ->
                                drag.offset = start * value
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Review(s: Session, round: Round) {
    val model = LocalStudy.current
    val card = round.card
    val back = s.mode == Mode.REVERSE
    val color = s.mode.color
    val source = remember(card) { card.reviewExample() }
    val focus = remember(source) { source?.focusRange() }
    val translation = remember(source) { source?.reviewTranslation() }
    val revealed = s.revealed
    var editing by rememberSaveable { mutableStateOf(false) }
    val drag = remember { CardDrag() }
    BackHandler(s.correcting && !editing) { model.resume(s) }
    val ms = if (model.motion) 140 else 0
    val scroll = rememberScrollState()
    val buzz = feedback()
    val fraction = animateFloatAsState(if (revealed) 1f else 0f, tween(ms), label = "reveal")
    // Keep the same space below both faces, even when there are no controls yet.
    val footerHeight = with(LocalDensity.current) { 26.dp + 48.sp.toDp().coerceAtLeast(48.dp) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val shape = RoundedCornerShape(30.dp)
        val preview = drag.grade
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()
            .then(if (!editing) Modifier.reviewSwipes(s, scroll, drag) else Modifier)
            .graphicsLayer {
                translationX = drag.offset.x
                translationY = drag.offset.y
            }
            .clip(shape)
            .then(if (preview != null) Modifier.border(1.5.dp, preview.tint.copy(.65f), shape) else Modifier)
            .background(Color(0xFF20212B))
            .drawWithCache {
                val span = minOf(124.dp.toPx(), size.width * .40f, size.height * .30f)
                val origin = Offset(size.width - span * .34f, size.height - span * .33f)
                val radius = CornerRadius(span * .16f)
                val stroke = Stroke(1.55.dp.toPx())
                onDrawBehind {
                    repeat(4) { i ->
                        rotate(-25f + i * 14, origin) {
                            drawRoundRect(color.copy(alpha = .15f),
                                origin - Offset(span * .52f, span * .84f), Size(span, span * 1.35f), radius,
                                style = stroke)
                        }
                    }
                }
            }
            .then(if (!revealed && !editing) Modifier.clickable(onClickLabel = "Reveal answer", role = Role.Button) {
                buzz(Touch.SELECT)
                model.reveal(s)
            } else Modifier)) {
            val pictureHeight = (maxHeight * .34f).coerceIn(104.dp, 176.dp)
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 21.dp).padding(bottom = 18.dp)) {
                // Every prompt starts directly below the same fixed-height action row.
                if (!editing) {
                    Box(Modifier.align(Alignment.End).offset(x = 13.dp).padding(top = 9.dp).height(48.dp)) {
                        CardActions(card, edit = { model.reveal(s); editing = true }, pronounce = !back || revealed)
                    }
                } else Spacer(Modifier.height(16.dp))
                when {
                    editing -> Heading(card.word, shortSize = 42)
                    source != null && !back -> Sentence(source, color, focus, prompt = true, selectable = revealed)
                    translation?.canPrompt == true -> EnglishSentence(translation.text, translation.focus, color, prompt = true)
                    else -> Heading(if (back) card.meaning else card.word, shortSize = 42)
                }
                if (editing) EditMeaning(card) { editing = false }
                // Lay out the whole answer at its final size so the example never slides down.
                else Column(Modifier.graphicsLayer { alpha = if (revealed && model.motion) fraction.value else 1f }) {
                    if (revealed) {
                        Spacer(Modifier.height(10.dp))
                        if (source != null && back) Sentence(source, color, focus, large = true)
                        if (translation != null && (!back || !translation.canPrompt)) {
                            if (back) Spacer(Modifier.height(7.dp))
                            EnglishSentence(translation.text, translation.focus, color, prompt = false)
                        }
                        if (source == null || (!back && translation?.canPrompt != true)) {
                            if (translation != null) Spacer(Modifier.height(5.dp))
                            val size = when {
                                back -> 27
                                translation != null -> 18
                                else -> 23
                            }
                            Text(if (back) card.word else card.meaning, color = color, fontSize = size.sp,
                                lineHeight = (size + 6).sp, fontWeight = Heavy)
                        }
                        if (card.reading.isNotBlank()) Text(card.reading, color = Muted, fontSize = 16.sp)
                        if (source == null) Example(card, color)
                        ComparisonNotes(card)
                        if (card.image != null) {
                            Picture(card.image, Modifier.padding(top = 15.dp).heightIn(max = pictureHeight))
                        }
                    }
                    PictureStatus(card)
                    if (revealed) Notes(card)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(footerHeight), contentAlignment = Alignment.Center) {
            if (revealed && !editing) {
                if (s.mode == Mode.ALL) {
                    Action(if (s.index == s.rounds.lastIndex) "Finish" else "Next", fill = Raised) {
                        model.finish(s, false)
                    }
                } else Grades(s, card.schedule(back), preview)
            }
        }
    }
}

@Composable private fun Grades(s: Session, schedule: Schedule, preview: Grade?) {
    val model = LocalStudy.current
    val options = remember(schedule) { schedule.intervals(System.currentTimeMillis()) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Grade.entries.forEach { grade ->
            val name = when (grade) { Grade.AGAIN -> "Again"; Grade.GOOD -> "Good"; Grade.EASY -> "Easy" }
            val pending = grade == preview
            val previous = preview == null && s.correcting && grade == s.last?.grade
            val label = if (pending) Night else grade.tint
            val icon = when (grade) { Grade.AGAIN -> Mark.AGAIN; Grade.GOOD -> Mark.CHECK; Grade.EASY -> Mark.EASY }
            val interval = intervalLabel(options[grade.ordinal])
            val shape = RoundedCornerShape(20.dp)
            Column(Modifier.weight(1f).fillMaxHeight().clip(shape)
                .background(if (pending) grade.tint else grade.tint.copy(.12f))
                .then(if (previous) Modifier.border(2.dp, grade.tint, shape) else Modifier)
                .press(touch = if (grade == Grade.AGAIN) Touch.SELECT else Touch.DONE, enabled = !model.busy) {
                    model.finish(s, grade != Grade.AGAIN, grade)
                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(icon, label, 17)
                    Text(name, Modifier.padding(start = 4.dp), fontWeight = Heavy, fontSize = 16.sp, color = label)
                }
                Text(interval, color = if (pending) Night else Muted, fontSize = 14.sp)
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

@Composable fun Heading(text: String, form: String = "", color: Color = Rose, shortSize: Int = 39) {
    val size = when {
        text.length > 95 -> 22
        text.length > 38 -> 26
        text.length > 17 -> 31
        text.length > 12 -> 36
        else -> shortSize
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

@Composable fun Example(card: Card, tint: Color) {
    val example = card.exampleCard() ?: return
    Spacer(Modifier.height(13.dp))
    Sentence(example, tint, example.focusRange())
    if (example.translation.isNotBlank()) {
        Text(example.translation, Modifier.padding(top = 7.dp), fontSize = 16.sp, lineHeight = 23.sp, color = Muted)
    }
}

@Composable internal fun ComparisonNotes(card: Card) {
    val trap = remember(card) { card.usageNote() }
    val sound = remember(card) { card.soundNote() }
    if (trap == null && sound == null) return
    Column(Modifier.padding(top = 15.dp).fillMaxWidth()
        .background(Night.copy(alpha = .57f), RoundedCornerShape(16.dp))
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

@Composable fun Notes(card: Card) {
    if (card.hook.isNotBlank()) Text(card.hook, Modifier.padding(top = 14.dp), color = Ink, fontSize = 16.sp, lineHeight = 23.sp)
    if (card.title.isNotBlank()) Text(card.title, Modifier.padding(top = 14.dp), color = Muted, fontSize = 13.sp)
}

@Composable private fun Finished(s: Session) {
    val model = LocalStudy.current
    val more = model.available(s.mode)
    val tint = s.mode.color
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().reviewSwipes(s, scroll).verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally,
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
