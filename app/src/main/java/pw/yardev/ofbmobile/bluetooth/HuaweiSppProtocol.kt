package pw.yardev.ofbmobile.bluetooth

import java.io.ByteArrayOutputStream

/**
 * Huawei Bluetooth SPP protocol parser & builder for FreeBuds.
 */
object HuaweiSppProtocol {
    val CMD_INFO = byteArrayOf(0x01, 0x07)
    val CMD_BATTERY_READ = byteArrayOf(0x01, 0x08)
    val CMD_BATTERY_NOTIFY = byteArrayOf(0x01, 0x27)
    val CMD_ANC_READ = byteArrayOf(0x2B.toByte(), 0x2A.toByte())
    val CMD_ANC_SET = byteArrayOf(0x2B.toByte(), 0x04.toByte())
    val CMD_ANC_NOTIFY = byteArrayOf(0x2B.toByte(), 0x03.toByte())
    val CMD_DUAL_CONNECT_ENABLED_READ = byteArrayOf(0x2B.toByte(), 0x2F.toByte())
    val CMD_DUAL_CONNECT_ENABLED_WRITE = byteArrayOf(0x2B.toByte(), 0x2E.toByte())
    val CMD_DUAL_CONNECT_ENUMERATE = byteArrayOf(0x2B.toByte(), 0x31.toByte())
    val CMD_DUAL_CONNECT_PREFERRED_WRITE = byteArrayOf(0x2B.toByte(), 0x32.toByte())
    val CMD_DUAL_CONNECT_EXECUTE = byteArrayOf(0x2B.toByte(), 0x33.toByte())
    val CMD_DUAL_CONNECT_CHANGE_EVENT = byteArrayOf(0x2B.toByte(), 0x36.toByte())
    val CMD_AUTO_PAUSE_READ = byteArrayOf(0x2B.toByte(), 0x11.toByte())
    val CMD_AUTO_PAUSE_WRITE = byteArrayOf(0x2B.toByte(), 0x10.toByte())
    val CMD_DUAL_TAP_READ = byteArrayOf(0x01, 0x20)
    val CMD_DUAL_TAP_WRITE = byteArrayOf(0x01, 0x1F)
    val CMD_TRIPLE_TAP_READ = byteArrayOf(0x01, 0x26)
    val CMD_TRIPLE_TAP_WRITE = byteArrayOf(0x01, 0x25)
    val CMD_LONG_TAP_SPLIT_READ_BASE = byteArrayOf(0x2B.toByte(), 0x17.toByte())
    val CMD_LONG_TAP_SPLIT_WRITE_BASE = byteArrayOf(0x2B.toByte(), 0x16.toByte())
    val CMD_LONG_TAP_SPLIT_READ_ANC = byteArrayOf(0x2B.toByte(), 0x19.toByte())
    val CMD_LONG_TAP_SPLIT_WRITE_ANC = byteArrayOf(0x2B.toByte(), 0x18.toByte())
    val CMD_SWIPE_READ = byteArrayOf(0x2B.toByte(), 0x1F.toByte())
    val CMD_SWIPE_WRITE = byteArrayOf(0x2B.toByte(), 0x1E.toByte())
    val CMD_LOW_LATENCY = byteArrayOf(0x2B.toByte(), 0x6C.toByte())
    val CMD_EQ_WRITE = byteArrayOf(0x2B.toByte(), 0x49.toByte())
    val CMD_EQ_READ = byteArrayOf(0x2B.toByte(), 0x4A.toByte())
    val CMD_SOUND_QUALITY_WRITE = byteArrayOf(0x2B.toByte(), 0xA2.toByte())
    val CMD_SOUND_QUALITY_READ = byteArrayOf(0x2B.toByte(), 0xA3.toByte())
    val CMD_VOICE_LANGUAGE_WRITE = byteArrayOf(0x0C, 0x01)
    val CMD_VOICE_LANGUAGE_READ = byteArrayOf(0x0C, 0x02)

    /**
     * Compute CRC16 XMODEM (poly 0x1021, init 0x0000)
     */
    fun crc16Xmodem(data: ByteArray, offset: Int = 0, length: Int = data.size): ByteArray {
        var crc = 0
        for (i in offset until (offset + length)) {
            val b = data[i].toInt() and 0xFF
            crc = crc xor (b shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return byteArrayOf(
            ((crc shr 8) and 0xFF).toByte(),
            (crc and 0xFF).toByte()
        )
    }

    /**
     * Build an outgoing request packet.
     */
    fun buildPackage(cmd: ByteArray, params: List<Pair<Int, ByteArray>> = emptyList()): ByteArray {
        val bodyStream = ByteArrayOutputStream()
        bodyStream.write(cmd)
        for ((pType, pVal) in params) {
            bodyStream.write(pType)
            bodyStream.write(pVal.size)
            bodyStream.write(pVal)
        }
        val body = bodyStream.toByteArray()
        val length = body.size + 1

        val packetStream = ByteArrayOutputStream()
        packetStream.write(0x5A) // 'Z'
        packetStream.write((length shr 8) and 0xFF)
        packetStream.write(length and 0xFF)
        packetStream.write(0x00)
        packetStream.write(body)

        val partial = packetStream.toByteArray()
        val crc = crc16Xmodem(partial)
        packetStream.write(crc)

        return packetStream.toByteArray()
    }

    /**
     * Convenience builder for read request
     */
    fun buildReadRequest(cmd: ByteArray, paramIds: List<Int>): ByteArray {
        val params = paramIds.map { id -> Pair(id, ByteArray(0)) }
        return buildPackage(cmd, params)
    }

    /**
     * Parse incoming byte array into a HuaweiPackage.
     */
    fun parsePackage(data: ByteArray): HuaweiPackage? {
        if (data.size < 6) return null
        if (data[0] != 0x5A.toByte()) return null

        val length = ((data[1].toInt() and 0xFF) shl 8) or (data[2].toInt() and 0xFF)
        val expectedTotalSize = length + 5
        if (data.size < expectedTotalSize) return null
        if (data[3] != 0x00.toByte()) return null

        // Validate CRC16
        val expectedCrc = crc16Xmodem(data, 0, length + 3)
        if (expectedCrc[0] != data[length + 3] || expectedCrc[1] != data[length + 4]) {
            return null
        }

        val cmdId = byteArrayOf(data[4], data[5])
        val params = mutableMapOf<Int, ByteArray>()
        var pos = 6
        val end = length + 3
        while (pos + 2 <= end) {
            val pType = data[pos].toInt() and 0xFF
            val pLen = data[pos + 1].toInt() and 0xFF
            if (pos + 2 + pLen > end) break
            val pVal = data.copyOfRange(pos + 2, pos + 2 + pLen)
            params[pType] = pVal
            pos += 2 + pLen
        }

        return HuaweiPackage(cmdId, params)
    }
}

data class HuaweiPackage(
    val commandId: ByteArray,
    val parameters: Map<Int, ByteArray>
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HuaweiPackage) return false
        if (!commandId.contentEquals(other.commandId)) return false
        if (parameters.size != other.parameters.size) return false
        for ((k, v) in parameters) {
            val otherV = other.parameters[k] ?: return false
            if (!v.contentEquals(otherV)) return false
        }
        return true
    }

    override fun hashCode(): Int {
        var result = commandId.contentHashCode()
        result = 31 * result + parameters.hashCode()
        return result
    }

    fun getParamString(id: Int): String? {
        val bytes = parameters[id] ?: return null
        return try {
            String(bytes, Charsets.UTF_8).trim()
        } catch (_: Exception) {
            null
        }
    }
}
