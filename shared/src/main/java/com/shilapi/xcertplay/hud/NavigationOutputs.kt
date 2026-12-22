package com.shilapi.xcertplay.hud

import android.content.Context
import com.shilapi.xcertplay.iap2.wire.Iap2Frame

/**
 * 导航输出中枢：把 iPhone 的控制消息分派到各车厂的仪表实现。
 *
 * 现存两路：
 *  - [KiaClusterBridge]  起亚/现代（HKMC），经 Android Car 属性服务
 *  - [FceClusterBridge]  FCE/Coagent，经 fce_misc_service_hal_property
 *
 * 另有一路与车厂无关的「下一转向」浮层状态，供屏幕上的转向卡片使用。
 */
object NavigationOutputs {
    @Volatile private var overlayListener: ((ClusterTurnGuidance?) -> Unit)? = null
    private val overlayLock = Any()
    private var publishedOverlay: ClusterTurnGuidance? = null
    private val overlayRoute = HudRouteState(
        staleRouteNs = 120_000_000_000L,
        emptyListHideNs = 8_000_000_000L,
        keepAcrossNoRoute = true,
    )

    private val fceCluster = NavigationOutputWorker("diplay-fce-cluster-output", FceClusterBridge::clear)
    private val kiaCluster = NavigationOutputWorker("kiaplay-kia-cluster-output", KiaClusterBridge::clear)

    /** App 打开时恢复被中断的输出（即使 iPhone 还没连回来）。 */
    fun onAppOpened(context: Context) {
        ClusterAccess.init(context)
        CarBluetoothSuspend.onAppOpened(context)
        com.shilapi.xcertplay.network.WifiScanPause.restoreIfNeeded(context)
    }

    fun start(context: Context) {
        val app = context.applicationContext
        CarPlayCalls.attach(app)
        kiaCluster.start { KiaClusterBridge.initialize(app) }
        if (FceClusterBridge.available()) fceCluster.start { FceClusterBridge.initialize(app) }
        runCatching { NsccSource.start() }
    }

    internal fun onFrame(frame: Iap2Frame) {
        if (frame.messageId == CarPlayCallState.CALL_STATE_UPDATE) {
            CarPlayCalls.onFrame(frame)
            return
        }
        if (frame.messageId != HudRouteState.ROUTE_GUIDANCE_UPDATE &&
            frame.messageId != HudRouteState.ROUTE_GUIDANCE_MANEUVER_UPDATE) return
        val owned = frame // Iap2Frame 不可变且自带防御性拷贝
        updateOverlay(owned)
        kiaCluster.submit { KiaClusterBridge.onFrame(owned) }
        fceCluster.submit { FceClusterBridge.onFrame(owned) }
    }

    /** 浮层的实时下一转向状态。从 iAP2 线程调用。 */
    fun setTurnOverlayListener(listener: ((ClusterTurnGuidance?) -> Unit)?) {
        overlayListener = listener
        val next = currentOverlay()
        synchronized(overlayLock) { publishedOverlay = next }
        listener?.invoke(next)
    }

    private fun updateOverlay(frame: Iap2Frame) {
        val change = synchronized(overlayLock) { overlayRoute.accept(frame.messageId, frame.payload) }
        if (change != RouteChange.NONE) refreshTurnOverlay()
    }

    /** 每秒调用一次（即使没有新帧），让过期指引能撤下。 */
    fun refreshTurnOverlay() {
        val next = synchronized(overlayLock) {
            val current = currentOverlay()
            if (current == publishedOverlay) return
            publishedOverlay = current
            current
        }
        overlayListener?.invoke(next)
    }

    private fun currentOverlay(): ClusterTurnGuidance? = synchronized(overlayLock) {
        overlayRoute.currentApple()?.let { ClusterTurnGuidance.from(it) }
    }

    fun kiaTunnel(isTunnel: Boolean, remainDistanceMeters: Int, roadClass: Int = 0) =
        KiaClusterBridge.updateTunnel(isTunnel, remainDistanceMeters, roadClass)

    fun kiaDestination(index: Int, name: String): Boolean = KiaClusterBridge.updateDestination(index, name)

    fun kiaCompass(carDirectionDeg: Float): Boolean = KiaClusterBridge.updateCompass(carDirectionDeg)

    fun kiaCameraAlert(enabled: Boolean): Boolean = KiaClusterBridge.updateCameraAlert(enabled)

    fun kiaSpeedLimit(limitKph: Int, unit: Int = 0, type: Int = 0, infoType: Int = 0): Boolean =
        KiaClusterBridge.updateSpeedLimit(limitKph, unit, type, infoType)

    fun kiaWarnings(overSpeed: Boolean, nonSpeedTrap: Boolean, curveWarning: Boolean): Boolean =
        KiaClusterBridge.updateWarnings(overSpeed, nonSpeedTrap, curveWarning)

    fun kiaWarningDistance(meters: Int): Boolean = KiaClusterBridge.updateWarningDistance(meters)

    fun kiaAdasFrame(frameId: Int, payload: ByteArray): Boolean =
        KiaClusterBridge.sendAdasFrame(frameId, payload)

    /** 写后自检：读回我们写进仪表的属性。 */
    fun kiaSelfCheck(): String = KiaClusterBridge.selfCheck()

    /** No vendor I/O: safe while a physical write is blocked. */
    fun kiaOutputReport(): String = KiaClusterBridge.report()

    /** 标定完成后打开，弯道值非 0 就点亮仪表 CURVE_WARNING。 */
    fun nsccApplyToCluster(enabled: Boolean) { NsccSource.applyToCluster = enabled }

    /** 尽力而为；Android 不保证 force-stop 前一定有回调。 */
    fun endNow(preserveTurnOverlay: Boolean = false) {
        runCatching { NsccSource.stop() }
        CarPlayCalls.end()
        kiaCluster.clear()
        fceCluster.clear()
        if (!preserveTurnOverlay) {
            synchronized(overlayLock) { overlayRoute.clear() }
            refreshTurnOverlay()
        } else {
            synchronized(overlayLock) { overlayRoute.holdAcrossDrop() }
        }
    }
}
