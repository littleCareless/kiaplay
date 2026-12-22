package com.shilapi.xcertplay.airplay

import android.content.Context
import com.shilapi.xcertplay.KiaRadio
import com.shilapi.xcertplay.KiaRadio.Band
import com.shilapi.xcertplay.airplay.KiaVehicleState.Field
import com.shilapi.xcertplay.airplay.KiaVehicleState.Companion.Service

/** CAF Media and NowPlaying types from LIVI, backed only by the stock analog receiver. */
internal class KiaCafRadio(
    private val activeBand: () -> Band?,
    private val select: (Band) -> Boolean,
    private val tune: (Band, Int) -> Boolean,
) {
    fun read(iid: Long): String? = if (iid == ACTIVE_SOURCE) activeBand()?.name else null

    fun bandIndex(): Long? = activeBand()?.let { if (it == Band.FM) 0L else 1L }

    fun writeBand(index: Any?): Boolean = when (index) {
        0L -> select(Band.FM)
        1L -> select(Band.AM)
        else -> false
    }

    fun control(iid: Long, value: Any?): Long {
        if (iid != TUNE && iid != SELECT) return UNSUPPORTED
        val args = value as? Map<*, *> ?: return UNAVAILABLE
        val sent = when (iid) {
            SELECT -> {
                if (args.keys != setOf("identifier")) return UNAVAILABLE
                val band = band(args["identifier"]) ?: return UNAVAILABLE
                select(band)
            }
            else -> {
                if (args.keys != setOf("sourceIdentifier", "frequency")) return UNAVAILABLE
                val band = band(args["sourceIdentifier"]) ?: return UNAVAILABLE
                val khz = args["frequency"] as? Long ?: return UNAVAILABLE
                if (khz !in band.minKHz.toLong()..band.maxKHz.toLong() || !band.contains(khz.toInt())) return UNAVAILABLE
                tune(band, khz.toInt())
            }
        }
        return if (sent) 0L else UNAVAILABLE
    }

    private fun band(name: Any?) = Band.entries.firstOrNull { it.name == name }

    companion object {
        private const val ACTIVE_SOURCE = 4354L
        private const val TUNE = 4365L
        private const val SELECT = 4366L
        const val UNSUPPORTED = -6735L
        private const val UNAVAILABLE = -6727L

        fun onHumax(app: Context): KiaCafRadio? {
            if (!KiaRadio.available(app)) return null
            return KiaCafRadio({ KiaRadio.activeBand(app) }, { KiaRadio.select(app, it) },
                { band, freq -> KiaRadio.tune(app, band, freq) })
        }

        private fun source(iid: Int, band: Band) = Service(iid, 0x14000006, listOf(
            Field(iid + 1L, 0x30000019, 10, fixed = band.name),
            Field(iid + 4L, 0x30000001, 10, fixed = band.name),
        ))

        // The DAB semantic-type value in LIVI does not describe an analog tuner.
        private val sources = listOf(source(4097, Band.FM), source(4105, Band.AM))
        private fun control(iid: Long, type: Int, vararg parameters: Pair<String, Int>) = mapOf(
            "iid" to iid, "type" to type, "sender" to 0, "hasResponse" to true,
            "requestParameters" to parameters.map { (name, format) -> mapOf("name" to name, "format" to format) },
        )
        private val nowPlaying = Service(4353, 0x14000001, listOf(Field(ACTIVE_SOURCE, 0x32000023, 10)),
            listOf(control(TUNE, 0x0F00004C, "frequency" to 3, "sourceIdentifier" to 10),
                control(SELECT, 0x0F00004D, "identifier" to 10)))
        val accessories = listOf(KiaVehicleState.accessory(4096, 0x03000001, sources),
            KiaVehicleState.accessory(4352, 0x0F000001, listOf(nowPlaying)))
        val fields = (sources + nowPlaying).flatMap { it.characteristics }.associateBy { it.iid }
    }
}
