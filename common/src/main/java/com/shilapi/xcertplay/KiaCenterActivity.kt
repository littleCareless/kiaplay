package com.shilapi.xcertplay

import com.shilapi.xcertplay.airplay.KiaBenchVehicle
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.shilapi.xcertplay.airplay.KiaCenterVehicle
import com.shilapi.xcertplay.airplay.KiaCenterVehicle.Climate
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.shared.R as VehicleR
import java.text.NumberFormat
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Head-unit centre screen. Every displayed value is an observation, never the last command. */
open class KiaCenterActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val io = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "kia-centre").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }
    private var polling: ScheduledFuture<*>? = null
    @Volatile private var generation = 0
    @Volatile private var submitting = false
    private var car: KiaCenterVehicle? = null
    private val number by lazy { NumberFormat.getNumberInstance(resources.configuration.locales[0]) }
    private lateinit var palette: DiPlayPalette
    private var benchRadio: Button? = null
    private lateinit var themeCard: LinearLayout
    private lateinit var themeValue: TextView
    private val themeLabels by lazy { resources.getStringArray(VehicleR.array.kia_cluster_theme_labels) }
    private var observedTheme: Int? = null
    private var themePicker: AlertDialog? = null
    private lateinit var status: TextView
    private lateinit var speed: TextView
    private lateinit var gear: TextView
    private lateinit var odometer: TextView
    private lateinit var rpm: TextView
    private lateinit var outside: TextView
    private var settingsListener: java.io.Closeable? = null
    private var setpointSubscription: java.io.Closeable? = null
    private val cells = linkedMapOf<Climate, TextView>()
    private val readings = mutableMapOf<Climate, Any?>()
    private var picker: AlertDialog? = null
    private val clearMotion = Runnable { speed.text = MISSING; gear.text = MISSING; rpm.text = MISSING }

    internal open fun vehicle() = KiaCenterVehicle.forDevice(this)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        settingsListener = KiaCenterSettings.onDisabled(this, ::finish)
        if (!KiaCenterSettings.enabled(this)) { finish(); return }
        car = vehicle()
        palette = DiPlayPalette.of(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        window.statusBarColor = palette.systemBar
        window.navigationBarColor = palette.systemBar
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = resources.configuration.layoutDirection
            setPadding(dp(PAD), dp(PAD), dp(PAD), dp(PAD))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(palette.background); addView(body) })
        val header = row()
        header.addView(text(getString(R.string.kia_center_title), 24, true), weight())
        header.addView(button(R.string.back) { finish() })
        body.addView(header)
        val bench = KiaBenchVehicle.supported(this)
        if (bench) body.addView(text(getString(R.string.kia_bench_mode), 16), block())

        // Size for the actual window and the driver's font scale, including split screen.
        val effectiveWidth = resources.configuration.screenWidthDp / resources.configuration.fontScale.coerceAtLeast(1f)
        val columns = when {
            effectiveWidth >= 720 -> 3
            effectiveWidth >= 420 -> 2
            else -> 1
        }
        fun section(cards: List<View>) {
            cards.chunked(columns).forEach { group ->
                val line = row()
                group.forEachIndexed { i, card -> line.addView(card, weight(i > 0)) }
                repeat(columns - group.size) { line.addView(View(this), weight(true)) }
                body.addView(line, block())
            }
        }
        val metrics = listOf(R.string.vehicle_field_speed, R.string.vehicle_field_gear, R.string.kia_center_odometer,
            R.string.kia_center_rpm, R.string.kia_center_outside).map { id ->
            val (card, value) = tile(getString(id), true)
            when (id) {
                R.string.vehicle_field_speed -> speed = value
                R.string.vehicle_field_gear -> gear = value
                R.string.kia_center_odometer -> odometer = value
                R.string.kia_center_rpm -> rpm = value
                else -> outside = value
            }
            card
        }
        section(metrics)
        val (theme, currentTheme) = tile(getString(VehicleR.string.kia_cluster_theme_title), false)
        themeCard = theme
        themeValue = currentTheme
        themeCard.isFocusable = true
        themeCard.visibility = View.GONE
        themeCard.setOnClickListener { chooseTheme() }
        body.addView(themeCard, block())
        body.addView(text(getString(R.string.kia_center_climate), 20, true), block(PAD))
        section(Climate.entries.map { control ->
            val (card, value) = tile(title(control), false)
            cells[control] = value
            card.setOnClickListener { choose(control) }
            card.isFocusable = true
            card.isEnabled = car != null
            card
        })
        status = text(if (car == null) getString(R.string.kia_unavailable) else "", 15)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        body.addView(status, block())
        val actions = row()
        actions.addView(button(R.string.kia_center_radio) {
            if (KiaCenterSettings.enabled(this) && !KiaRadio.open(this)) status.setText(R.string.kia_center_radio_unavailable)
        }.apply {
            if (bench) {
                benchRadio = this
                text = KiaBenchVehicle.radioDisplay(this@KiaCenterActivity)
                isEnabled = false
            }
        }, weight())
        actions.addView(button(R.string.kia_center_home) {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        }, weight(true))
        body.addView(actions, block())
    }

    private fun title(control: Climate): String {
        val seat = when (control) {
            Climate.LEFT_HEAT, Climate.LEFT_VENTILATION -> R.string.kia_front_left
            Climate.RIGHT_HEAT, Climate.RIGHT_VENTILATION -> R.string.kia_front_right
            else -> null
        }
        val name = getString(when (control) {
            Climate.LEFT_TEMPERATURE -> R.string.kia_center_left_temp
            Climate.RIGHT_TEMPERATURE -> R.string.kia_center_right_temp
            Climate.FAN -> R.string.kia_fan
            Climate.AC -> R.string.kia_ac
            Climate.RECIRCULATION -> R.string.kia_recirc
            Climate.AUTO -> R.string.kia_auto
            Climate.SYNC -> R.string.kia_sync
            Climate.LEFT_HEAT, Climate.RIGHT_HEAT -> R.string.kia_seat_heat
            Climate.LEFT_VENTILATION, Climate.RIGHT_VENTILATION -> R.string.kia_seat_ventilation
        })
        return if (seat == null) name else "${getString(seat)} · $name"
    }

    private fun formatted(control: Climate, value: Any?): String = when (value) {
        is Boolean -> getString(if (value) R.string.kia_on else R.string.kia_off)
        is Number -> when (control) {
            Climate.LEFT_TEMPERATURE, Climate.RIGHT_TEMPERATURE -> number.format(value) + " °C"
            else -> if (value == 0L) getString(R.string.kia_off) else number.format(value)
        }
        "LO", "HI" -> value.toString()
        else -> MISSING
    }

    private fun choose(control: Climate) {
        if (car == null || submitting || picker?.isShowing == true) return
        val options = control.choices()
        val dialog = AlertDialog.Builder(this)
            .setTitle(title(control))
            .setSingleChoiceItems(options.map { formatted(control, it) }.toTypedArray(), options.indexOf(readings[control])) { d, n ->
                d.dismiss()
                submit(control, options[n])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        picker = dialog
        dialog.setOnDismissListener { if (picker === dialog) picker = null }
        dialog.show()
    }

    private fun showTheme(raw: Int?) {
        observedTheme = raw?.takeIf { it in 1..THEME_IMAGES.size }
        val current = observedTheme
        themeCard.visibility = if (current == null) View.GONE else View.VISIBLE
        if (current == null) {
            themePicker?.dismiss()
            themeValue.text = MISSING
            return
        }
        themeValue.text = themeLabels[current - 1]
        themeCard.contentDescription = getString(VehicleR.string.kia_cluster_theme_title) + " · " + themeValue.text
    }

    private fun chooseTheme() {
        val current = observedTheme ?: return
        if (submitting || polling == null || picker?.isShowing == true || !KiaCenterSettings.enabled(this)) return
        val wide = resources.configuration.screenWidthDp / resources.configuration.fontScale.coerceAtLeast(1f) >= 520
        val content = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            layoutDirection = resources.configuration.layoutDirection
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(PAD), dp(GAP), dp(PAD), dp(GAP))
        }
        val preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        content.addView(preview, if (wide) LinearLayout.LayoutParams(0, dp(180), 1f)
            else LinearLayout.LayoutParams(-1, dp(140)))
        val options = RadioGroup(this)
        content.addView(options, if (wide) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2))
        val buttons = themeLabels.map { label ->
            RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                layoutDirection = resources.configuration.layoutDirection
                minHeight = dp(48)
                options.addView(this)
            }
        }
        var selected = current
        options.setOnCheckedChangeListener { _, id ->
            val index = buttons.indexOfFirst { it.id == id }
            if (index in THEME_IMAGES.indices) {
                selected = index + 1
                preview.setImageResource(THEME_IMAGES[index])
                preview.contentDescription = themeLabels[index]
            }
        }
        options.check(buttons[current - 1].id)
        val dialog = AlertDialog.Builder(this)
            .setTitle(VehicleR.string.kia_cluster_theme_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (observedTheme != null && selected != observedTheme) {
                    val epoch = generation
                    submit({ source ->
                        // RX may disappear between preview and confirmation.
                        val currentRx = source.clusterTheme()
                        generation == epoch && KiaCenterSettings.enabled(this) &&
                            currentRx != null && currentRx in 1..THEME_IMAGES.size &&
                            (currentRx == selected || source.setClusterTheme(selected))
                    }, KiaCenterVehicle::clusterTheme) { observed ->
                        showTheme(observed)
                        if (observed == selected) themeCard.contentDescription.toString() else null
                    }
                }
            }.create()
        picker = dialog
        themePicker = dialog
        dialog.setOnDismissListener {
            if (picker === dialog) picker = null
            if (themePicker === dialog) themePicker = null
        }
        dialog.show()
    }

    private fun submit(control: Climate, value: Any) =
        submit({ it.set(control, value) }, { it.read(control) }) { observed ->
            showValue(control, observed)
            if (observed == value) title(control) + " · " + formatted(control, observed) else null
        }

    private fun <T : Any> submit(request: (KiaCenterVehicle) -> Boolean,
        readback: (KiaCenterVehicle) -> T?, display: (T?) -> String?) {
        val source = car ?: return
        val epoch = generation
        if (submitting || polling == null || !KiaCenterSettings.enabled(this)) return
        submitting = true
        enableControls(false)
        status.setText(R.string.kia_center_sending)
        io.execute {
            if (generation != epoch || !KiaCenterSettings.enabled(this)) return@execute
            val sent = runCatching { request(source) }.getOrDefault(false)
            if (generation != epoch || !KiaCenterSettings.enabled(this)) return@execute
            val observed = runCatching { readback(source) }.getOrNull()
            main.post {
                if (generation != epoch) return@post
                val confirmed = display(observed)
                submitting = false
                enableControls(true)
                status.text = if (!sent) getString(R.string.kia_failed) else confirmed ?: getString(R.string.kia_sent)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!KiaCenterSettings.enabled(this) || isFinishing) return
        val source = car ?: return
        setpointSubscription = source.observe()
        val epoch = ++generation
        submitting = false
        enableControls(true)
        status.text = ""
        polling = io.scheduleWithFixedDelay({
            if (generation == epoch && !submitting && KiaCenterSettings.enabled(this)) {
                val driving = runCatching { source.driving() }.getOrNull()
                main.post {
                    if (generation == epoch) {
                        benchRadio?.text = KiaBenchVehicle.radioDisplay(this@KiaCenterActivity)
                        speed.text = driving?.speedKph?.let { number.format(it) + " km/h" } ?: MISSING
                        gear.text = driving?.gear ?: MISSING
                        rpm.text = driving?.rpm?.let { number.format(it) + " rpm" } ?: MISSING
                        outside.text = driving?.outsideC?.let { number.format(it) + " °C" } ?: MISSING
                        odometer.text = driving?.odometerKm?.let { number.format(it) + " km" } ?: MISSING
                        main.removeCallbacks(clearMotion)
                        main.postDelayed(clearMotion, 4000)
                    }
                }
                if (generation == epoch && !submitting && KiaCenterSettings.enabled(this)) {
                    val theme = runCatching { source.clusterTheme() }.getOrNull()
                    main.post { if (generation == epoch && !submitting) showTheme(theme) }
                }
                for (control in Climate.entries) {
                    if (generation != epoch || submitting || !KiaCenterSettings.enabled(this)) break
                    val value = runCatching { source.read(control) }.getOrNull()
                    main.post { if (generation == epoch && !submitting) showValue(control, value) }
                }
            }
        }, 0, 1000, TimeUnit.MILLISECONDS)
    }

    override fun onPause() {
        if (!::speed.isInitialized) { super.onPause(); return }
        generation++
        polling?.cancel(false)
        polling = null
        setpointSubscription?.close()
        setpointSubscription = null
        picker?.dismiss()
        showTheme(null)
        main.removeCallbacks(clearMotion)
        clearMotion.run()
        odometer.text = MISSING
        outside.text = MISSING
        for (control in Climate.entries) showValue(control, null)
        super.onPause()
    }

    override fun onDestroy() {
        settingsListener?.close()
        io.shutdown()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun showValue(control: Climate, observed: Any?) {
        readings[control] = observed
        val view = cells.getValue(control)
        view.text = formatted(control, observed)
        view.setTextColor(if (observed == true) palette.success else palette.accent)
        (view.parent as View).contentDescription = title(control) + " · " + view.text
    }

    private fun enableControls(enabled: Boolean) {
        cells.values.forEach { (it.parent as View).isEnabled = enabled }
        themeCard.isEnabled = enabled
    }

    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun block(gap: Int = GAP) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) }
    private fun weight(gap: Boolean = false) = LinearLayout.LayoutParams(0, -2, 1f).apply {
        if (gap) marginStart = dp(GAP)
    }
    private fun text(s: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(if (bold) palette.primaryText else palette.secondaryText)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }
    private fun button(id: Int, action: () -> Unit) = Button(this).apply {
        setText(id); isAllCaps = false; minHeight = dp(48)
        setOnClickListener { action() }
    }

    private fun tile(label: String, metric: Boolean): Pair<LinearLayout, TextView> {
        val fill = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (metric) palette.surface else palette.button)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(PAD), dp(GAP), dp(PAD), dp(GAP))
            background = if (metric) fill else RippleDrawable(ColorStateList.valueOf(palette.ripple), fill, null)
            minimumHeight = dp(72)
            gravity = Gravity.CENTER_VERTICAL
            addView(text(label, 15))
            contentDescription = "$label · $MISSING"
        }
        val value = text(MISSING, if (metric) 28 else 22, true)
        card.addView(value)
        if (metric) card.contentDescription = null
        return card to value
    }

    private companion object {
        const val PAD = 16
        const val GAP = 8
        const val MISSING = "—"
        val THEME_IMAGES = intArrayOf(VehicleR.drawable.set_bg_split_img_cluster_usm_neo,
            VehicleR.drawable.set_bg_split_img_cluster_usm_connected, VehicleR.drawable.set_bg_split_img_cluster_usm_galactic)
    }
}
