package com.shilapi.xcertplay.hud

import com.shilapi.xcertplay.iap2.wire.Iap2Frame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [29])
class NavigationOutputsTest {
    @Test fun phoneWithoutVhalStillReceivesKiaGuidanceThroughTheDispatcher() {
        assertFalse(KiaClusterBridge.available())
        ShadowLog.clear()
        val phoneRoute = com.shilapi.xcertplay.telecom.PhoneAudioRoute::class.java
            .getDeclaredField("controller").apply { isAccessible = true }
        val previousPhoneRoute = phoneRoute.get(null)
        NavigationOutputs.start(RuntimeEnvironment.getApplication())
        try {
            // Real big-endian iAP2 TLVs: maneuver 7 is a left turn, route selects 7 at 150 m.
            NavigationOutputs.onFrame(Iap2Frame(0x5202, byteArrayOf(0, 6, 0, 1, 0, 7, 0, 5, 0, 3, 1)))
            NavigationOutputs.onFrame(Iap2Frame(0x5201, byteArrayOf(0, 5, 0, 1, 1,
                0, 8, 0, 10, 0, 0, 0, 150.toByte(), 0, 6, 0, 13, 0, 7)))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            fun guidance() = ShadowLog.getLogsForTag("KiaPlay-Cluster").map { it.msg }
                .firstOrNull { it.contains("[DRY] iap2=1 -> mcan=") && it.contains("dist=150m") }
            while (guidance() == null && System.nanoTime() < deadline) Thread.sleep(10)
            assertNotNull("Kia dry-run output must remain active without a physical cluster display", guidance())
        } finally {
            NavigationOutputs.endNow()
            phoneRoute.set(null, previousPhoneRoute)
        }
    }
}
