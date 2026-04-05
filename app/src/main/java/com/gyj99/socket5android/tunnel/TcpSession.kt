package com.gyj99.socket5android.tunnel

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.proxy.ProxyConnector
import com.gyj99.socket5android.utils.Logger
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Represents one TCP flow: device ↔ TUN ↔ TcpSession ↔ proxy ↔ remote server.
 *
 * TCP state machine (simplified):
 *  LISTEN → SYN_RCVD → ESTABLISHED → FIN_WAIT → CLOSED
 *
 * Sequence-number space:
 *  - mySeq  : sequence number for packets we send to the device (starts at random)
 *  - theirSeq : expected next sequence number from the device (tracks device's seq)
 */
class TcpSession(
    val srcIp: ByteArray,       // device IP (4 bytes)
    val srcPort: Int,           // device port
    val dstIp: ByteArray,       // destination IP (4 bytes)
    val dstPort: Int,           // destination port
    private val proxyConfig: ProxyConfig,
    private val tunWriter: TunWriter
) {
    enum class State { LISTEN, SYN_RCVD, ESTABLISHED, FIN_WAIT_1, FIN_WAIT_2, CLOSED }

    @Volatile var state: State = State.LISTEN
    val isClosed: Boolean get() = state == State.CLOSED

    // Our sequence number (what we send to device)
    private val mySeq = AtomicLong((Math.random() * Int.MAX_VALUE).toLong() and 0xFFFFFFFFL)
    // Device's sequence number (what we expect to receive from device)
    @Volatile private var theirSeq: Long = 0L
    // Track if we've received device FIN
    private val deviceFinReceived = AtomicBoolean(false)

    private var proxySocket: Socket? = null
    private var proxyIn: InputStream? = null
    private var proxyOut: OutputStream? = null

    // Buffer for data received before proxy is connected
    private val pendingFromDevice = ArrayDeque<ByteArray>()
    private val pendingLock = Object()
    private val proxyConnected = AtomicBoolean(false)

    val key: String get() = sessionKey(srcIp, srcPort, dstIp, dstPort)

    companion object {
        fun sessionKey(srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int): String =
            "${srcIp.toHex()}:$srcPort->${dstIp.toHex()}:$dstPort"

        private fun ByteArray.toHex() = joinToString(".") { (it.toInt() and 0xFF).toString() }

        private const val PROXY_READ_TIMEOUT_MS = 30_000
        private const val MAX_SEGMENT_SIZE = 1400
    }

    /**
     * Handle incoming packet from the device (via TUN).
     */
    fun handlePacket(packet: ByteArray) {
        val ipHeaderLen = PacketUtils.getIpHeaderLength(packet)
        val flags = PacketUtils.getTcpFlags(packet, ipHeaderLen).toInt() and 0xFF
        val isSyn = (flags and PacketUtils.TCP_SYN.toInt()) != 0
        val isAck = (flags and PacketUtils.TCP_ACK.toInt()) != 0
        val isFin = (flags and PacketUtils.TCP_FIN.toInt()) != 0
        val isRst = (flags and PacketUtils.TCP_RST.toInt()) != 0
        val pktSeq = PacketUtils.getTcpSeqNumber(packet, ipHeaderLen)
        val payload = PacketUtils.getTcpPayload(packet, ipHeaderLen)

        if (isRst) {
            Logger.d("TcpSession[$key] RST received, closing")
            closeSession()
            return
        }

        when (state) {
            State.LISTEN -> {
                if (isSyn && !isAck) {
                    theirSeq = (pktSeq + 1) and 0xFFFFFFFFL
                    state = State.SYN_RCVD
                    // Send SYN-ACK
                    sendToDevice(
                        flags = PacketUtils.TCP_SYN.toInt() or PacketUtils.TCP_ACK.toInt(),
                        seq = mySeq.get(),
                        ack = theirSeq,
                        payload = ByteArray(0)
                    )
                    mySeq.set((mySeq.get() + 1) and 0xFFFFFFFFL)
                    // Start proxy connection in background
                    connectToProxy()
                }
            }

            State.SYN_RCVD -> {
                if (isAck) {
                    state = State.ESTABLISHED
                    Logger.d("TcpSession[$key] ESTABLISHED")
                }
                if (payload.isNotEmpty()) {
                    enqueueFromDevice(payload)
                }
            }

            State.ESTABLISHED -> {
                if (payload.isNotEmpty()) {
                    theirSeq = (pktSeq + payload.size) and 0xFFFFFFFFL
                    // ACK the data
                    sendToDevice(
                        flags = PacketUtils.TCP_ACK.toInt(),
                        seq = mySeq.get(),
                        ack = theirSeq,
                        payload = ByteArray(0)
                    )
                    enqueueFromDevice(payload)
                }
                if (isFin) {
                    theirSeq = (pktSeq + 1 + payload.size) and 0xFFFFFFFFL
                    deviceFinReceived.set(true)
                    state = State.FIN_WAIT_1
                    sendToDevice(
                        flags = PacketUtils.TCP_ACK.toInt(),
                        seq = mySeq.get(),
                        ack = theirSeq,
                        payload = ByteArray(0)
                    )
                    // Signal proxy input stream to stop
                    proxySocket?.shutdownOutput()
                }
            }

            State.FIN_WAIT_1, State.FIN_WAIT_2 -> {
                if (isAck) {
                    state = State.FIN_WAIT_2
                }
                if (isFin) {
                    theirSeq = (pktSeq + 1) and 0xFFFFFFFFL
                    sendToDevice(
                        flags = PacketUtils.TCP_ACK.toInt(),
                        seq = mySeq.get(),
                        ack = theirSeq,
                        payload = ByteArray(0)
                    )
                    closeSession()
                }
            }

            State.CLOSED -> { /* ignore */ }
        }
    }

    private fun enqueueFromDevice(data: ByteArray) {
        synchronized(pendingLock) {
            if (proxyConnected.get()) {
                forwardToProxy(data)
            } else {
                pendingFromDevice.addLast(data)
            }
        }
    }

    private fun forwardToProxy(data: ByteArray) {
        try {
            proxyOut?.write(data)
            proxyOut?.flush()
        } catch (e: IOException) {
            Logger.w("TcpSession[$key] error writing to proxy: ${e.message}")
            closeSession()
        }
    }

    private fun connectToProxy() {
        Thread({
            try {
                val dstAddress = InetAddress.getByAddress(dstIp)
                val dstHostStr = dstAddress.hostAddress ?: return@Thread

                Logger.d("TcpSession[$key] connecting via proxy to $dstHostStr:$dstPort")
                val connector = ProxyConnector.create(proxyConfig)
                val socket = connector.connect(dstHostStr, dstPort)
                socket.soTimeout = PROXY_READ_TIMEOUT_MS

                proxySocket = socket
                proxyIn = socket.getInputStream()
                proxyOut = socket.getOutputStream()

                // Flush buffered data
                synchronized(pendingLock) {
                    proxyConnected.set(true)
                    while (pendingFromDevice.isNotEmpty()) {
                        forwardToProxy(pendingFromDevice.removeFirst())
                    }
                }

                // Start reading from proxy and sending to device
                startProxyReader()

            } catch (e: Exception) {
                Logger.w("TcpSession[$key] proxy connect failed: ${e.message}")
                sendRst()
                closeSession()
            }
        }, "tcp-proxy-connect-$key").also { it.isDaemon = true }.start()
    }

    private fun startProxyReader() {
        Thread({
            val buf = ByteArray(MAX_SEGMENT_SIZE)
            try {
                val input = proxyIn ?: return@Thread
                while (!isClosed) {
                    val read = input.read(buf)
                    if (read == -1) break
                    if (read > 0) {
                        sendDataToDevice(buf.copyOf(read))
                    }
                }
            } catch (e: IOException) {
                if (!isClosed) Logger.d("TcpSession[$key] proxy read ended: ${e.message}")
            } finally {
                // Send FIN to device
                if (!isClosed && state == State.ESTABLISHED) {
                    state = State.FIN_WAIT_1
                    sendToDevice(
                        flags = PacketUtils.TCP_FIN.toInt() or PacketUtils.TCP_ACK.toInt(),
                        seq = mySeq.get(),
                        ack = theirSeq,
                        payload = ByteArray(0)
                    )
                    mySeq.set((mySeq.get() + 1) and 0xFFFFFFFFL)
                }
                closeSession()
            }
        }, "tcp-proxy-reader-$key").also { it.isDaemon = true }.start()
    }

    private fun sendDataToDevice(data: ByteArray) {
        // Split into MSS-sized segments
        var offset = 0
        while (offset < data.size) {
            val segLen = minOf(MAX_SEGMENT_SIZE, data.size - offset)
            val segment = data.copyOfRange(offset, offset + segLen)
            sendToDevice(
                flags = PacketUtils.TCP_ACK.toInt() or PacketUtils.TCP_PSH.toInt(),
                seq = mySeq.get(),
                ack = theirSeq,
                payload = segment
            )
            mySeq.set((mySeq.get() + segLen) and 0xFFFFFFFFL)
            offset += segLen
        }
    }

    private fun sendToDevice(flags: Int, seq: Long, ack: Long, payload: ByteArray) {
        try {
            val packet = PacketUtils.buildTcpPacket(
                srcIp = dstIp,           // source = original destination (server side)
                dstIp = srcIp,           // destination = device
                srcPort = dstPort,
                dstPort = srcPort,
                seq = seq,
                ack = ack,
                flags = flags,
                payload = payload
            )
            tunWriter.write(packet)
        } catch (e: Exception) {
            Logger.w("TcpSession[$key] error sending to device: ${e.message}")
        }
    }

    private fun sendRst() {
        sendToDevice(
            flags = PacketUtils.TCP_RST.toInt() or PacketUtils.TCP_ACK.toInt(),
            seq = mySeq.get(),
            ack = theirSeq,
            payload = ByteArray(0)
        )
    }

    fun closeSession() {
        if (state != State.CLOSED) {
            state = State.CLOSED
            try { proxySocket?.close() } catch (_: Exception) {}
            proxySocket = null
            proxyIn = null
            proxyOut = null
            Logger.d("TcpSession[$key] closed")
        }
    }
}
