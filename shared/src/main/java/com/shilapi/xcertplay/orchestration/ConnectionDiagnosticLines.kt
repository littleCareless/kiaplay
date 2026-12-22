package com.shilapi.xcertplay.orchestration

/**
 * Formatters for CONNECTION_DIAGNOSTIC report lines.
 *
 * Ported incrementally from DiPlay (P0-3): only the wired NCM lines live here so far;
 * the remaining upstream formatters arrive with the diagnostics work (P0-8).
 */
object ConnectionDiagnosticLines {

    /**
     * One window of wired USB network traffic (NcmLinkStats), about every five seconds while frames move (#1177).
     * `out` is KiaPlay to the iPhone: frames the link took and their bytes, frames it did not take (`outDropped`
     * counts every such write, one that timed out or one that failed, not only the 2 s timeouts), the longest
     * bulk OUT write and the time spent in all of them. `in` is the iPhone to KiaPlay: bulk IN completions and
     * their bytes, frames handed on, and the longest wait between completions. The times are wall time on the
     * pump threads, so a pump that waits for the CPU reads the same as a slow link.
     */
    fun ncmLinkStats(
        outFrames: Int,
        outBytes: Long,
        outDropped: Int,
        outWriteMaxMs: Long,
        outWriteTotalMs: Long,
        inReads: Int,
        inBytes: Long,
        inFrames: Int,
        inGapMaxMs: Long,
        windowMs: Long,
    ): String =
        "NCM link stats outFrames=$outFrames outBytes=$outBytes outDropped=$outDropped " +
            "outWriteMaxMs=$outWriteMaxMs outWriteTotalMs=$outWriteTotalMs inReads=$inReads inBytes=$inBytes " +
            "inFrames=$inFrames inGapMaxMs=$inGapMaxMs windowMs=$windowMs"

    /**
     * One line from each wired USB network pump thread ([pump] is `in` or `out`) when it starts (#1177): the
     * scheduling priority the thread really has after it asked for audio priority, read back on that thread
     * (-16 is audio priority, 0 the default; `unknown` when the read failed), and the class of the exception
     * when Android refused the raise.
     */
    fun ncmPumpPriority(pump: String, nice: Int?, refused: String? = null): String =
        "NCM pump priority pump=$pump nice=${nice ?: "unknown"}" + (refused?.let { " refused=$it" } ?: "")

    /**
     * One of the first notifications of the iPhone's wired USB network function, as KiaPlay read it (#889): its
     * number on this connection, its size, the CDC notification [code] and [value] (code 0x0 with value 1 says the
     * network is connected, 0x2a gives its speed; `unknown` when it is too short to have them), and the time since
     * KiaPlay opened the USB network bridge.
     */
    fun ncmStatusNotification(number: Int, bytes: Int, code: Int?, value: Int?, sinceBridgeMs: Long): String =
        "NCM status notification number=$number bytes=$bytes " +
            "code=${code?.let { "0x" + it.toString(16) } ?: "unknown"} value=${value ?: "unknown"} " +
            "sinceBridgeMs=$sinceBridgeMs"

    /**
     * When the iPhone took KiaPlay's first frame on the wired USB network, or that it had taken none when KiaPlay
     * closed the bridge (#889). [droppedFrames] counts the frames it did not take before that: 0 on a link that never
     * opened means KiaPlay had nothing to send yet, and 0 on an opened one that it may have been open earlier.
     * [statusReads] and [statusNotifications] count the reads of the status endpoint and the notifications they
     * brought until then, so a report shows whether the link waited for them. [statusInterval] is the endpoint's raw
     * bInterval: at high speed 11 means a poll every 128 ms.
     */
    fun ncmLinkOpening(
        opened: Boolean,
        sinceBridgeMs: Long,
        droppedFrames: Int,
        statusReads: Int,
        statusNotifications: Int,
        statusInterval: Int,
    ): String =
        "NCM bulk-out opened=$opened sinceBridgeMs=$sinceBridgeMs droppedFrames=$droppedFrames " +
            "statusReads=$statusReads statusNotifications=$statusNotifications statusInterval=$statusInterval"
}
