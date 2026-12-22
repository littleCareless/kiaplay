package com.shilapi.xcertplay.hud

import java.nio.ByteBuffer

internal class KiaClusterWriter : KiaPropertyWriter {
    override fun setInt(propertyId: Int, value: Int) = ClusterAccess.write(propertyId, value)
    override fun setString(propertyId: Int, value: String) = ClusterAccess.write(propertyId, value)
    override fun setBytes(propertyId: Int, value: ByteArray) = ClusterAccess.write(propertyId, value)
    override fun sendTp(tpId: Int, payload: ByteArray) =
        setBytes(KiaClusterProperties.CAN_TP_CMD, frame(tpId, payload))

    internal fun frame(tpId: Int, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + payload.size).putInt(tpId).putInt(payload.size).put(payload).array()
}
