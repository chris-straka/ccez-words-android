package uk.ccez.words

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

    @Test fun personalAudioOnly() {
        for (type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET)) assertTrue(isHeadset(type))
        for (type in listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_UNKNOWN)) assertFalse(isHeadset(type))
    }

    @Test fun numberedBluetoothNamesStillIdentifyTheSameModel() {
        val bluetooth = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        assertTrue(isHeadset(bluetooth, "soundcore P20i 1"))
        assertFalse(isHeadset(bluetooth, "soundcore P20i2"))
    }

    @Test fun jabraEarbudsAndSpeakerphonesAreDifferentOutputs() {
        val bluetooth = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        assertTrue(isHeadset(bluetooth, "Jabra Elite 85t"))
        assertFalse(isHeadset(bluetooth, "Jabra Speak 510"))
        assertFalse(isHeadset(bluetooth, "Jabra Elite 85t speaker"))
    }

    @Test fun wiredAdapterUsesTheOutputTypeWhenAvailable() {
        assertTrue(isHeadset(AudioDeviceInfo.TYPE_USB_HEADSET, "USB Audio"))
        assertTrue(isHeadset(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, ""))
        assertTrue(isHeadset(AudioDeviceInfo.TYPE_WIRED_HEADSET, ""))
        assertFalse(isHeadset(AudioDeviceInfo.TYPE_USB_DEVICE, "USB Audio"))
        assertFalse(isHeadset(AudioDeviceInfo.TYPE_USB_DEVICE, "USB Speakers"))
    }

    @Test fun usbHeadphoneAdapterCanAlsoIdentifyItselfByName() {
        assertTrue(isHeadset(AudioDeviceInfo.TYPE_USB_DEVICE, "USB-C to 3.5 mm Headphone Jack Adapter"))
        assertFalse(isHeadset(AudioDeviceInfo.TYPE_USB_DEVICE, "Speaker with headphone jack"))
    }

    @Test fun classicBluetoothUsesOnlyTheAudioOutputName() {
        val bluetooth = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        for (name in listOf("soundcore P20i", "SOUNDCORE-P20I", "Galaxy Buds2 Pro", "AirPods Pro",
            "Bluetooth Headphones", "Wireless Earbuds", "WH-1000XM5"))
            assertTrue(name, isHeadset(bluetooth, name))
        for (name in listOf("", "Bluetooth", "Car audio", "soundcore Motion+", "Headphones Speaker",
            "soundcore P20i-X car", "Living room TV"))
            assertFalse(name, isHeadset(bluetooth, name))
        assertFalse(isHeadset(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Wireless Headphones"))
        assertFalse(isHeadset(AudioDeviceInfo.TYPE_BLE_SPEAKER, "soundcore P20i"))
    }

    @Test fun neverPlayAfterADisconnectSwitchOrSecondOutput() {
        assertTrue(sameOutput(8, listOf(8)))
        assertFalse(sameOutput(8, emptyList()))
        assertFalse(sameOutput(8, listOf(9)))
        assertFalse(sameOutput(8, listOf(8, 9)))
    }
}
