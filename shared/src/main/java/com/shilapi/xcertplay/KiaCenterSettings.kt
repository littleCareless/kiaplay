package com.shilapi.xcertplay

import android.content.Context
import android.content.SharedPreferences
import java.io.Closeable

/** Explicit opt-in on this head unit, also checked by work that outlives a settings screen. */
object KiaCenterSettings {
    private const val KEY = "kia_center_enabled"
    private fun preferences(context: Context) = context.getSharedPreferences("xcertplay_airplay", Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = preferences(context).getBoolean(KEY, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY, enabled).apply()
    }

    /** The caller retains the handle (and the weakly registered Android listener) until teardown. */
    fun onDisabled(context: Context, stop: () -> Unit): Closeable {
        val prefs = preferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if ((key == KEY || key == null) && !prefs.getBoolean(KEY, false)) stop()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return Closeable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}
