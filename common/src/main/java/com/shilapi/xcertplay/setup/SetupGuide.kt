package com.shilapi.xcertplay.setup

import android.content.Context
import com.shilapi.xcertplay.host.R

object SetupGuide {
    const val STEP_CONNECTION = 0
    const val STEP_IPHONE = 1
    const val STEP_FEATURES = 2
    const val STEP_DONE = 3
    const val STEP_COUNT = 4

    /** The Kia/HUMAX mobile build also runs on a phone for USB host testing. */
    fun usbFirst(context: Context): Boolean = context.resources.getBoolean(R.bool.config_usb_first_setup)

    private fun prefs(context: Context) = context.getSharedPreferences("diplay", Context.MODE_PRIVATE)

    fun seen(context: Context): Boolean = prefs(context).getBoolean("setup_guide_seen", false)

    fun markSeen(context: Context) {
        prefs(context).edit().putBoolean("setup_guide_seen", true).apply()
    }

    /** Only a first launch opens the guide by itself; anyone with a saved iPhone has already set up. */
    fun shouldOpenOnLaunch(seen: Boolean, phoneChosen: Boolean): Boolean = !seen && !phoneChosen
}
