package com.shilapi.xcertplay.hud

import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class LatestKiaGuidanceWorkerTest {
    private val tasks = ArrayDeque<Runnable>()
    private val executor = Executor { tasks.add(it) }
    private fun run() { while (tasks.isNotEmpty()) tasks.removeFirst().run() }
    private fun g(meters: Int) = KiaClusterGuidance(KiaMcanTable.LEFT, meters)
    @Test fun hundredsOfParsedSnapshotsProduceOnlyTheNewestPendingDistance() {
        val seen = mutableListOf<Int>()
        val worker = LatestKiaGuidanceWorker({ value, _, _ -> seen += value!!.distanceMeters }, {}, executor)
        for (distance in 300 downTo 1) worker.offer(g(distance))
        assertEquals(1, tasks.size)
        run()
        assertEquals(listOf(1), seen)
        assertTrue(worker.report().contains("merged=299"))
    }
    @Test fun inFlightWorkIsCancelledAndClearPrecedesTheNextRoute() {
        val seen = mutableListOf<String>()
        lateinit var worker: LatestKiaGuidanceWorker
        worker = LatestKiaGuidanceWorker({ value, _, current ->
            val d = value!!.distanceMeters
            seen += "start:$d"
            if (d == 100) {
                worker.stop()
                worker.offer(g(200))
                worker.offer(g(300))
                assertFalse(current())
            }
            if (current()) seen += "finish:$d"
        }, { seen += "clear" }, executor)
        worker.offer(g(100))
        run()
        assertEquals(listOf("start:100", "clear", "start:300", "finish:300"), seen)
    }
    @Test fun maintenanceIsNotStarvedByFreshSnapshots() {
        val ticks = mutableListOf<Boolean>()
        val worker = LatestKiaGuidanceWorker({ _, tick, _ -> ticks += tick }, {}, executor)
        worker.offer(g(80))
        worker.offer(g(80), tick = true)
        run()
        worker.offer(g(80), tick = true)
        run()
        assertEquals(listOf(true, true), ticks)
    }
    @Test fun stopDiscardsPendingRouteAndLateClearNeverFollowsANewRoute() {
        val seen = mutableListOf<String>()
        val worker = LatestKiaGuidanceWorker({ value, _, _ -> seen += "g:${value?.distanceMeters}" }, { seen += "clear" }, executor)
        worker.offer(g(100))
        worker.stop()
        worker.offer(g(80))
        run()
        assertEquals(listOf("clear", "g:80"), seen)
    }
}
