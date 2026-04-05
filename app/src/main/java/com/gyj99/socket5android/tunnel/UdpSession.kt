package com.gyj99.socket5android.tunnel

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.ProxyType
import com.gyj99.socket5android.utils.Logger
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * UDP session: wraps UDP datagrams through SOCKS5 UDP association or
 * sends them via a TCP proxy as SOCKS5 UDP-over-TCP fallback.
 *
 * For HTTP proxies (which don't support UDP), UDP is dropped.
 * For SOCKS5 with UDP support, we use a UDP socket + SOCKS5 UDP ASSOCIATE.
 * Otherwise falls back to direct (no-proxy) if allowed.
 */
class UdpSession(
    val srcIp: ByteArray,
    val srcPort: Int,
    val dstIp: ByteArray,
    val dstPort: Int,
    private val proxyConfig: ProxyConfig,
    private val tunWriter: TunWriter
) {
    @Volatile private var closed = false
    val isClosed: Boolean get() = closed
    private var lastActiveMs: Long = System.currentTimeMillis()

    // For SOCKS5 UDP associate
    private var controlSocket: Socket? = null
    private var udpSocket: DatagramSocket? = null
    private var socks5UdpRelayIp: InetAddress? = null
    private var socks5UdpRelayPort: Int = 0

    val key: String get() = sessionKey(srcIp, srcPort, dstIp, dstPort)

    companion object {
        fun sessionKey(srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int): String =
            "udp:${srcIp.toHex()}:$srcPort->${dstIp.toHex()}:$dstPort"

        private fun ByteArray.toHex() = joinToString(".") { (it.toInt() and 0xFF).toString() }

        // UDP session idle timeout
        const val IDLE_TIMEOUT_MS = 60_000L

        private const val SOCKS5_VERSION: Byte = 0x05
        private const val CMD_UDP_ASSOCIATE: Byte = 0x03
        private const val ATYP_IPV4: Byte = 0x01
        private const val ATYP_DOMAIN: Byte = 0x03
    }

    val isExpired: Boolean
        get() = System.currentTimeMillis() - lastActiveMs > IDLE_TIMEOUT_MS

    fun handlePacket(payload: ByteArray) {
        if (closed) return
        lastActiveMs = System.currentTimeMillis()

        when (proxyConfig.type) {
            ProxyType.SOCKS5 -> handleSocks5Udp(payload)
            ProxyType.HTTP, ProxyType.HTTPS -> {
                Logger.d("UdpSession[$key] HTTP proxy does not support UDP, dropping")
            }
        }
    }

    private fun handleSocks5Udp(payload: ByteArray) {
        // Lazily establish UDP association
        if (udpSocket == null) {
            initSocks5UdpAssociate()
        }

        val sock = udpSocket ?: return
        val relayIp = socks5UdpRelayIp ?: return

        // Build SOCKS5 UDP request header
        // +----+------+------+----------+----------+----------+
        // |RSV | FRAG | ATYP | DST.ADDR | DST.PORT |   DATA   |
        // +----+------+------+----------+----------+----------+
        // | 2  |  1   |  1   | Variable |    2     | Variable |
        val dstAddrBytes = dstIp
        val udpHeader = ByteArray(4 + 4 + 2)
        udpHeader[0] = 0x00  // RSV
        udpHeader[1] = 0x00  // RSV
        udpHeader[2] = 0x00  // FRAG
        udpHeader[3] = ATYP_IPV4
        dstAddrBytes.copyInto(udpHeader, 4)
        udpHeader[8] = (dstPort ushr 8).toByte()
        udpHeader[9] = (dstPort and 0xFF).toByte()

        val udpData = udpHeader + payload
        val dp = DatagramPacket(udpData, udpData.size, relayIp, socks5UdpRelayPort)
        try {
            sock.send(dp)
        } catch (e: IOException) {
            Logger.w("UdpSession[$key] send error: ${e.message}")
            close()
        }
    }

    private fun initSocks5UdpAssociate() {
        try {
            // Open a local UDP socket
            val localUdp = DatagramSocket()
            udpSocket = localUdp

            // Connect TCP control channel to SOCKS5 proxy for UDP ASSOCIATE
            val ctrl = Socket()
            ctrl.connect(InetSocketAddress(proxyConfig.host, proxyConfig.port), 15_000)
            controlSocket = ctrl

            val out = ctrl.getOutputStream()
            val din = java.io.DataInputStream(ctrl.getInputStream())

            // Greeting
            val authMethods = if (proxyConfig.requiresAuth)
                byteArrayOf(0x00, 0x02) else byteArrayOf(0x00)
            out.write(byteArrayOf(SOCKS5_VERSION, authMethods.size.toByte()) + authMethods)
            out.flush()

            val ver = din.readByte()
            val method = din.readByte()

            if (method == 0x02.toByte()) {
                // Username/password auth
                val user = proxyConfig.username.toByteArray()
                val pass = proxyConfig.password.toByteArray()
                val authMsg = ByteArray(3 + user.size + pass.size)
                authMsg[0] = 0x01
                authMsg[1] = user.size.toByte()
                user.copyInto(authMsg, 2)
                authMsg[2 + user.size] = pass.size.toByte()
                pass.copyInto(authMsg, 3 + user.size)
                out.write(authMsg)
                out.flush()
                din.readByte() // ver
                val status = din.readByte()
                if (status != 0x00.toByte()) throw IOException("SOCKS5 UDP auth failed")
            }

            // UDP ASSOCIATE with 0.0.0.0:localPort (we'll accept from any)
            val localPort = localUdp.localPort
            val assocReq = byteArrayOf(
                SOCKS5_VERSION, CMD_UDP_ASSOCIATE, 0x00, ATYP_IPV4,
                0x00, 0x00, 0x00, 0x00,
                (localPort ushr 8).toByte(), (localPort and 0xFF).toByte()
            )
            out.write(assocReq)
            out.flush()

            // Read reply
            din.readByte() // VER
            val rep = din.readByte()
            if (rep != 0x00.toByte()) throw IOException("SOCKS5 UDP ASSOCIATE rejected: $rep")
            din.readByte() // RSV
            val atyp = din.readByte()
            val relayIp = when (atyp) {
                ATYP_IPV4 -> {
                    val ipBytes = ByteArray(4); din.readFully(ipBytes)
                    InetAddress.getByAddress(ipBytes)
                }
                else -> {
                    // Fallback
                    InetAddress.getByName(proxyConfig.host)
                }
            }
            val relayPort = ((din.readByte().toInt() and 0xFF) shl 8) or (din.readByte().toInt() and 0xFF)

            socks5UdpRelayIp = relayIp
            socks5UdpRelayPort = relayPort

            // Start reading UDP responses from relay
            startUdpReader(localUdp)

            Logger.d("UdpSession[$key] SOCKS5 UDP associate ready, relay=$relayIp:$relayPort")

        } catch (e: Exception) {
            Logger.w("UdpSession[$key] UDP associate failed: ${e.message}")
            close()
        }
    }

    private fun startUdpReader(sock: DatagramSocket) {
        Thread({
            val buf = ByteArray(65535)
            val dp = DatagramPacket(buf, buf.size)
            try {
                sock.soTimeout = 5000
                while (!closed) {
                    try {
                        sock.receive(dp)
                        lastActiveMs = System.currentTimeMillis()
                        processUdpReply(buf, dp.length)
                    } catch (e: java.net.SocketTimeoutException) {
                        if (isExpired) break
                    }
                }
            } catch (e: Exception) {
                if (!closed) Logger.d("UdpSession[$key] UDP reader ended: ${e.message}")
            } finally {
                close()
            }
        }, "udp-reader-$key").also { it.isDaemon = true }.start()
    }

    private fun processUdpReply(data: ByteArray, len: Int) {
        // Parse SOCKS5 UDP header
        if (len < 10) return
        // data[0-1] = RSV, data[2] = FRAG, data[3] = ATYP
        val atyp = data[3]
        val payloadOffset: Int
        val replyDstPort: Int

        when (atyp) {
            ATYP_IPV4 -> {
                payloadOffset = 4 + 4 + 2
                replyDstPort = ((data[8].toInt() and 0xFF) shl 8) or (data[9].toInt() and 0xFF)
            }
            else -> return
        }

        if (payloadOffset >= len) return
        val payload = data.copyOfRange(payloadOffset, len)

        // Send UDP packet back to device
        val packet = PacketUtils.buildUdpPacket(
            srcIp = dstIp,
            dstIp = srcIp,
            srcPort = dstPort,
            dstPort = srcPort,
            payload = payload
        )
        tunWriter.write(packet)
    }

    fun close() {
        if (!closed) {
            closed = true
            try { udpSocket?.close() } catch (_: Exception) {}
            try { controlSocket?.close() } catch (_: Exception) {}
            udpSocket = null
            controlSocket = null
        }
    }
}
