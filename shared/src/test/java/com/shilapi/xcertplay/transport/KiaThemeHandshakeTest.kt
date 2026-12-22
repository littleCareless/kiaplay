package com.shilapi.xcertplay.transport

import com.shilapi.xcertplay.airplay.KiaVehicleState
import com.shilapi.xcertplay.iap2.body.Iap2BodyReader
import com.shilapi.xcertplay.iap2.wire.Iap2Frame
import org.junit.Assert.*
import org.junit.Test

class KiaThemeHandshakeTest {
    @Test fun transportIdentityAndStartSessionDeclareTheSameManifestOnBothLinks() {
        val wireless = Iap2WirelessIdentification("02:03:04:05:06:07", "KiaPlay")
        val identity = Iap2IdentificationConfig("KiaPlay", "bench", "Kia", "1", "1", "1", 3)
        for (theme in listOf(null, KiaVehicleState.referenceTheme)) {
            val wired = identity.copy(pairingTheme = theme)
            val profiles = listOf(wired to 16) + Iap2WirelessLinkRole.entries.map { wired.forWirelessLink(it, wireless) to 24 }
            for ((profile, component) in profiles) {
                val frame = Iap2IdentificationClient.identificationInformation(profile)
                val body = Iap2BodyReader.of(frame)
                assertEquals(theme?.asset?.assetId, body.optionalGroup(component)!!.optionalString(6))
                assertNull(body.optionalGroup(17)?.optionalString(6))
            }
            val wiredEndpoint = Iap2WiredCarPlayEndpoint(listOf("fe80::2"), 7000, "abcd", "1", pairingTheme = theme)
            val wirelessEndpoint = Iap2WirelessCarPlayEndpoint("KiaPlay", "12345678", 36,
                Iap2WirelessSecurity.WPA_WPA2, listOf("fe80::2"), 7000, "id", "abcd", "1", pairingTheme = theme)
            val frames: List<Iap2Frame> = listOf(Iap2WiredControlClient.carPlayStartSession(wiredEndpoint),
                Iap2WirelessControlClient.carPlayStartSession(wirelessEndpoint))
            for (frame in frames) {
                val body = Iap2BodyReader.of(frame)
                assertEquals(theme?.sdkVersion, body.optionalString(6))
                assertEquals(theme?.asset?.assetId, body.optionalGroup(7)?.string(0))
                assertEquals(theme?.asset?.assetVersion, body.optionalGroup(7)?.u32(1))
                if (theme == null) assertNull(body.optionalGroup(7))
            }
        }
    }
}
