package uk.ccez.words

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRouting
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale

// Rely on the active media route. A2DP and USB audio include unnamed
// earbuds and headphone adapters, and can also carry external speakers.
internal fun isSpeechOutput(type: Int): Boolean = when (type) {
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET -> true
    else -> false
}

// Check before starting the player. Once started, even our own muted media
// track can make isMusicActive true.
internal inline fun mayStartSpeech(automatic: Boolean, musicActive: () -> Boolean): Boolean =
    !automatic || !runCatching(musicActive).getOrDefault(true)

internal fun competingMusic(usage: Int, content: Int): Boolean =
    content == AudioAttributes.CONTENT_TYPE_MUSIC ||
        (usage == AudioAttributes.USAGE_MEDIA && content != AudioAttributes.CONTENT_TYPE_SPEECH)

internal fun sameOutput(expected: Int, routed: List<Int>) = routed.singleOrNull() == expected

/** One request at a time, bound to the original audio output. */
internal class HeadphoneSpeech(
    private val context: Context,
    private val error: (String) -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val main = Handler(Looper.getMainLooper())
    private var voice: TextToSpeech? = null
    private var ready = false
    private var player: MediaPlayer? = null
    private var playbackObserver: AudioManager.AudioPlaybackCallback? = null
    private var file: File? = null
    private data class Request(val text: String, val lang: String, val output: Int, val automatic: Boolean)
    private var pending: Request? = null

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stop()
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == pending?.output }) stop()
        }
    }

    private fun output(): AudioDeviceInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= 33) audio.getAudioDevicesForAttributes(attributes).singleOrNull()
        else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).singleOrNull { isSpeechOutput(it.type) }
    }.getOrNull()

    fun say(text: String, lang: String) = request(text, lang, automatic = false)
    fun autoplay(cue: ReviewCue) = request(cue.text, cue.lang, automatic = true)

    private fun request(text: String, lang: String, automatic: Boolean) {
        stop()
        val device = output()
        if (device == null || !isSpeechOutput(device.type)) {
            if (!automatic) error("Connect headphones")
            return
        }
        if (!mayStartSpeech(automatic) { audio.isMusicActive }) return
        pending = Request(text, lang, device.id, automatic)
        audio.registerAudioDeviceCallback(devices, main)
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(unplugged, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(unplugged, filter)
        if (ready) synthesize()
        else if (voice == null) voice = TextToSpeech(context) { status ->
            main.post {
                if (voice == null) return@post
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    voice?.setOnUtteranceProgressListener(listener)
                    synthesize()
                } else {
                    voice?.shutdown()
                    voice = null
                    if (pending != null) fail()
                }
            }
        }
    }

    // Direct TTS playback cannot check its actual output. Render privately and
    // start muted until the player confirms the original headphones are in use.
    private fun synthesize() {
        val request = pending ?: return
        val engine = voice ?: return
        val locale = Locale.forLanguageTag(request.lang)
        val local = engine.voices.orEmpty().filter { it.locale.language == locale.language && !it.isNetworkConnectionRequired }
            .maxByOrNull { it.quality }
        if (local == null || engine.setVoice(local) == TextToSpeech.ERROR)
            return fail("No offline voice for ${language(request.lang)}")
        val wav = runCatching { File.createTempFile("speech-", ".wav", context.cacheDir) }.getOrNull() ?: return fail()
        file = wav
        if (engine.synthesizeToFile(request.text, Bundle(), wav, wav.name) == TextToSpeech.ERROR) fail()
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onDone(id: String?) { main.post { file?.takeIf { it.name == id }?.let { play(it) } } }
        @Deprecated("TTS callback")
        override fun onError(id: String?) { main.post { if (file != null && file?.name == id) fail() } }
    }

    private fun play(wav: File) {
        val device = output()
        val request = pending ?: return
        if (device == null || device.id != request.output || !isSpeechOutput(device.type)) return stop()
        runCatching {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(attributes)
            mp.setVolume(0f, 0f)
            mp.setDataSource(wav.path)
            wav.delete()
            file = null
            mp.setOnErrorListener { _, _, _ -> if (player === mp) fail(); true }
            mp.setOnCompletionListener { if (player === mp) stop() }
            mp.setOnPreparedListener {
                if (player !== mp) return@setOnPreparedListener
                if (output()?.id != device.id) return@setOnPreparedListener stop()
                runCatching {
                    if (request.automatic) watchMusic(mp)
                    if (!mayStartSpeech(request.automatic) { audio.isMusicActive }) return@setOnPreparedListener stop()
                    mp.start()
                    mp.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { verify(mp) }, main)
                    verify(mp, starting = true)
                }.onFailure { fail() }
            }
            mp.prepareAsync()
        }.onFailure { fail() }
    }

    // Yield if music resumes mid-word. Never request focus, pause another
    // app, or queue the skipped word for when the music stops.
    private fun watchMusic(mp: MediaPlayer) {
        val observer = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                if (player !== mp) return
                if (configs.any { competingMusic(it.audioAttributes.usage, it.audioAttributes.contentType) }) stop()
            }
        }
        audio.registerAudioPlaybackCallback(observer, main)
        playbackObserver = observer
    }

    private fun verify(mp: MediaPlayer, starting: Boolean = false) {
        if (mp !== player) return
        val expected = pending?.output ?: return stop()
        val routes = runCatching {
            if (Build.VERSION.SDK_INT >= 36) mp.routedDevices else listOfNotNull(mp.routedDevice)
        }.getOrElse { return stop() }
        // Some devices report the first route just after start(). Only wait
        // while still muted. A lost or changed route always ends playback.
        if (starting && routes.isEmpty()) {
            main.postDelayed({ verify(mp) }, 80)
            return
        }
        if (!sameOutput(expected, routes.map { it.id }) || !isSpeechOutput(routes.single().type)) return stop()
        mp.setVolume(1f, 1f)
    }

    private fun fail(message: String = "Speech unavailable") {
        val manual = pending?.automatic == false
        stop()
        if (manual) error(message)
    }

    fun stop() {
        if (pending == null) return
        pending = null
        audio.unregisterAudioDeviceCallback(devices)
        context.unregisterReceiver(unplugged)
        playbackObserver?.let { audio.unregisterAudioPlaybackCallback(it) }
        playbackObserver = null
        player?.release()
        player = null
        voice?.stop()
        file?.delete()
        file = null
    }

    fun close() {
        stop()
        voice?.shutdown()
        voice = null
    }
}
