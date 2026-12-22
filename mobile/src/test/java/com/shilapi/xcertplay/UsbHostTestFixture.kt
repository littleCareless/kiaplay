package com.shilapi.xcertplay

import android.os.Handler
import com.shilapi.xcertplay.airplay.AirPlayIdentity
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import org.robolectric.Robolectric
import org.robolectric.util.ReflectionHelpers

internal fun <T> withUsbHost(block: (CarPlayHostActivity) -> T): T {
    val host = Robolectric.buildActivity(CarPlayHostActivity::class.java).get()
    ReflectionHelpers.setField(host, "airPlayIdentity", AirPlayIdentity.generate())
    val size = Class.forName("com.shilapi.xcertplay.CarPlayHostActivity\$DisplaySize")
        .getDeclaredConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        .apply { isAccessible = true }.newInstance(1280, 720)
    ReflectionHelpers.setField(host, "activeDisplaySize", size)
    ReflectionHelpers.callInstanceMethod<Unit>(host, "loadPersistedSettings")
    try {
        return block(host)
    } finally {
        ReflectionHelpers.getField<AtomicBoolean>(host, "shuttingDown").set(true)
        ReflectionHelpers.getField<Handler>(host, "mainHandler").removeCallbacksAndMessages(null)
        for (name in listOf("teardownExecutor", "airPlayCommandExecutor"))
            ReflectionHelpers.getField<ExecutorService>(host, name).shutdownNow()
        host.finish()
    }
}
