package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** vhal_prop_get 输出解析 + NSCC 探针去重的回归护栏。 */
class VhalReadAndNsccTest {

    @Test fun `解析整数输出`() {
        val out = "#### prop = [557875251], area = [0], value = [1]"
        assertEquals(1, KiaVhalReader.parseValue(out))
    }

    @Test fun `解析负数与浮点输出`() {
        assertEquals(-1, KiaVhalReader.parseValue("#### prop = [1], area = [0], value = [-1]"))
        assertEquals(3, KiaVhalReader.parseValue("#### prop = [1], area = [0], value = [3.000000]"))
        assertEquals(2, KiaVhalReader.parseValue("#### prop = [1], area = [0], value = [ 2 ]"))
    }

    @Test fun `没有 value 字段返回 null_不能当成 0`() {
        assertNull(KiaVhalReader.parseValue("Permission denied"))
        assertNull(KiaVhalReader.parseValue(""))
        assertNull(KiaVhalReader.parseValue(null))
        assertNull(KiaVhalReader.parseValue("#### prop = [557875251], area = [0]"))
    }

    @Test fun `NSCC 探针只在值变化时回调`() {
        NsccSource.stop()
        val values = mutableMapOf(
            NsccSource.P_HDA to 0,
            NsccSource.P_NSCC_CAMERA to 0,
            NsccSource.P_NSCC_CURVE to 1,
            NsccSource.P_NSCC to 0,
        )
        val changes = mutableListOf<Pair<Int, Int>>()
        fun read(prop: Int): Int? = values[prop]
        fun poll() = NsccSource.pollOnce(::read) { p, v -> changes += p to v }

        poll()   // 首轮：四个属性各首次读到
        assertEquals(4, changes.size)

        poll()   // 值都没变，不应产生任何回调
        assertEquals(4, changes.size)

        values[NsccSource.P_NSCC_CURVE] = 0
        poll()   // 弯道回 0，应有一条
        assertEquals(5, changes.size)
        assertEquals(NsccSource.P_NSCC_CURVE to 0, changes.last())

        changes.clear()
        NsccSource.pollOnce({ null }) { p, v -> changes += p to v }   // 读不到
        assertEquals("读不到不能当成 0 去覆盖", 0, changes.size)
        NsccSource.stop()
    }

    @Test fun `常量与固件属性表一致`() {
        assertEquals(557875241, NsccSource.P_NSCC_CAMERA)
        assertEquals(557875251, NsccSource.P_NSCC_CURVE)
        assertEquals(557875248, NsccSource.P_HDA)
        assertEquals(557875300, NsccSource.P_NSCC)
    }
}
