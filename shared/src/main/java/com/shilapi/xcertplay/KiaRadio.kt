package com.shilapi.xcertplay

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** DL3N/T3113C HumaxRadio, using the explicit receiver contract of the stock BaiduAdapterService. */
object KiaRadio {
    private const val PACKAGE = "com.humaxdigital.automotive.radio"
    private val receiver = ComponentName(PACKAGE, "$PACKAGE.receiver.VrBroadcastReceiver")
    private val activity = ComponentName(PACKAGE, "$PACKAGE.ui.main.MainActivity")

    enum class Band(val minKHz: Int, val maxKHz: Int, val stepKHz: Int) {
        FM(87_500, 108_000, 100),
        AM(531, 1_602, 9);

        fun contains(frequencyKHz: Int): Boolean =
            frequencyKHz in minKHz..maxKHz && (frequencyKHz - minKHz) % stepKHz == 0
    }

    fun available(context: Context): Boolean = try {
        val manager = context.packageManager
        val info = manager.getReceiverInfo(receiver, PackageManager.MATCH_DISABLED_COMPONENTS)
        info.exported &&
            enabled(manager.getApplicationEnabledSetting(PACKAGE), info.applicationInfo.enabled) &&
            enabled(manager.getComponentEnabledSetting(receiver), info.enabled) &&
            (info.permission == null || context.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun enabled(state: Int, manifestEnabled: Boolean) = when (state) {
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> manifestEnabled
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        else -> false
    }

    fun open(context: Context): Boolean = try {
        val intent = Intent("com.humaxdigital.dn8c.ACTION_RADIO").setComponent(activity)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    fun select(context: Context, band: Band): Boolean = send(context, "OPEN_${band.name}")

    fun tune(context: Context, band: Band, frequencyKHz: Int): Boolean {
        if (!band.contains(frequencyKHz)) return false
        // The stock receiver accepts an ASCII MHz decimal for FM and integer kHz for AM.
        val channel = when (band) {
            Band.FM -> "${frequencyKHz / 1000}.${frequencyKHz % 1000 / 100}"
            Band.AM -> frequencyKHz.toString()
        }
        return send(context, "OPEN_${band.name}_CHANNEL", channel)
    }

    fun seek(context: Context, forward: Boolean): Boolean =
        send(context, if (forward) "NEXT_RADIO" else "PRE_RADIO")

    /** True means Android accepted dispatch. The receiver does not return a tuner acknowledgement. */
    private fun send(context: Context, command: String, channel: String? = null): Boolean {
        if (!available(context)) return false
        val intent = Intent().setComponent(receiver)
            .putExtra("action", command)
            .putExtra("change_option", false)
        if (channel != null) intent.putExtra("channel", channel)
        return try {
            context.sendBroadcast(intent)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun hasAudioFocus(context: Context): Boolean? = when (global(context, "RADIO_HAS_AUDIO_FOCUS")) {
        0 -> false
        1 -> true
        else -> null
    }

    /** LAST_MEDIA_MODE alone can persist after radio audio loses focus. */
    fun activeBand(context: Context): Band? {
        if (hasAudioFocus(context) != true) return null
        return when (global(context, "LAST_MEDIA_MODE")) {
            1, 2 -> Band.FM
            3 -> Band.AM
            else -> null
        }
    }

    private fun global(context: Context, name: String): Int? = try {
        Settings.Global.getString(context.contentResolver, "android.extension.car.$name")?.toIntOrNull()
    } catch (_: SecurityException) {
        null
    }
}
