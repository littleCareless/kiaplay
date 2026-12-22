package com.shilapi.xcertplay.hud

/**
 * iAP2 机动点 -> AMap NEW_ICON 图标码（仪表浮层用）。
 *
 * 这套码表是导航领域的通用词汇（高德 NEW_ICON），与具体车厂无关；
 * 供各个仪表浮层卡片共用。
 */
internal object ClusterIconTable {
    const val NONE = 0
    const val LEFT = 2
    const val RIGHT = 3
    const val SLIGHT_LEFT = 4
    const val SLIGHT_RIGHT = 5
    const val SHARP_LEFT = 6
    const val SHARP_RIGHT = 7
    const val U_TURN_LEFT = 8
    const val STRAIGHT = 9
    const val ROUNDABOUT_ENTER = 11
    const val ROUNDABOUT_EXIT = 12
    const val DESTINATION = 15
    const val ROUNDABOUT_ENTER_CLOCKWISE = 17
    const val ROUNDABOUT_EXIT_CLOCKWISE = 18
    const val U_TURN_RIGHT = 19

    /** 返回 icon 与环岛出口号（非环岛为 0）。 */
    fun of(type: Int, drivingSide: Int): Pair<Int, Int> {
        val leftHandTraffic = drivingSide == 1
        if (type in 28..46) {
            val icon = if (leftHandTraffic) ROUNDABOUT_ENTER_CLOCKWISE else ROUNDABOUT_ENTER
            return icon to (type - 27)
        }
        val icon = when (type) {
            1, 20 -> LEFT
            2, 21 -> RIGHT
            47 -> SHARP_LEFT
            48 -> SHARP_RIGHT
            13, 22, 49, 52 -> SLIGHT_LEFT
            14, 23, 50, 53 -> SLIGHT_RIGHT
            4, 18, 19, 26 -> if (leftHandTraffic) U_TURN_RIGHT else U_TURN_LEFT
            6 -> if (leftHandTraffic) ROUNDABOUT_ENTER_CLOCKWISE else ROUNDABOUT_ENTER
            7 -> if (leftHandTraffic) ROUNDABOUT_EXIT_CLOCKWISE else ROUNDABOUT_EXIT
            10, 12, 24, 25, 27 -> DESTINATION
            3, 5, 8, 9, 11, 51 -> STRAIGHT
            else -> NONE   // 未知不能变成假的直行箭头
        }
        return icon to 0
    }
}
