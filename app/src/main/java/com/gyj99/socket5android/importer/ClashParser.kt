package com.gyj99.socket5android.importer

import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.ProxyType
import com.gyj99.socket5android.utils.Logger
import java.io.InputStream
import android.util.Base64

/**
 * Parses Clash configuration files / subscription content (YAML).
 *
 * Supported proxy types extracted from `proxies:` section:
 *   type: socks5   → ProxyType.SOCKS5
 *   type: http     → ProxyType.HTTP
 *   type: https    → ProxyType.HTTPS
 *
 * Skipped types (not supported by this app's tunnel):
 *   type: ss (Shadowsocks), vmess, vless, trojan, snell, etc.
 *
 * YAML mini-parser: handles Clash's proxy list format without a full YAML lib.
 * Each proxy entry is a YAML mapping starting with `- name:` inside the
 * `proxies:` block.
 *
 * Example Clash proxies section:
 * ```yaml
 * proxies:
 *   - name: "proxy1"
 *     type: socks5
 *     server: 1.2.3.4
 *     port: 1080
 *     username: user
 *     password: pass
 *     udp: true
 *   - name: "proxy2"
 *     type: http
 *     server: proxy.example.com
 *     port: 8080
 * ```
 */
object ClashParser {

    data class ParseResult(
        val profiles: List<ProxyConfig>,
        val skippedCount: Int,
        val warnings: List<String>,
        val providerUrls: List<String> = emptyList()
    )

    private val SUPPORTED_TYPES = setOf("socks5", "http", "https")

    fun parse(stream: InputStream): ParseResult = parse(stream.bufferedReader(Charsets.UTF_8).readText())

    /**
     * Attempt Base64 decoding: some subscription providers encode the entire
     * YAML body in Base64 (V2RayN/Clash compatibility mode).
     */
    private fun decodeIfBase64(raw: String): String {
        val trimmed = raw.trim()
        // If it looks like YAML (has ':' lines) — use as-is
        if (trimmed.contains("proxies:") || trimmed.startsWith("---") || trimmed.contains(":\n")) {
            return trimmed
        }
        return try {
            val decoded = Base64.decode(trimmed, Base64.DEFAULT)
            val text = String(decoded, Charsets.UTF_8)
            if (text.contains("proxies:") || text.contains("type:")) {
                Logger.d("ClashParser: decoded Base64 content")
                text
            } else trimmed
        } catch (_: Exception) { trimmed }
    }

    fun parse(content: String): ParseResult {
        val yaml = decodeIfBase64(content)
        val profiles = mutableListOf<ProxyConfig>()
        val warnings = mutableListOf<String>()
        val providerUrls = mutableListOf<String>()
        var skippedCount = 0

        // 1. Try to find proxies: block
        val proxiesList = extractBlock(yaml, "proxies:")
        if (proxiesList != null) {
            val proxyBlocks = splitProxyBlocks(proxiesList)
            Logger.d("ClashParser: found ${proxyBlocks.size} proxy entries")

            for (block in proxyBlocks) {
                val fields = parseMapping(block)
                val type = fields["type"]?.lowercase() ?: continue

                if (type !in SUPPORTED_TYPES) {
                    skippedCount++
                    Logger.d("ClashParser: skipping unsupported proxy type '$type'")
                    continue
                }

                val server = fields["server"] ?: continue
                val portStr = fields["port"] ?: continue
                val port = portStr.toIntOrNull()
                if (port == null || port !in 1..65535) {
                    warnings.add("Invalid port '$portStr' for proxy '${fields["name"]}', skipping.")
                    continue
                }

                val name = fields["name"] ?: "$type $server:$port"
                val username = fields["username"] ?: fields["user"] ?: ""
                val password = fields["password"] ?: fields["pass"] ?: ""
                val udp = fields["udp"]?.lowercase() == "true"

                val proxyType = when (type) {
                    "socks5" -> ProxyType.SOCKS5
                    "https" -> ProxyType.HTTPS
                    else -> ProxyType.HTTP
                }

                val config = ProxyConfig(
                    name = unquote(name),
                    type = proxyType,
                    host = unquote(server),
                    port = port,
                    username = unquote(username),
                    password = unquote(password),
                    udpEnabled = udp
                )
                profiles.add(config)
            }
        }

        // 2. Try to find proxy-providers: block
        val providersBlock = extractBlock(yaml, "proxy-providers:")
        if (providersBlock != null) {
            for (line in providersBlock.lines()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("url:")) {
                    val url = unquote(trimmed.substringAfter("url:").trim())
                    if (url.startsWith("http")) {
                        providerUrls.add(url)
                        Logger.d("ClashParser: found provider URL $url")
                    }
                }
            }
        }

