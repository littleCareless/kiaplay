package com.shilapi.xcertplay

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 33])
class SvmCameraWatcherTest {
    @Test fun coldStartBroadcastDedupAndClose() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putInt(context.contentResolver, SvmCameraWatcher.GLOBAL_CAMERA_IS_STARTED, 1)
        val events = mutableListOf<Boolean>()
        val watcher = SvmCameraWatcher(Handler(Looper.getMainLooper()), {}, events::add)
        watcher.register(context)
        assertTrue(watcher.active)
        context.sendBroadcast(Intent(SvmCameraWatcher.ACTION_CAM_STARTED))
        context.sendBroadcast(Intent(SvmCameraWatcher.ACTION_CAM_STOPED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(true, false), events)
        watcher.close(context)
        context.sendBroadcast(Intent(SvmCameraWatcher.ACTION_CAM_STARTED))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(watcher.active)
    }
    @Test fun missingGlobalDoesNotInventCameraActivityAndOverrideWorksBothWays() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putString(context.contentResolver, SvmCameraWatcher.GLOBAL_CAMERA_IS_STARTED, null)
        val watcher = SvmCameraWatcher(Handler(Looper.getMainLooper()), {}, {})
        watcher.register(context)
        assertFalse(watcher.active)
        assertFalse(watcher.supported)
        watcher.close(context)
        assertEquals("com.humaxdigital.automotive.camera.ACTION_CAM_STOPED", SvmCameraWatcher.ACTION_CAM_STOPED)
        assertEquals(CarPlayVideoSurfaceMode.TEXTURE, carPlayVideoSurfaceMode(false, override = CarPlayVideoSurfaceMode.TEXTURE))
        assertEquals(CarPlayVideoSurfaceMode.SURFACE, carPlayVideoSurfaceMode(true, override = CarPlayVideoSurfaceMode.SURFACE))
    }
    @Test fun globalObserverRecoversWithoutStopBroadcast() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putInt(context.contentResolver, SvmCameraWatcher.GLOBAL_CAMERA_IS_STARTED, 1)
        val events = mutableListOf<Boolean>()
        val watcher = SvmCameraWatcher(Handler(Looper.getMainLooper()), {}, events::add)
        watcher.register(context)
        Settings.Global.putInt(context.contentResolver, SvmCameraWatcher.GLOBAL_CAMERA_IS_STARTED, 0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(true, false), events)
        watcher.close(context)
    }

    @Test fun qualifiedFirmwareKeyTakesPriorityOverLegacyAlias() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putInt(context.contentResolver, SvmCameraWatcher.GLOBAL_CAMERA_IS_STARTED, 0)
        Settings.Global.putInt(context.contentResolver, SvmCameraWatcher.GLOBAL_CAMERA_IS_STARTED_QUALIFIED, 1)
        val watcher = SvmCameraWatcher(Handler(Looper.getMainLooper()), {}, {})
        watcher.register(context)
        assertTrue(watcher.active)
        Settings.Global.putInt(context.contentResolver, SvmCameraWatcher.GLOBAL_CAMERA_IS_STARTED_QUALIFIED, 0)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(watcher.active)
        watcher.close(context)
    }

}
