package com.shilapi.xcertplay.hud

import java.util.Calendar

// T3113C DistanceInfo: round to tenths below 100 km. Encode exactly 1 km safely.
internal fun kiaRouteDistance(meters: Int): Triple<Int, Int, Int> {
    if (meters < 1000) return Triple(0, meters, 0)
    if (meters >= 100_000) return Triple(1, meters / 1000, 0)
    val tenths = (meters + 50) / 100
    return Triple(1, tenths / 10, tenths % 10)
}

/** 一次要下发到仪表的内容。 */
internal data class KiaClusterGuidance(
    val mcan: Int,
    val distanceMeters: Int,
    val road: String = "",
    val remainingMeters: Long? = null,
    val arrivalEpochSeconds: Long? = null,
    val destination: String? = null,
)

/**
 * 起亚/现代仪表导航视图的写入逻辑。
 *
 * 与 FCE 那套的差别：FCE 是无状态属性写入；起亚这边要同时维护
 * 转向码 / 距离拆分 / 目的地（CAN TP 标题帧）/ 到达时间四组属性，
 * 还要按「值变了才写」去抖，否则每秒会刷上百次 shell。
 */
internal class KiaClusterOutput(target: KiaPropertyWriter, nanoTime: () -> Long = System::nanoTime) {
    private val writer = KiaDifferentialWriter(target, nanoTime)
    private var dirty = false
    fun report() = "Kia writes: sent=${writer.totalWrites} skipped=${writer.skipped} failed=${writer.failures} deferred=${writer.deferred} commandMs=${writer.lastWriteMs} dirty=$dirty"
    private var estimatePending = false
    private var titleSent = false
    private val signalResets = linkedMapOf<Int, Int>()
    private val pending = linkedMapOf<Int, Int>()
    private var retryTitle = false
    val cleanupPending get() = pending.isNotEmpty() || retryTitle

    private fun signal(id: Int, value: Int, reset: Int = 0): Boolean {
        pending.remove(id)
        val ok = writer.setInt(id, value)
        if (ok) {
            if (value == reset) signalResets.remove(id) else signalResets[id] = reset
        }
        return ok
    }

    fun updateDestination(index: Int, name: String): Boolean {
        if (index !in 0..7) return false
        val payload = KiaTpText.destination(index, name)
        if (index == 0) retryTitle = false
        val ok = writer.sendTp(KiaClusterProperties.TP_ID_TX_CLU_NAVI, payload)
        if (ok && index == 0) titleSent = !payload.contentEquals(KiaTpText.destination(0, ""))
        return ok
    }

    var active = false
        private set

    private var lastGuidance: KiaClusterGuidance? = null

    /** 下发一次指引；内容未变时不做任何写入。 */
    fun update(g: KiaClusterGuidance, force: Boolean = false, current: () -> Boolean = { true }): Boolean {
        val dist = g.distanceMeters.coerceAtLeast(0)
        if (!force && !dirty && active && g == lastGuidance) return false
        pending.clear()
        retryTitle = false
        writer.begin(force || !active, current, bypassRetry = !active)

        active = true // A partial activation must still be cleared on session end.
        try {
            val (unit, over, under) = kiaRouteDistance(dist)
            writer.setInt(KiaClusterProperties.NAVI_STATUS, 1)
            writer.setInt(KiaClusterProperties.NAVI_APPLIED, 1)
            writer.setInt(KiaClusterProperties.TBT_DISP_TYPE, g.mcan)
            writer.setInt(KiaClusterProperties.TBT_DIST_OVER, over)
            writer.setInt(KiaClusterProperties.TBT_DIST_UNDER, under)
            writer.setInt(KiaClusterProperties.TBT_SCALE, unit)

            writeEstimate(g.remainingMeters, g.arrivalEpochSeconds)
            // f215: SIDE_STREET is an INT32 enum. Never substitute a road for a destination.
            g.destination?.let { name ->
                updateDestination(0, name)
            }

            dirty = !writer.end()
            if (!dirty) lastGuidance = g
            return writer.batchSuccessful > 0
        } catch (error: Exception) {
            dirty = true
            throw error
        } finally {
            writer.end()
        }
    }

