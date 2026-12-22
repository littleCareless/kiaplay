package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.iap2.message.Iap2CarPlayTheme
import android.content.Context
import com.shilapi.xcertplay.KiaCenterSettings
import com.shilapi.xcertplay.hud.KiaClusterTheme
import com.shilapi.xcertplay.hud.KiaVehicleControls
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import com.shilapi.xcertplay.hud.KiaVehiclePlatform
import com.shilapi.xcertplay.hud.KiaVhalReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** CAF types and units follow LIVI. Each writable IID has an explicit Humax command encoding. */
class KiaVehicleState internal constructor(
    private val readRaw: (property: Int, area: Int) -> Float?,
    internal val radio: KiaCafRadio? = null,
    private val settingsContext: Context? = null,
    internal val observeSetpoints: () -> java.io.Closeable? = { null },
    internal val pairingTheme: Iap2CarPlayTheme? = null,
    internal val source: Source = Source.INJECTED,
    private val loadTheme: (() -> KiaCafClusterTheme)? = null,
    private val submit: (KiaVehicleControls.Command) -> Boolean,
) {
    internal enum class Source { HUMAX, BENCH, INJECTED }
    internal val enabled: Boolean get() = settingsContext?.let(KiaCenterSettings::enabled) ?: true
    internal fun readProperty(id: Int, area: Int): Float? = if (enabled) readRaw(id, area) else null
    internal fun onDisabled(stop: () -> Unit) = settingsContext?.let { KiaCenterSettings.onDisabled(it, stop) }

    internal data class Field(
        val iid: Long, val type: Int, val format: Int,
        val feature: Feature? = null, val area: Int = 0, val fixed: Any? = null,
        val min: Number? = null, val max: Number? = null, val step: Number? = null, val units: Int? = null,
        val writable: Boolean = feature != null,
    ) {
        fun describe(initial: Any? = fixed): Map<String, Any?> = mutableMapOf<String, Any?>(
            "iid" to iid, "type" to type, "format" to format, "priority" to 1,
            "mutable" to (fixed == null), "writable" to writable, "oemWritable" to true,
        ).apply {
            if (initial != null) put("initialValue", initial)
            if (format in 10..13) put("maximumLength", 65535)
            if (units != null) put("units", units)
            if (min != null) { put("minimumValue", min); put("maximumValue", max) }
            if (step != null) put("stepValue", step)
        }
    }

    // These are layout keys in the paired asset, distinct from the Kia model or trim.
    private val resources = Service(769, 0x20000001, if (pairingTheme == referenceTheme) listOf(
        Field(771, 0x48000003, 10, fixed="DB12Coupe"),
        Field(770, 0x48000004, 10, fixed="DB12Coupe"),
        Field(772, 0x48000005, 10, fixed="DB12Coupe"),
    ) else listOf(Field(770, 0x48000004, 10, fixed="5Seater")))
    private val preferences by lazy {
        settingsContext?.takeIf { source != Source.INJECTED }?.let { KiaCafPreferences(it, radio != null) }
    }
    private val baseFields = fields + resources.characteristics.associateBy { it.iid } +
        (if (radio == null) emptyMap() else KiaCafRadio.fields)
    private val themeSetting by lazy { loadTheme?.invoke() }
    private val themeFields by lazy { baseFields + requireNotNull(themeSetting).fields }
    @Volatile internal var sessionFields = baseFields
        private set
    private val initial = if (source == Source.HUMAX) InitialClimateReadback(::readProperty).also { it.refresh() } else null
    internal val sessionAccessories get(): List<Map<String, Any>> {
        val raw = initial?.snapshot() ?: memoizedRead(::readProperty)
        val theme = loadTheme?.let { KiaClusterTheme.decode(raw(KiaClusterTheme.RX, KiaClusterTheme.AREA)) }
        val services = preferences?.services.orEmpty() + if (theme == null) emptyList() else requireNotNull(themeSetting).services
        sessionFields = (if (theme == null) baseFields else themeFields) + preferences?.fields.orEmpty()
        val settings = if (services.isEmpty()) emptyList() else listOf(accessory(1280, 0x05000001, services) { readValue(it.iid, raw) })
        return listOf(accessory(512, 0x01000001, climate) { readValue(it.iid, raw) },
            accessory(768, 0x01200002, listOf(resources)),
            accessory(1024, 0x01500001, seats) { readValue(it.iid, raw) },
            accessory(1792, 0x04000001, trip)) + settings + (if (radio == null) emptyList() else KiaCafRadio.accessories)
    }
    internal val info get() = mapOf("protocolVersion" to "1.0", "pluginCount" to 1,
        "pluginMapping" to mapOf("KiaPlay" to 0), "pluginConfigs" to listOf(
            mapOf("pluginID" to 0, "name" to "KiaPlay", "accessories" to sessionAccessories)))

    internal fun read(iid: Long): Any? = readValue(iid, ::readProperty)
    internal fun batchReader(): (Long) -> Any? {
        val raw = memoizedRead(::readProperty)
        return { readValue(it, raw) }
    }

    private fun readValue(iid: Long, rawRead: (Int, Int) -> Float?): Any? = when (iid) {
        // The Humax diagnostic screen decodes these exact OPERATE_STATUS values. Other
        // values, including self-diagnosis, do not establish normal climate availability.
        514L -> when (rawRead(0x21402007, 0)) { 1f, 3f -> false; 2f -> true; else -> null }
        515L -> booleanState(rawRead(354419973, 117))
        528L -> booleanState(rawRead(354419976, 117))
        526L, 530L -> booleanState(rawRead(354419978, 117))
        // HumaxClimate Utils.RX_SYNC_ON/OFF have the opposite encoding to the TX command.
        538L -> when (rawRead(557850646, 0)) { 1f -> true; 2f -> false; else -> null }
        520L, 534L -> setpoint(rawRead(624959489, if (iid == 520L) 1 else 4)) as? Double
        // HumaxClimate's onRxFanSpeed drives the OFF state on both front setpoint controls.
        519L, 533L, 524L, 525L -> rawRead(356517120, 117)?.takeIf { it in 1f..9f && it % 1f == 0f }
            ?.let { if (iid != 525L) it > 1f else (it.toLong() - 1).takeIf { level -> level > 0 } }
        1026L, 1027L, 1030L, 1031L, 1034L, 1038L -> {
            val field = fields.getValue(iid)
            val raw = rawRead(624959512, field.area)
            val level = raw?.takeIf { it % 1f == 0f }?.let { KiaVehicleControls.seatLevel(field.feature!!, it.toInt()) }
            if (field.format == 0) level?.let { it > 0 } else level?.toLong()
        }
        KiaCafClusterTheme.SELECTED, KiaCafClusterTheme.HIDDEN -> {
            val raw = KiaClusterTheme.decode(rawRead(KiaClusterTheme.RX, KiaClusterTheme.AREA))
            if (iid !in sessionFields) null else if (iid == KiaCafClusterTheme.HIDDEN) raw == null else raw?.minus(1)?.toLong()
        }
        1798L, 1799L -> rawRead(291504644, 0)?.takeIf { it.isFinite() && it >= 0f }?.let {
            if (iid == 1798L) it.toLong() else (it / 1.609344).toLong()
        }
        else -> sessionFields[iid]?.fixed ?: when {
            iid == KiaCafPreferences.BAND -> radio?.bandIndex()
            else -> preferences?.read(iid, rawRead) ?: radio?.read(iid)
        }
    }

    internal fun clusterTheme(): Int? = KiaClusterTheme.decode(readProperty(KiaClusterTheme.RX, KiaClusterTheme.AREA))

    internal fun setClusterTheme(value: Int): Boolean {
        if (!enabled || value !in KiaClusterTheme.values) return false
        return submit(KiaVehicleControls.command(Feature.CLUSTER_THEME, KiaClusterTheme.AREA, value))
    }

    // The local display can show LO and HI. CAF's target-temperature field accepts degrees only.
    internal fun readSetpoint(area: Int): Any? {
        if (area !in Feature.TEMPERATURE.areas) return null
        return setpoint(readProperty(624959489, area))
    }
    private fun setpoint(raw: Float?): Any? {
        if (raw == null) return null
        return when {
            raw == 1f -> "LO"
            raw == 254f -> "HI"
            raw in 6f..26f && raw % 1f == 0f -> raw * 0.5 + 14
            else -> null
        }
    }

    internal fun writeSetpoint(area: Int, value: Any?): Boolean {
        if (area !in Feature.TEMPERATURE.areas) return false
        val command = when (value) {
            "LO" -> KiaVehicleControls.command(Feature.TEMPERATURE, area, 1)
            "HI" -> KiaVehicleControls.command(Feature.TEMPERATURE, area, 254)
            is Number -> {
                val degrees = value.toDouble()
                if (degrees !in 17.0..27.0 || degrees * 2 % 1 != 0.0) return false
                KiaVehicleControls.temperature(area, degrees)
            }
            else -> return false
        }
        return submit(command)
    }

    // 117 is the combined HVAC area used by Humax CarLibTest. If another property
    // does not support this area the tool returns no reading; never substitute its TX value.
    private fun booleanState(raw: Float?): Boolean? = when (raw) {
        0f -> false
        1f -> true
        else -> null
    }

    internal fun write(iid: Long, value: Any?, trace: (String) -> Unit = {}): Boolean {
        if (!enabled) return false
        val field = sessionFields[iid] ?: return false
        if (iid == KiaCafPreferences.BAND) return radio?.writeBand(value) == true
        val feature = field.feature ?: return false
        if (feature.usmSwitch) {
            if (value !is Boolean) return false
            return submit(KiaVehicleControls.command(feature, 0, if (value) 2 else 1))
        }
        val command = when (feature) {
            Feature.TEMPERATURE -> {
                val degrees = (value as? Number)?.toDouble()
                val valid = degrees != null && degrees in 17.0..27.0 && degrees * 2 % 1 == 0.0
                val target = if (valid) KiaVehicleControls.temperature(field.area, degrees!!) else null
                val request = "setpoint source=$source iid=$iid value=$degrees area=${field.area} prop=${feature.property} raw=${target?.value}"
                if (target == null) {
                    trace("$request result=invalid")
                    return false
                }
                trace("$request result=requested")
                val accepted = submit(target)
                trace("$request result=" + if (!accepted) "unconfirmed" else when (source) {
                    Source.HUMAX -> "vhal-accepted"
                    Source.BENCH -> "bench-applied"
                    Source.INJECTED -> "test-accepted"
                })
                return accepted
            }
            Feature.CLUSTER_THEME -> {
                val index = value as? Long ?: return false
                if (index !in 0L..2L) return false
                val raw = index.toInt() + 1
                val accepted = setClusterTheme(raw)
                trace("clusterTheme source=$source iid=$iid index=$index area=${field.area} prop=${feature.property} raw=$raw accepted=$accepted")
                return accepted
            }
            Feature.SEAT_HEAT, Feature.SEAT_VENTILATION -> {
                val raw = readProperty(624959512, field.area) ?: return false
                if (raw % 1f != 0f) return false
                val current = KiaVehicleControls.seatLevel(feature, raw.toInt()) ?: return false
                val level = if (field.format == 0) {
                    if (value !is Boolean) return false
                    if (value) current.coerceAtLeast(1) else 0
                } else {
                    if (value !is Long || value !in 0L..3L) return false
                    value.toInt()
                }
                trace("seat source=$source iid=$iid area=${field.area} mode=$feature requested=$value level=$level rxRaw=${raw.toInt()} current=$current")
                // Shared Humax OFF would shut down the other active mode.
                if (level == current) return true
                KiaVehicleControls.command(feature, field.area, feature.values[level])
            }
            Feature.FAN -> {
                val level = value as? Long ?: return false
                if (level !in 1L..8L) return false
                KiaVehicleControls.command(feature, 0, level.toInt() + 1)
            }
            Feature.AUTO, Feature.AC, Feature.RECIRCULATION, Feature.SYNC -> {
                if (value !is Boolean) return false
                val encoded = if (feature == Feature.SYNC) { if (value) 2 else 1 } else if (value) 1 else 0
                KiaVehicleControls.command(feature, 0, encoded)
            }
            else -> return false
        }
        val accepted = submit(command)
        trace("climate source=$source iid=$iid area=${command.area} prop=${feature.property} raw=${command.value} accepted=$accepted")
        return accepted
    }

    companion object {
        // LIVI DB12 reference used only in opted-in debug builds on the Redmi bench and target head unit.
        internal val referenceTheme = Iap2CarPlayTheme(com.shilapi.xcertplay.iap2.message.Iap2ClusterAsset("44C9FA31EC", 985), "19.0", "Center_Display")
        const val FEATURE = "vehicleStateProtocol"
        internal const val HIGH = "FF4A6720-F2BE-4F56-A3E1-DB3B4E37D634"
        internal const val NORMAL = "3E2F3C61-AAD0-42CB-A8AA-BF22186DA62E"
        fun platformAvailable() = android.os.Build.DEVICE.equals("dl3n_t3113c", ignoreCase = true) &&
            KiaVehiclePlatform.detected() && KiaVhalReader.available()

        fun available(context: Context) = KiaBenchVehicle.supported(context) || platformAvailable()

        fun forDevice(context: Context): KiaVehicleState? {
            if (!KiaCenterSettings.enabled(context)) return null
            if (KiaBenchVehicle.supported(context)) return KiaBenchVehicle.state(context)
            if (!platformAvailable()) return null
            val app = context.applicationContext
            return KiaVehicleState(KiaVhalReader::readFloat, KiaCafRadio.onHumax(app), app,
                com.shilapi.xcertplay.hud.KiaSetpointMonitor::open,
                pairingTheme = referenceTheme.takeIf { app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 },
                source = Source.HUMAX, loadTheme = { KiaCafClusterTheme.from(app) },
            ) { command ->
                KiaVehicleControls.execute(app, command).status == KiaVehicleControls.Status.SENT
            }
        }

        internal data class Service(val iid: Int, val type: Int, val characteristics: List<Field>,
            val controls: List<Map<String, Any>> = emptyList()) {
            fun describe(initial: (Field) -> Any?) = mutableMapOf<String, Any>("iid" to iid, "type" to type,
                "characteristics" to characteristics.map { it.describe(it.fixed ?: initial(it)) }).apply {
                if (controls.isNotEmpty()) put("controls", controls)
            }
        }
        private fun zone(iid: Int, area: Int, seat: String) = Service(iid, 0x11000002, listOf(
            Field(iid + 1L, 0x30000002, 0),
            Field(iid + 2L, 0x31000017, 9, Feature.TEMPERATURE, area, min=17.0, max=27.0, step=0.5, units=1082),
            Field(iid + 4L, 0x36000065, 10, fixed=seat),
        ))
        private val climate = listOf(
            Service(513, 0x11000001, listOf(Field(514, 0x31000002, 0), Field(515, 0x31000003, 0, Feature.AC))),
            zone(518, 1, "seat_front_left"), zone(532, 4, "seat_front_right"),
            Service(523, 0x11000007, listOf(Field(524, 0x30000002, 0),
                Field(525, 0x31000012, 1, Feature.FAN, min=1, max=8, step=1),
                Field(526, 0x3000005F, 0),
                Field(531, 0x36000065, 10, fixed="seat_front"))),
            Service(527, 0x11000011, listOf(Field(528, 0x30000002, 0, Feature.RECIRCULATION))),
            Service(529, 0x11000008, listOf(Field(530, 0x30000002, 0, Feature.AUTO))),
            Service(537, 0x11000012, listOf(Field(538, 0x30000002, 0, Feature.SYNC),
                Field(539, 0x36000065, 10, fixed="seat_front"))),
        )
        private fun seat(iid: Int, area: Int, mode: Feature): Service {
            val heat = mode == Feature.SEAT_HEAT
            return Service(iid, if (heat) 0x22000001 else 0x22000002, buildList {
                add(Field(iid + 1L, if (heat) 0x31000021 else 0x31000012, if (heat) 7 else 1,
                    mode, area, min=0, max=3, step=1))
                // CAFSeatFan's optional On gates isVenting separately from fanLevel.
                // The Kia seat fan has one absolute level; level zero already means off.
                if (heat) add(Field(iid + 2L, 0x30000002, 0, mode, area))
                add(Field(iid + 3L, 0x36000065, 10, fixed=if (area == 1) "seat_front_left" else "seat_front_right"))
            })
        }
        private val seats = listOf(
            seat(1025, 1, Feature.SEAT_HEAT), seat(1029, 4, Feature.SEAT_HEAT),
            seat(1033, 1, Feature.SEAT_VENTILATION), seat(1037, 4, Feature.SEAT_VENTILATION),
        )
        private val trip = listOf(Service(1797, 0x1A00000A, listOf(
            Field(1798, 0x3000004A, 4, units=151), Field(1799, 0x3000004B, 4, units=164),
        )))
        internal val fields = (climate + seats + trip).flatMap { it.characteristics }.associateBy { it.iid }
        internal fun accessory(id: Int, kind: Int, services: List<Service>, initial: (Field) -> Any? = { null }) =
            mapOf("iid" to id, "type" to kind, "version" to "1.0", "services" to services.map { it.describe(initial) })

        private fun memoizedRead(read: (Int, Int) -> Float?): (Int, Int) -> Float? {
            val values = mutableMapOf<Pair<Int, Int>, Float?>()
            return { id, area ->
                val key = id to area
                if (key !in values) values[key] = read(id, area)
                values[key]
            }
        }
    }
}

