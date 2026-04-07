package com.gyj99.socket5android.importer

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.ProxyType
import com.gyj99.socket5android.utils.Logger
import java.io.InputStream
import java.net.URI

/**
 * Parses .ovpn (OpenVPN configuration) files to extract proxy settings.
 *
 * This app supports SOCKS5 / HTTP / HTTPS proxy protocols only.
 * An .ovpn file is an OpenVPN connection profile — it does NOT contain
 * proxy settings unless the VPN server itself was configured with an
 * http-proxy or socks-proxy directive.
 *
 * Supported directives (in order of preference):
 *   http-proxy  <host> <port>  → imports as HTTP proxy
 *   socks-proxy <host> <port>  → imports as SOCKS5 proxy
 *   remote      <host> <port>  → only used if one of the above is NOT present
 *
 * If neither http-proxy nor socks-proxy is found:
 *   - The file is a standard OpenVPN VPN profile, not a proxy config.
 *   - Returns an empty list with a descriptive warning.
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

        var inAuthBlock = false
        var inlineUser = ""
        var inlinePass = ""

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#') || line.startsWith(';')) continue

            if (line.equals("</auth-user-pass>", ignoreCase = true)) { inAuthBlock = false; continue }
            if (line.equals("<auth-user-pass>", ignoreCase = true)) { inAuthBlock = true; continue }
            if (inAuthBlock) {
                if (inlineUser.isEmpty()) inlineUser = line
                else if (inlinePass.isEmpty()) inlinePass = line
                continue
            }

            val tokens = line.split(Regex("\\s+"))
            val directive = tokens[0].lowercase()

            when (directive) {
                "http-proxy" -> {
                    if (tokens.size >= 3) {
                        val host = tokens[1]
                        val port = tokens[2].toIntOrNull() ?: continue
                        val authMethod = tokens.getOrNull(4)?.lowercase()
                        val hasAuth = authMethod == "basic" || authMethod == "ntlm"
                        profiles.add(ProxyConfig(
                            name = "OpenVPN HTTP Proxy ($sourceName)",
                            type = ProxyType.HTTP,
                            host = host,
                            port = port,
                            username = if (hasAuth) inlineUser else "",
                            password = if (hasAuth) inlinePass else ""
                        ))
                        Logger.d("OpenVpnParser: found http-proxy $host:$port")
                    }
                }
                "socks-proxy" -> {
                    if (tokens.size >= 3) {
                        val host = tokens[1]
                        val port = tokens[2].toIntOrNull() ?: continue
                        profiles.add(ProxyConfig(
                            name = "OpenVPN SOCKS5 Proxy ($sourceName)",
                            type = ProxyType.SOCKS5,
                            host = host,
                            port = port
                        ))
                        Logger.d("OpenVpnParser: found socks-proxy $host:$port")
                    }
                }
            }
        }

        if (profiles.isEmpty()) {
            warnings.add(
                "This .ovpn file is a standard OpenVPN VPN profile. " +
                "It does not contain SOCKS5 or HTTP proxy settings.\n\n" +
                "Please add your proxy manually using the + button, " +
                "or paste a proxy URI (socks5://... or http://...) in the Paste URI field."
            )
        }

        return ParseResult(profiles, warnings)
    }

    /**
     * Parse a proxy URI string into a ProxyConfig.
     * Supported formats:
     *   socks5://[user:pass@]host:port
     *   http://[user:pass@]host:port
     *   https://[user:pass@]host:port
     */
    fun parseProxyUri(uriStr: String): ProxyConfig? {
        return try {
            val uri = URI(uriStr.trim())
            val scheme = uri.scheme?.lowercase() ?: return null
            val proxyType = when (scheme) {
                "socks5", "socks" -> ProxyType.SOCKS5
                "http" -> ProxyType.HTTP
                "https" -> ProxyType.HTTPS
                else -> return null
            }
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else when (scheme) {
                "https" -> 443; "http" -> 80; else -> 1080
            }
            val userInfo = uri.userInfo ?: ""
            val colonIdx = userInfo.indexOf(':')
            val user = if (colonIdx >= 0) userInfo.substring(0, colonIdx) else userInfo
            val pass = if (colonIdx >= 0) userInfo.substring(colonIdx + 1) else ""

            ProxyConfig(
                name = "${proxyType.displayName} $host:$port",
                type = proxyType,
                host = host,
                port = port,
                username = user,
                password = pass
            )
        } catch (e: Exception) {
            Logger.w("OpenVpnParser.parseProxyUri: failed to parse '$uriStr'", e)
            null
        }
    }
}
