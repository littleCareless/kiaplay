package com.shilapi.xcertplay.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the T3113C usage/context/bus/volume-group table from hm-protocol-docs fd3e654. */
class T3113cAudioRoutingTest {
    @Test fun routeTableMatchesFirmwareDocument() {
        assertEquals(
            listOf(
                T3113cAudioRoute(AudioChannel.MEDIA, usage = 1, context = 1, bus = 0, volumeGroup = 0),
                T3113cAudioRoute(AudioChannel.NAVIGATION, usage = 12, context = 2, bus = 1, volumeGroup = 1),
                T3113cAudioRoute(AudioChannel.ASSISTANT, usage = 16, context = 3, bus = 2, volumeGroup = 6),
                T3113cAudioRoute(AudioChannel.RINGTONE, usage = 6, context = 4, bus = 3, volumeGroup = 9),
                T3113cAudioRoute(AudioChannel.PHONE, usage = 2, context = 5, bus = 4, volumeGroup = 2),
            ),
            T3113cAudioRouting.routes,
        )
        for (channel in AudioChannel.entries) {
            assertEquals(channel, T3113cAudioRouting.routeFor(channel).channel)
        }
    }

    @Test fun expectedRouteSuffixIsMarkedExpectedAndRedactionSafe() {
        assertEquals(
            " expectedRoute=usage=12 context=2 bus=1 volumeGroup=1 (expected, unverified on car)",
            T3113cAudioRouting.expectedRouteSuffix(AudioChannel.NAVIGATION),
        )
        for (channel in AudioChannel.entries) {
            val suffix = T3113cAudioRouting.expectedRouteSuffix(channel)
            assertTrue(suffix, "expected" in suffix)
            assertFalse(suffix, "PHONE " in suffix)
        }
    }

    @Test fun humaxIgnoresLegacyStreamOverrides() {
        for (override in listOf(0, 1, 3, 6, 10, 14, 20)) {
            assertEquals(0, effectiveLegacyStreamOverride(override, humax = true))
            assertEquals(override, effectiveLegacyStreamOverride(override, humax = false))
        }
    }

    @Test fun navigationPromptFocusDefaultsOnOnlyForHumaxAndRespectsExplicitChoice() {
        assertTrue(navigationPromptAudioFocusDefault(stored = null, humax = true))
        assertFalse(navigationPromptAudioFocusDefault(stored = null, humax = false))
        assertFalse(navigationPromptAudioFocusDefault(stored = false, humax = true))
        assertTrue(navigationPromptAudioFocusDefault(stored = true, humax = false))
    }
}
