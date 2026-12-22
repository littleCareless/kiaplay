package com.shilapi.xcertplay.hud

/** Humax ThemeSelectionActivity and CarUSMService, DL3C (including DL3N). */
internal object KiaClusterTheme {
    const val RX = 0x2e400010
    const val TX = 0x2e400011
    const val AREA = 1
    val values = 1..3

    fun decode(raw: Float?): Int? =
        raw?.toInt()?.takeIf { it in values && it.toFloat() == raw }
}
