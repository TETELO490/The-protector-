package com.theprotector.mt5.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class NetworkTimeResult(
    val epochMs: Long,
    val sourceHost: String
)

/**
 * Fetches authoritative UTC time from HTTPS Date response headers so session
 * windows, 24-hour anti-bypass timers, and 5-minute unlock windows ignore
 * manual phone clock changes. Sends zero trading or personal data.
 */
object NetworkTimeSync {

    private val endpoints = listOf(
        "https://www.google.com/generate_204",
        "https://1.1.1.1/cdn-cgi/trace",
        "https://www.cloudflare.com"
    )

    suspend fun fetchNetworkUtcEpochMs(): NetworkTimeResult? = withContext(Dispatchers.IO) {
        for (urlStr in endpoints) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(urlStr)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 4000
                    readTimeout = 4000
                    useCaches = false
                    instanceFollowRedirects = false
                }
                conn.connect()
                val dateMs = conn.date
                if (dateMs > 1_700_000_000_000L) {
                    return@withContext NetworkTimeResult(
                        epochMs = dateMs,
                        sourceHost = url.host
                    )
                }
                val header = conn.getHeaderField("Date")
                if (!header.isNullOrBlank()) {
                    val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("GMT")
                    }
                    val parsed = fmt.parse(header)?.time
                    if (parsed != null && parsed > 1_700_000_000_000L) {
                        return@withContext NetworkTimeResult(
                            epochMs = parsed,
                            sourceHost = url.host
                        )
                    }
                }
            } catch (_: Exception) {
            } finally {
                conn?.disconnect()
            }
        }
        null
    }
}
