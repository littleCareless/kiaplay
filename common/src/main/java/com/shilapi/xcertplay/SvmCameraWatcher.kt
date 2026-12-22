package com.shilapi.xcertplay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.provider.Settings

/** HUMAX uses STOPED, not STOPPED. Global observation covers missed broadcasts. */
internal class SvmCameraWatcher(
    private val handler: Handler,
    private val log: (String) -> Unit,
    private val changed: (Boolean) -> Unit,
) {
    companion object {
        const val ACTION_CAM_STARTED = "com.humaxdigital.automotive.camera.ACTION_CAM_STARTED"
        const val ACTION_CAM_STOPED = "com.humaxdigital.automotive.camera.ACTION_CAM_STOPED"
        const val GLOBAL_CAMERA_IS_STARTED = "CAMERA_IS_STARTED"
        const val GLOBAL_CAMERA_IS_STARTED_QUALIFIED = "android.extension.car.CAMERA_IS_STARTED"
    }
    private var registered = false
    private var observed = false
    var supported = false
        private set
    var active = false
        private set
    private fun update(value: Boolean, source: String, force: Boolean = false) {
        supported = true
        if (value == active && !force) return
        active = value
        log("SVM ${if (value) "started" else "stopped"} source=$source pid=${android.os.Process.myPid()}")
        changed(value)
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_CAM_STARTED -> update(true, "broadcast")
                ACTION_CAM_STOPED -> update(false, "broadcast", force = true)
            }
        }
    }
    private var context: Context? = null
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { context?.let(::refresh) }
    }
    fun refresh(context: Context) {
        val values = listOf(GLOBAL_CAMERA_IS_STARTED_QUALIFIED, GLOBAL_CAMERA_IS_STARTED).map { name ->
            val value = runCatching { Settings.Global.getInt(context.contentResolver, name, -1) }.getOrDefault(-1)
            log("SVM $name=$value pid=${android.os.Process.myPid()}")
            value
        }
        val value = values.firstOrNull { it == 0 || it == 1 } ?: return
        update(value == 1, "global")
    }
    fun register(context: Context) {
        if (registered) return
        this.context = context
        val filter = IntentFilter(ACTION_CAM_STARTED).apply { addAction(ACTION_CAM_STOPED) }
        // Manufacturer priv-apps can have a different uid from both us and system_server.
        // These are advisory UI signals: they never authorize USB, audio or car writes.
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else @Suppress("DEPRECATION") context.registerReceiver(receiver, filter)
            registered = true
            log("SVM watcher registered exported=true")
        }.onFailure { log("SVM broadcast registration failed: ${it.javaClass.simpleName}") }
        runCatching {
            for (name in listOf(GLOBAL_CAMERA_IS_STARTED_QUALIFIED, GLOBAL_CAMERA_IS_STARTED)) {
                context.contentResolver.registerContentObserver(Settings.Global.getUriFor(name), false, observer)
                observed = true
            }
        }.onFailure { log("SVM global observer unavailable: ${it.javaClass.simpleName}") }
        refresh(context)
    }
    fun close(context: Context) {
        if (registered) runCatching { context.unregisterReceiver(receiver) }
        if (observed) runCatching { context.contentResolver.unregisterContentObserver(observer) }
        registered = false
        observed = false
        this.context = null
    }
}
