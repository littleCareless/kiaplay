package com.shilapi.xcertplay.hud

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** 记录写入的假 writer。 */
private class FakeKiaWriter : KiaPropertyWriter {
    val calls = mutableListOf<Int>()
    val ints = LinkedHashMap<Int, Int>()
    val strings = LinkedHashMap<Int, String>()
    var lastTp: Pair<Int, ByteArray>? = null
    val bytes = LinkedHashMap<Int, ByteArray>()
    override fun setInt(propertyId: Int, value: Int): Boolean { calls.add(propertyId); ints[propertyId] = value; return true }
    override fun setString(propertyId: Int, value: String): Boolean { strings[propertyId] = value; return true }
    override fun sendTp(tpId: Int, payload: ByteArray): Boolean { calls.add(tpId); lastTp = tpId to payload; return true }
    override fun setBytes(propertyId: Int, value: ByteArray): Boolean { bytes[propertyId] = value; return true }
}

class KiaClusterOutputTest {
    private val writer = FakeKiaWriter()
    private val output = KiaClusterOutput(writer)

    @Test fun firmwareOrderAndWarningRounding() {
        output.update(KiaClusterGuidance(KiaMcanTable.LEFT, 25, "", 3299L, 1704067200L, "测试"))
        assertEquals(listOf(557869113, 557869107, 557869106, 557869105, 557869108,
            557869109, 557869112, 557869111, 1179), writer.calls.takeLast(9))
        output.updateWarningDistance(1950)
        assertEquals(2, writer.ints[KiaClusterProperties.WARN_DIST_OVER])
        assertEquals(0, writer.ints[KiaClusterProperties.WARN_DIST_UNDER])
        output.updateSpeedLimit(60)
        assertEquals(listOf(557869097, 557869096, 557869095, 557869104), writer.calls.takeLast(4))
    }

    @Test fun routeDistanceMatchesFirmwareExceptSafeOneKilometer() {
        for ((meters, over, under) in listOf(
            Triple(1000, 1, 0), Triple(1049, 1, 0), Triple(1050, 1, 1),
            Triple(1950, 2, 0), Triple(3299, 3, 3), Triple(99999, 100, 0),
            Triple(100000, 100, 0), Triple(100999, 100, 0), Triple(65534999, 65534, 0),
        )) {
            output.update(KiaClusterGuidance(KiaMcanTable.LEFT, meters, "", meters.toLong(), 1_793_440_100))
            assertEquals(over, writer.ints[KiaClusterProperties.TBT_DIST_OVER])
            assertEquals(under, writer.ints[KiaClusterProperties.TBT_DIST_UNDER])
            assertEquals(over, writer.ints[KiaClusterProperties.EST_OVER])
            assertEquals(under, writer.ints[KiaClusterProperties.EST_UNDER])
        }
    }

    @Test fun `米级距离写 OVER 米数且 SCALE 为 0`() {
        output.update(KiaClusterGuidance(mcan = KiaMcanTable.LEFT, distanceMeters = 350, road = "长白山东路"))
        assertEquals(0, writer.ints[KiaClusterProperties.TBT_SCALE])
        assertEquals(350, writer.ints[KiaClusterProperties.TBT_DIST_OVER])
        assertEquals(0, writer.ints[KiaClusterProperties.TBT_DIST_UNDER])
        assertEquals(KiaMcanTable.LEFT, writer.ints[KiaClusterProperties.TBT_DISP_TYPE])
        assertEquals(1, writer.ints[KiaClusterProperties.NAVI_STATUS])
    }

    @Test fun `公里级距离写整数公里与十分位`() {
        output.update(KiaClusterGuidance(mcan = KiaMcanTable.RIGHT, distanceMeters = 7394))
        assertEquals(1, writer.ints[KiaClusterProperties.TBT_SCALE])
        assertEquals(7, writer.ints[KiaClusterProperties.TBT_DIST_OVER])
        assertEquals(4, writer.ints[KiaClusterProperties.TBT_DIST_UNDER])
    }

    @Test fun `转向码绝不写到 TBT_DIRECTION`() {
        output.update(KiaClusterGuidance(mcan = KiaMcanTable.U_TURN, distanceMeters = 10))
        assertFalse(writer.ints.containsKey(KiaClusterProperties.TBT_DIRECTION))
    }

