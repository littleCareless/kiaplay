package com.shilapi.xcertplay.hud

import android.content.Context

/** Restores the previous instrument source only while our 110 value is still current. */
class KiaSourceLease(context: Context) {
    private val prefs = context.getSharedPreferences("kia_source_lease", Context.MODE_PRIVATE)
    private val lease = SourceValueLease(
        read = { KiaVehiclePlatform.readInt(KiaClusterProperties.HU_OPERATION_MODE) },
        write = { KiaVhalWriter().setInt(KiaClusterProperties.HU_OPERATION_MODE, it) },
        load = { if (prefs.contains("previous")) prefs.getInt("previous", 0) else null },
        save = { old -> prefs.edit().apply { if (old == null) remove("previous") else putInt("previous", old) }.commit() },
    )
    fun claim() = lease.claim()
    fun restore() = lease.restore()
    fun abandon() = lease.abandon()
}

/** Kept independent from Android so read/write failures and ownership changes are testable. */
internal class SourceValueLease(
    private val read: () -> Int?, private val write: (Int) -> Boolean,
    private val load: () -> Int?, private val save: (Int?) -> Boolean,
) {
    fun claim(): Boolean {
        val value = read()?.takeIf { it in 0..255 } ?: return false
        if (value == 110) return load() != null
        if (load() != null && !save(null)) return false // another source superseded us
        if (!save(value)) return false // journal before mutating the car
        if (write(110)) return true
        // A failed tool may already have changed the HAL; retain the journal for recovery.
        return false
    }
    fun abandon(): Boolean = save(null)
    fun restore(): Boolean {
        val previous = load() ?: return true
        val current = read() ?: return false // retain recovery information on read failure
        if (current == 110 && !write(previous)) return false
        return save(null) // another app/source owns the value: leave it alone
    }
}