/** Never serialize a round of shell/VHAL reads onto the RTSP or CAF configuration response. */
private class InitialClimateReadback(private val read: (Int, Int) -> Float?) {
    private data class Sample(val value: Float, val nanos: Long)
    private val samples = mutableMapOf<Pair<Int, Int>, Sample>()
    private var pending: CountDownLatch? = null
    private var completed: Long? = null

    @Synchronized fun refresh(): CountDownLatch? {
        pending?.let { return it }
        if (completed?.let { System.nanoTime() - it < TimeUnit.SECONDS.toNanos(1) } == true) return null
        val done = CountDownLatch(1)
        pending = done
        Thread({
            try {
                for (key in properties) {
                    val value = read(key.first, key.second)
                    synchronized(this) {
                        if (value == null) samples.remove(key) else samples[key] = Sample(value, System.nanoTime())
                    }
                }
            } finally {
                synchronized(this) { pending = null; completed = System.nanoTime(); done.countDown() }
            }
        }, "kia-caf-initial-state").apply { isDaemon = true; start() }
        return done
    }

    fun snapshot(): (Int, Int) -> Float? {
        refresh()?.let { latch ->
            try { latch.await(120, TimeUnit.MILLISECONDS) }
            catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        val now = System.nanoTime()
        val copy = synchronized(this) {
            samples.filterValues { now - it.nanos < TimeUnit.SECONDS.toNanos(2) }.mapValues { it.value.value }
        }
        return { id, area -> copy[id to area] }
    }

    private companion object {
        val properties = listOf(KiaClusterTheme.RX to KiaClusterTheme.AREA, 0x21402007 to 0, 624959489 to 1, 624959489 to 4, 356517120 to 117, 354419973 to 117,
            354419976 to 117, 354419978 to 117, 557850646 to 0, 624959512 to 1, 624959512 to 4) + Feature.entries.filter { it.usmSwitch }.map { requireNotNull(it.feedback) to 0 }
    }
}
