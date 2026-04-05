package com.gyj99.socket5android.importer

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.ProxyType
import com.gyj99.socket5android.utils.Logger
import java.io.InputStream

/**
 * Parses .ovpn (OpenVPN configuration) files to extract proxy settings.
 *
 * Supported directives:
 *   http-proxy <host> <port> [auth-file] [auth-method]
 *   http-proxy-option CUSTOM-HEADER Proxy-Authorization <value>
 *   socks-proxy <host> <port> [retry]
 *   remote <host> <port> [proto]    → used as fallback if no proxy directive found
 *   auth-user-pass                  → indicates credentials are needed
 *
 * When proxy directives are absent, the `remote` directive is imported
 * as a SOCKS5 placeholder so the user can reconfigure manually.
 */
object OpenVpnParser {

    data class ParseResult(
        val profiles: List<ProxyConfig>,
        val warnings: List<String>
    )

    fun parse(stream: InputStream, fileName: String): ParseResult {
        val lines = stream.bufferedReader(Charsets.UTF_8).readLines()
        return parseLines(lines, fileName)
    }

    fun parseLines(lines: List<String>, sourceName: String = "openvpn"): ParseResult {
        val profiles = mutableListOf<ProxyConfig>()
        val warnings = mutableListOf<String>()

        var remoteHost: String? = null
        var remotePort: Int = 1194
        var requiresAuth = false
        var proxyFound = false

        // Inline username/password storage (<auth-user-pass> block)
        var inAuthBlock = false
        var inlineUser = ""
        var inlinePass = ""

        for (rawLine in lines) {
            val line = rawLine.trim()

            // Skip comments and empty lines
            if (line.isEmpty() || line.startsWith('#') || line.startsWith(';')) continue

            // Handle block directives
            if (line.equals("</auth-user-pass>", ignoreCase = true)) {
                inAuthBlock = false
                continue
            }
            if (line.equals("<auth-user-pass>", ignoreCase = true)) {
                inAuthBlock = true
                continue
            }
            if (inAuthBlock) {
                if (inlineUser.isEmpty()) inlineUser = line
                else if (inlinePass.isEmpty()) inlinePass = line
                continue
            }

            val tokens = line.split(Regex("\\s+"))
            val directive = tokens[0].lowercase()

            when (directive) {
                "remote" -> {
                    if (tokens.size >= 2) {
                        remoteHost = tokens[1]
                        remotePort = tokens.getOrNull(2)?.toIntOrNull() ?: 1194
                    }
                }

                "auth-user-pass" -> {
                    requiresAuth = true
                    // auth-user-pass <file> or just auth-user-pass
                }

                "http-proxy" -> {
                    // http-proxy <host> <port> [stdin|auto|<file>] [basic|ntlm]
                    if (tokens.size >= 3) {
                        val host = tokens[1]
                        val port = tokens[2].toIntOrNull() ?: continue

                        // Try to detect auth method from directive
                        val authMethod = tokens.getOrNull(4)?.lowercase()
                        val hasAuth = authMethod == "basic" || authMethod == "ntlm"

                        val config = ProxyConfig(
                            name = "OpenVPN HTTP Proxy ($sourceName)",
                            type = ProxyType.HTTP,
                            host = host,
                            port = port,
                            username = if (hasAuth) inlineUser else "",
                            password = if (hasAuth) inlinePass else ""
                        )
                        profiles.add(config)
                        proxyFound = true
                        Logger.d("OpenVpnParser: found http-proxy $host:$port")
                    } else {
                        warnings.add("Incomplete http-proxy directive: $line")
                    }
                }

                "socks-proxy" -> {
                    // socks-proxy <host> <port> [retry]
                    if (tokens.size >= 3) {
                        val host = tokens[1]
                        val port = tokens[2].toIntOrNull() ?: continue

                        val config = ProxyConfig(
                            name = "OpenVPN SOCKS5 Proxy ($sourceName)",
                            type = ProxyType.SOCKS5,
                            host = host,
                            port = port
                        )
                        profiles.add(config)
                        proxyFound = true
                        Logger.d("OpenVpnParser: found socks-proxy $host:$port")
                    } else {
                        warnings.add("Incomplete socks-proxy directive: $line")
                    }
                }
            }
        }

        // Fallback: import the VPN remote server as a SOCKS5 profile so the user
        // can verify/edit it. Many setups use the same host for both VPN and proxy.
        if (!proxyFound && remoteHost != null) {
            val config = ProxyConfig(
                name = "OpenVPN Remote ($sourceName)",
                type = ProxyType.SOCKS5,
                host = remoteHost!!,
                port = remotePort,
                username = inlineUser,
                password = inlinePass
            )
            profiles.add(config)
            warnings.add(
                "No http-proxy/socks-proxy directive found. Imported VPN remote host as SOCKS5 — " +
                "please verify the proxy type and port."
            )
            Logger.d("OpenVpnParser: fallback remote $remoteHost:$remotePort")
        }

        if (profiles.isEmpty()) {
            warnings.add("No proxy configuration found in the OpenVPN file.")
        }

        return ParseResult(profiles, warnings)
    }
}
