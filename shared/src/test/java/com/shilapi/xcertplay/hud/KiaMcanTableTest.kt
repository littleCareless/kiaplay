package com.shilapi.xcertplay.hud

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 仪表映射回归护栏。期望值全部来自真车实测：
 * 0x41=直行 0x42=右前方 0x43=右转 0x44=右后方 0x45=左后方 0x46=左转 0x47=左前方 0x48=掉头
 * 0x60..0x6b=环岛 12/1..11 点；0x08=无路线（中性码）
 */
class KiaMcanTableTest {
    @After fun reset() { KiaMcanTable.roundaboutExitOffset = 0 }

    @Test fun `基础转向按实测码表映射`() {
        assertEquals(KiaMcanTable.STRAIGHT, KiaMcanTable.mcan(0))
        assertEquals(KiaMcanTable.LEFT, KiaMcanTable.mcan(1))
        assertEquals(KiaMcanTable.RIGHT, KiaMcanTable.mcan(2))
        assertEquals(KiaMcanTable.STRAIGHT, KiaMcanTable.mcan(3))
        assertEquals(KiaMcanTable.U_TURN, KiaMcanTable.mcan(4))
        assertEquals(KiaMcanTable.SLIGHT_LEFT, KiaMcanTable.mcan(13))
        assertEquals(KiaMcanTable.SLIGHT_RIGHT, KiaMcanTable.mcan(14))
        assertEquals(KiaMcanTable.SHARP_LEFT, KiaMcanTable.mcan(47))
        assertEquals(KiaMcanTable.SHARP_RIGHT, KiaMcanTable.mcan(48))
    }

    @Test fun `环岛出口用时钟位而不是出口序号`() {
        assertEquals(0x63, KiaMcanTable.mcan(28))   // EXIT_1 -> 3 点
        assertEquals(0x60, KiaMcanTable.mcan(29))   // EXIT_2 -> 12 点
        assertEquals(0x69, KiaMcanTable.mcan(30))   // EXIT_3 -> 9 点
        assertEquals(0x66, KiaMcanTable.mcan(31))   // EXIT_4 -> 6 点
    }

    @Test fun `环岛回绕与进环岛都落回通用环岛位`() {
        assertEquals(KiaMcanTable.ROUNDABOUT, KiaMcanTable.mcan(46))  // EXIT_19
        assertEquals(KiaMcanTable.ROUNDABOUT, KiaMcanTable.mcan(6))
        assertEquals(KiaMcanTable.ROUNDABOUT, KiaMcanTable.mcan(7))
    }

    @Test fun `偏移量可切换以兼容盒子加一的编号`() {
        assertEquals(0x69, KiaMcanTable.mcan(30))
        KiaMcanTable.roundaboutExitOffset = -1
        assertEquals(0x69, KiaMcanTable.mcan(31))   // EXIT_4 减 1 后按第 3 个出口
        assertEquals(0x63, KiaMcanTable.mcan(29))   // EXIT_2 减 1 后按第 1 个出口
    }

    @Test fun `补过漏的枚举都有归宿`() {
        assertEquals(KiaMcanTable.FWY_EXIT, KiaMcanTable.mcan(8))    // OFF_RAMP
        assertEquals(KiaMcanTable.FERRY, KiaMcanTable.mcan(15))
        assertEquals(KiaMcanTable.FERRY, KiaMcanTable.mcan(16))
        assertEquals(KiaMcanTable.FERRY, KiaMcanTable.mcan(17))
        assertEquals(KiaMcanTable.DEST, KiaMcanTable.mcan(12))
    }

    @Test fun `0到53全枚举都有确定结果且不落中性码`() {
        for (type in 0..53) {
            assertNotEquals("type=$type 落到了中性码", KiaMcanTable.NONE, KiaMcanTable.mcan(type))
        }
        assertEquals(KiaMcanTable.NONE, KiaMcanTable.mcan(200))
    }

    @Test fun `转向码必须落在仪表认识的码位上`() {
        val known = buildSet {
            addAll(listOf(0x08, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x70, 0xa3, 0xb0))
            addAll(0x60..0x6b)
        }
        for (type in 0..53) {
            val code = KiaMcanTable.mcan(type)
            assertEquals("type=$type -> 0x%02x 不在词表内".format(code), true, code in known)
        }
    }
}
