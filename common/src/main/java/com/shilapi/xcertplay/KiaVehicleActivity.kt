package com.shilapi.xcertplay

import com.shilapi.xcertplay.airplay.KiaBenchVehicle
import android.app.Activity
import android.os.Bundle
import android.content.res.Configuration
import android.view.ViewGroup
import android.widget.*
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.hud.KiaVehicleControls
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import com.shilapi.xcertplay.hud.KiaVehiclePlatform
import java.util.concurrent.Executors

/** Manual comfort controls. Launching or rebuilding this screen never writes a vehicle property. */
class KiaVehicleActivity : Activity() {
    private var settingsListener: java.io.Closeable? = null
    private lateinit var controlsPalette: DiPlayPalette
    private val io = Executors.newSingleThreadExecutor { Thread(it, "kia-manual-controls").apply { isDaemon = true } }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        settingsListener = KiaCenterSettings.onDisabled(this, ::finish)
        if (!KiaCenterSettings.enabled(this)) { finish(); return }
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val palette = DiPlayPalette.of(night)
        controlsPalette = palette
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(BLOCK_GAP_DP), dp(BLOCK_GAP_DP), dp(BLOCK_GAP_DP), dp(BLOCK_GAP_DP))
            setBackgroundColor(palette.background)
        }
        setContentView(ScrollView(this).apply { addView(content) })
        fun label(text: String, size: Float = 16f) = TextView(this).apply {
            this.text = text; textSize = size; setTextColor(palette.primaryText)
            breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED
        }
        content.addView(label(getString(R.string.settings_kia_comfort), 22f))
        val bench = KiaBenchVehicle.supported(this)
        content.addView(label(getString(if (bench) R.string.kia_bench_mode else R.string.kia_comfort_help)))
        content.addView(Button(this).apply { text = getString(R.string.back); minimumHeight = dp(CONTROL_HEIGHT_DP); setOnClickListener { finish() } }, buttonParams())
        val supported = bench || KiaVehiclePlatform.detected()
        if (!supported) content.addView(label(getString(R.string.kia_unavailable)))
        val titles = listOf(R.string.kia_window, R.string.kia_sunroof, R.string.kia_shade,
            R.string.kia_ac, R.string.kia_recirc, R.string.kia_sync, R.string.kia_auto,
            R.string.kia_temperature, R.string.kia_fan, R.string.kia_air_direction,
            R.string.kia_steering_heat, R.string.kia_seat_ventilation, R.string.kia_seat_heat,
            R.string.kia_defog, R.string.kia_air_cleaning)
        // The cluster theme has its own RX-gated picker with the three OEM previews.
        for ((index, feature) in Feature.entries.filter { it != Feature.CLUSTER_THEME && !it.usmSwitch }.withIndex()) {
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(BLOCK_GAP_DP) })
            card.addView(label(getString(titles[index]), 18f))
            val areas = feature.areas
            val zone = if (areas.size > 1) spinner(when (feature) {
                Feature.WINDOW -> listOf(R.string.kia_front_left, R.string.kia_front_right, R.string.kia_rear_left, R.string.kia_rear_right).map(::getString)
                else -> listOf(R.string.kia_left, R.string.kia_right).map(::getString)
            }).also { card.addView(it) } else null
            val choices = feature.values.mapIndexed { position, value -> when (feature) {
                Feature.WINDOW, Feature.SUNROOF, Feature.SHADE -> getString(if (position == 0) R.string.open else R.string.close)
                Feature.TEMPERATURE -> when (value) { 1 -> "LO"; 254 -> "HI"; else -> String.format(java.util.Locale.getDefault(), "%.1f °C", value * 0.5 + 14) }
                Feature.AIR_DIRECTION -> getString(listOf(R.string.kia_face, R.string.kia_face_feet, R.string.kia_feet, R.string.kia_feet_defog)[position])
                Feature.SEAT_HEAT, Feature.SEAT_VENTILATION -> if (value == 2) {
                    "${getString(R.string.kia_seat_heat)} / ${getString(R.string.kia_seat_ventilation)} · ${getString(R.string.kia_off)}"
                } else position.toString()
                Feature.FAN -> (value - 1).toString()
                else -> getString(if (position == 0) R.string.kia_on else R.string.kia_off)
            } }
            val selected = spinner(choices)
            card.addView(selected)
            val send = Button(this).apply { text = getString(R.string.kia_send); minimumHeight = dp(CONTROL_HEIGHT_DP); isEnabled = supported }
            card.addView(send, buttonParams())
            val result = label("")
            card.addView(result)
            send.setOnClickListener {
                val command = KiaVehicleControls.command(feature, areas[zone?.selectedItemPosition ?: 0], feature.values[selected.selectedItemPosition])
                send.isEnabled = false
                io.execute {
                    val status = runCatching {
                        if (bench) KiaBenchVehicle.execute(applicationContext, command)
                        else KiaVehicleControls.execute(applicationContext, command)
                    }.getOrNull()
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        send.isEnabled = supported
                        if (bench && status?.status == KiaVehicleControls.Status.SENT) {
                            result.text = "TX 0x${feature.property.toString(16).uppercase(java.util.Locale.ROOT)} · area=${command.area} · raw=${command.value}"
                            return@runOnUiThread
                        }
                        result.text = getString(when (status?.status) {
                            KiaVehicleControls.Status.SENT -> R.string.kia_sent
                            KiaVehicleControls.Status.STATIONARY_REQUIRED -> R.string.kia_stopped_required
                            KiaVehicleControls.Status.UNSUPPORTED -> R.string.kia_unavailable
                            else -> R.string.kia_failed
                        })
                    }
                }
            }
        }
    }
    private fun spinner(labels: List<String>) = Spinner(this).apply {
        adapter = object : ArrayAdapter<String>(this@KiaVehicleActivity, android.R.layout.simple_spinner_dropdown_item, labels) {
            private fun styled(view: android.view.View): android.view.View = view.apply {
                (this as? TextView)?.setTextColor(controlsPalette.primaryText)
                setBackgroundColor(controlsPalette.surface)
            }
            override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View =
                styled(super.getView(position, convertView, parent))
            override fun getDropDownView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View =
                styled(super.getDropDownView(position, convertView, parent))
        }
        backgroundTintList = android.content.res.ColorStateList.valueOf(controlsPalette.secondaryText)
        minimumHeight = dp(CONTROL_HEIGHT_DP)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    private fun buttonParams() = LinearLayout.LayoutParams(-1, -2).apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
    override fun onDestroy() {
        settingsListener?.close()
        io.shutdownNow()
        super.onDestroy()
    }
    private companion object { const val BLOCK_GAP_DP = 16; const val CONTROL_HEIGHT_DP = 52 }
}
