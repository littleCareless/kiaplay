package com.shilapi.xcertplay.hud

import org.junit.Assert.*
import org.junit.Test

class KiaClusterFastUpdateTest {
    private class Writer : KiaPropertyWriter {
        val ints = mutableListOf<Pair<Int, Int>>()
        var titles = 0
        var strings = 0
        var failAll = false
        var fail: Int? = null
        var failTitle = false
        var afterWrite: (() -> Unit)? = null
        override fun setInt(propertyId: Int, value: Int): Boolean {
            ints += propertyId to value
            afterWrite?.invoke()
            return !failAll && propertyId != fail
        }
        override fun setString(propertyId: Int, value: String): Boolean { strings++; return !failAll }
        override fun sendTp(tpId: Int, payload: ByteArray): Boolean { titles++; return !failAll && !failTitle }
        override fun setBytes(propertyId: Int, value: ByteArray) = true
        fun reset() { ints.clear(); titles = 0; strings = 0 }
    }
    private val first = KiaClusterGuidance(KiaMcanTable.LEFT, 80, "Road", 5000, 1_793_440_100, destination = "车站")
    @Test fun onlyDistanceIntegerChangesFrom80To79AndExplicitZeroIsPreserved() {
        val writer = Writer()
        val output = KiaClusterOutput(writer)
        output.update(first)
        writer.reset()
        assertTrue(output.update(first.copy(distanceMeters = 79)))
        assertEquals(listOf(KiaClusterProperties.TBT_DIST_OVER to 79), writer.ints)
        assertEquals(0, writer.titles)
        assertEquals(0, writer.strings)
        writer.reset()
        output.update(first.copy(distanceMeters = 0))
        assertEquals(listOf(KiaClusterProperties.TBT_DIST_OVER to 0), writer.ints)
    }
    @Test fun failedDistanceRemainsDirtyAndRetriesOnlyThatPropertyAfterBackoff() {
        val writer = Writer().apply { fail = KiaClusterProperties.TBT_DIST_OVER }
        var now = 0L
        val output = KiaClusterOutput(writer) { now }
        output.update(first)
        writer.reset()
        output.update(first)
        assertTrue(writer.ints.isEmpty()) // no rapid retry, successful fields stay cached
        now += 200_000_000L
        writer.fail = null
        assertTrue(output.update(first))
        assertEquals(listOf(KiaClusterProperties.TBT_DIST_OVER to 80), writer.ints)
        writer.reset()
        assertFalse(output.update(first))
        assertTrue(writer.ints.isEmpty())
    }
    @Test fun failedTitleIsRetriedWithoutRepeatingSuccessfulDistanceOrRoadWrites() {
        val writer = Writer().apply { failTitle = true }
        var now = 0L
        val output = KiaClusterOutput(writer) { now }
        output.update(first)
        writer.reset()
        now += 200_000_000L
        writer.failTitle = false
        output.update(first)
        assertTrue(writer.ints.isEmpty())
        assertEquals(0, writer.strings)
        assertEquals(1, writer.titles)
    }
    @Test fun supersededBatchStopsBetweenToolCallsAndNextSnapshotFinishes() {
        val writer = Writer()
        val output = KiaClusterOutput(writer)
        var current = true
        writer.afterWrite = { current = false }
        output.update(first, current = { current })
        assertEquals(1, writer.ints.size)
        assertEquals(0, writer.titles)
        writer.afterWrite = null
        writer.reset()
        output.update(first.copy(mcan = KiaMcanTable.RIGHT, distanceMeters = 10))
        assertTrue(writer.ints.contains(KiaClusterProperties.TBT_DISP_TYPE to KiaMcanTable.RIGHT))
        assertFalse(writer.ints.contains(KiaClusterProperties.TBT_DISP_TYPE to KiaMcanTable.LEFT))
        assertTrue(writer.ints.contains(KiaClusterProperties.TBT_DIST_OVER to 10))
        assertEquals(1, writer.titles)
    }
    @Test fun encodedEquivalentDistancesDoNotSuppressTheKeepaliveForever() {
        val writer = Writer()
        val push = KiaClusterPush(KiaClusterOutput(writer))
        push.publish(first.copy(distanceMeters = 1100))
        writer.reset()
        repeat(5) {
            val guidance = first.copy(distanceMeters = 1110 + it)
            push.publish(guidance)
            push.tick(guidance)
        }
        assertEquals(1, writer.ints.count { it == KiaClusterProperties.NAVI_STATUS to 1 })
        assertEquals(1, writer.titles)
    }
    @Test fun unitBoundaryKeepsAllDistanceFieldsAndEndClearsImmediatelyDespiteRetryBackoff() {
        val writer = Writer()
        val output = KiaClusterOutput(writer)
        output.update(first.copy(distanceMeters = 999))
        writer.reset()
        output.update(first.copy(distanceMeters = 1100))
        assertEquals(listOf(KiaClusterProperties.TBT_DIST_OVER to 1,
            KiaClusterProperties.TBT_DIST_UNDER to 1, KiaClusterProperties.TBT_SCALE to 1), writer.ints)
        writer.fail = KiaClusterProperties.NAVI_STATUS
        output.update(first.copy(distanceMeters = 1101), force = true)
        writer.fail = null
        writer.reset()
        output.stop()
        assertTrue(writer.ints.contains(KiaClusterProperties.TBT_DISP_TYPE to KiaMcanTable.NONE))
        assertTrue(writer.ints.none { it == KiaClusterProperties.NAVI_STATUS to 0 })
        assertTrue(writer.ints.contains(KiaClusterProperties.TBT_DIST_OVER to 0))
    }
    @Test fun changingDistancesStillRefreshNavigationStatusPeriodically() {
        val writer = Writer()
        val push = KiaClusterPush(KiaClusterOutput(writer))
        push.publish(first)
        writer.reset()
        repeat(5) {
            val guidance = first.copy(distanceMeters = 79 - it)
            push.publish(guidance)
            push.tick(guidance)
        }
        assertEquals(1, writer.ints.count { it == KiaClusterProperties.NAVI_STATUS to 1 })
        assertEquals(1, writer.titles)
    }

    @Test fun fullKeepaliveHonorsFailureCooldownButEndAlwaysAttemptsClear() {
        val writer = Writer().apply { failAll = true }
        val output = KiaClusterOutput(writer) { 0L }
        output.update(first)
        writer.reset()
        assertFalse(output.update(first, force = true))
        assertTrue(writer.ints.isEmpty())
        assertEquals(0, writer.titles)
        assertEquals(0, writer.strings)
        output.stop()
        assertTrue(writer.ints.contains(KiaClusterProperties.TBT_DISP_TYPE to KiaMcanTable.NONE))
        assertTrue(writer.ints.none { it == KiaClusterProperties.NAVI_STATUS to 0 })
    }

}
