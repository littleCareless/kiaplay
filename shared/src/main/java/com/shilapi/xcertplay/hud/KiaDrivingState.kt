package com.shilapi.xcertplay.hud

import kotlin.math.abs

/** f16 sensors; GEAR_PARK=4 is also verified in SDK30 android.car.CarSensorEvent. */
internal object KiaDrivingState {
    const val SPEED = 291504647
    const val GEAR = 289408000
    const val PARKING_BRAKE = 287310850
    fun parked(speedMetersPerSecond: Float?, clusterSpeed: Int?, gear: Int?, brake: Int?): Boolean {
        val stopped = if (speedMetersPerSecond != null) speedMetersPerSecond.isFinite() && abs(speedMetersPerSecond) == 0f
            else clusterSpeed == 0
        return stopped && (gear == 4 || brake == 1)
    }
}