    @Test fun `内容不变时不重复写`() {
        val g = KiaClusterGuidance(KiaMcanTable.STRAIGHT, 120, "a")
        assertTrue(output.update(g))
        assertFalse("第二次相同内容不应再写", output.update(g))
    }

    @Test fun `结束用中性码 0x08 并清空路名`() {
        output.update(KiaClusterGuidance(KiaMcanTable.LEFT, 500, "某路"))
        assertTrue(output.active)
        assertTrue(output.stop())
        assertEquals(KiaMcanTable.NONE, writer.ints[KiaClusterProperties.TBT_DISP_TYPE])
        assertEquals(1, writer.ints[KiaClusterProperties.NAVI_STATUS])
        assertEquals(1, writer.ints[KiaClusterProperties.NAVI_APPLIED])
        assertFalse(writer.ints.keys.any { it in 0x21406831..0x21406839 })
        assertTrue(writer.strings.isEmpty())
        assertFalse(output.active)
    }

    @Test fun roadAndInvalidEtaNeverProduceDestinationOrEstimate() {
        for (eta in listOf(null, 0L, -1L, 1_793_440_100_000L, Long.MAX_VALUE)) {
            output.update(KiaClusterGuidance(KiaMcanTable.LEFT, 100, "道路", 1000, eta), force = true)
        }
        assertNull(writer.lastTp)
        assertTrue(writer.strings.isEmpty())
        assertFalse(writer.ints.containsKey(KiaClusterProperties.TBT_SIDE_STREET))
        assertFalse(writer.ints.keys.any { it in 0x21406831..0x21406839 })
    }

    @Test fun `有时间但缺距离时写无效标记而不是 0`() {
        output.update(KiaClusterGuidance(KiaMcanTable.LEFT, 100, arrivalEpochSeconds = 1_793_440_100))
        assertEquals(15, writer.ints[KiaClusterProperties.EST_UNIT])
        assertEquals(0xFFFF, writer.ints[KiaClusterProperties.EST_OVER])
        assertEquals(15, writer.ints[KiaClusterProperties.EST_UNDER])
    }

    @Test fun `有到达时间时写时分与24小时制`() {
        output.update(KiaClusterGuidance(KiaMcanTable.LEFT, 100, "", 5200, 1_793_440_100))
        assertEquals(1, writer.ints[KiaClusterProperties.EST_UNIT])
        assertEquals(5, writer.ints[KiaClusterProperties.EST_OVER])
        assertEquals(2, writer.ints[KiaClusterProperties.EST_UNDER])
        assertEquals(2, writer.ints[KiaClusterProperties.EST_FORMAT])
        assertEquals(1, writer.ints[KiaClusterProperties.EST_TIME_TYPE])
        assertTrue(writer.ints.containsKey(KiaClusterProperties.EST_HOUR))
        writer.ints.clear()
        output.stop()
        assertEquals(0, writer.ints[KiaClusterProperties.EST_TIME_TYPE])
        assertFalse(writer.ints.containsKey(KiaClusterProperties.EST_FORMAT))
    }

    @Test fun `TP 标题帧带 0xF4 与 UTF-16BE 目的地`() {
        output.update(KiaClusterGuidance(KiaMcanTable.LEFT, 100, "A路", destination = "车站"))
        val (id, payload) = writer.lastTp!!
        assertEquals(KiaClusterProperties.TP_ID_TX_CLU_NAVI, id)
        assertEquals(0xF4, payload[0].toInt() and 0xFF)
        assertArrayEquals("车站".toByteArray(Charsets.UTF_16BE), payload.copyOfRange(2, payload.size))
    }

    // ── 平台类 NavigationCluster 其余能力（字节码复刻）

    @Test fun `无隧道时距离写 1022 哨兵`() {
        output.updateTunnel(isTunnel = false, remainDistanceMeters = 0)
        assertEquals(1022, writer.ints[KiaClusterProperties.NAVI_TUNNEL_DISTANCE])
        assertEquals(0, writer.ints[KiaClusterProperties.NAVI_TUNNEL_EXIST])
    }

