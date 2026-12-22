package com.shilapi.xcertplay.hud

import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * 反读 ADAS 域的 NSCC 状态，探「能不能白捡弯道提示」。
 *
 * 四个属性是 **CAN RX**（车机从 ADAS 域收），我们只能读不能写：
 * ```
 * USM_HDA          557875248   0x21408030
 * USM_NSCC_CAMERA  557875241   0x21408029
 * USM_NSCC_CURVE   557875251   0x21408033   ← 弯道
 * USM_NSCC         557875300   0x21408064
 * ```
 *
 * 默认**只观测不写入**：这四个值的语义未标定，直接映射到 `CURVE_WARNING`
 * 可能让仪表乱提示。会话期间每 2 秒读一次，值一变就记日志，
 * 上车跑一段就能看出值域（恒为 0 说明 ADAS 没下发，到此收手）。
 *
 * 标定完成后把 [applyToCluster] 打开，弯道值非 0 就点亮 `CURVE_WARNING`。
 */
internal object NsccSource {
    private const val TAG = "KiaPlay-Nscc"
    private const val POLL_SECONDS = 2L

    const val P_HDA = 557875248
    const val P_NSCC_CAMERA = 557875241
    const val P_NSCC_CURVE = 557875251
    const val P_NSCC = 557875300

    private val lock = Any()
    private var executor: ScheduledExecutorService? = null
    private val last = mutableMapOf<Int, Int>()

    /** 标定完成前保持 false：只记日志，不驱动仪表。 */
    @Volatile var applyToCluster = false

    fun start() {
        if (!KiaVhalReader.available()) return
        synchronized(lock) {
            if (executor != null) return
            last.clear()
            val e = Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "kiaplay-nscc").apply { isDaemon = true }
            }
            e.scheduleWithFixedDelay(::poll, POLL_SECONDS, POLL_SECONDS, TimeUnit.SECONDS)
            executor = e
            Log.i(TAG, "NSCC 探针已启动（只观测，applyToCluster=$applyToCluster）")
        }
    }

    fun stop() = synchronized(lock) {
        executor?.shutdownNow()
        executor = null
        last.clear()
    }

    /** 读一轮；值变化时回调（默认记日志）。抽出来便于测试。 */
    internal fun pollOnce(read: (Int) -> Int?, onChange: ((Int, Int) -> Unit)? = null) {
        for (prop in intArrayOf(P_HDA, P_NSCC_CAMERA, P_NSCC_CURVE, P_NSCC)) {
            val value = read(prop) ?: continue
            val changed = synchronized(lock) {
                val previous = last[prop]
                if (previous == value) false else { last[prop] = value; true }
            }
            if (!changed) continue
            if (onChange != null) onChange(prop, value)
            else Log.i(TAG, "%s(%d) = %d".format(nameOf(prop), prop, value))
            if (applyToCluster && prop == P_NSCC_CURVE) {
                KiaClusterBridge.updateWarnings(
                    overSpeed = false,
                    nonSpeedTrap = false,
                    curveWarning = value != 0,
                )
            }
        }
    }

    private fun poll() {
        runCatching { pollOnce(read = { KiaVhalReader.readInt(it) }) }
    }

    private fun nameOf(prop: Int): String = when (prop) {
        P_HDA -> "USM_HDA"
        P_NSCC_CAMERA -> "USM_NSCC_CAMERA"
        P_NSCC_CURVE -> "USM_NSCC_CURVE"
        P_NSCC -> "USM_NSCC"
        else -> "prop"
    }
}
