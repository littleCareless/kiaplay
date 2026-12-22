package com.shilapi.xcertplay.hud

import android.content.Context
import org.json.JSONObject

/** Declared firmware inventory, NOT a claim that every property is registered in this HAL. */
object KiaProtocolCatalog {
    data class Property(val id: Int, val name: String, val direction: String, val group: String, val registered: Boolean) {
        val type: String get() = when (id and 0x00ff0000) {
            0x00100000 -> "STRING"
            0x00200000 -> "BOOLEAN"
            0x00400000 -> "INT32"
            0x00410000 -> "INT32_VEC"
            0x00500000 -> "INT64"
            0x00600000 -> "FLOAT"
            0x00700000 -> "BYTES"
            else -> "OTHER"
        }
    }
    @Volatile private var cached: JSONObject? = null
    private fun tables(context: Context): JSONObject = cached ?: synchronized(this) {
        cached ?: context.assets.open("kia/protocol-tables.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("tables")
        }.also { cached = it }
    }
    fun properties(context: Context): List<Property> {
        val rows = tables(context).getJSONArray("f11_dictionary/all_vendor_props.csv")
        return (0 until rows.length()).map { rows.getJSONObject(it) }.map {
            Property(it.getString("id").toInt(), it.getString("name"),
                it.getString("dir"), it.getString("domain"), it.getString("in_vhal") == "yes")
        }
    }
    fun report(context: Context): String {
        val tables = tables(context)
        val names = tables.keys().asSequence().toList()
        return "Protocol inventory: properties=${tables.getJSONArray("f11_dictionary/all_vendor_props.csv").length()} " +
            "settings=${tables.getJSONArray("90_tables/10_setting_property_matrix.csv").length()} " +
            "TP=${tables.getJSONArray("90_tables/tp_message_ids.csv").length()} tables=${names.size}; " +
            "declared IDs only; registration, access and effects require vehicle readback"
    }
}
