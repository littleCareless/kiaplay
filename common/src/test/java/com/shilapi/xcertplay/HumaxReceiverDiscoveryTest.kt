package com.shilapi.xcertplay

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class HumaxReceiverDiscoveryTest {
    private val types = listOf(HumaxVoiceKeyReceiver::class.java, HumaxMediaKeyReceiver::class.java,
        HumaxCallKeyReceiver::class.java)

    @Test fun firmwareStyleQueryFindsAllReceiversBeforeAnyCarPlaySession() {
        val app = RuntimeEnvironment.getApplication()
        val found = app.packageManager.queryBroadcastReceivers(Intent("android.intent.action.GLOBAL_BUTTON"),
            PackageManager.GET_META_DATA).map { it.activityInfo.name }
        types.forEach { assertTrue("Firmware cannot discover ${it.name}", it.name in found) }
    }

    @Test fun startupRemovesLegacyDisabledOverridesWithoutDependingOnSessionToggles() {
        val app = RuntimeEnvironment.getApplication()
        types.forEach { app.packageManager.setComponentEnabledSetting(ComponentName(app,it),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP) }
        HumaxWheelKeys.recover(app)
        val found = app.packageManager.queryBroadcastReceivers(Intent("android.intent.action.GLOBAL_BUTTON"),
            PackageManager.GET_META_DATA).map { it.activityInfo.name }
        types.forEach {
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                app.packageManager.getComponentEnabledSetting(ComponentName(app,it)))
            assertTrue(it.name in found)
        }
    }

    @Test fun cachedMetadataNeverGloballyConsumesNativeKeysWhileRoutingIsInactive() {
        val app = RuntimeEnvironment.getApplication()
        types.forEach { type ->
            val info = app.packageManager.getReceiverInfo(ComponentName(app,type),PackageManager.GET_META_DATA)
            assertEquals("android.permission.INJECT_EVENTS",info.permission)
            val xml = app.resources.getXml(info.metaData.getInt("com.humaxdigital.metadata.GLOBAL_KEYS"))
            xml.use {
                var keys = 0
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType != XmlPullParser.START_TAG || xml.name != "key") continue
                    keys++
                    assertFalse(xml.getAttributeBooleanValue(null,"skipDefaultAction",false))
                    assertFalse(xml.getAttributeBooleanValue(null,"stopPropagationSince",false))
                    assertTrue(xml.getAttributeBooleanValue(null,"detectLongPress",false))
                    assertNull(xml.getAttributeValue(null,"consumingActivities"))
                }
                assertTrue(keys > 0)
            }
        }
        assertFalse(HumaxWheelKeys.handleKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,231),"test"))
    }
}