    // ────────────────────────────────────────────────────────────────
    // 以下为平台类 NavigationCluster 的其余公开能力，按固件字节码 1:1 复刻。
    // ────────────────────────────────────────────────────────────────

    /**
     * 隧道。对应 `updateTunnelInfo(Z I)`。
     *
     * 字节码要点：距离默认写 **1022 哨兵**；只有「在隧道内」且 `0 <= dist <= 1021` 时才写实际距离。
     * 属性写入顺序：EXIST → ROAD_CLASS → DISTANCE。
     */
    fun updateTunnel(isTunnel: Boolean, remainDistanceMeters: Int, roadClass: Int = 0) {
        val dist = if (isTunnel && remainDistanceMeters in 0..1021) remainDistanceMeters else TUNNEL_SENTINEL
        signal(KiaClusterProperties.NAVI_TUNNEL_EXIST, if (isTunnel) 1 else 0)
        signal(KiaClusterProperties.NAVI_TUNNEL_ROAD_CLASS, roadClass.coerceIn(0, 7))
        signal(KiaClusterProperties.NAVI_TUNNEL_DISTANCE, dist, TUNNEL_SENTINEL)
    }

    /**
     * 罗盘。对应 `updateCompass(F F)`。
     *
     * 字节码要点：车头角只在 `0 < deg < 360` 时生效，按 **22.5°** 量化成 16 方位（0..15），
     * 写入的是 `TBT_DIRECTION(557869059)` —— 这也解释了为什么早先把「转向码」写进这个属性完全没反应：
     * 它是罗盘方位，不是转向图标。
     */
    fun updateCompass(carDirectionDeg: Float): Boolean {
        val azimuth = CompassQuant.azimuthOf(carDirectionDeg) ?: return false
        return writer.setInt(KiaClusterProperties.TBT_DIRECTION, azimuth)
    }

    /** 摄像头提示开关。对应 `updateNaviCamSettingStatus(B)`。 */
    fun updateCameraAlert(enabled: Boolean): Boolean =
        writer.setInt(KiaClusterProperties.NAVI_CAM_ALERT_STATUS, if (enabled) 1 else 0)

    /** 限速。`unit` 见 MCAN 速度单位；`type` 为限速牌类型。 */
    fun updateSpeedLimit(limitKph: Int, unit: Int = 0, type: Int = 0, infoType: Int = 0): Boolean {
        val ok = writer.setInt(KiaClusterProperties.SPEED_INFO_TYPE, infoType)
        val ok1 = writer.setInt(KiaClusterProperties.SPEED_LIMIT_UNIT, unit)
        val ok2 = writer.setInt(KiaClusterProperties.SPEED_LIMIT_TYPE, type)
        val ok3 = signal(KiaClusterProperties.SPEED_LIMIT, limitKph.coerceIn(0, 255))
        return ok && ok1 && ok2 && ok3
    }

    /** 超速/非测速陷阱/弯道警示位。 */
    fun updateWarnings(overSpeed: Boolean, nonSpeedTrap: Boolean, curveWarning: Boolean): Boolean {
        val ok = signal(KiaClusterProperties.CURVE_WARNING, if (curveWarning) 1 else 0)
        val ok1 = signal(KiaClusterProperties.NON_SPEED_TRAP, if (nonSpeedTrap) 1 else 0)
        val ok2 = signal(KiaClusterProperties.OVER_SPEED_ALARM, if (overSpeed) 1 else 0)
        return ok && ok1 && ok2
    }

    /** 警示距离（隧道/摄像头等提前量），编码同 TBT 距离。 */
    fun updateWarningDistance(meters: Int): Boolean {
        val (unit, over, under) = kiaRouteDistance(meters.coerceAtLeast(0))
        val ok = signal(KiaClusterProperties.WARN_DIST_OVER, over)
        val ok1 = signal(KiaClusterProperties.WARN_DIST_UNDER, under)
        val ok2 = signal(KiaClusterProperties.WARN_DIST_SCALE, unit)
        return ok && ok1 && ok2
    }

