package com.gyj99.socket5android.tunnel

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.utils.Logger
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reads raw IP packets from the TUN file descriptor, classifies them by
 * protocol (TCP / UDP), and dispatches them to the appropriate session.
 *
 * Also handles bypassing of LAN/loopback traffic (drop or pass-through).
 */
class TunForwarder(
    private val tunIn: InputStream,
    tunOut: FileOutputStream,
    private val proxyConfig: ProxyConfig,
    private val bypassLan: Boolean = true
) {
    private val running = AtomicBoolean(false)
    private val tunWriter = TunWriter(tunOut)
    private val sessionManager = SessionManager(proxyConfig, tunWriter)

    private var readerThread: Thread? = null

    // Private/LAN IP ranges to bypass
    private val lanRanges = listOf(
        IpRange(byteArrayOf(10, 0, 0, 0), 8),
        IpRange(byteArrayOf(172.toByte(), 16, 0, 0), 12),
        IpRange(byteArrayOf(192.toByte(), 168.toByte(), 0, 0), 16),
        IpRange(byteArrayOf(127, 0, 0, 0), 8),
        IpRange(byteArrayOf(169.toByte(), 254.toByte(), 0, 0), 16),
        IpRange(byteArrayOf(224.toByte(), 0, 0, 0), 4),       // multicast
        IpRange(byteArrayOf(255.toByte(), 255.toByte(), 255.toByte(), 255.toByte()), 32) // broadcast
    )

    fun start() {
        if (running.getAndSet(true)) return
        readerThread = Thread(::readLoop, "tun-forwarder").also {
            it.isDaemon = true
            it.start()
        }
        Logger.i("TunForwarder started")
    }

    fun stop() {
        running.set(false)
        readerThread?.interrupt()
        sessionManager.closeAll()
        Logger.i("TunForwarder stopped. ${sessionManager.getStats()}")
    }

    private fun readLoop() {
        val buf = ByteArray(32768)
        while (running.get()) {
            try {
                val len = tunIn.read(buf)
                if (len <= 0) continue
                val packet = buf.copyOf(len)
                processPacket(packet)
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                if (running.get()) Logger.w("TunForwarder read error: ${e.message}")
                break
            }
        }
        Logger.i("TunForwarder read loop ended")
    }

    private fun processPacket(packet: ByteArray) {
        if (packet.size < 20) return

        val version = PacketUtils.getIpVersion(packet)
        if (version != 4) {
            // IPv6 not implemented - silently drop
            return
        }

        val ipHeaderLen = PacketUtils.getIpHeaderLength(packet)
        val totalLen = PacketUtils.getIpTotalLength(packet)
        if (packet.size < totalLen || ipHeaderLen < 20) return

        val srcIp = PacketUtils.getSourceIp(packet)
        val dstIp = PacketUtils.getDestIp(packet)

        // Bypass LAN traffic if configured
        if (bypassLan && isLanAddress(dstIp)) {
            return
        }

        when (PacketUtils.getIpProtocol(packet)) {
            PacketUtils.PROTO_TCP -> handleTcp(packet, ipHeaderLen, srcIp, dstIp)
            PacketUtils.PROTO_UDP -> handleUdp(packet, ipHeaderLen, srcIp, dstIp)
            PacketUtils.PROTO_ICMP -> { /* drop ICMP */ }
            else -> { /* drop unknown protocols */ }
        }
    }

    private fun handleTcp(packet: ByteArray, ipHeaderLen: Int, srcIp: ByteArray, dstIp: ByteArray) {
        if (packet.size < ipHeaderLen + 20) return

        val srcPort = PacketUtils.getTcpSourcePort(packet, ipHeaderLen)
        val dstPort = PacketUtils.getTcpDestPort(packet, ipHeaderLen)
        val flags = PacketUtils.getTcpFlags(packet, ipHeaderLen).toInt() and 0xFF
        val isSyn = (flags and PacketUtils.TCP_SYN.toInt()) != 0
        val isRst = (flags and PacketUtils.TCP_RST.toInt()) != 0

        // New connection: SYN only (not SYN-ACK)
        val isAck = (flags and PacketUtils.TCP_ACK.toInt()) != 0
        if (isSyn && !isAck) {
            val session = sessionManager.getOrCreateTcpSession(srcIp, srcPort, dstIp, dstPort)
            session.handlePacket(packet)
            return
        }

        // Existing connection
        val session = sessionManager.getTcpSession(srcIp, srcPort, dstIp, dstPort)
        if (session != null && !session.isClosed) {
            session.handlePacket(packet)
        } else if (!isRst) {
            // Send RST for unknown connections (except if it's already a RST)
            sendTcpRst(dstIp, srcIp, dstPort, srcPort,
                PacketUtils.getTcpAckNumber(packet, ipHeaderLen),
                PacketUtils.getTcpSeqNumber(packet, ipHeaderLen) + 1)
        }
    }

    private fun handleUdp(packet: ByteArray, ipHeaderLen: Int, srcIp: ByteArray, dstIp: ByteArray) {
        if (packet.size < ipHeaderLen + 8) return

        val srcPort = PacketUtils.getUdpSourcePort(packet, ipHeaderLen)
        val dstPort = PacketUtils.getUdpDestPort(packet, ipHeaderLen)
        val payload = PacketUtils.getUdpPayload(packet, ipHeaderLen)

        if (payload.isEmpty()) return

        // DNS (port 53) always gets forwarded
        val session = sessionManager.getOrCreateUdpSession(srcIp, srcPort, dstIp, dstPort)
        session.handlePacket(payload)
    }

    private fun sendTcpRst(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seq: Long,
        ack: Long
    ) {
        val rst = PacketUtils.buildTcpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            seq = seq,
            ack = ack,
            flags = PacketUtils.TCP_RST.toInt() or PacketUtils.TCP_ACK.toInt()
        )
        tunWriter.write(rst)
    }

    private fun isLanAddress(ip: ByteArray): Boolean {
        if (!bypassLan) return false
        return lanRanges.any { it.contains(ip) }
    }

    /** Represents a CIDR IP range for matching */
    private class IpRange(private val network: ByteArray, private val prefixLen: Int) {
        fun contains(ip: ByteArray): Boolean {
            if (ip.size != 4 || network.size != 4) return false
            val fullBytes = prefixLen / 8
            val remainBits = prefixLen % 8

            for (i in 0 until fullBytes) {
                if ((ip[i].toInt() and 0xFF) != (network[i].toInt() and 0xFF)) return false
            }
            if (remainBits > 0 && fullBytes < 4) {
                val mask = (0xFF shl (8 - remainBits)) and 0xFF
                if ((ip[fullBytes].toInt() and mask) != (network[fullBytes].toInt() and mask)) return false
            }
            return true
        }
    }
}
