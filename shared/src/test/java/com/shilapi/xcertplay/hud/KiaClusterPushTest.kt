package com.shilapi.xcertplay.hud

import org.junit.Assert.*
import org.junit.Test

/** Record the actual property/TP calls: a transient navigation-off must not hide in final values. */
class KiaClusterPushTest {
    private class Recorder : KiaPropertyWriter {
        var failedId: Int? = null
        var failTitle = false
        val ints = mutableListOf<Pair<Int, Int>>()
        val strings = mutableListOf<Pair<Int, String>>()
        val tp = mutableListOf<ByteArray>()
        override fun setInt(propertyId: Int, value: Int): Boolean { ints += propertyId to value; return propertyId != failedId }
        override fun setString(propertyId: Int, value: String): Boolean { strings += propertyId to value; return true }
        override fun setBytes(propertyId: Int, value: ByteArray) = true
        override fun sendTp(tpId: Int, payload: ByteArray): Boolean { tp += payload.copyOf(); return !failTitle }
        fun reset() { ints.clear(); strings.clear(); tp.clear() }
    }
    private val writer = Recorder()
    private val output = KiaClusterOutput(writer)
    private val push = KiaClusterPush(output)
    private val first = KiaClusterGuidance(KiaMcanTable.LEFT, 350, "第一条路", 5200, 1_793_440_100, destination = "车站")
    private val clear = byteArrayOf(0xf4.toByte(), 0, 0, 0)

    @Test fun roadChangesDoNotOverwriteDestination() {
        push.publish(first)
        writer.reset()
        push.publish(first.copy(road = "新路"))
        assertTrue(writer.strings.isEmpty())
        assertTrue(writer.tp.isEmpty())
        push.publish(first.copy(destination = "机场"))
        assertArrayEquals(KiaTpText.destination(0, "机场"), writer.tp.single())
    }

    @Test fun fiveSecondKeepaliveNeverWritesNavigationOffOrEmptyTitle() {
        push.publish(first)
        writer.reset()
        repeat(15) { push.tick(first) }
        assertEquals(3, writer.ints.count { it == KiaClusterProperties.NAVI_STATUS to 1 })
        assertFalse(writer.ints.any { it == KiaClusterProperties.NAVI_STATUS to 0 })
        assertFalse(writer.ints.any { it == KiaClusterProperties.NAVI_APPLIED to 0 })
        assertFalse(writer.ints.any { it == KiaClusterProperties.TBT_DISP_TYPE to KiaMcanTable.NONE })
        assertEquals(3, writer.tp.size)
        assertTrue(writer.tp.all { it.contentEquals(KiaTpText.destination(0, first.destination!!)) })
        assertTrue(output.active)
    }

    @Test fun successfulEndClearsOwnedFieldsOnce() {
        push.publish(first)
        writer.reset()
        assertTrue(push.stop())
        repeat(8) { push.tick(null) }
        assertEquals(1, writer.ints.count { it == KiaClusterProperties.TBT_DISP_TYPE to KiaMcanTable.NONE })
        assertFalse(writer.ints.any { it == KiaClusterProperties.NAVI_STATUS to 0 || it == KiaClusterProperties.NAVI_APPLIED to 0 })
        for (id in listOf(KiaClusterProperties.TBT_DIST_OVER, KiaClusterProperties.TBT_DIST_UNDER,
            KiaClusterProperties.TBT_SCALE))
            assertEquals(1, writer.ints.count { it == id to 0 })
        // A successful ETA reset is not repeated over another navigation app.
        for (id in listOf(KiaClusterProperties.EST_HOUR, KiaClusterProperties.EST_MIN,
            KiaClusterProperties.EST_TIME_TYPE))
            assertEquals(1, writer.ints.count { it == id to 0 })
        assertTrue(writer.strings.isEmpty())
        assertEquals(1, writer.tp.size)
        writer.tp.forEach { assertArrayEquals(clear, it) }
        assertFalse(output.active)
    }

    @Test fun missingTitleAndUnusedSignalsAreNeverCleared() {
        push.publish(first.copy(destination = null))
        writer.reset()
        push.stop()
        repeat(5) { push.tick(null) }
        assertTrue(writer.tp.isEmpty())
        assertFalse(writer.ints.any { it.first in setOf(KiaClusterProperties.NAVI_TUNNEL_DISTANCE,
            KiaClusterProperties.NON_SPEED_TRAP, KiaClusterProperties.SPEED_LIMIT) })
    }

