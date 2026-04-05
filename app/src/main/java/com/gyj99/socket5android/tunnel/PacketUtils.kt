package com.gyj99.socket5android.tunnel

import java.net.InetAddress
import java.nio.ByteBuffer

/**
 * Utilities for parsing and constructing IP/TCP/UDP packets.
 *
 * IPv4 Header:
 *   0      : Version(4) | IHL(4)
 *   1      : DSCP | ECN
 *   2-3    : Total Length
 *   4-5    : Identification
 *   6-7    : Flags | Fragment Offset
 *   8      : TTL
 *   9      : Protocol  (6=TCP, 17=UDP, 1=ICMP)
 *   10-11  : Header Checksum
 *   12-15  : Source IP
 *   16-19  : Destination IP
 *
 * TCP Header:
 *   0-1    : Source Port
 *   2-3    : Destination Port
 *   4-7    : Sequence Number
 *   8-11   : Acknowledgment Number
 *   12     : Data Offset(4) | Reserved(3) | NS
 *   13     : Flags (CWR ECE URG ACK PSH RST SYN FIN)
 *   14-15  : Window Size
 *   16-17  : Checksum
 *   18-19  : Urgent Pointer
 *
 * UDP Header:
 *   0-1    : Source Port
 *   2-3    : Destination Port
 *   4-5    : Length
 *   6-7    : Checksum
 */
object PacketUtils {

    const val PROTO_ICMP: Byte = 1
    const val PROTO_TCP: Byte = 6
    const val PROTO_UDP: Byte = 17

    // TCP flags
    const val TCP_FIN: Byte = 0x01
    const val TCP_SYN: Byte = 0x02
    const val TCP_RST: Byte = 0x04
    const val TCP_PSH: Byte = 0x08
    const val TCP_ACK: Byte = 0x10
    const val TCP_URG: Byte = 0x20

    // -------------------------------------------------------------------------
    // IPv4 parsing helpers
    // -------------------------------------------------------------------------

    fun getIpVersion(buf: ByteArray): Int = (buf[0].toInt() and 0xF0) ushr 4

    fun getIpHeaderLength(buf: ByteArray): Int = (buf[0].toInt() and 0x0F) * 4

