package com.shilapi.xcertplay.hud

import android.location.Location
import android.util.Log

/**
 * 用**车机 GPS 的 bearing**（车头朝向）驱动仪表罗盘。
 *
 * CarPlay 的 iAP2 不带罗盘数据，但车机自身定位里有 `Location.getBearing()`，
 * 这正是 `updateCompass(车头角, ...)` 需要的输入。
 *
 * 省电设计：复用已有的 [com.shilapi.xcertplay.location.AndroidCarPlayLocationProvider]
 * 的定位回调，不再额外注册监听器；且按 16 方位去重，方位没变就不发属性
 * （否则每次定位都会 fork 一次 vhal_prop_set）。
 */
object CarCompassSource {
    private const val TAG = "KiaPlay-Compass"
    private val lock = Any()
    private var lastAzimuth = -1
    private var loggedFirst = false
    /** 可替换以便测试。 */
    private var sink: (Float) -> Boolean = { KiaClusterBridge.updateCompass(it) }

    /** 由定位回调调用。没有 bearing 的定位（多数网络定位）直接跳过。 */
    fun onLocation(location: Location?) {
        val loc = location ?: return
        if (!loc.hasBearing()) return
        val bearing = loc.bearing
        // 低速抖动保护：停着且报 0° 时不要判成正北（固件侧同样做法）。
        if (bearing == 0f && loc.speed < 1.0f) return
        val azimuth = CompassQuant.azimuthOf(bearing) ?: return
        synchronized(lock) { if (azimuth == lastAzimuth) return }
        val sent = sink(bearing)
        // 只有真的写进去了才记下来；否则初始化完成前的那次会被白白吃掉。
        if (sent) synchronized(lock) { lastAzimuth = azimuth }
        if (sent && !loggedFirst) {
            loggedFirst = true
            Log.i(TAG, "罗盘已接管车机 GPS bearing=%.1f° -> azimuth=%d(%s)"
                .format(bearing, azimuth, CompassQuant.sectorName(azimuth)))
        }
    }

    /** 会话结束复位，下一次会话第一次定位就会重新下发。 */
    fun reset() = synchronized(lock) {
        lastAzimuth = -1
        loggedFirst = false
    }

    internal fun resetForTest(newSink: ((Float) -> Boolean)? = null) = synchronized(lock) {
        lastAzimuth = -1
        loggedFirst = false
        sink = newSink ?: { KiaClusterBridge.updateCompass(it) }
    }
}
