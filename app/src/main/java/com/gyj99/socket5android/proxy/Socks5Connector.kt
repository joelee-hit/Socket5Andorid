package com.gyj99.socket5android.proxy

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.utils.Logger
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * SOCKS5 proxy connector (RFC 1928 / RFC 1929).
 *
 * Handshake flow:
 *   Client → Server : VER(1) NMETHODS(1) METHODS(n)
 *   Server → Client : VER(1) METHOD(1)
 *   [if auth required]
 *   Client → Server : VER(1) ULEN(1) UNAME(n) PLEN(1) PASSWD(n)
 *   Server → Client : VER(1) STATUS(1)
 *   Client → Server : VER(5) CMD(1) RSV(1) ATYP(1) DST.ADDR DST.PORT(2)
 *   Server → Client : VER(5) REP(1) RSV(1) ATYP(1) BND.ADDR BND.PORT(2)
 */
class Socks5Connector(private val config: ProxyConfig) : ProxyConnector {

    companion object {
        private const val SOCKS_VERSION: Byte = 0x05
        private const val CMD_CONNECT: Byte = 0x01
        private const val ATYP_IPV4: Byte = 0x01
        private const val ATYP_DOMAIN: Byte = 0x03
        private const val ATYP_IPV6: Byte = 0x04
        private const val METHOD_NO_AUTH: Byte = 0x00
        private const val METHOD_USER_PASS: Byte = 0x02
        private const val METHOD_NO_ACCEPT: Byte = 0xFF.toByte()
        private const val REP_SUCCESS: Byte = 0x00
        private const val TIMEOUT_MS = 15_000
    }

    override fun connect(targetHost: String, targetPort: Int): Socket {
        val socket = Socket()
        try {
            socket.soTimeout = TIMEOUT_MS
            socket.connect(InetSocketAddress(config.host, config.port), TIMEOUT_MS)

            val out = socket.getOutputStream()
            val din = DataInputStream(socket.getInputStream())

            // Step 1: greeting
            sendGreeting(out)
            val selectedMethod = receiveMethod(din)

            // Step 2: authentication (if required)
            when (selectedMethod) {
                METHOD_NO_AUTH -> { /* no auth */ }
                METHOD_USER_PASS -> authenticate(out, din)
                METHOD_NO_ACCEPT -> throw IOException("SOCKS5 server rejected all auth methods")
                else -> throw IOException("SOCKS5 unsupported method: $selectedMethod")
            }

            // Step 3: CONNECT request
            sendConnectRequest(out, targetHost, targetPort)
            readConnectReply(din)

            Logger.d("SOCKS5 tunnel established to $targetHost:$targetPort via ${config.host}:${config.port}")
            return socket
        } catch (e: Exception) {
            socket.close()
            throw IOException("SOCKS5 connect failed: ${e.message}", e)
        }
    }

    private fun sendGreeting(out: OutputStream) {
        val methods = if (config.requiresAuth)
            byteArrayOf(METHOD_NO_AUTH, METHOD_USER_PASS)
        else
            byteArrayOf(METHOD_NO_AUTH)

        val msg = ByteArray(2 + methods.size)
        msg[0] = SOCKS_VERSION
        msg[1] = methods.size.toByte()
        methods.copyInto(msg, 2)
        out.write(msg)
        out.flush()
    }

    private fun receiveMethod(din: DataInputStream): Byte {
        val ver = din.readByte()
        if (ver != SOCKS_VERSION) throw IOException("SOCKS5 bad version in greeting: $ver")
        return din.readByte()
    }

    private fun authenticate(out: OutputStream, din: DataInputStream) {
        val user = config.username.toByteArray(Charsets.UTF_8)
        val pass = config.password.toByteArray(Charsets.UTF_8)
        val msg = ByteArray(3 + user.size + pass.size)
        msg[0] = 0x01                          // sub-negotiation version
        msg[1] = user.size.toByte()
        user.copyInto(msg, 2)
        msg[2 + user.size] = pass.size.toByte()
        pass.copyInto(msg, 3 + user.size)
        out.write(msg)
        out.flush()

        val authVer = din.readByte()
        val status = din.readByte()
        if (status != REP_SUCCESS) throw IOException("SOCKS5 authentication failed (status=$status)")
    }

    private fun sendConnectRequest(out: OutputStream, host: String, port: Int) {
        val hostBytes = host.toByteArray(Charsets.UTF_8)
        // Use domain name type for flexibility
        val msg = ByteArray(7 + hostBytes.size)
        msg[0] = SOCKS_VERSION
        msg[1] = CMD_CONNECT
        msg[2] = 0x00                          // RSV
        msg[3] = ATYP_DOMAIN
        msg[4] = hostBytes.size.toByte()
        hostBytes.copyInto(msg, 5)
        msg[5 + hostBytes.size] = (port ushr 8).toByte()
        msg[6 + hostBytes.size] = (port and 0xFF).toByte()
        out.write(msg)
        out.flush()
    }

    private fun readConnectReply(din: DataInputStream) {
        val ver = din.readByte()
        val rep = din.readByte()
        din.readByte() // RSV
        val atyp = din.readByte()

        if (rep != REP_SUCCESS) {
            throw IOException("SOCKS5 CONNECT rejected, REP=$rep")
        }

        // Skip BND.ADDR and BND.PORT
        when (atyp) {
            ATYP_IPV4 -> din.skipBytes(4 + 2)
            ATYP_IPV6 -> din.skipBytes(16 + 2)
            ATYP_DOMAIN -> {
                val len = din.readByte().toInt() and 0xFF
                din.skipBytes(len + 2)
            }
            else -> throw IOException("SOCKS5 unknown address type: $atyp")
        }
    }
}
