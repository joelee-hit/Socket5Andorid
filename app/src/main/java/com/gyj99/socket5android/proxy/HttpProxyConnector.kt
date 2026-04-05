package com.gyj99.socket5android.proxy

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.utils.Logger
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64

/**
 * HTTP/HTTPS CONNECT proxy connector (RFC 7231 §4.3.6).
 *
 * Sends:
 *   CONNECT targetHost:targetPort HTTP/1.1\r\n
 *   Host: targetHost:targetPort\r\n
 *   [Proxy-Authorization: Basic base64(user:pass)\r\n]
 *   \r\n
 *
 * Expects:
 *   HTTP/1.x 200 Connection established\r\n
 *   ...headers...\r\n
 *   \r\n
 */
class HttpProxyConnector(private val config: ProxyConfig) : ProxyConnector {

    companion object {
        private const val TIMEOUT_MS = 15_000
    }

    override fun connect(targetHost: String, targetPort: Int): Socket {
        val socket = Socket()
        try {
            socket.soTimeout = TIMEOUT_MS
            socket.connect(InetSocketAddress(config.host, config.port), TIMEOUT_MS)

            val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))

            // Send CONNECT request
            writer.write("CONNECT $targetHost:$targetPort HTTP/1.1\r\n")
            writer.write("Host: $targetHost:$targetPort\r\n")
            if (config.requiresAuth) {
                val credentials = "${config.username}:${config.password}"
                val encoded = Base64.getEncoder().encodeToString(credentials.toByteArray(Charsets.UTF_8))
                writer.write("Proxy-Authorization: Basic $encoded\r\n")
            }
            writer.write("Proxy-Connection: Keep-Alive\r\n")
            writer.write("\r\n")
            writer.flush()

            // Read response
            val statusLine = reader.readLine()
                ?: throw IOException("HTTP proxy: empty response")

            val parts = statusLine.split(" ", limit = 3)
            if (parts.size < 2) throw IOException("HTTP proxy: malformed status line: $statusLine")

            val statusCode = parts[1].toIntOrNull()
                ?: throw IOException("HTTP proxy: invalid status code: ${parts[1]}")

            if (statusCode != 200) {
                throw IOException("HTTP proxy: CONNECT refused with HTTP $statusCode")
            }

            // Drain remaining headers
            var line = reader.readLine()
            while (!line.isNullOrEmpty()) {
                line = reader.readLine()
            }

            Logger.d("HTTP proxy tunnel established to $targetHost:$targetPort via ${config.host}:${config.port}")
            return socket
        } catch (e: Exception) {
            socket.close()
            throw IOException("HTTP proxy connect failed: ${e.message}", e)
        }
    }
}
