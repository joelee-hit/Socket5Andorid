package com.gyj99.socket5android.tunnel

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.utils.Logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Manages active TCP and UDP sessions.
 * Periodically cleans up closed/expired sessions.
 */
class SessionManager(
    private val proxyConfig: ProxyConfig,
    private val tunWriter: TunWriter
) {
    private val tcpSessions = ConcurrentHashMap<String, TcpSession>()
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()

    private val cleanupScheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "session-cleanup").also { it.isDaemon = true }
    }

    init {
        cleanupScheduler.scheduleWithFixedDelay(::cleanupSessions, 30, 30, TimeUnit.SECONDS)
    }

    fun getOrCreateTcpSession(
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int
    ): TcpSession {
        val key = TcpSession.sessionKey(srcIp, srcPort, dstIp, dstPort)
        return tcpSessions.getOrPut(key) {
            Logger.d("SessionManager: new TCP session $key")
            TcpSession(srcIp, srcPort, dstIp, dstPort, proxyConfig, tunWriter)
        }
    }

    fun getTcpSession(srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, dstPort: Int): TcpSession? {
        val key = TcpSession.sessionKey(srcIp, srcPort, dstIp, dstPort)
        return tcpSessions[key]
    }

    fun getOrCreateUdpSession(
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int
    ): UdpSession {
        val key = UdpSession.sessionKey(srcIp, srcPort, dstIp, dstPort)
        return udpSessions.getOrPut(key) {
            Logger.d("SessionManager: new UDP session $key")
            UdpSession(srcIp, srcPort, dstIp, dstPort, proxyConfig, tunWriter)
        }
    }

    private fun cleanupSessions() {
        var tcpClosed = 0
        var udpExpired = 0

        val tcpIt = tcpSessions.iterator()
        while (tcpIt.hasNext()) {
            val entry = tcpIt.next()
            if (entry.value.isClosed) {
                tcpIt.remove()
                tcpClosed++
            }
        }

        val udpIt = udpSessions.iterator()
        while (udpIt.hasNext()) {
            val entry = udpIt.next()
            if (entry.value.isClosed || entry.value.isExpired) {
                entry.value.close()
                udpIt.remove()
                udpExpired++
            }
        }

        if (tcpClosed > 0 || udpExpired > 0) {
            Logger.d("SessionManager: cleaned $tcpClosed TCP, $udpExpired UDP sessions. Active: ${tcpSessions.size} TCP, ${udpSessions.size} UDP")
        }
    }

    fun closeAll() {
        tcpSessions.values.forEach { it.closeSession() }
        tcpSessions.clear()
        udpSessions.values.forEach { it.close() }
        udpSessions.clear()
        cleanupScheduler.shutdownNow()
        Logger.i("SessionManager: all sessions closed")
    }

    fun getStats(): String =
        "TCP sessions: ${tcpSessions.size}, UDP sessions: ${udpSessions.size}"
}
