package uk.ccez.words

import kotlinx.coroutines.launch

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope

import android.os.Bundle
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

val LocalSpeak = staticCompositionLocalOf<(String, String) -> Unit> { { _, _ -> } }

class MainActivity : ComponentActivity() {
    private val model: Study by viewModels()
    private lateinit var speech: HeadphoneSpeech

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shared(intent)
        speech = HeadphoneSpeech(applicationContext) { model.error = it }
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Rose, secondary = Mint, surface = Panel,
                background = Night, onSurface = Ink, onBackground = Ink, surfaceVariant = Raised, onSurfaceVariant = Muted)) {
                CompositionLocalProvider(LocalStudy provides model, LocalSpeak provides speech::say) {
                    // Keep playback outside AnimatedContent so a departing card
                    // cannot start speech or cancel the incoming card's audio.
                    val session = model.modeFor(model.page)?.let(model::session)
                    val cue = remember(session, model.autoplay) { session?.reviewCue(model.autoplay) }
                    DisposableEffect(cue) {
                        if (cue != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                            speech.autoplay(cue)
                        }
                        onDispose { speech.stop() }
                    }
                    Words(model)
                }
            }
        }
    }
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        shared(intent)
    }

    private fun shared(intent: android.content.Intent) {
        if (intent.action != android.content.Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT)?.toString() ?: return
        if (text.isBlank()) return
        if (text.codePointCount(0, text.length) > 8000) {
            model.error = "Snippet exceeds 8,000 characters"
            return
        }
        model.navigate(Page.LIBRARY)
        model.snippetsTab = true
        model.draft = text
    }

    private val updates = uk.ccez.words.client.WordChanges({ model.store.deckServer }) {
        lifecycleScope.launch {
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) model.sync()
        }
    }
    private var syncing: kotlinx.coroutines.Job? = null
    private var observer: android.database.ContentObserver? = null
    override fun onResume() {
        super.onResume()
        syncing = lifecycleScope.launch { while (true) { delay(30_000); model.sync() } }
        model.store.lookups.resume()
        updates.start()
        observer = model.store.observe {
            model.store.lookups.refresh()
            model.refresh()
        }
        model.refresh()
    }
    override fun onPause() {
        updates.stop()
        model.store.lookups.pause()
        syncing?.cancel()
        observer?.let { contentResolver.unregisterContentObserver(it) }
        observer = null
        super.onPause()
    }
    override fun onStop() { speech.stop(); super.onStop() }
    override fun onDestroy() { speech.close(); super.onDestroy() }
}

@Composable private fun Words(model: Study) {
    var prefs by remember { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val savedPages = key(model.lang) { rememberSaveableStateHolder() }
    val lookup = model.store.lookups
    val server by lookup.server.collectAsState()
    LaunchedEffect(model.lang, server, model.loading) {
        if (!model.loading) lookup.packs.prepare(model.lang, server)
    }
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
                if (model.page == Page.LIBRARY && model.snippetsTab)
                    Tool(Mark.PLUS, "Add a snippet") { model.draft = "" }
                else if (model.page == Page.LIBRARY) Tool(Mark.PLUS, "Add a word") { add = true }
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
    model.draft?.let { SnippetEditor(model, it) }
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
                @Composable fun Toggle(name: String, checked: Boolean, change: (Boolean) -> Unit) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), color = Ink, fontSize = 16.sp)
                        Switch(checked, onCheckedChange = {
                            change(it)
                            buzz(Touch.TICK)
                            model.settings()
                        })
                    }
                }
                Toggle("Read aloud with headphones", model.autoplay) { model.autoplay = it }
                Toggle("Haptics", model.haptics) { model.haptics = it }
                Toggle("Animations", model.motion) { model.motion = it }
                HorizontalDivider()
                LookupOptions(model)
            }
        })
}
