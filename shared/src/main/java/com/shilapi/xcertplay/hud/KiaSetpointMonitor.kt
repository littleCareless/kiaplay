package com.shilapi.xcertplay.hud

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit

/** One Humax subscription for both zones, shared by the foreground panel and authenticated CAF sessions. */
internal object KiaSetpointMonitor {
    const val PROPERTY = 0x25402001
    private const val MONITOR = "/vendor/bin/vhal_prop_monitor"
    private val event = Regex("""####\s+prop\s*=\s*\[(\d+)]\s*,\s*area\s*=\s*\[(\d+)]\s*,\s*value\s*=\s*\[(-?\d+)]""")
    private data class Sample(val raw: Float, val time: Long)
    private val samples = mutableMapOf<Int, Sample>()
    private var clients = 0
    private var generation = 0L
    private var process: Process? = null

    internal fun parse(line: String): Pair<Int, Float>? {
        val groups = event.find(line)?.groupValues ?: return null
        if (groups[1].toIntOrNull() != PROPERTY) return null
        val area = groups[2].toIntOrNull()?.takeIf { it == 1 || it == 4 } ?: return null
        return area to (groups[3].toIntOrNull()?.toFloat() ?: return null)
    }

    @Synchronized fun open(): Closeable? {
        if (!KiaVhalReader.monitorAvailable()) return null
        if (++clients == 1) {
            val epoch = ++generation
            Thread({ listen(epoch) }, "kia-temperature-rx").apply { isDaemon = true; start() }
        }
        val released = AtomicBoolean()
        return Closeable { if (released.compareAndSet(false, true)) release() }
    }

    @Synchronized private fun release() {
        if (--clients == 0) {
            generation++
            process?.destroy()
            process = null
            samples.clear()
        }
    }

    private fun listen(epoch: Long) {
        var active: Process? = null
        try {
            val child = ProcessBuilder(MONITOR, PROPERTY.toString()).redirectErrorStream(true).start()
            active = child
            synchronized(this) {
                if (generation != epoch) return
                process = child
            }
            child.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val (area, raw) = parse(line) ?: continue
                    synchronized(this) {
                        if (generation != epoch) return
                        samples[area] = Sample(raw, System.nanoTime())
                    }
                }
            }
        } catch (_: IOException) {
            // Direct per-zone reads continue when the vendor binary is absent or denied.
        } catch (_: SecurityException) {
        } finally {
            active?.destroy()
            synchronized(this) {
                if (generation == epoch) { process = null; samples.clear() }
            }
        }
    }

    fun read(area: Int, fallback: () -> Float?): Float? {
        val before = synchronized(this) { samples[area] }
        if (before != null && System.nanoTime() - before.time < TimeUnit.SECONDS.toNanos(2)) return before.raw
        val polled = fallback()
        // An event can arrive while the synchronous first read is in flight.
        return synchronized(this) { samples[area]?.takeUnless { it === before }?.raw ?: polled }
    }
}
