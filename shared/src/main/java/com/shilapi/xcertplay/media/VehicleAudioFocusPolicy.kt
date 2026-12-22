package com.shilapi.xcertplay.media

import android.media.AudioManager

internal object VehicleAudioFocusPolicy {
    fun gain(channel: AudioChannel, humax: Boolean): Int = when (channel) {
        AudioChannel.MEDIA -> AudioManager.AUDIOFOCUS_GAIN
        AudioChannel.PHONE -> if (humax) AudioManager.AUDIOFOCUS_GAIN else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        AudioChannel.RINGTONE -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        AudioChannel.ASSISTANT -> if (humax) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        AudioChannel.NAVIGATION -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
    }
    fun priority(channel: AudioChannel, humax: Boolean): Int = if (humax) when (channel) {
        AudioChannel.PHONE -> 4
        AudioChannel.ASSISTANT -> 3
        AudioChannel.RINGTONE -> 2
        AudioChannel.MEDIA -> 1
        AudioChannel.NAVIGATION -> 0
    } else when (channel) {
        AudioChannel.MEDIA -> 3
        AudioChannel.PHONE, AudioChannel.RINGTONE -> 2
        AudioChannel.ASSISTANT -> 1
        AudioChannel.NAVIGATION -> 0
    }
}
