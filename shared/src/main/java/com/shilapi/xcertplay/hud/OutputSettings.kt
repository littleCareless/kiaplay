package com.shilapi.xcertplay.hud

import android.content.Context

/** Kia/FCE instrument output and generic phone audio routing preferences. */
object OutputSettings {
    private const val PREFS = "kiaplay_outputs"
    private const val KEY_MIGRATED = "generic_preferences_migrated"
    private const val KEY_FCE_CLUSTER = "fce_cluster_guidance_experimental"
    private const val KEY_KIA_CLUSTER = "kia_cluster_guidance"
    private const val KEY_PHONE_AUDIO_ROUTE = "phone_audio_route_experimental"
    private const val KEY_PHONE_AUDIO_ROUTE_APPS = "phone_audio_route_apps_experimental"

    fun humaxControls(context: Context): Boolean = prefs(context).getBoolean("humax_controls", true)
    fun setHumaxControls(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean("humax_controls", enabled).apply()

    fun phoneAudioRoute(context: Context): Boolean = prefs(context).getBoolean(KEY_PHONE_AUDIO_ROUTE, false)

    fun setPhoneAudioRoute(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean(KEY_PHONE_AUDIO_ROUTE, enabled).apply()

    fun phoneAudioRouteApps(context: Context): Boolean = prefs(context).getBoolean(KEY_PHONE_AUDIO_ROUTE_APPS, false)

    fun setPhoneAudioRouteApps(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean(KEY_PHONE_AUDIO_ROUTE_APPS, enabled).apply()

    fun fceClusterAvailable(): Boolean = FceClusterBridge.available()

    fun fceCluster(context: Context): Boolean = prefs(context).getBoolean(KEY_FCE_CLUSTER, false)

    fun setFceCluster(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean(KEY_FCE_CLUSTER, enabled).apply()

    fun kiaClusterAvailable(): Boolean = KiaClusterBridge.available()

    fun kiaCluster(context: Context): Boolean = prefs(context).getBoolean(KEY_KIA_CLUSTER, true)

    fun setKiaCluster(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean(KEY_KIA_CLUSTER, enabled).apply()

    /** Migrate only surviving switches; leave the old store intact for rollback. */
    @Synchronized private fun prefs(context: Context): android.content.SharedPreferences {
        val settings = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!settings.getBoolean(KEY_MIGRATED, false)) {
            val legacy = context.getSharedPreferences("diplay_byd_outputs", Context.MODE_PRIVATE)
            val edit = settings.edit()
            for (key in listOf(KEY_KIA_CLUSTER, KEY_FCE_CLUSTER, KEY_PHONE_AUDIO_ROUTE, KEY_PHONE_AUDIO_ROUTE_APPS)) {
                if (!settings.contains(key) && legacy.contains(key)) {
                    val value = legacy.getBoolean(key, key == KEY_KIA_CLUSTER)
                    edit.putBoolean(key, value && (key != KEY_FCE_CLUSTER || legacy.getBoolean("navigation_enabled", true)))
                }
            }
            check(edit.putBoolean(KEY_MIGRATED, true).commit()) { "Could not migrate output preferences" }
        }
        return settings
    }
}
