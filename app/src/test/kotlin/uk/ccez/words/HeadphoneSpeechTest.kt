package uk.ccez.words

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import org.junit.Assert.*
import org.junit.Test

class HeadphoneSpeechTest {
    private val source = Card("one", "fr", "déposer", "to drop off", "déposer un passager", "drop off a passenger")
    private val today = Session(Mode.DAILY, listOf(Round(source)))

    @Test fun forwardReadsTheDisplayedPhraseOnce() {
        val cue = ReviewCue(Mode.DAILY, "one", "fr", "déposer un passager")
        assertEquals(cue, today.reviewCue(true))
        assertEquals(cue, today.copy(revealed = true).reviewCue(true))
        assertEquals(cue, today.copy(rounds = listOf(Round(source.copy(image = 1L)))).reviewCue(true))
        assertNotEquals(cue, today.copy(rounds = listOf(Round(source.copy(id = "two")))).reviewCue(true))
        assertEquals(cue.copy(mode = Mode.ALL), today.copy(mode = Mode.ALL).reviewCue(true))
    }

    @Test fun reverseWaitsForRevealAndNeverReadsTheEnglish() {
        val reverse = today.copy(mode = Mode.REVERSE)
        assertNull(reverse.reviewCue(true))
        val answer = reverse.copy(revealed = true)
        assertEquals(ReviewCue(Mode.REVERSE, "one", "fr", "déposer un passager"), answer.reviewCue(true))
        assertNull(answer.reviewCue(false))
    }

    @Test fun speechMatchesTheDisplayedFormAndLanguage() {
        val card = Card("verb", "de", "bleiben", "stay", "Wir bleiben hier.", form = "bleiben")
        fun cue(c: Card) = today.copy(rounds = listOf(Round(c))).reviewCue(true)
        assertEquals(ReviewCue(Mode.DAILY, "verb", "de", "Wir bleiben hier."), cue(card))
        assertEquals("bleiben", cue(card.copy(line = "Anderes Beispiel."))?.text)
        assertEquals("bleiben", cue(card.copy(line = ""))?.text)
        assertEquals("Wir blieben hier.", cue(card.copy(line = "Wir blieben hier.", form = "blieben"))?.text)
    }

    @Test fun noAutoplayWhenOffOrOutsideNormalReview() {
        assertNull(today.reviewCue(false))
        assertNull(today.copy(index = 1).reviewCue(true))
        assertNull(today.copy(index = 1, correcting = true, revealed = true).reviewCue(true))
        assertNull(today.copy(mode = Mode.GRAMMAR, revealed = true).reviewCue(true))
    }

    @Test fun bluetoothEarbudsAndWiredAdaptersNeedNoName() {
        for (type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
            assertTrue(isSpeechOutput(type))
    }

    @Test fun neverUsePhoneSpeakersCallsOrUnknownRoutes() {
        for (type in listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_UNKNOWN))
            assertFalse(isSpeechOutput(type))
    }

    @Test fun skipAutomaticSpeechIfMusicIsAlreadyPlayingOrStartsWhilePreparing() {
        var music = false
        assertTrue(mayStartSpeech(automatic = true) { music })
        music = true
        assertFalse(mayStartSpeech(automatic = true) { music })
        assertFalse(mayStartSpeech(automatic = true) { error("Audio status unavailable") })
        assertTrue(mayStartSpeech(automatic = false) { music })
        music = false
        assertTrue(mayStartSpeech(automatic = true) { music })
    }

    @Test fun musicResumingStopsSpeechButOurOwnVoiceAndTapSoundsDoNot() {
        assertTrue(competingMusic(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC))
        assertTrue(competingMusic(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_UNKNOWN))
        assertFalse(competingMusic(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SPEECH))
        assertFalse(competingMusic(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, AudioAttributes.CONTENT_TYPE_SONIFICATION))
    }

    @Test fun neverPlayAfterADisconnectSwitchOrSecondOutput() {
        assertTrue(sameOutput(8, listOf(8)))
        assertFalse(sameOutput(8, emptyList()))
        assertFalse(sameOutput(8, listOf(9)))
        assertFalse(sameOutput(8, listOf(8, 9)))
    }
}