        if (profiles.isEmpty() && providerUrls.isEmpty()) {
            warnings.add("No 'proxies:' or 'proxy-providers:' section found in Clash config.")
        } else if (profiles.isEmpty() && skippedCount > 0) {
            warnings.add("All $skippedCount proxies in the subscription are unsupported types. Only socks5, http, and https are supported.")
        }

        return ParseResult(profiles, skippedCount, warnings, providerUrls)
    }

    /**
     * Extracts the content of a top-level block like `proxies:` or `proxy-providers:`.
     */
    private fun extractBlock(content: String, blockName: String): String? {
        val lines = content.lines()
        var inBlock = false
        val blockLines = StringBuilder()

        for (line in lines) {
            if (!inBlock) {
                if (line.trimStart() == line && line.trimEnd().equals(blockName, ignoreCase = true)) {
                    inBlock = true
                }
            } else {
                if (line.isNotEmpty() && !line[0].isWhitespace() && line.contains(':') && !line.startsWith('-')) {
                    break
                }
                blockLines.appendLine(line)
            }
        }

        return if (blockLines.isNotEmpty()) blockLines.toString() else null
    }

    /**
     * Splits a YAML proxy block into individual proxy entries.
     * Each entry starts with `  - ` (list item).
     */
    private fun splitProxyBlocks(block: String): List<String> {
        val result = mutableListOf<String>()
        val currentBlock = StringBuilder()
        var firstItem = true

        for (line in block.lines()) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("- ") || trimmed == "-") {
                if (!firstItem && currentBlock.isNotEmpty()) {
                    result.add(currentBlock.toString())
                    currentBlock.clear()
                }
                firstItem = false
                // Replace the leading dash with spaces to normalize
                currentBlock.appendLine(trimmed.removePrefix("-").trimStart().let { "  $it" })
            } else if (!firstItem && line.isNotEmpty()) {
                currentBlock.appendLine(trimmed)
            }
        }
        if (currentBlock.isNotEmpty()) result.add(currentBlock.toString())
        return result
    }

    /**
     * Parse a YAML mapping block (key: value pairs) into a map.
     * Handles simple scalar values, ignores nested objects/lists.
     */
    private fun parseMapping(block: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (line in block.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('#')) continue
            // Skip nested structures (lines starting with - or containing { })
            if (trimmed.startsWith('-') || trimmed.startsWith('{')) continue

            val colonIdx = trimmed.indexOf(':')
            if (colonIdx < 0) continue

            val key = trimmed.substring(0, colonIdx).trim().lowercase()
            val value = trimmed.substring(colonIdx + 1).trim()

            // Skip if value is empty or starts a nested block
            if (value.isNotEmpty() && !value.startsWith('{') && !value.startsWith('[')) {
                map[key] = value
            }
        }
        return map
    }

    /** Remove surrounding quotes from a YAML string value. */
    private fun unquote(s: String): String {
        if (s.length >= 2 &&
            (s.startsWith('"') && s.endsWith('"') ||
             s.startsWith('\'') && s.endsWith('\''))) {
            return s.substring(1, s.length - 1)
        }
        return s
    }
}
