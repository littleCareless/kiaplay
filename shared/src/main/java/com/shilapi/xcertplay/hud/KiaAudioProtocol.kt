package com.shilapi.xcertplay.hud

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** MCU audio framing. Raw/unknown commands deliberately have no encoder. */
object KiaAudioProtocol {
    const val CMD_PROPERTY = 561031177
    const val EVENT_PROPERTY = 561029136
    class Frame(val command: Int, payload: ByteArray) {
        private val bytes = payload.copyOf()
        val payload: ByteArray get() = bytes.copyOf()
    }
    enum class FlagCommand(val id: Int) {
        MICROPHONE_MUTE(16), SPEED_VOLUME(18), FLAT_EQ(21), QUIET(22), LAST_VOLUME(32), LAST_SETUP(33)
    }
    fun flag(command: FlagCommand, enabled: Boolean): ByteArray =
        encode(command.id, byteArrayOf(if (enabled) 1 else 0))
    fun tone(audioMode: Int, band: Int, value: Int): ByteArray {
        require(audioMode in 0..255 && band in 0..2 && value in -10..10)
        return encode(5, byteArrayOf(audioMode.toByte(), band.toByte(), value.toByte()))
    }
    fun position(audioMode: Int, axis: Int, value: Int): ByteArray {
        require(audioMode in 0..255 && axis in 0..1 && value in -10..10)
        return encode(6, byteArrayOf(audioMode.toByte(), axis.toByte(), value.toByte()))
    }
    fun loudness(value: Int): ByteArray {
        require(value in 0..2)
        return encode(8, byteArrayOf(value.toByte()))
    }
    fun duck(start: Boolean, level: Int): ByteArray {
        require(level in 0..255)
        return encode(9, byteArrayOf(if (start) 0 else 1, level.toByte()))
    }
    private fun encode(command: Int, payload: ByteArray): ByteArray = ByteBuffer.allocate(8 + payload.size)
        .order(ByteOrder.BIG_ENDIAN).putInt(command).putInt(payload.size).put(payload).array()
    fun decode(bytes: ByteArray): Frame? {
        if (bytes.size !in 8..4_104) return null
        val frame = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val command = frame.int
        val length = frame.int
        if (command !in 0..255 || length < 0 || length != frame.remaining()) return null
        return Frame(command, ByteArray(length).also { frame.get(it) })
    }
    data class VolumeSnapshot(val mainLas: Int?, val mixLas: Int, val alertLas: Int,
        val finished: Boolean, val fm: Int, val bluetooth: Int, val ring: Int, val call: Int,
        val carlifeNavigation: Int, val carlifeTts: Int, val emergency: Int)
    fun volumes(frame: Frame): VolumeSnapshot? {
        val p = frame.payload
        if (frame.command != 128 || p.size < 18) return null
        fun at(i: Int) = p[i].toInt() and 255
        return VolumeSnapshot((at(0) + 1).takeIf { it in setOf(1, 2, 3, 4, 5, 8, 11) },
            at(1).takeUnless { it == 0 } ?: 14, at(2).takeUnless { it == 0 } ?: 17,
            at(4) == 0, at(6), at(7), at(8), at(9), at(12), at(13), at(17))
    }
}
