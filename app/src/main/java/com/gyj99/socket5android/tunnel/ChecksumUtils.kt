package com.gyj99.socket5android.tunnel

object ChecksumUtils {

    /**
     * Standard one's complement checksum.
     */
    private fun ones_complement_sum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + length - 1) {
            sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
        }
        // odd byte
        if ((length and 1) != 0) {
            sum += (buf[offset + length - 1].toInt() and 0xFF) shl 8
        }
        // fold carries
        while (sum ushr 16 != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    /**
     * IPv4 header checksum.
     */
    fun ipChecksum(buf: ByteArray, offset: Int, headerLen: Int): Int {
        return ones_complement_sum(buf, offset, headerLen)
    }

    /**
     * TCP checksum (with IPv4 pseudo-header).
     */
    fun tcpChecksum(
        buf: ByteArray,
        srcIp: ByteArray,
        dstIp: ByteArray,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        // Build pseudo-header: src IP (4) + dst IP (4) + zero (1) + proto (1) + tcp len (2)
        val pseudo = ByteArray(12 + tcpLen)
        System.arraycopy(srcIp, 0, pseudo, 0, 4)
        System.arraycopy(dstIp, 0, pseudo, 4, 4)
        pseudo[8] = 0
        pseudo[9] = PacketUtils.PROTO_TCP
        pseudo[10] = (tcpLen ushr 8).toByte()
        pseudo[11] = (tcpLen and 0xFF).toByte()
        System.arraycopy(buf, tcpOffset, pseudo, 12, tcpLen)
        return ones_complement_sum(pseudo, 0, pseudo.size)
    }

    /**
     * UDP checksum (with IPv4 pseudo-header).
     */
    fun udpChecksum(
        buf: ByteArray,
        srcIp: ByteArray,
        dstIp: ByteArray,
        udpOffset: Int,
        udpLen: Int
    ): Int {
        val pseudo = ByteArray(12 + udpLen)
        System.arraycopy(srcIp, 0, pseudo, 0, 4)
        System.arraycopy(dstIp, 0, pseudo, 4, 4)
        pseudo[8] = 0
        pseudo[9] = PacketUtils.PROTO_UDP
        pseudo[10] = (udpLen ushr 8).toByte()
        pseudo[11] = (udpLen and 0xFF).toByte()
        System.arraycopy(buf, udpOffset, pseudo, 12, udpLen)
        return ones_complement_sum(pseudo, 0, pseudo.size)
    }
}
