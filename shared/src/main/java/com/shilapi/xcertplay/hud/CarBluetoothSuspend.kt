package com.shilapi.xcertplay.hud

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Optional radio pause using already-authorized local ADB; pairing is never changed. */
object CarBluetoothSuspend {
    private const val TAG = "DiPlay-BT-Suspend"
    private const val PREFS = "diplay_bt_suspend"
    private const val KEY_RESTORE_ENABLED = "restore_initially_enabled"
    private const val STATE_TIMEOUT_MILLIS = 8_000L
    /** Clock growth below this is the time between two reads, not a sleep. */
    private const val MIN_SLEEP_MILLIS = 1_000L
    private val shell = AdbShell(TAG)
    /** The ADB command [turnOnIfOff] runs; tests replace it. The pause itself keeps using [shell] directly. */
    @Volatile internal var runShell: (Context, String) -> String? = { context, command -> shell.run(context, command) }
    /** How long the head unit had slept since it booted when [turnOnIfOff] last saw the radio on; null before that. */
    @Volatile private var sleptWhenRadioWasOn: Long? = null
    /** What [turnOnIfOff] did the last time it found the radio off, for diagnostic lines. */
    @Volatile var lastTurnOn: String = "none"
        private set
    private val worker = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "diplay-bt-suspend").apply { isDaemon = true }
    }
    private val gate = Any()
    private var lease: BluetoothSuspendLease? = null
    private var pending: ScheduledFuture<*>? = null

    private fun lease(context: Context): BluetoothSuspendLease = synchronized(gate) {
        lease ?: run {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            BluetoothSuspendLease(
                journal = object : BluetoothRestoreJournal {
                    override fun pending(): Boolean = prefs.getBoolean(KEY_RESTORE_ENABLED, false)
                    override fun write(pending: Boolean): Boolean = prefs.edit()
                        .putBoolean(KEY_RESTORE_ENABLED, pending).commit()
                },
                readEnabled = { radioEnabled(app) },
                requestEnabled = { enabled ->
                    // A non-null shell reply is not evidence that the radio changed state.
                    shell.run(app, if (enabled) "svc bluetooth enable" else "svc bluetooth disable")
                },
                awaitEnabled = { enabled -> awaitRadio(app, enabled) },
            ).also { lease = it }
        }
    }

    /**
     * [stillActive] is checked under the same lock as [resume]: an owner that closes, or a session
     * that ends, before the pause begins never leaves a lease that nothing will release.
     */
    fun suspend(
        context: Context,
        owner: Any,
        delayMillis: Long = 10_000L,
        log: (String) -> Unit = {},
        stillActive: () -> Boolean = { true },
    ) {
        synchronized(gate) {
            if (!stillActive()) return
            val state = lease(context)
            val ticket = state.begin(owner) ?: return
            pending?.cancel(false)
            val delay = delayMillis.coerceAtLeast(0)
            log("car Bluetooth pause in ${TimeUnit.MILLISECONDS.toSeconds(delay)} s")
            pending = worker.schedule({
                val radioBefore = state.radioEnabled()
                val paused = state.suspend(ticket)
                val outcome = BluetoothPauseOutcome.describe(paused, radioBefore, paused || state.isCurrent(ticket),
                    shell.lastAccess?.name)
                if (paused) Log.i(TAG, outcome) else Log.w(TAG, "$outcome; recovery retained if needed")
                log(outcome)
            }, delay, TimeUnit.MILLISECONDS)
        }
    }

    /** Retire only this controller's work; a late old-controller close cannot release a new one. */
    fun resume(context: Context, owner: Any, log: (String) -> Unit = {}) {
        synchronized(gate) {
            val state = lease(context)
            val ticket = state.end(owner) ?: state.recoveryOnAppOpen() ?: return
            pending?.cancel(false)
            pending = null
            worker.execute { restore(state, ticket, log) }
        }
    }

    fun onAppOpened(context: Context) {
        synchronized(gate) {
            val state = lease(context)
            val ticket = state.recoveryOnAppOpen() ?: return
            pending?.cancel(false)
            pending = null
            worker.execute { restore(state, ticket) }
        }
    }

    /** Bounded recovery before wireless bootstrap; never enables a radio that was already OFF. */
    fun resumeAndWait(context: Context, adapter: BluetoothAdapter?, timeoutMillis: Long = STATE_TIMEOUT_MILLIS): Boolean {
        val task = synchronized(gate) {
            val state = lease(context)
            val ticket = state.beforeHandshake()
            pending?.cancel(false)
            pending = null
            worker.submit<Boolean> { state.restore(ticket) }
        }
        return runCatching {
            task.get(timeoutMillis.coerceAtLeast(1), TimeUnit.MILLISECONDS) && adapter?.isEnabled == true
        }.getOrDefault(false)
    }

    /**
     * Turns Android Bluetooth on for wireless CarPlay, for head units that switch it off while they sleep (#918).
     * Call it only while the driver's switch for it is on, and never on the main thread: it waits up to 8 s for
     * the radio, or until [stillNeeded] says no.
     *
     * Two radios stay off: the one [suspend] paused, and one that went off since KiaPlay last saw it on although
     * the head unit did not sleep in between. The driver turned that one off, and a reconnect must not undo it.
     * With the screen off nothing is turned on: a lost connection is also retried in a parked car, whenever the
     * head unit wakes for a moment.
     *
     * The app API goes first here, unlike the pause above (which stays ADB-only on Kia/HUMAX): on the head
     * units this is for it needs no ADB. Whether a HUMAX unit allows it is not yet verified on a real K5.
     */
    fun turnOnIfOff(context: Context, log: (String) -> Unit, stillNeeded: () -> Boolean = { true }) {
        val app = context.applicationContext
        val sleptBefore = sleptWhenRadioWasOn
        // Only the first of the two clocks runs on while the head unit sleeps.
        val slept = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis()
        // Coming on already, often from the call KiaPlay made as it opened: wait for it, ask for nothing.
        if (radioState(app) == BluetoothAdapter.STATE_TURNING_ON) {
            if (awaitRadio(app, true, stillNeeded)) sleptWhenRadioWasOn = slept
            return
        }
        val radio = radioEnabled(app)
        if (radio == true) sleptWhenRadioWasOn = slept
        if (radio != false || isSuspendedByUs(app)) return
        val outcome = if (sleptBefore != null && slept - sleptBefore < MIN_SLEEP_MILLIS) {
            "left off, it was turned off while the head unit was awake"
        } else if (app.getSystemService(PowerManager::class.java)?.isInteractive == false) {
            "left off, the screen is off"
        } else {
            val allowed = adapterAllowed(app)
            val way = when {
                allowed && requestRadioViaAdapter(app, true) -> "app API"
                runCatching { runShell(app, "svc bluetooth enable") }.getOrNull() != null -> "ADB"
                else -> null
            }
            when {
                way == null -> "could not be turned on, app API " + (if (allowed) "refused" else "not available") +
                    ", ADB access ${shell.lastAccess?.name ?: "unknown"}"
                awaitRadio(app, true, stillNeeded) -> {
                    sleptWhenRadioWasOn = slept
                    "turned on ($way)"
                }
                else -> "still off when the wait ended ($way)"
            }
        }
        lastTurnOn = outcome
        log("Android Bluetooth was off: $outcome")
    }

    /** Whether the app adapter path may be tried on this unit (see [BluetoothRadioRequest.adapterAllowed]). */
    private fun adapterAllowed(app: Context): Boolean {
        val sdk = Build.VERSION.SDK_INT
        val connectGranted = sdk !in 31..32 ||
            app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        return BluetoothRadioRequest.adapterAllowed(sdk, wirelessConsentRequired(), connectGranted)
    }

    /**
     * Both wireless-consent resource names: `config_permissionReviewRequired` on
     * Android 8.x/9, renamed `config_wirelessConsentRequired` in Android 10.
     * A resource that exists but cannot be read counts as consent required.
     */
    private fun wirelessConsentRequired(): Boolean {
        for (name in listOf("config_permissionReviewRequired", "config_wirelessConsentRequired")) {
            val id = runCatching {
                Resources.getSystem().getIdentifier(name, "bool", "android")
            }.getOrDefault(0)
            if (id == 0) continue
            if (runCatching { Resources.getSystem().getBoolean(id) }.getOrDefault(true)) return true
        }
        return false
    }

    /** App-level radio control (BLUETOOTH_ADMIN, no ADB): true when the request was issued. */
    private fun requestRadioViaAdapter(context: Context, enabled: Boolean): Boolean = runCatching {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: BluetoothAdapter.getDefaultAdapter() ?: return@runCatching false
        if (enabled) adapter.enable() else adapter.disable()
    }.getOrDefault(false)

    fun isSuspendedByUs(context: Context): Boolean {
        val app = context.applicationContext
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_RESTORE_ENABLED, false) && radioEnabled(app) == false
    }

    private fun restore(state: BluetoothSuspendLease, ticket: Long, log: (String) -> Unit = {}) {
        val wasPaused = state.isSuspended()
        if (!state.restore(ticket)) {
            Log.w(TAG, "Bluetooth recovery incomplete or superseded")
            if (wasPaused) log("car Bluetooth recovery incomplete; KiaPlay retries when it opens again")
        } else if (wasPaused) {
            log("car Bluetooth back on")
        }
    }

    private fun radioState(context: Context): Int? = runCatching {
        (context.getSystemService(BluetoothManager::class.java)?.adapter ?: BluetoothAdapter.getDefaultAdapter())?.state
    }.getOrNull()

    private fun radioEnabled(context: Context): Boolean? = when (radioState(context)) {
        BluetoothAdapter.STATE_ON -> true
        BluetoothAdapter.STATE_OFF -> false
        else -> null
    }

    private fun awaitRadio(context: Context, enabled: Boolean, stillNeeded: () -> Boolean = { true }): Boolean {
        val deadline = SystemClock.elapsedRealtime() + STATE_TIMEOUT_MILLIS
        while (SystemClock.elapsedRealtime() < deadline && stillNeeded()) {
            if (radioEnabled(context) == enabled) return true
            SystemClock.sleep(100)
        }
        return radioEnabled(context) == enabled
    }
}
