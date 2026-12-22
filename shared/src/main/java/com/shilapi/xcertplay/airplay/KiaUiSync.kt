package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec

/** One authenticated UI Sync stream. Commands and their headers are bplists nested in an OPACK frame. */
internal class KiaUiSync(
    val choices: Choices = Choices(),
    private val log: (String) -> Unit = {},
) {
    // Share Choices with the replacement channel, or call reopen when reusing this instance.
    // Only manifest-backed selections are stored. Phone-originated changes do not trigger a request loop.
    class Choices {
        private var current = KiaThemeLayouts.cluster.values.first()
        private val palettes = mutableMapOf<String, String>()
        private var preference = 0L

        @Synchronized internal fun select(id: Any?, palette: Any?) {
            val layout = KiaThemeLayouts.cluster[id as? String] ?: return
            if (palette != null && (palette !is String || palette !in layout.palettes)) return
            current = layout
            if (palette is String) palettes[layout.id] = palette
        }

        @Synchronized internal fun appearance(preference: Long) {
            if (preference in 0L..2L) this.preference = preference
        }

        @Synchronized internal fun layoutRequest() = mapOf(
            "layoutID" to current.id, "paletteID" to (palettes[current.id] ?: current.defaultPalette),
            "appearanceMode" to if (preference == 1L) 0 else 1,
            "fadeInNewLayout" to true, "fadeOutOldLayout" to true,
            "activeComponents" to mapOf(current.mapZone to current.mapComponent),
        )
    }

    private class Panel {
        var session = 0L
        var next = 1L
        var received = 0L
        var ready = false
        var phoneId: Any? = null
        var resetHeader: ByteArray? = null
        var resetReply: List<ByteArray> = emptyList()
        var lastHeader: ByteArray? = null
        var lastReply: List<ByteArray> = emptyList()
    }

    private val panels = mutableMapOf<String, Panel>()
    @Synchronized fun reopen() = panels.clear()

    @Synchronized fun receive(message: ByteArray): List<ByteArray> {
        if (message.size !in 1..262144) return emptyList()
        return try {
            val frame = OpackCodec.decode(message) as? Map<*, *> ?: return emptyList()
            val display = frame["displayUUID"] as? String ?: return emptyList()
            if (display != KiaThemeLayouts.CLUSTER && display != KiaThemeLayouts.CENTER) return emptyList()
            val data = frame["data"] as? ByteArray ?: return emptyList()
            val header = BplistCodec.decode(data) as? Map<*, *> ?: return emptyList()
            handle(panels.getOrPut(display) { Panel() }, frame, display, data, header).also {
                if (it.isNotEmpty()) log("Kia UI sync display=$display type=${header["type"]} replies=${it.size}")
            }
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun handle(panel: Panel, frame: Map<*, *>, display: String, bytes: ByteArray,
        h: Map<*, *>): List<ByteArray> {
        val type = h["type"] as? Long ?: return emptyList()
        val ssn = h["ssn"] as? Long ?: return emptyList()
        val psn = h["psn"] as? Long ?: return emptyList()
        if (ssn < 0 || psn < 0) return emptyList()
        val id = h["id"]
        if (id != null && id !is String && id !is ByteArray) return emptyList()

        fun message(kind: Long, extra: Map<String, Any?> = emptyMap()): ByteArray {
            val header = mapOf("type" to kind, "ssn" to panel.session, "psn" to panel.next++,
                "asn" to panel.received) + extra
            return OpackCodec.encode(frame.entries.associate { it.key to it.value } +
                ("data" to BplistCodec.encode(header)))
        }
        fun command(code: Int, data: Map<String, Any>) = message(2,
            mapOf("data" to BplistCodec.encode(mapOf("type" to code, "data" to data))))
        fun version(number: Long, echoId: Boolean) = mutableMapOf<String, Any?>("version" to number).apply {
            if (echoId && panel.phoneId != null) put("id", panel.phoneId)
        }
        fun focus() = command(7, mapOf("tokenID" to 4711))

        if (type == 0L) {
            if (bytes.contentEquals(panel.resetHeader)) return if (panel.ready) emptyList() else panel.resetReply
            panel.session++
            panel.next = 1
            panel.received = 0
            panel.ready = false
            panel.phoneId = id
            panel.resetHeader = bytes
            panel.lastHeader = null
            panel.lastReply = emptyList()
            panel.resetReply = listOf(message(0, version(2, true)))
            return panel.resetReply
        }
        if (panel.resetHeader == null || ssn != panel.session) return emptyList()
        if (id != null && !sameId(id, panel.phoneId)) return emptyList()
        if (bytes.contentEquals(panel.lastHeader)) return panel.lastReply

        val out = mutableListOf<ByteArray>()
        when (type) {
            1L -> {
                if (panel.ready) return emptyList()
                val peerVersion = h["version"] ?: 1L
                if (peerVersion !is Long || peerVersion < 1) return emptyList()
                val negotiated = minOf(2L, peerVersion)
                panel.ready = true
                panel.received = psn
                out.add(message(1, version(negotiated, negotiated >= 2)))
                if (display == KiaThemeLayouts.CLUSTER) {
                    out.add(command(0x11, mapOf("allow" to true)))
                    out.add(command(0x05, choices.layoutRequest()))
                }
                out.add(focus())
            }
            2L -> {
                if (!panel.ready || psn <= panel.received) return emptyList()
                val cmd = (h["data"] as? ByteArray)?.let { BplistCodec.decode(it) as? Map<*, *> }
                val code = cmd?.get("type") as? Long
                val args = cmd?.get("data") as? Map<*, *>
                if (display == KiaThemeLayouts.CLUSTER && args != null) when (code) {
                    3L -> choices.select(args["layoutID"], args["paletteID"])
                    0x10L -> if (args["paletteIdentifier"] is String)
                        choices.select(args["layoutIdentifier"], args["paletteIdentifier"])
                    0x13L -> (args["preference"] as? Long)?.let(choices::appearance)
                }
                panel.received = psn
                if (h["noAck"] != true) out.add(message(3))
                if (code == 8L) out.add(focus())
            }
            3L -> {
                if (!panel.ready || psn <= panel.received) return emptyList()
                panel.received = psn
            }
            else -> return emptyList()
        }
        panel.lastHeader = bytes
        panel.lastReply = out
        return out
    }

    private fun sameId(a: Any, b: Any?): Boolean =
        if (a is ByteArray && b is ByteArray) a.contentEquals(b) else a == b
}