    @Test fun onlyFailedFieldRetriesAndBudgetIsBounded() {
        push.publish(first)
        writer.failedId = KiaClusterProperties.EST_UNIT
        push.stop()
        writer.reset()
        repeat(8) { push.tick(null) }
        assertEquals(List(3) { KiaClusterProperties.EST_UNIT to 15 }, writer.ints)
        assertTrue(writer.tp.isEmpty())
        assertFalse(output.cleanupPending)
    }

    @Test fun directTitleIsTrackedAndOnlyItsFailureRetries() {
        push.publish(first.copy(destination = null))
        output.updateDestination(0, "测试")
        writer.failTitle = true
        push.stop()
        writer.reset()
        writer.failTitle = false
        repeat(5) { push.tick(null) }
        assertArrayEquals(clear, writer.tp.single())
        assertTrue(writer.ints.isEmpty())
    }

    @Test fun aNewRouteCancelsAllOldClearRetries() {
        push.publish(first)
        writer.failTitle = true
        push.stop()
        writer.failTitle = false
        val next = first.copy(mcan = KiaMcanTable.RIGHT, road = "新路线", destination = "机场", distanceMeters = 100)
        push.publish(next)
        writer.reset()
        repeat(10) { push.tick(next) }
        assertTrue(output.active)
        assertFalse(writer.ints.any { it == KiaClusterProperties.NAVI_STATUS to 0 })
        assertEquals(2, writer.tp.size)
        writer.tp.forEach { assertArrayEquals(KiaTpText.destination(0, next.destination!!), it) }
    }

    @Test fun unchangedRouteRestoredBeforeNextTickIsNotErasedByOldEnd() {
        push.publish(first)
        push.stop()
        push.publish(first)
        writer.reset()
        repeat(5) { push.tick(first) }
        assertEquals(listOf(KiaClusterProperties.NAVI_STATUS to 1),
            writer.ints.filter { it.first == KiaClusterProperties.NAVI_STATUS })
        assertTrue(output.active)
    }

    @Test fun aMissingEtaDoesNotSendMidnight() {
        push.publish(first)
        writer.reset()
        push.publish(first.copy(arrivalEpochSeconds = null))
        repeat(5) { push.tick(first.copy(arrivalEpochSeconds = null)) }
        assertFalse(writer.ints.any { it.first in 0x21406831..0x21406839 })
        assertFalse(writer.ints.contains(KiaClusterProperties.NAVI_STATUS to 0))
    }

    @Test fun staleGuidanceEndsOnceAndCannotBeResurrectedByKeepalive() {
        var now = 0L
        val route = KiaClusterPush.route(nanoTime = { now })
        route.accept(0x5202, byteArrayOf(0,6,0,1,0,7, 0,5,0,3,1))
        route.accept(0x5201, byteArrayOf(0,5,0,1,1, 0,8,0,10,0,0,0,100, 0,6,0,13,0,7))
        fun current() = route.currentApple()?.let {
            KiaClusterGuidance(KiaMcanTable.mcan(it.type), it.distanceMeters, it.road)
        }
        push.publish(checkNotNull(current()))
        repeat(119) { now += 1_000_000_000; push.tick(current()) }
        assertTrue(output.active)
        writer.reset()
        repeat(12) { now += 1_000_000_000; push.tick(current()) }
        assertFalse(output.active)
        assertEquals(1, writer.ints.count { it == KiaClusterProperties.TBT_DISP_TYPE to KiaMcanTable.NONE })
        assertFalse(writer.ints.any { it == KiaClusterProperties.NAVI_STATUS to 0 || it == KiaClusterProperties.NAVI_APPLIED to 0 })
        assertFalse(writer.ints.contains(KiaClusterProperties.NAVI_STATUS to 1))
    }

    @Test fun aBriefEmptyManeuverListDuringRerouteDoesNotBlankTheCluster() {
        var now = 0L
        val route = KiaClusterPush.route { now }
        route.accept(0x5202, byteArrayOf(0,6,0,1,0,7, 0,5,0,3,1))
        val guidance = byteArrayOf(0,5,0,1,1, 0,8,0,10,0,0,0,100, 0,6,0,13,0,7)
        route.accept(0x5201,guidance)
        fun current() = route.currentApple()?.let {
            KiaClusterGuidance(KiaMcanTable.mcan(it.type),it.distanceMeters,it.road)
        }
        push.publish(checkNotNull(current()))
        writer.reset()
        route.accept(0x5201,byteArrayOf(0,5,0,1,5, 0,4,0,13))
        repeat(6) { now += 1_000_000_000;push.tick(current()) }
        assertTrue(output.active)
        route.accept(0x5201,guidance)
        push.publish(checkNotNull(current()))
        assertFalse(writer.ints.contains(KiaClusterProperties.NAVI_STATUS to 0))
    }
}
