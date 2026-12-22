package com.shilapi.xcertplay.airplay

/** Reference asset 44C9FA31EC:985. The phone loads previews and artwork from its theme package.
 * SHA-256 of extracted CarPlayPhone.assets/package.json: 3c5511a31b492b81ba4b09705873d7e7870ab7982bba80c307bf9d48b4b32828
 * SHA-256 of extracted CarPlayPhone.assets/theme.json: e28907d1c212a8c2b3ef430b4aa51a40067c4894a37151d265cf15398794e47d
 */
internal object KiaThemeLayouts {
    const val CLUSTER = "Cluster_Display"
    const val CENTER = "Center_Display"

    data class Layout(val id: String, val name: String, val defaultPalette: String, val palettes: Set<String>,
        val mapZone: String, val mapComponent: String)

    private val standardPalettes = setOf("blue", "green", "midnight", "orange", "red", "rose", "starlight", "yellow")
    // Only primary cluster layouts have selector previews. The center has an overlay and a wallpaper.
    val cluster = listOf(
        Layout("6C45CC47-EC01-527A-B40D-1316AA9C936F", "Cobranded", "custom", setOf("custom"),
            "D6E7BC4C-744C-5944-BA96-8F578A31ED6D", "8D56ED3C-CA1D-5110-B846-EC79FF4A2A93"),
        Layout("8BC9ABB1-CB20-595E-92BF-D8F099BF3515", "DigiRing", "green", standardPalettes,
            "BC653D68-76F1-5FC2-B2D5-2F1B78E72C90", "5B5182A0-F0F6-5A8E-B108-D625D0FDC01B"),
        Layout("0D38B526-1271-575D-8A92-393A86B718F9", "Modular", "blue", standardPalettes + "multicolor",
            "F0786093-7DEF-5F93-A171-2839E58C7EB4", "2B28C705-6563-5F11-8867-2AAEC2FC0555"),
        Layout("1B0484EC-1933-524D-80F8-2FC1FC7B4B2D", "DigiBandTicks", "orange", standardPalettes,
            "9A37CE0F-197C-5087-8734-466801532847", "8ADC3266-A892-5C79-AB5E-6FC2B95794B4"),
        Layout("1B54747B-5609-52E0-A1DD-9CC8EF0B11BE", "DigiBand", "starlight", standardPalettes,
            "0B64D0E5-D130-5269-A668-DBF46FEBB017", "E5F49B90-ADDE-5E2B-8995-66A7C2D0E92F"),
        Layout("DB7C6944-5DFF-58DF-94E9-91006781FA93", "MapsMedia", "vibrant", setOf("vibrant"),
            "1839387C-CF95-5D87-B686-7E8501ECE674", "2C9F5C1F-EA6C-51CA-9AAE-68DA4021DB00"),
    ).associateBy { it.id }
}

/** Native video and HID coordinates from the Center_Display entry in this paired asset. */
val KiaVehicleState.fixedCenterSize: Pair<Int, Int>?
    get() = if (pairingTheme == KiaVehicleState.referenceTheme) 1920 to 720 else null
