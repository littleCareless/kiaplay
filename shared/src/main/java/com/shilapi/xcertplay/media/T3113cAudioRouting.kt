package com.shilapi.xcertplay.media

/**
 * Expected audio routing on the Humax T3113C (DL3N, firmware 230717): Android usage -> car audio
 * context -> bus -> volume group, from hm-protocol-docs commit fd3e654 (channel/volume-group docs).
 * Static firmware evidence only; not yet verified on a real car.
 *
 * The volume knob picks its group from the label carried by the audio-focus request
 * (setGainSource writes audio.current.source), so a track usage alone does not guarantee the
 * group. A request without a valid label falls to mode 0, where plain knob steps are blocked.
 * STREAM_MUSIC must not be treated as group 0, and CarPlay has no dedicated LAS/mode/group.
 * Navigation group 1 and assistant group 6 normalize a non-positive target to 1 in the system;
 * the app never writes group volumes itself.
 */
internal data class T3113cAudioRoute(
    val channel: AudioChannel,
    val usage: Int,
    val context: Int,
    val bus: Int,
    val volumeGroup: Int,
)

internal object T3113cAudioRouting {
    // Usage values are the Android AudioAttributes constants; spelled out so the table can be
    // pinned by plain unit tests without an Android runtime.
    val routes: List<T3113cAudioRoute> = listOf(
        // USAGE_MEDIA 1 -> context 1 -> bus0 -> group 0
        T3113cAudioRoute(AudioChannel.MEDIA, usage = 1, context = 1, bus = 0, volumeGroup = 0),
        // USAGE_ASSISTANCE_NAVIGATION_GUIDANCE 12 -> context 2 -> bus1 -> group 1
        T3113cAudioRoute(AudioChannel.NAVIGATION, usage = 12, context = 2, bus = 1, volumeGroup = 1),
        // USAGE_ASSISTANT 16 -> context 3 -> bus2 -> group 6
        T3113cAudioRoute(AudioChannel.ASSISTANT, usage = 16, context = 3, bus = 2, volumeGroup = 6),
        // USAGE_NOTIFICATION_RINGTONE 6 -> context 4 -> bus3 -> group 9
        T3113cAudioRoute(AudioChannel.RINGTONE, usage = 6, context = 4, bus = 3, volumeGroup = 9),
        // USAGE_VOICE_COMMUNICATION 2 -> context 5 -> bus4 -> group 2
        T3113cAudioRoute(AudioChannel.PHONE, usage = 2, context = 5, bus = 4, volumeGroup = 2),
    )

    fun routeFor(channel: AudioChannel): T3113cAudioRoute = routes.first { it.channel == channel }

    /**
     * Suffix for diagnostic report lines, so a real-car session can reconcile the knob group
     * against the expected route. Marked expected: firmware-derived, not measured on a car.
     * Contains no channel name, so the report redaction rule ("PHONE " lines are dropped) is safe.
     */
    fun expectedRouteSuffix(channel: AudioChannel): String {
        val route = routeFor(channel)
        return " expectedRoute=usage=${route.usage} context=${route.context} bus=${route.bus}" +
            " volumeGroup=${route.volumeGroup} (expected, unverified on car)"
    }
}

/**
 * Legacy stream attributes carry no usage label, so on the T3113C the focus request would lose
 * the tag the volume knob selects its group by. Humax therefore ignores legacy stream overrides
 * and keeps usage routing; other head units keep the override (0 = usage routing).
 */
internal fun effectiveLegacyStreamOverride(streamOverride: Int, humax: Boolean): Int =
    if (humax) 0 else streamOverride

/**
 * Navigation prompts need their own duckable focus request on the T3113C so the request carries
 * the navigation label (usage 12 -> group 1); elsewhere the option stays opt-in. An explicit
 * user choice always wins over the platform default.
 */
// Public: the common module's persistence layer applies this default.
fun navigationPromptAudioFocusDefault(stored: Boolean?, humax: Boolean): Boolean =
    stored ?: humax