    fun getIpTotalLength(buf: ByteArray): Int =
        ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)

    fun getIpProtocol(buf: ByteArray): Byte = buf[9]

    fun getSourceIp(buf: ByteArray): ByteArray = buf.copyOfRange(12, 16)

    fun getDestIp(buf: ByteArray): ByteArray = buf.copyOfRange(16, 20)

    fun getSourceIpAddress(buf: ByteArray): InetAddress = InetAddress.getByAddress(getSourceIp(buf))

    fun getDestIpAddress(buf: ByteArray): InetAddress = InetAddress.getByAddress(getDestIp(buf))

    // -------------------------------------------------------------------------
    // TCP parsing helpers
    // -------------------------------------------------------------------------

    fun getTcpSourcePort(buf: ByteArray, ipHeaderLen: Int): Int =
        ((buf[ipHeaderLen].toInt() and 0xFF) shl 8) or (buf[ipHeaderLen + 1].toInt() and 0xFF)

    fun getTcpDestPort(buf: ByteArray, ipHeaderLen: Int): Int =
        ((buf[ipHeaderLen + 2].toInt() and 0xFF) shl 8) or (buf[ipHeaderLen + 3].toInt() and 0xFF)

    fun getTcpSeqNumber(buf: ByteArray, ipHeaderLen: Int): Long {
        val off = ipHeaderLen
        return ((buf[off + 4].toLong() and 0xFF) shl 24) or
               ((buf[off + 5].toLong() and 0xFF) shl 16) or
               ((buf[off + 6].toLong() and 0xFF) shl 8) or
               (buf[off + 7].toLong() and 0xFF)
    }

    fun getTcpAckNumber(buf: ByteArray, ipHeaderLen: Int): Long {
        val off = ipHeaderLen
        return ((buf[off + 8].toLong() and 0xFF) shl 24) or
               ((buf[off + 9].toLong() and 0xFF) shl 16) or
               ((buf[off + 10].toLong() and 0xFF) shl 8) or
               (buf[off + 11].toLong() and 0xFF)
    }

    fun getTcpHeaderLength(buf: ByteArray, ipHeaderLen: Int): Int =
        ((buf[ipHeaderLen + 12].toInt() and 0xF0) ushr 4) * 4

    fun getTcpFlags(buf: ByteArray, ipHeaderLen: Int): Byte = buf[ipHeaderLen + 13]

    fun hasTcpFlag(buf: ByteArray, ipHeaderLen: Int, flag: Byte): Boolean =
        (getTcpFlags(buf, ipHeaderLen).toInt() and flag.toInt()) != 0

    fun getTcpWindowSize(buf: ByteArray, ipHeaderLen: Int): Int =
        ((buf[ipHeaderLen + 14].toInt() and 0xFF) shl 8) or (buf[ipHeaderLen + 15].toInt() and 0xFF)

    fun getTcpDataOffset(buf: ByteArray, ipHeaderLen: Int): Int =
        ipHeaderLen + getTcpHeaderLength(buf, ipHeaderLen)

    fun getTcpPayload(buf: ByteArray, ipHeaderLen: Int): ByteArray {
        val dataOffset = getTcpDataOffset(buf, ipHeaderLen)
        val totalLen = getIpTotalLength(buf)
        return if (dataOffset < totalLen) buf.copyOfRange(dataOffset, totalLen) else ByteArray(0)
    }

    // -------------------------------------------------------------------------
    // UDP parsing helpers
    // -------------------------------------------------------------------------

    fun getUdpSourcePort(buf: ByteArray, ipHeaderLen: Int): Int =
        ((buf[ipHeaderLen].toInt() and 0xFF) shl 8) or (buf[ipHeaderLen + 1].toInt() and 0xFF)

    fun getUdpDestPort(buf: ByteArray, ipHeaderLen: Int): Int =
        ((buf[ipHeaderLen + 2].toInt() and 0xFF) shl 8) or (buf[ipHeaderLen + 3].toInt() and 0xFF)

    fun getUdpLength(buf: ByteArray, ipHeaderLen: Int): Int =
        ((buf[ipHeaderLen + 4].toInt() and 0xFF) shl 8) or (buf[ipHeaderLen + 5].toInt() and 0xFF)

    fun getUdpPayload(buf: ByteArray, ipHeaderLen: Int): ByteArray {
        val udpLen = getUdpLength(buf, ipHeaderLen)
        val dataStart = ipHeaderLen + 8
        val dataLen = udpLen - 8
        return if (dataLen > 0) buf.copyOfRange(dataStart, dataStart + dataLen) else ByteArray(0)
    }

    // -------------------------------------------------------------------------
    // Packet building
    // -------------------------------------------------------------------------

    /**
     * Build an IPv4 + TCP packet.
     * @param srcIp   4-byte source IP
     * @param dstIp   4-byte destination IP
     * @param srcPort source TCP port
     * @param dstPort destination TCP port
     * @param seq     sequence number
     * @param ack     acknowledgment number
     * @param flags   TCP flags byte
     * @param window  window size
     * @param payload TCP payload (may be empty)
     */
    fun buildTcpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        window: Int = 65535,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        val ipHeaderLen = 20
        val tcpHeaderLen = 20
        val totalLen = ipHeaderLen + tcpHeaderLen + payload.size

        val buf = ByteBuffer.allocate(totalLen)

        // IP header
        buf.put((0x40 or 0x05).toByte())       // Version=4, IHL=5
        buf.put(0x00)                            // DSCP/ECN
        buf.putShort(totalLen.toShort())         // Total length
        buf.putShort(0x0000)                     // Identification
        buf.putShort(0x4000)                     // Flags=DF, Fragment offset=0
        buf.put(0x40)                            // TTL=64
        buf.put(PROTO_TCP)                       // Protocol=TCP
        buf.putShort(0x0000)                     // Checksum (filled later)
        buf.put(srcIp)                           // Source IP
        buf.put(dstIp)                           // Destination IP

        // TCP header
        buf.putShort(srcPort.toShort())          // Source port
        buf.putShort(dstPort.toShort())          // Destination port
        buf.putInt(seq.toInt())                  // Sequence number
        buf.putInt(ack.toInt())                  // Acknowledgment number
        buf.put((tcpHeaderLen / 4 shl 4).toByte()) // Data offset
        buf.put(flags.toByte())                  // Flags
        buf.putShort(window.toShort())           // Window size
        buf.putShort(0x0000)                     // Checksum (filled later)
        buf.putShort(0x0000)                     // Urgent pointer

        // Payload
        buf.put(payload)

        val bytes = buf.array()

        // Fill checksums
        val ipChecksum = ChecksumUtils.ipChecksum(bytes, 0, ipHeaderLen)
        bytes[10] = (ipChecksum ushr 8).toByte()
        bytes[11] = (ipChecksum and 0xFF).toByte()

        val tcpChecksum = ChecksumUtils.tcpChecksum(bytes, srcIp, dstIp, ipHeaderLen, tcpHeaderLen + payload.size)
        bytes[ipHeaderLen + 16] = (tcpChecksum ushr 8).toByte()
        bytes[ipHeaderLen + 17] = (tcpChecksum and 0xFF).toByte()

        return bytes
    }

    /**
     * Build an IPv4 + UDP packet.
     */
    fun buildUdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val totalLen = ipHeaderLen + udpHeaderLen + payload.size

        val buf = ByteBuffer.allocate(totalLen)

        // IP header
        buf.put((0x40 or 0x05).toByte())
        buf.put(0x00)
        buf.putShort(totalLen.toShort())
        buf.putShort(0x0000)
        buf.putShort(0x4000)
        buf.put(0x40)
        buf.put(PROTO_UDP)
        buf.putShort(0x0000)
        buf.put(srcIp)
        buf.put(dstIp)

        // UDP header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort((udpHeaderLen + payload.size).toShort())
        buf.putShort(0x0000)

        buf.put(payload)

        val bytes = buf.array()

        val ipChecksum = ChecksumUtils.ipChecksum(bytes, 0, ipHeaderLen)
        bytes[10] = (ipChecksum ushr 8).toByte()
        bytes[11] = (ipChecksum and 0xFF).toByte()

        val udpChecksum = ChecksumUtils.udpChecksum(bytes, srcIp, dstIp, ipHeaderLen, udpHeaderLen + payload.size)
        bytes[ipHeaderLen + 6] = (udpChecksum ushr 8).toByte()
        bytes[ipHeaderLen + 7] = (udpChecksum and 0xFF).toByte()

        return bytes
    }

    fun inetAddressToBytes(address: InetAddress): ByteArray = address.address
}
