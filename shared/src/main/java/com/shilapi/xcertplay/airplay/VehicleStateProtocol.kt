package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec

/** One verified session shares subscriptions and transactions between its two priority lanes. */
internal class VehicleStateProtocol(private val vehicle: KiaVehicleState, private val log: (String) -> Unit) {
    private val followed = linkedSetOf<Long>()
    private val last = mutableMapOf<Long, Any?>()
    private data class Submission(val command: String, val arguments: Map<Long, Any?>, val results: MutableMap<Long, Long>)
    private val submissions = LinkedHashMap<Long, Submission>()

    @Synchronized fun receive(bytes: ByteArray, open: () -> Boolean = { true }): ByteArray? {
        if (!open() || !vehicle.enabled) return null
        val envelope = OpackCodec.decode(bytes) as? Map<*, *> ?: return null
        if (envelope["pluginID"] != 0L) return null
        val inner = envelope["pluginData"] as? ByteArray ?: return null
        val request = OpackCodec.decode(inner) as? Map<*, *> ?: return null
        val data = request["values"]
        val command = request["command"] as? String ?: return null
        val id = request["transactionID"] as? Long
        // LIVI also accepts configRequest with no transactionID, and responds with OPACK null.
        if (id == null && (command != "configRequest" || request["transactionID"] != null)) return null
        val response = mutableMapOf<String, Any?>("transactionID" to id)
        when (command) {
            "configRequest" -> response["values"] = mapOf("accessories" to vehicle.sessionAccessories)
            "readRequest", "registerRequest", "unregisterRequest" -> {
                val ids = if (command == "registerRequest" && data == "*") vehicle.sessionFields.keys else {
                    val list = data as? List<*> ?: return null
                    if (list.size > 256 || list.any { it !is Long }) return null
                    list.filterIsInstance<Long>().toSet()
                }
                if (command == "unregisterRequest") {
                    followed.removeAll(ids.toSet())
                    ids.forEach(last::remove)
                } else {
                    val values = mutableMapOf<Long, Any>()
                    val errors = mutableMapOf<Long, Long>()
                    val read = vehicle.batchReader()
                    for (iid in ids) {
                        if (!open() || !vehicle.enabled) return null
                        if (command == "registerRequest" && iid in vehicle.sessionFields) followed += iid
                        val value = read(iid)
                        if (value == null) errors[iid] = NO_VALUE else values[iid] = value
                        if (iid in followed) last[iid] = value
                    }
                    if (command == "registerRequest") log("Kia VSP followed=${ids.sorted()} available=${values.keys.sorted()}")
                    response["values"] = values
                    response["errors"] = errors
                }
            }
            "writeRequest", "controlRequest" -> {
                if (id == null) return null
                val map = data as? Map<*, *> ?: return null
                if (map.size > 32 || map.keys.any { it !is Long }) return null
                val control = command == "controlRequest"
                if (!control && map.values.any { it !is Number && it !is Boolean }) return null
                val values = map.entries.associate { it.key as Long to it.value }
                val record = submissions.getOrPut(id) {
                    if (submissions.size >= 64) submissions.remove(submissions.keys.first())
                    Submission(command, values, mutableMapOf())
                }
                val results = if (record.command != command || record.arguments != values) {
                    values.keys.associateWith { NO_VALUE }
                } else {
                    for ((iid, value) in values) {
                        if (!open() || !vehicle.enabled) return null
                        if (iid in record.results) continue
                        // Record the attempt before dispatch. A retry on the other lane can
                        // complete a partial batch without repeating any submitted action.
                        record.results[iid] = NO_VALUE
                        record.results[iid] = if (control) {
                            vehicle.radio?.control(iid, value) ?: KiaCafRadio.UNSUPPORTED
                        } else if (vehicle.write(iid, value) { log("Kia VSP transaction=$id $it") }) 0L else NO_VALUE
                    }
                    record.results
                }
                if (control) {
                    response["values"] = results.filterValues { it == 0L }.keys.associateWith { null }
                    response["errors"] = results.filterValues { it != 0L }
                } else response["errors"] = results
            }
            else -> return null
        }
        response["command"] = command.removeSuffix("Request") + "Response"
        log("Kia VSP " + command + " tx=" + id + " errors=" + (response["errors"] ?: "none"))
        return encode(response)
    }

    @Synchronized fun updates(open: () -> Boolean = { true }): ByteArray? {
        val changed = mutableMapOf<Long, Any>()
        val readings = mutableMapOf<Long, Any?>()
        val read = vehicle.batchReader()
        for (iid in followed) {
            if (!open() || !vehicle.enabled) return null
            val value = read(iid)
            // updateNotify permits values only. A lost reading stays unavailable until the
            // next successful read, which must be published even if it equals the old value.
            readings[iid] = value
            if (last[iid] != value && value != null) changed[iid] = value
        }
        last.putAll(readings)
        if (changed.isNotEmpty()) log("Kia VSP updating subscribed IIDs=${changed.keys}")
        return if (changed.isEmpty()) null else encode(mapOf("command" to "updateNotify", "values" to changed))
    }

    private fun encode(message: Map<String, Any?>): ByteArray =
        OpackCodec.encode(mapOf("pluginID" to 0, "pluginData" to OpackCodec.encode(message)))

    companion object { private const val NO_VALUE = -6727L }
}