    /**
     * STD ADAS 帧。对应 `sendClusterADASParser([B I)`：按帧 ID 选属性，整帧原样落下去。
     * 帧 ID -> 属性 的映射与平台类 `sADASCanMap` 一致。
     */
    fun sendAdasFrame(frameId: Int, payload: ByteArray): Boolean {
        val propertyId = KiaClusterProperties.adasPropertyFor(frameId) ?: return false
        return writer.setBytes(propertyId, payload)
    }

    // Never replay a successful reset over another navigation application's data.
    fun stop(): Boolean {
        if (!active && !titleSent && signalResets.isEmpty()) return false
        if (active) {
            pending[KiaClusterProperties.TBT_DISP_TYPE] = KiaMcanTable.NONE
            pending[KiaClusterProperties.TBT_DIST_OVER] = 0
            pending[KiaClusterProperties.TBT_DIST_UNDER] = 0
            pending[KiaClusterProperties.TBT_SCALE] = 0
        }
        retryTitle = retryTitle || titleSent
        titleSent = false
        if (estimatePending) {
            pending[KiaClusterProperties.EST_TYPE] = 0
            pending[KiaClusterProperties.EST_UNIT] = 15
            pending[KiaClusterProperties.EST_OVER] = 0xFFFF
            pending[KiaClusterProperties.EST_UNDER] = 15
            pending[KiaClusterProperties.EST_HOUR] = 0
            pending[KiaClusterProperties.EST_MIN] = 0
            pending[KiaClusterProperties.EST_TIME_TYPE] = 0
        }
        estimatePending = false
        pending.putAll(signalResets)
        signalResets.clear()
        lastGuidance = null
        active = false
        retryCleanup()
        return true
    }

    fun retryCleanup() {
        if (!cleanupPending || active) return
        writer.begin(force = true, bypassRetry = true)
        pending.entries.removeAll { (id, value) -> writer.setInt(id, value) }
        if (retryTitle) {
            retryTitle = !writer.sendTp(KiaClusterProperties.TP_ID_TX_CLU_NAVI, KiaTpText.destination(0, ""))
        }
        dirty = !writer.end()
    }

    fun expireCleanup() {
        pending.clear()
        retryTitle = false
    }

    /**
     * 到达时间 / 剩余距离。
     * 有时刻但距离缺失时写**无效标记**（UNIT=15、OVER=0xFFFF、UNDER=15）；
     * 绝不写 0——0 会被仪表当成「已经到了」。
     */
    private fun writeEstimate(remainMeters: Long?, etaEpochSeconds: Long?) {
        // f215: missing time skips the estimate group. Only stop() explicitly resets it.
        if (etaEpochSeconds == null || etaEpochSeconds !in 1L..253_402_300_799L) return

        estimatePending = true
        writer.setInt(KiaClusterProperties.EST_TYPE, 0)
        if (remainMeters != null && remainMeters in 0L until 65_535_000L) {
            val (u, o, n) = kiaRouteDistance(remainMeters.toInt())
            writer.setInt(KiaClusterProperties.EST_UNIT, u)
            writer.setInt(KiaClusterProperties.EST_OVER, o)
            writer.setInt(KiaClusterProperties.EST_UNDER, n)
        } else {
            writer.setInt(KiaClusterProperties.EST_UNIT, 15)
            writer.setInt(KiaClusterProperties.EST_OVER, 0xFFFF)
            writer.setInt(KiaClusterProperties.EST_UNDER, 15)
        }
        val cal = Calendar.getInstance().apply { timeInMillis = etaEpochSeconds * 1000L }
        writer.setInt(KiaClusterProperties.EST_HOUR, cal.get(Calendar.HOUR_OF_DAY))
        writer.setInt(KiaClusterProperties.EST_MIN, cal.get(Calendar.MINUTE))
        writer.setInt(KiaClusterProperties.EST_FORMAT, 2)     // 24 小时制
        writer.setInt(KiaClusterProperties.EST_TIME_TYPE, 1)  // ETA 时刻
    }

    private companion object {
        /** 无隧道时的距离哨兵值（固件常量 0x3FE）。 */
        const val TUNNEL_SENTINEL = 1022
    }
}
