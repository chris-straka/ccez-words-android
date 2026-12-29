package uk.ccez.words

import kotlinx.coroutines.launch

import androidx.lifecycle.lifecycleScope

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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
    private var syncing: kotlinx.coroutines.Job? = null
    private var observer: android.database.ContentObserver? = null
    override fun onResume() {
        super.onResume()
        syncing = lifecycleScope.launch { while (true) { delay(30_000); model.sync() } }
        observer = model.store.observe { model.refresh() }
        model.refresh()
    }
    override fun onPause() {
        syncing?.cancel()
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
    val savedPages = key(model.lang) { rememberSaveableStateHolder() }
    val snack = remember { SnackbarHostState() }
    val message = model.error
    LaunchedEffect(message) {
        if (message != null) {
            snack.showSnackbar(message)
            model.error = null
        }
    }
    LaunchedEffect(Unit) { while (true) { delay(30_000); model.tick() } }
    BackHandler(model.page != Page.TODAY || model.reviewAll) {
        model.navigate(Page.TODAY, all = false)
    }
    Scaffold(containerColor = Night, contentColor = Ink, snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp).padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (model.page == Page.TODAY) ReviewPicker(model)
                    else Text(model.page.label, fontSize = 30.sp, letterSpacing = (-.9).sp,
                        fontWeight = Heavy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    Row(Modifier.heightIn(min = 48.dp).clip(CircleShape)
                        .press("Choose language", enabled = !model.busy) { choosing = true }
                        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(language(model.lang), color = Ink,
                            fontWeight = Heavy, fontSize = 15.sp, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                        Glyph(Mark.DOWN, Rose, 17)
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
                if (model.page == Page.LIBRARY) Tool(Mark.PLUS, "Add a word") { add = true }
                else Tool(Mark.GEAR, "Settings") { prefs = true }
            }
        },
        bottomBar = { BottomBar(model) }
    ) { padding ->
        val speed = if (model.motion) 200 else 0
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().padding(horizontal = 18.dp)) {
            if (model.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else AnimatedContent(model.page, transitionSpec = {
                (fadeIn(tween(speed)) + slideInHorizontally(tween(speed)) {
                    (if (targetState.ordinal > initialState.ordinal) it else -it) / 8
                }) togetherWith fadeOut(tween(speed / 2))
            }, label = "destination") { page ->
                savedPages.SaveableStateProvider(page.name) {
                    val mode = model.modeFor(page)
                    if (mode == null) Library(model) { add = true }
                    else ReviewPage(model, mode) { add = true }
                }
            }
        }
    }
    if (prefs) Options(model) { prefs = false }
    if (add) Editor(null) { add = false }
}

@Composable private fun BottomBar(model: Study) {
    Column(Modifier.navigationBarsPadding()) {
        HorizontalDivider(color = Muted.copy(.10f))
        Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(vertical = 5.dp)) {
            Page.entries.forEach { page ->
                val active = page == model.page
                val color by animateColorAsState(if (active) Rose else Muted, tween(if (model.motion) 180 else 0), label = "tab")
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).semantics { selected = active }
                    .press(touch = Touch.TICK, enabled = !model.busy) { model.navigate(page) }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Glyph(page.icon, color, 24)
                    Text(page.label, fontSize = 12.sp, color = color, fontWeight = Heavy)
                }
            }
        }
    }
}

@Composable private fun Options(model: Study, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, containerColor = Panel,
        title = { Text("Settings") }, confirmButton = { TextButton(onClick = close) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Grammar questions per round", color = Ink, fontWeight = Heavy)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10).forEach { size ->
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
