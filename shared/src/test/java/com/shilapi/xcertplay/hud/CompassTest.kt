package com.shilapi.xcertplay.hud

import android.location.Location
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 罗盘量化与「车机 GPS bearing -> 仪表」链路的回归护栏。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class CompassTest {

    @After fun reset() = CarCompassSource.resetForTest()

    @Test fun `量化按反汇编口径_16 扇区步进 3`() {
        assertNull("0° 被固件守卫掉，不写属性", CompassQuant.azimuthOf(0f))
        assertNull("360° 同上", CompassQuant.azimuthOf(360f))
        assertNull("负角不行", CompassQuant.azimuthOf(-10f))
        assertNull("NaN 不行", CompassQuant.azimuthOf(Float.NaN))

        // 正北两侧都归 0
        assertEquals(0, CompassQuant.azimuthOf(5f))
        assertEquals(0, CompassQuant.azimuthOf(350f))
        assertEquals(0, CompassQuant.azimuthOf(348.75f))

        // 360-dir 逆时针 + 半扇区对齐，再乘 3
        assertEquals(36, CompassQuant.azimuthOf(90f))    // (270+11.25)/22.5 = 12.5 -> 12 -> 36
        assertEquals(24, CompassQuant.azimuthOf(180f))   // (180+11.25)/22.5 =  8.5 ->  8 -> 24
        assertEquals(12, CompassQuant.azimuthOf(270f))   // ( 90+11.25)/22.5 =  4.5 ->  4 -> 12
        assertEquals(42, CompassQuant.azimuthOf(45f))    // (315+11.25)/22.5 = 14.5 -> 14 -> 42
    }

    @Test fun `值域只可能是 0 到 45 的 3 的倍数`() {
        val allowed = (0..15).map { it * 3 }.toSet()
        var deg = 0.5f
        while (deg < 359.5f) {
            val az = CompassQuant.azimuthOf(deg)
            if (az != null) assertEquals("dir=$deg -> $az 不在值域内", true, az in allowed)
            deg += 1f
        }
    }

    private fun fix(bearing: Float): Location = Location("gps").apply {
        this.bearing = bearing
        accuracy = 5f
    }

    @Test fun `同一方位的连续定位只下发一次`() {
        val sent = mutableListOf<Float>()
        CarCompassSource.resetForTest { sent += it; true }

        CarCompassSource.onLocation(fix(90f))
        CarCompassSource.onLocation(fix(91f))     // 仍在 4 号扇区
        CarCompassSource.onLocation(fix(95f))
        assertEquals(1, sent.size)

        CarCompassSource.onLocation(fix(135f))    // 6 号扇区
        assertEquals(2, sent.size)
    }

    @Test fun `没有 bearing 的定位被跳过`() {
        val sent = mutableListOf<Float>()
        CarCompassSource.resetForTest { sent += it; true }
        val loc = Location("network").apply { accuracy = 100f }  // 不设 bearing
        CarCompassSource.onLocation(loc)
        CarCompassSource.onLocation(null)
        assertEquals(0, sent.size)
    }

    @Test fun `写入失败时不记账_下次同方位还会重试`() {
        var accept = false
        val sent = mutableListOf<Float>()
        CarCompassSource.resetForTest { sent += it; accept }

        CarCompassSource.onLocation(fix(90f))     // 失败
        CarCompassSource.onLocation(fix(91f))     // 仍会重试
        assertEquals(2, sent.size)

        accept = true
        CarCompassSource.onLocation(fix(92f))     // 这次成功
        assertEquals(3, sent.size)
        CarCompassSource.onLocation(fix(93f))     // 已记账，不再发
        assertEquals(3, sent.size)
    }

    @Test fun `复位后第一次定位会重新下发`() {
        val sent = mutableListOf<Float>()
        CarCompassSource.resetForTest { sent += it; true }
        CarCompassSource.onLocation(fix(90f))
        CarCompassSource.reset()
        CarCompassSource.onLocation(fix(90f))
        assertEquals(2, sent.size)
    }
}
