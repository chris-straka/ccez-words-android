package uk.ccez.words

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

val LocalSpeak = staticCompositionLocalOf<(String, String) -> Unit> { { _, _ -> } }

class MainActivity : ComponentActivity() {
    private val model: Study by viewModels()
    private var voice: TextToSpeech? = null
    private var pending: Pair<String, String>? = null

    private fun speak(text: String, language: String) {
        val engine = voice
        if (engine == null) {
            val starting = pending != null
            pending = text to language
            if (!starting) voice = TextToSpeech(applicationContext) { status ->
                runOnUiThread {
                    val request = pending
                    pending = null
                    if (request != null && !isDestroyed && status == TextToSpeech.SUCCESS) speak(request.first, request.second)
                    else if (request != null) model.error = "Speech unavailable"
                }
            }
            return
        }
        if (pending != null) { pending = text to language; return }
        val locale = Locale.forLanguageTag(language)
        val local = engine.voices.orEmpty().filter { it.locale.language == locale.language && !it.isNetworkConnectionRequired }
            .maxByOrNull { it.quality }
        if (local == null || engine.setVoice(local) == TextToSpeech.ERROR ||
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "practice") == TextToSpeech.ERROR)
            model.error = "No offline voice for ${language(language)}"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Rose, secondary = Mint, surface = Panel,
                background = Night, onSurface = Ink, onBackground = Ink, surfaceVariant = Raised, onSurfaceVariant = Muted)) {
                CompositionLocalProvider(LocalStudy provides model, LocalSpeak provides ::speak) {
                    Words(model)
                }
            }
        }
    }
    private var observer: android.database.ContentObserver? = null
    override fun onResume() {
        super.onResume()
        observer = model.store.observe { model.refresh() }
        model.refresh()
    }
    override fun onPause() {
        observer?.let { contentResolver.unregisterContentObserver(it) }
        observer = null
        super.onPause()
    }
    override fun onStop() { pending = null; voice?.stop(); super.onStop() }
    override fun onDestroy() { voice?.shutdown(); voice = null; super.onDestroy() }
}

@Composable private fun Words(model: Study) {
    var prefs by remember { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val exercise = model.session
    val snack = remember { SnackbarHostState() }
    val message = model.error
    LaunchedEffect(message) {
        if (message != null) {
            snack.showSnackbar(message)
            model.error = null
        }
    }
    LaunchedEffect(Unit) { while (true) { delay(30_000); model.tick() } }
    BackHandler(exercise != null || model.page != Page.TODAY) {
        if (exercise != null) model.exit() else model.page = Page.TODAY
    }
    Scaffold(containerColor = Night, contentColor = Ink, snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp).padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (exercise != null) Tool(Mark.BACK, "Exit practice") { model.exit() }
                Text(if (exercise != null) exercise.mode.label else when (model.page) {
                    Page.TODAY -> "Words"; Page.PRACTICE -> "Practice"; Page.LIBRARY -> "Library"
                }, fontSize = if (exercise != null) 22.sp else 30.sp, letterSpacing = (-.9).sp,
                    fontWeight = Heavy, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    Row(Modifier.heightIn(min = 48.dp).clip(CircleShape)
                        .press("Choose language", enabled = exercise == null) { choosing = true }
                        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(language(model.lang), color = if (exercise == null) Ink else Muted,
                            fontWeight = Heavy, fontSize = 15.sp, maxLines = 1)
                        if (exercise == null) { Spacer(Modifier.width(6.dp)); Glyph(Mark.DOWN, Rose, 17) }
                    }
                    DropdownMenu(choosing, onDismissRequest = { choosing = false }, modifier = Modifier.heightIn(max = 400.dp),
                        shape = RoundedCornerShape(20.dp), containerColor = Panel) {
                        val buzz = feedback()
                        model.options.forEach { code ->
                            val count = model.cards.count { it.lang == code }
                            DropdownMenuItem(text = { Text(language(code), color = if (code == model.lang) Rose else Ink) },
                                trailingIcon = { if (count > 0) Text("$count", color = Muted) },
                                onClick = { buzz(Touch.SELECT); choosing = false; model.language(code) })
                        }
                    }
                }
                if (exercise == null) {
                    if (model.page == Page.LIBRARY) Tool(Mark.PLUS, "Add a word", Rose) { add = true }
                    else Tool(Mark.GEAR, "Settings") { prefs = true }
                }
            }
        },
        bottomBar = {
            if (exercise == null) BottomBar(model)
        }
    ) { padding ->
        val speed = if (model.motion) 200 else 0
        Box(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 18.dp)) {
            if (model.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else if (exercise != null) SessionView(exercise)
            else AnimatedContent(model.page, transitionSpec = {
                (fadeIn(tween(speed)) + slideInHorizontally(tween(speed)) {
                    (if (targetState.ordinal > initialState.ordinal) it else -it) / 8
                }) togetherWith fadeOut(tween(speed / 2))
            }, label = "destination") { page ->
                key(model.lang) {
                    when (page) {
                        Page.TODAY -> model.daily?.let { SessionView(it) } ?: EmptyToday { add = true }
                        Page.PRACTICE -> Practice(model)
                        Page.LIBRARY -> Library(model) { add = true }
                    }
                }
            }
        }
    }
    if (prefs) Options(model) { prefs = false }
    if (add) Editor(null) { add = false }
}

@Composable private fun BottomBar(model: Study) {
    Row(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 76.dp).padding(vertical = 5.dp)) {
        Page.entries.forEachIndexed { i, page ->
            val active = page == model.page
            val color by animateColorAsState(if (active) Rose else Muted, tween(if (model.motion) 200 else 0), label = "tab")
            val width by androidx.compose.animation.core.animateDpAsState(if (active) 60.dp else 28.dp,
                tween(if (model.motion) 200 else 0), label = "selection")
            Column(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).semantics { selected = active }
                .press(touch = Touch.TICK, enabled = !model.busy) { model.page = page; model.tick() }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.width(width).height(32.dp).background(if (active) Rose.copy(.13f) else Color.Transparent, CircleShape),
                    Alignment.Center) { Glyph(listOf(Mark.CARDS, Mark.GRID, Mark.BOOK)[i], color, 21) }
                Text(listOf("Today", "Practice", "Library")[i], fontSize = 12.sp, color = color, fontWeight = Heavy)
            }
        }
    }
}

@Composable private fun Options(model: Study, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, containerColor = Panel,
        title = { Text("Settings") }, confirmButton = { TextButton(onClick = close) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Cards per round", color = Ink, fontWeight = Heavy)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 20).forEach { size ->
                        Action("$size", Modifier.weight(1f), if (model.limit == size) Rose else Raised) {
                            model.limit = size
                            model.settings()
                        }
                    }
                }
                val buzz = feedback()
                for (name in listOf("Haptics", "Animations")) {
                    val haptic = name == "Haptics"
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), color = Ink, fontSize = 16.sp)
                        Switch(if (haptic) model.haptics else model.motion, onCheckedChange = {
                            if (haptic) model.haptics = it else model.motion = it
                            buzz(Touch.TICK)
                            model.settings()
                        })
                    }
                }
            }
        })
}
