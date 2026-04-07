package com.gyj99.socket5android.importer

import android.content.Context
import android.net.Uri
import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.utils.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Entry point for all import operations.
 * Coordinates between file/URL fetching and parsers.
 */
object ImportManager {

    sealed class ImportResult {
        data class Success(
            val profiles: List<ProxyConfig>,
            val skippedCount: Int = 0,
            val warnings: List<String> = emptyList()
        ) : ImportResult()

        data class Error(val message: String) : ImportResult()
    }

    /**
     * Import from an OpenVPN .ovpn file URI.
     */
    suspend fun importFromOpenVpnFile(context: Context, uri: Uri): ImportResult =
        withContext(Dispatchers.IO) {
            try {
                val fileName = getFileName(context, uri) ?: "config.ovpn"
                val stream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext ImportResult.Error("Cannot open file")

                stream.use {
                    val result = OpenVpnParser.parse(it, fileName)
                    if (result.profiles.isEmpty()) {
                        ImportResult.Error(
                            result.warnings.firstOrNull() ?: "No proxy configuration found"
                        )
                    } else {
                        ImportResult.Success(result.profiles, warnings = result.warnings)
                    }
                }
            } catch (e: Exception) {
                Logger.e("ImportManager: OpenVPN import failed", e)
                ImportResult.Error("Failed to parse OpenVPN file: ${e.message}")
            }
        }

    /**
     * Import from a Clash subscription URL.
     * Fetches the URL and parses the YAML content.
     */
    suspend fun importFromClashUrl(url: String): ImportResult =
        withContext(Dispatchers.IO) {
            try {
                val content = fetchUrl(url)
                val result = ClashParser.parse(content)
                handleClashParseResult(result)
            } catch (e: Exception) {
                Logger.e("ImportManager: Clash import failed", e)
                ImportResult.Error("Failed to fetch/parse Clash subscription: ${e.message}")
            }
        }

    /**
     * Import from a Clash config file URI.
     */
    suspend fun importFromClashFile(context: Context, uri: Uri): ImportResult =
        withContext(Dispatchers.IO) {
            try {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext ImportResult.Error("Cannot open file")

                val result = stream.use { ClashParser.parse(it) }
                handleClashParseResult(result)
            } catch (e: Exception) {
                Logger.e("ImportManager: Clash file import failed", e)
                ImportResult.Error("Failed to parse Clash config: ${e.message}")
            }
        }

    private fun handleClashParseResult(result: ClashParser.ParseResult): ImportResult {
        if (result.profiles.isNotEmpty()) {
            return ImportResult.Success(result.profiles, result.skippedCount, result.warnings)
        }

        if (result.providerUrls.isNotEmpty()) {
            // Fetch proxies from providers
            val allProfiles = mutableListOf<ProxyConfig>()
            var allSkippedCount = result.skippedCount
            val allWarnings = result.warnings.toMutableList()

            for (providerUrl in result.providerUrls) {
                try {
                    val providerContent = fetchUrl(providerUrl)
                    val providerResult = ClashParser.parse(providerContent)
                    allProfiles.addAll(providerResult.profiles)
                    allSkippedCount += providerResult.skippedCount
                    allWarnings.addAll(providerResult.warnings)
                } catch (e: Exception) {
                    allWarnings.add("Failed to fetch provider $providerUrl: ${e.message}")
                }
            }

            if (allProfiles.isNotEmpty()) {
                return ImportResult.Success(allProfiles, allSkippedCount, allWarnings)
            }
        }

        val msg = if (result.skippedCount > 0) {
            "Subscription loaded but all ${result.skippedCount} proxies are unsupported types. Only socks5, http, and https are supported."
        } else {
            result.warnings.firstOrNull() ?: "No supported proxies found"
        }
        return ImportResult.Error(msg)
    }

    private fun fetchUrl(urlStr: String, maxRedirects: Int = 5): String {
        var currentUrl = urlStr
        repeat(maxRedirects) {
            val url = URL(currentUrl)
            val conn = url.openConnection() as HttpURLConnection
            conn.apply {
                requestMethod = "GET"
                instanceFollowRedirects = false   // handle manually for cross-protocol
                connectTimeout = 20_000
                readTimeout    = 30_000
                setRequestProperty("User-Agent", "ClashForAndroid/2.5.12")
                setRequestProperty("Accept", "text/yaml,application/yaml,*/*")
            }
            try {
                val code = conn.responseCode
                when (code) {
                    HttpURLConnection.HTTP_OK -> {
                        return conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    }
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    307, 308 -> {
                        currentUrl = conn.getHeaderField("Location")
                            ?: throw Exception("Redirect with no Location header")
                        Logger.d("ImportManager: redirect → $currentUrl")
                    }
                    else -> throw Exception("HTTP $code: ${conn.responseMessage}")
                }
            } finally {
                conn.disconnect()
            }
        }
        throw Exception("Too many redirects from $urlStr")
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        } catch (e: Exception) {
            null
        }
    }
}
