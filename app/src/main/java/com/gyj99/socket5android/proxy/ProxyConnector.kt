package com.gyj99.socket5android.proxy

import com.gyj99.socket5android.model.ProxyConfig
import java.net.InetAddress
import java.net.Socket

/**
 * Interface for proxy protocol connectors.
 * Each implementation handles the initial handshake/CONNECT step
 * and returns a ready-to-use connected Socket.
 */
interface ProxyConnector {

    /**
     * Open a connection to [targetHost]:[targetPort] via the configured proxy.
     * The returned socket is already authenticated and ready for data exchange.
     *
     * @throws java.io.IOException on network / protocol error
     */
    fun connect(targetHost: String, targetPort: Int): Socket

    companion object {
        fun create(config: ProxyConfig): ProxyConnector = when (config.type) {
            com.gyj99.socket5android.model.ProxyType.SOCKS5 -> Socks5Connector(config)
            com.gyj99.socket5android.model.ProxyType.HTTP,
            com.gyj99.socket5android.model.ProxyType.HTTPS -> HttpProxyConnector(config)
        }
    }
}
