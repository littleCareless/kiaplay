package com.shilapi.xcertplay.airplay

import java.io.Closeable
import java.io.DataInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/** One authenticated type-130 stream, bound to the RTSP peer and a single SETUP seed. */
internal class VehicleStateChannel private constructor(
    local: InetAddress, private val peer: InetAddress, shared: ByteArray, seed: String,
    private val receive: (ByteArray, () -> Boolean) -> List<ByteArray>,
    private val updates: ((() -> Boolean) -> ByteArray?)?, private val shouldPoll: () -> Boolean,
    private val carriers: Carriers, private val label: String, private val log: (String) -> Unit,
) : Closeable {
    constructor(local: InetAddress, peer: InetAddress, shared: ByteArray, seed: String,
        protocol: VehicleStateProtocol, shouldPoll: () -> Boolean, carriers: Carriers = Carriers(), log: (String) -> Unit,
    ) : this(local, peer, shared, seed, { body, open -> listOfNotNull(protocol.receive(body, open)) },
        protocol::updates, shouldPoll, carriers, "Kia VSP", log)

    constructor(local: InetAddress, peer: InetAddress, shared: ByteArray, seed: String,
        handleUiSync: (ByteArray) -> List<ByteArray>, enabled: () -> Boolean, log: (String) -> Unit,
    ) : this(local, peer, shared, seed, { body, open -> if (open() && enabled()) handleUiSync(body) else emptyList() },
        null, { false }, Carriers(), "Kia UI sync", log)

    private val server = ServerSocket().apply { bind(InetSocketAddress(local, 0)) }
    val port: Int get() = server.localPort
    private val closed = AtomicBoolean(false)
    @Volatile private var connection: Socket? = null
    @Volatile private var poller: Thread? = null
    @Volatile private var reader: Thread? = null
    val connected: Boolean get() = connection != null && !closed.get()
    val isClosed: Boolean get() = closed.get()
    private fun key(shared: ByteArray, seed: String, direction: String) = AirPlayCrypto.hkdfSha512(
        shared, "DataStream-Salt$seed".toByteArray(), "DataStream-$direction-Encryption-Key".toByteArray(), 32)
    private val cipher = ControlCipher(key(shared, seed, "Output"), key(shared, seed, "Input"))
    private val outputLock = Any()
    @Volatile private var laneCarrier: Carrier? = null

    // Both lanes belong to the same CAF plugin. A push-only lane can inherit the peer's
    // framing until it receives its own valid request.
    class Carriers { @Volatile internal var last: Carrier? = null }
    internal data class Carrier(val kind: Int, val type: Int, val wrapped: Boolean) {
        fun unpack(body: ByteArray): ByteArray? {
            if (!wrapped) return body
            val plist = BplistCodec.decode(body) as? Map<*, *> ?: return null
            return (plist["params"] as? Map<*, *>)?.get("data") as? ByteArray
        }

        fun pack(body: ByteArray): ByteArray =
            if (wrapped) BplistCodec.encode(mapOf("params" to mapOf("data" to body))) else body

        companion object {
            fun from(kind: Int, type: Int, body: ByteArray): Carrier? {
                if (body.isEmpty() || (type != COMM && type != COMMAND)) return null
                val wrapped = body.size >= BPLIST.size && BPLIST.indices.all { body[it] == BPLIST[it] }
                // xcertplay's comm carrier allows zeroed transport metadata. LIVI uses tagged
                // sync/asyn packages. A reply or an unknown kind can never be a CAF request.
                val replyKind = when (kind) {
                    SYNC, ASYNC -> ASYNC
                    0 -> if (type == COMM && wrapped) 0 else return null
                    else -> return null
                }
                // The iPhone sends raw CAF as asyn/comm. In the receiver-to-phone
                // direction the duplex data stream carries commands (asyn/cmnd).
                val replyType = if (!wrapped && replyKind == ASYNC) COMMAND else type
                return Carrier(replyKind, replyType, wrapped)
            }
        }
    }

    fun start() = Thread({
        reader = Thread.currentThread()
        try {
            server.acceptFrom(peer).use { socket ->
                connection = socket
                if (closed.get()) return@use
                socket.tcpNoDelay = true
                val plain = DataInputStream(PlainFrames(DataInputStream(socket.getInputStream()), cipher))
                if (updates != null) poller = Thread({
                    try {
                        var reportedUpdate = false
                        while (!closed.get()) {
                            Thread.sleep(2000)
                            if (!shouldPoll()) continue
                            val carrier = laneCarrier ?: carriers.last ?: continue
                            updates.invoke { !closed.get() && shouldPoll() }?.let {
                                send(socket, carrier.kind, carrier.type, 0, carrier.pack(it))
                                if (!reportedUpdate) {
                                    reportedUpdate = true
                                    log("Kia VSP first updateNotify sent")
                                }
                            }
                        }
                    } catch (_: InterruptedException) {
                    } catch (e: Exception) { if (!closed.get()) { log("Kia VSP update stopped: " + e.javaClass.simpleName); close() } }
                }, "kia-vsp-updates").apply { isDaemon = true; start() }
                while (!closed.get()) {
                    val size = plain.readInt()
                    require(size in 32..262144) { "invalid VSP package size" }
                    val kind = plain.readInt()
                    plain.readLong()
                    val type = plain.readInt()
                    val token = plain.readLong()
                    plain.readInt()
                    val payload = ByteArray(size - 32).also(plain::readFully)
                    if (kind == SYNC) send(socket, REPLY, 0, token, byteArrayOf())
                    val carrier = Carrier.from(kind, type, payload) ?: continue
                    val message = carrier.unpack(payload) ?: continue
                    if (laneCarrier == null) {
                        log("$label incoming kind=${kind.toString(16)} type=${type.toString(16)} wrapped=${carrier.wrapped}")
                    }
                    receive(message) { !closed.get() }.forEach {
                        laneCarrier = carrier
                        carriers.last = carrier
                        send(socket, carrier.kind, carrier.type, 0, carrier.pack(it))
                    }
                }
            }
        } catch (e: Exception) {
            if (!closed.get()) log("$label channel ended: " + e.javaClass.simpleName)
        } finally { close() }
    }, "kia-vsp-stream").apply { isDaemon = true; start() }

    private fun send(socket: Socket, kind: Int, type: Int, token: Long, body: ByteArray) {
        val header = ByteBuffer.allocate(32).putInt(32 + body.size).putInt(kind).putLong(0).putInt(type)
            .putLong(token).putInt(0).array()
        synchronized(outputLock) { socket.getOutputStream().write(cipher.encrypt(header + body)) }
    }

    override fun close() {
        closed.set(true)
        safeClose(server)
        safeClose(connection)
        reader?.takeUnless { it === Thread.currentThread() }?.interrupt()
        poller?.takeUnless { it === Thread.currentThread() }?.interrupt()
    }

    /** Exposes decrypted bytes without assuming a package fits within one AEAD record. */
    private class PlainFrames(private val input: DataInputStream, private val cipher: ControlCipher) : InputStream() {
        private var frame = byteArrayOf()
        private var offset = 0
        private fun availableFrame() {
            while (offset == frame.size) {
                val lo = input.readUnsignedByte()
                val hi = input.readUnsignedByte()
                val size = lo or (hi shl 8)
                require(size > 0) { "Invalid encrypted record size" }
                val bytes = ByteArray(2 + size + 16)
                bytes[0] = lo.toByte()
                bytes[1] = hi.toByte()
                input.readFully(bytes, 2, size + 16)
                frame = cipher.decrypt(bytes).data
                offset = 0
            }
        }
        override fun read(): Int { availableFrame(); return frame[offset++].toInt() and 255 }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            availableFrame()
            val count = minOf(len, frame.size - offset)
            frame.copyInto(b, off, offset, offset + count)
            offset += count
            return count
        }
    }
    private companion object {
        val BPLIST = "bplist00".toByteArray(Charsets.US_ASCII)
        const val ASYNC = 0x6173796e
        const val SYNC = 0x73796e63
        const val REPLY = 0x72706c79
        const val COMMAND = 0x636d6e64
        const val COMM = 0x636f6d6d
    }
}
