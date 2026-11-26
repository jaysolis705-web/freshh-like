package com.example.net

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DohResolution(
    val addresses: List<InetAddress>,
    val ttlSeconds: Long
)

/**
 * Resilient OkHttp [Dns] that tries [Dns.SYSTEM] first and automatically falls back to
 * Cloudflare (1.1.1.1) and Google (8.8.8.8) DNS-over-HTTPS (IPv4 A records) whenever ISP/device
 * DNS fails with [UnknownHostException].
 *
 * The internal DoH HTTP client bootstraps `cloudflare-dns.com` -> `1.1.1.1` / `1.0.0.1` and
 * `dns.google` -> `8.8.8.8` / `8.8.4.4` directly so DoH resolution itself never depends on
 * a broken ISP DNS resolver while still preserving full HTTPS TLS certificate verification.
 */
class PublicDohFallbackDns(
    private val systemDns: Dns = Dns.SYSTEM,
    private val dohFetcher: (url: String) -> String = { url -> defaultFetchDohJson(url) },
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : Dns {

    private data class CachedDnsEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val cache = ConcurrentHashMap<String, CachedDnsEntry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val cleanHost = hostname.trim()
        if (cleanHost.isEmpty()) {
            throw UnknownHostException("Empty hostname")
        }

        // 1. Primary: system DNS resolver
        val systemError: UnknownHostException? = try {
            val resolved = systemDns.lookup(cleanHost)
            if (resolved.isNotEmpty()) {
                return resolved
            }
            UnknownHostException("System DNS returned empty address list for \"$cleanHost\"")
        } catch (e: UnknownHostException) {
            e
        }

        // 2. Direct IPv4 literal fast-path (avoids DoH query for raw IPs)
        parseIpv4Bytes(cleanHost)?.let { ipv4Bytes ->
            return listOf(InetAddress.getByAddress(cleanHost, ipv4Bytes))
        }

        // 3. Cached DoH resolution check
        val cacheKey = cleanHost.lowercase()
        val nowMs = clockMs()
        cache[cacheKey]?.let { entry ->
            if (nowMs < entry.expiresAtMs && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
        }

        // 4. Fallback: Cloudflare (1.1.1.1) -> Google (8.8.8.8) DNS-over-HTTPS
        val dohErrors = mutableListOf<String>()
        for (dohUrl in buildDohQueryUrls(cleanHost)) {
            try {
                val jsonBody = dohFetcher(dohUrl)
                val resolution = parseDohJsonResponse(jsonBody, cleanHost)
                if (resolution != null && resolution.addresses.isNotEmpty()) {
                    val ttlMs = resolution.ttlSeconds.coerceIn(MIN_CACHE_TTL_SEC, MAX_CACHE_TTL_SEC) * 1000L
                    cache[cacheKey] = CachedDnsEntry(
                        addresses = resolution.addresses,
                        expiresAtMs = clockMs() + ttlMs
                    )
                    return resolution.addresses
                } else {
                    dohErrors.add("$dohUrl -> no A record")
                }
            } catch (e: Exception) {
                dohErrors.add("$dohUrl -> ${e.message ?: e.javaClass.simpleName}")
            }
        }

        val err = UnknownHostException(
            "Unable to resolve host \"$cleanHost\" via system DNS or public DoH (1.1.1.1 / 8.8.8.8): " +
                dohErrors.joinToString(" | ")
        )
        if (systemError != null) {
            err.initCause(systemError)
        }
        throw err
    }

    fun clearCache() {
        cache.clear()
    }

    companion object {
        const val MIN_CACHE_TTL_SEC = 60L
        const val MAX_CACHE_TTL_SEC = 600L
        const val DEFAULT_CACHE_TTL_SEC = 180L
        private const val DNS_RECORD_TYPE_A = 1

        val shared: PublicDohFallbackDns by lazy { PublicDohFallbackDns() }

        fun baseClientBuilder(): OkHttpClient.Builder =
            OkHttpClient.Builder().dns(shared)

        private val bootstrapDohDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return when (hostname.trim().lowercase()) {
                    "cloudflare-dns.com", "1.1.1.1" -> listOf(
                        InetAddress.getByAddress(hostname, byteArrayOf(1, 1, 1, 1)),
                        InetAddress.getByAddress(hostname, byteArrayOf(1, 0, 0, 1))
                    )
                    "dns.google", "8.8.8.8" -> listOf(
                        InetAddress.getByAddress(hostname, byteArrayOf(8, 8, 8, 8)),
                        InetAddress.getByAddress(hostname, byteArrayOf(8, 8, 4, 4))
                    )
                    else -> Dns.SYSTEM.lookup(hostname)
                }
            }
        }

        private val dohHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(bootstrapDohDns)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS)
                .build()
        }

        fun buildDohQueryUrls(hostname: String): List<String> {
            val encoded = URLEncoder.encode(hostname.trim(), Charsets.UTF_8.name())
            return listOf(
                "https://cloudflare-dns.com/dns-query?name=$encoded&type=A",
                "https://1.1.1.1/dns-query?name=$encoded&type=A",
                "https://dns.google/resolve?name=$encoded&type=A",
                "https://8.8.8.8/resolve?name=$encoded&type=A"
            )
        }

        private fun defaultFetchDohJson(url: String): String {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/dns-json")
                .header("User-Agent", "ToonForgeTagalog/1.0")
                .build()

            dohHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("DoH HTTP ${resp.code}: ${body.take(160)}")
                }
                if (body.isBlank()) {
                    throw IOException("Empty DoH response")
                }
                return body
            }
        }

        private val STATUS_REGEX = Regex("\"Status\"\\s*:\\s*(\\d+)")
        private val ANSWER_ARRAY_REGEX = Regex("\"Answer\"\\s*:\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL)
        private val OBJECT_REGEX = Regex("\\{([^{}]*)}")
        private val TYPE_REGEX = Regex("\"type\"\\s*:\\s*(\\d+)")
        private val DATA_REGEX = Regex("\"data\"\\s*:\\s*\"([^\"]+)\"")
        private val TTL_REGEX = Regex("\"TTL\"\\s*:\\s*(\\d+)", RegexOption.IGNORE_CASE)

        fun parseDohJsonResponse(jsonStr: String, hostname: String): DohResolution? {
            if (jsonStr.isBlank()) return null
            val status = STATUS_REGEX.find(jsonStr)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            if (status != 0) return null

            val answerContent = ANSWER_ARRAY_REGEX.find(jsonStr)?.groupValues?.get(1) ?: return null
            val addresses = mutableListOf<InetAddress>()
            val seenIps = LinkedHashSet<String>()
            var minTtl = Long.MAX_VALUE

            for (match in OBJECT_REGEX.findAll(answerContent)) {
                val obj = match.groupValues[1]
                val type = TYPE_REGEX.find(obj)?.groupValues?.get(1)?.toIntOrNull() ?: -1
                if (type != DNS_RECORD_TYPE_A) continue
                val ipStr = DATA_REGEX.find(obj)?.groupValues?.get(1)?.trim().orEmpty()
                val ipv4Bytes = parseIpv4Bytes(ipStr) ?: continue
                if (seenIps.add(ipStr)) {
                    addresses.add(InetAddress.getByAddress(hostname, ipv4Bytes))
                    val entryTtl = TTL_REGEX.find(obj)?.groupValues?.get(1)?.toLongOrNull() ?: DEFAULT_CACHE_TTL_SEC
                    if (entryTtl > 0L && entryTtl < minTtl) {
                        minTtl = entryTtl
                    }
                }
            }

            if (addresses.isEmpty()) return null
            val resolvedTtl = if (minTtl == Long.MAX_VALUE) DEFAULT_CACHE_TTL_SEC else minTtl
            return DohResolution(addresses = addresses, ttlSeconds = resolvedTtl)
        }

        fun parseIpv4Bytes(ip: String): ByteArray? {
            val parts = ip.trim().split('.')
            if (parts.size != 4) return null
            val bytes = ByteArray(4)
            for (i in 0 until 4) {
                val part = parts[i]
                if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
                val num = part.toIntOrNull() ?: return null
                if (num !in 0..255) return null
                bytes[i] = num.toByte()
            }
            return bytes
        }
    }
}
