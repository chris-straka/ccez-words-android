package uk.ccez.words

import android.bluetooth.BluetoothClass.Device
import android.media.AudioDeviceInfo
import org.junit.Assert.*
import org.junit.Test

class HeadphoneSpeechTest {
    @Test fun personalAudioOnly() {
        for (type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET)) assertTrue(isHeadset(type))
        for (type in listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_UNKNOWN)) assertFalse(isHeadset(type))
    }

    @Test fun classicBluetoothRequiresARecognizedHeadset() {
        val bluetooth = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        assertTrue(isHeadset(bluetooth, Device.AUDIO_VIDEO_HEADPHONES))
        assertTrue(isHeadset(bluetooth, Device.AUDIO_VIDEO_WEARABLE_HEADSET))
        assertFalse(isHeadset(bluetooth, Device.AUDIO_VIDEO_CAR_AUDIO))
        assertFalse(isHeadset(bluetooth, Device.AUDIO_VIDEO_LOUDSPEAKER))
        assertFalse(isHeadset(bluetooth))
    }

    @Test fun neverPlayAfterADisconnectSwitchOrSecondOutput() {
        assertTrue(sameOutput(8, listOf(8)))
        assertFalse(sameOutput(8, emptyList()))
        assertFalse(sameOutput(8, listOf(9)))
        assertFalse(sameOutput(8, listOf(8, 9)))
    }
}
