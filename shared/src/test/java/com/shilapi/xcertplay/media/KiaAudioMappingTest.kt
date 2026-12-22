package com.shilapi.xcertplay.media
import org.junit.Assert.*
import org.junit.Test
class KiaAudioMappingTest {
    @Test fun fiveCarPlayStreamsKeepIndependentUsagesIncludingRingtone() {
        val expected=mapOf("media" to AudioChannel.MEDIA,"default" to AudioChannel.NAVIGATION,
            "speechrecognition" to AudioChannel.ASSISTANT,"telephony" to AudioChannel.PHONE,"ringtone" to AudioChannel.RINGTONE)
        for((type,channel) in expected) assertEquals(channel,AudioChannelMapper.map(type,102,AudioChannelMappingMode.AUTOMOTIVE_BUS).channel)
        assertEquals(AudioContentType.SPEECH,AudioChannelMapper.map("ringtone",102,AudioChannelMappingMode.AUTOMOTIVE_BUS).contentType)
        assertEquals(AudioChannel.RINGTONE,AudioChannelMapper.playCallOnSpeaker(
            AudioChannelMapper.map("ringtone",102,AudioChannelMappingMode.AUTOMOTIVE_BUS)).channel)
    }
}
