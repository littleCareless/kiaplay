package com.shilapi.xcertplay

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import com.shilapi.xcertplay.airplay.CarPlayMediaButton
import com.shilapi.xcertplay.hud.CarPlayCallCard
import com.shilapi.xcertplay.hud.CarPlayCalls
import com.shilapi.xcertplay.hud.KiaSourceLease
import com.shilapi.xcertplay.hud.KiaVehiclePlatform
import com.shilapi.xcertplay.hud.OutputSettings
import com.shilapi.xcertplay.orchestration.CarPlayController
import java.util.concurrent.Executors

/** No projection/signature permissions or invented MCU key messages are required. */
internal object HumaxWheelKeys {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "kia-source-lease").apply { isDaemon = true } }
    private val router = HumaxKeyRouter()
    private var context: Context? = null
    private var controller: CarPlayController? = null
    private var lease: KiaSourceLease? = null
    private var sourceRequested = false
    @Volatile private var sourceOwned = false
    private var mediaActive = false
    private var mediaFocusOwned = true
    private val components = listOf(HumaxVoiceKeyReceiver::class.java,
        HumaxMediaKeyReceiver::class.java, HumaxCallKeyReceiver::class.java)
    @Volatile private var enabled = emptySet<Class<*>>()
    @Volatile private var lastEvent = "none"
    @Volatile private var broadcasts = 0L
    @Volatile private var inactiveBroadcasts = 0L
    @Volatile private var malformedBroadcasts = 0L
    @Volatile private var learningBroadcasts = 0L
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (controller != null) main.postDelayed(this, 500)
        }
    }

    /** Called by the startup provider, including receiver-only process starts after a crash/kill. */
    fun recover(context: Context) {
        // Clear disabled overrides left by 0.2.24. Firmware caches discovered metadata and does not
        // track session-time component toggles. Receivers stay discoverable; routing is gated below.
        components.forEach { component(context, it) }
        if (KiaVehiclePlatform.detected()) io.execute { KiaSourceLease(context.applicationContext).restore() }
    }

    fun start(context: Context, next: CarPlayController) {
        if (!KiaVehiclePlatform.detected()) return
        main.post {
            if (controller === next) { refresh(); return@post }
            stopNow()
            this.context = context.applicationContext
            controller = next
            KiaCarServices.start(context)
            if (KiaVehiclePlatform.detected()) lease = KiaSourceLease(context.applicationContext)
            tick.run()
        }
    }
    fun stop(expected: CarPlayController) { main.post { if (controller === expected) stopNow() } }
    private fun stopNow() {
        KiaCarServices.stop()
        main.removeCallbacks(tick)
        lease?.let { previous -> io.execute { previous.restore() } }
        enabled = emptySet(); controller = null; lease = null; sourceRequested = false
        sourceOwned = false
        mediaActive = false; mediaFocusOwned = true; router.reset()
    }
    fun mediaChanged(active: Boolean) { main.post { mediaActive = active; refresh() } }
    fun focusChanged(change: Int) { main.post {
        if (change == android.media.AudioManager.AUDIOFOCUS_LOSS) {
            mediaFocusOwned = false
            sourceRequested = false
            sourceOwned = false
            lease?.let { current -> io.execute { current.abandon() } }
        } else if (change == android.media.AudioManager.AUDIOFOCUS_GAIN) mediaFocusOwned = true
        refresh()
    } }
    fun refreshSettings() { main.post { refresh() } }
    private fun refresh() {
        val app = context ?: return
        val active = controller?.activeAirPlaySessionToken() != null &&
            KiaVehiclePlatform.detected() && OutputSettings.humaxControls(app)
        val nativeBluetooth = AirPlayPersistence.loadCarBluetoothAudio(app)
        val wanted = if (!active) emptySet() else buildSet {
            add(HumaxVoiceKeyReceiver::class.java)
            if (!nativeBluetooth) {
                if (mediaFocusOwned) add(HumaxMediaKeyReceiver::class.java)
                add(HumaxCallKeyReceiver::class.java)
            }
        }
        if (wanted != enabled) {
            enabled = wanted
            if (!active) router.reset()
            WheelKeyLog.note("Humax controls active=$active nativeBluetooth=$nativeBluetooth receivers=${wanted.size}")
        }
        // Mark CarPlay on the instrument only when its media becomes the active source.
        if (active && mediaActive && mediaFocusOwned && !sourceRequested) {
            sourceRequested = true
            lease?.let { current -> io.execute {
                val owned = current.claim()
                main.post { if (lease === current) sourceOwned = owned }
            } }
        } else if (!active && sourceRequested) {
            sourceRequested = false
            sourceOwned = false
            lease?.let { current -> io.execute { current.restore() } }
        }
    }
    private fun component(context: Context, type: Class<*>) {
        runCatching {
            val name = ComponentName(context, type)
            val state = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            if (context.packageManager.getComponentEnabledSetting(name) != state)
                context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP)
        }.onFailure { WheelKeyLog.note("Humax receiver update failed: ${it.javaClass.simpleName}") }
    }
    fun receive(context: Context, intent: Intent, type: Class<*>) {
        if (intent.action != "android.intent.action.GLOBAL_BUTTON") return
        broadcasts++
        @Suppress("DEPRECATION")
        val e = runCatching { intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) }.getOrNull()
        if (e == null) {
            malformedBroadcasts++
            WheelKeyLog.note("Humax broadcast missing KeyEvent")
            return
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0)
            WheelKeyLog.note("Humax broadcast received key=${e.keyCode} scan=${e.scanCode}")
        // Learning must also work with no connected iPhone, no accessibility service and no
        // vehicle platform session. This is the firmware's explicit broadcast, not window input.
        if (WheelKeyLearning.dispatch(e)) { learningBroadcasts++; return }
        val app = this.context ?: context.applicationContext
        val current = controller
        if (current?.activeAirPlaySessionToken() == null) {
            inactiveBroadcasts++
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0)
                WheelKeyLog.note("Humax broadcast key=${e.keyCode} ignored: no active CarPlay session")
            return
        }
        if (!OutputSettings.humaxControls(app) || type !in enabled) return
        handleKeyEvent(e, "broadcast")
    }

    /** Fallback when firmware also injects the key. Never swallow a raw key without routing it. */
    fun handleKeyEvent(e: KeyEvent, source: String): Boolean {
        if (WheelKeyLearning.dispatch(e)) return true
        val current = controller ?: return false
        val app = context ?: return false
        if (current.activeAirPlaySessionToken() == null || !OutputSettings.humaxControls(app) || !ownsKey(e.keyCode)) return false
        if (e.action != KeyEvent.ACTION_DOWN && e.action != KeyEvent.ACTION_UP) return false
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0)
            WheelKeyLog.note("Humax input source=$source key=${e.keyCode} downTime=${e.downTime}")
        val action = router.accept(HumaxKeyRouter.Input(e.keyCode, e.action == KeyEvent.ACTION_DOWN,
            e.downTime, e.eventTime, e.repeatCount, e.isLongPress, e.isCanceled, e.deviceId)) ?: return true
        val sent = when (action) {
            HumaxKeyRouter.Action.SIRI -> current.requestSiri()
            HumaxKeyRouter.Action.NEXT -> { CarPlayMediaKeys.onExternalMediaKey(CarPlayMediaButton.NEXT, "humax-wheel"); true }
            HumaxKeyRouter.Action.PREVIOUS -> { CarPlayMediaKeys.onExternalMediaKey(CarPlayMediaButton.PREVIOUS, "humax-wheel"); true }
            HumaxKeyRouter.Action.PLAY_PAUSE -> { CarPlayMediaKeys.onExternalMediaKey(CarPlayMediaButton.PLAY_PAUSE, "humax-wheel"); true }
            HumaxKeyRouter.Action.ANSWER_OR_DIAL -> when (CarPlayCalls.current()?.phase) {
                CarPlayCallCard.Phase.RINGING -> current.answerCall()
                CarPlayCallCard.Phase.ACTIVE, CarPlayCallCard.Phase.DIALING -> current.endCall()
                null -> current.requestSiri() // dial by Siri; no unsupported InitiateCall wire format
            }
            HumaxKeyRouter.Action.END -> CarPlayCalls.current()?.let { current.endCall() } ?: false
        }
        lastEvent = "source=$source key=${e.keyCode} action=$action sent=$sent"
        WheelKeyLog.note("Humax $lastEvent") // never include number, contact or call UUID
        return true
    }
    fun ownsKey(keyCode: Int): Boolean = when (keyCode) {
        231 -> HumaxVoiceKeyReceiver::class.java in enabled
        274, 275, 166, 167 -> HumaxMediaKeyReceiver::class.java in enabled
        5, 6 -> HumaxCallKeyReceiver::class.java in enabled
        else -> false
    }
    fun report(): String = "Humax controls: receivers=${enabled.size} discovery=static-passive " +
        "platform=${KiaVehiclePlatform.detected()} sessionActive=${controller?.activeAirPlaySessionToken() != null} " +
        "setting=${context?.let(OutputSettings::humaxControls)} " +
        "broadcasts=$broadcasts learning=$learningBroadcasts inactive=$inactiveBroadcasts malformed=$malformedBroadcasts " +
        "sourceRequested=$sourceRequested sourceOwned=$sourceOwned last=$lastEvent"
}

class HumaxVoiceKeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = HumaxWheelKeys.receive(context, intent, javaClass)
}
class HumaxMediaKeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = HumaxWheelKeys.receive(context, intent, javaClass)
}
class HumaxCallKeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = HumaxWheelKeys.receive(context, intent, javaClass)
}
