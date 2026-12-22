package com.shilapi.xcertplay.media
import android.media.AudioManager
import org.junit.Assert.*
import org.junit.Test
class VehicleAudioFocusPolicyTest {
    @Test fun callsAndSiriOutrankConcurrentMusicOnHumax() {
        assertEquals(AudioChannel.PHONE,listOf(AudioChannel.MEDIA,AudioChannel.PHONE).maxBy {VehicleAudioFocusPolicy.priority(it,true)})
        assertEquals(AudioChannel.ASSISTANT,listOf(AudioChannel.MEDIA,AudioChannel.ASSISTANT).maxBy {VehicleAudioFocusPolicy.priority(it,true)})
        assertEquals(AudioManager.AUDIOFOCUS_GAIN,VehicleAudioFocusPolicy.gain(AudioChannel.PHONE,true))
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,VehicleAudioFocusPolicy.gain(AudioChannel.ASSISTANT,true))
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,VehicleAudioFocusPolicy.gain(AudioChannel.NAVIGATION,true))
    }
    @Test fun otherHeadUnitsRetainTheirExistingFocusPolicy() {
        assertEquals(AudioChannel.MEDIA,listOf(AudioChannel.MEDIA,AudioChannel.PHONE).maxBy {VehicleAudioFocusPolicy.priority(it,false)})
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,VehicleAudioFocusPolicy.gain(AudioChannel.PHONE,false))
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,VehicleAudioFocusPolicy.gain(AudioChannel.ASSISTANT,false))
    }
}
