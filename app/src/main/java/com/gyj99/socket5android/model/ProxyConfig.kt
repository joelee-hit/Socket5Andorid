package com.gyj99.socket5android.model

import java.util.UUID

data class ProxyConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val type: ProxyType = ProxyType.SOCKS5,
    val host: String = "",
    val port: Int = 1080,
    val username: String = "",
    val password: String = "",
    val udpEnabled: Boolean = true,
    val dnsRemote: Boolean = true
) {
    val isValid: Boolean
        get() = host.isNotBlank() && port in 1..65535

    val requiresAuth: Boolean
        get() = username.isNotBlank()

    override fun toString(): String = "$name ($type ${host}:${port})"
}