    @Test fun `隧道内用实际距离`() {
        output.updateTunnel(isTunnel = true, remainDistanceMeters = 800, roadClass = 3)
        assertEquals(800, writer.ints[KiaClusterProperties.NAVI_TUNNEL_DISTANCE])
        assertEquals(1, writer.ints[KiaClusterProperties.NAVI_TUNNEL_EXIST])
        assertEquals(3, writer.ints[KiaClusterProperties.NAVI_TUNNEL_ROAD_CLASS])
    }

    @Test fun `隧道距离超范围回落到哨兵`() {
        output.updateTunnel(isTunnel = true, remainDistanceMeters = 5000)
        assertEquals(1022, writer.ints[KiaClusterProperties.NAVI_TUNNEL_DISTANCE])
    }

    @Test fun `罗盘按固件口径量化_写 TBT_DIRECTION`() {
        output.updateCompass(0f);    assertEquals(null, writer.ints[KiaClusterProperties.TBT_DIRECTION])
        output.updateCompass(360f);  assertEquals(null, writer.ints[KiaClusterProperties.TBT_DIRECTION])
        output.updateCompass(22.5f); assertEquals(45, writer.ints[KiaClusterProperties.TBT_DIRECTION])
        output.updateCompass(90f);   assertEquals(36, writer.ints[KiaClusterProperties.TBT_DIRECTION])
        output.updateCompass(180f);  assertEquals(24, writer.ints[KiaClusterProperties.TBT_DIRECTION])
        output.updateCompass(350f);  assertEquals(0, writer.ints[KiaClusterProperties.TBT_DIRECTION])
        // 绝不能写到 CLU_AZIMUTH 之类的历史属性
        assertFalse(writer.ints.containsKey(557869110))
    }

    @Test fun `ADAS 帧按帧号落到对应属性`() {
        val payload = byteArrayOf(1, 2, 3, 4)
        assertTrue(output.sendAdasFrame(202, payload))
        assertArrayEquals(payload, writer.bytes[KiaClusterProperties.ADAS_SEGMENT])
        assertTrue(output.sendAdasFrame(206, payload))
        assertArrayEquals(payload, writer.bytes[KiaClusterProperties.ADAS_META])
        assertTrue(output.sendAdasFrame(458, payload))
        assertArrayEquals(payload, writer.bytes[KiaClusterProperties.ADAS_POSITION])
        assertFalse("未知帧号不应写入", output.sendAdasFrame(999, payload))
    }

    @Test fun `限速与警示位写入`() {
        output.updateSpeedLimit(80, unit = 0, type = 1)
        assertEquals(80, writer.ints[KiaClusterProperties.SPEED_LIMIT])
        assertTrue(output.updateWarnings(overSpeed = true, nonSpeedTrap = false, curveWarning = true))
        assertEquals(1, writer.ints[KiaClusterProperties.OVER_SPEED_ALARM])
        assertEquals(0, writer.ints[KiaClusterProperties.NON_SPEED_TRAP])
        assertEquals(1, writer.ints[KiaClusterProperties.CURVE_WARNING])
    }

    @Test fun `警示距离按公里米拆分`() {
        output.updateWarningDistance(1500)
        assertEquals(1, writer.ints[KiaClusterProperties.WARN_DIST_SCALE])
        assertEquals(1, writer.ints[KiaClusterProperties.WARN_DIST_OVER])
        assertEquals(5, writer.ints[KiaClusterProperties.WARN_DIST_UNDER])
    }

    @Test fun `结束导航时隧道与警示一起收掉`() {
        output.update(KiaClusterGuidance(KiaMcanTable.LEFT, 300, "某隧道"))   // stop() 只在指引生效时动作
        output.updateTunnel(true, 300)
        output.updateWarnings(true, true, true)
        output.stop()
        assertEquals(1022, writer.ints[KiaClusterProperties.NAVI_TUNNEL_DISTANCE])
        assertEquals(0, writer.ints[KiaClusterProperties.NAVI_TUNNEL_EXIST])
        assertEquals(0, writer.ints[KiaClusterProperties.OVER_SPEED_ALARM])
    }
}
