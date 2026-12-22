package com.shilapi.xcertplay.hud

/** 仪表浮层的下一个转向指引。图标沿用 AMap NEW_ICON 词汇。 */
data class ClusterTurnGuidance(
    val icon: Int,
    val roundaboutExit: Int,
    val distanceMeters: Int,
    val road: String,
    /** 卡片下方信息条的路线级到达/时长/距离。 */
    val arrivalEpochSeconds: Long? = null,
    val remainingSeconds: Long? = null,
    val remainingMeters: Long? = null,
) {
    companion object {
        internal fun from(maneuver: AppleManeuver): ClusterTurnGuidance {
            val (icon, exit) = ClusterIconTable.of(maneuver.type, maneuver.drivingSide)
            return ClusterTurnGuidance(
                icon = icon,
                roundaboutExit = exit,
                distanceMeters = maneuver.distanceMeters.coerceAtLeast(0),
                road = maneuver.road,
                arrivalEpochSeconds = maneuver.arrivalEpochSeconds,
                remainingSeconds = maneuver.remainingSeconds,
                remainingMeters = maneuver.remainingMeters,
            )
        }
    }
}
