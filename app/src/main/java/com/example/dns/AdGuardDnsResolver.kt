package com.example.dns

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DnsResolutionResult(
    val host: String,
    val blocked: Boolean,
    val reason: String,
    val resolvedIps: List<String>,
    val latencyMs: Long,
    val profile: AdGuardDnsProfile,
    val timestamp: Long = System.currentTimeMillis(),
)

data class DnsSessionStats(
    val totalQueries: Int = 0,
    val blockedQueries: Int = 0,
    val averageLatencyMs: Long = 0L,
    val activeProfile: AdGuardDnsProfile = AdGuardDnsProfile.STANDARD,
    val isEnabled: Boolean = true,
    val lastQueryDomain: String = "",
    val recentEvents: List<DnsResolutionResult> = emptyList(),
)

/**
 * Custom OkHttp [Dns] backed by AdGuard DNS-over-HTTPS (RFC 8484).
 * When AdGuard DNS sinkholes an ad or tracker domain (returning 0.0.0.0 / :: / NXDOMAIN),
 * this resolver blocks the connection immediately and records the telemetry.
 */
class AdGuardDnsResolver(
    private val onDnsEvent: ((DnsResolutionResult) -> Unit)? = null,
) : Dns {

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val blocked: Boolean,
        val reason: String,
        val expiresAtMs: Long,
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    @Volatile
    var isEnabled: Boolean = true

    @Volatile
    var activeProfile: AdGuardDnsProfile = AdGuardDnsProfile.STANDARD

    private val _stats = MutableStateFlow(DnsSessionStats())
    val stats: StateFlow<DnsSessionStats> = _stats.asStateFlow()

    // Bootstrap client using system DNS + fallback AdGuard DNS IP literals to reach dns.adguard-dns.com
    private val bootstrapDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return try {
                Dns.SYSTEM.lookup(hostname)
            } catch (e: UnknownHostException) {
                if (hostname.endsWith("adguard-dns.com", ignoreCase = true)) {
                    listOf(
                        InetAddress.getByName("94.140.14.14"),
                        InetAddress.getByName("94.140.15.15"),
                    )
                } else {
                    throw e
                }
            }
        }
    }

    private val dohClient: OkHttpClient = OkHttpClient.Builder()
        .dns(bootstrapDns)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    fun updateConfig(enabled: Boolean, profile: AdGuardDnsProfile) {
        val profileChanged = this.activeProfile != profile || this.isEnabled != enabled
        this.isEnabled = enabled
        this.activeProfile = profile
        if (profileChanged) {
            cache.clear()
        }
        _stats.update { it.copy(isEnabled = enabled, activeProfile = profile) }
    }

    /**
     * Resolves [hostname] via AdGuard DoH when enabled. Throws [UnknownHostException] if blocked.
     */
    override fun lookup(hostname: String): List<InetAddress> {
        val cleanHost = hostname.trim().lowercase(Locale.ROOT)
        if (cleanHost.isEmpty()) throw UnknownHostException("Empty host")

        // Never intercept AdGuard DoH host itself
        if (cleanHost.endsWith("adguard-dns.com")) {
            return bootstrapDns.lookup(cleanHost)
        }

        if (!isEnabled) {
            return Dns.SYSTEM.lookup(cleanHost)
        }

        val now = System.currentTimeMillis()
        val cached = cache[cleanHost]
        if (cached != null && cached.expiresAtMs > now) {
            if (cached.blocked) {
                throw UnknownHostException("Blocked by AdGuard DNS: $cleanHost")
            }
            return cached.addresses
        }

        val result = resolveWithAdGuardDoH(cleanHost)
        recordResult(result)

        if (result.blocked) {
            cache[cleanHost] = CacheEntry(
                addresses = emptyList(),
                blocked = true,
                reason = result.reason,
                expiresAtMs = now + BLOCK_CACHE_TTL_MS,
            )
            throw UnknownHostException("Blocked by AdGuard DNS: $cleanHost (${result.reason})")
        }

        val inetList = result.resolvedIps.mapNotNull { ip ->
            runCatching { InetAddress.getByName(ip) }.getOrNull()
        }.ifEmpty {
            Dns.SYSTEM.lookup(cleanHost)
        }

        cache[cleanHost] = CacheEntry(
            addresses = inetList,
            blocked = false,
            reason = result.reason,
            expiresAtMs = now + ALLOW_CACHE_TTL_MS,
        )
        return inetList
    }

    /**
     * Non-throwing check for WebView request interception & live DNS testing UI.
     */
    fun inspectDomain(hostname: String, forceRefresh: Boolean = false): DnsResolutionResult {
        val cleanHost = hostname.trim().lowercase(Locale.ROOT)
        val profile = activeProfile
        if (cleanHost.isEmpty()) {
            return DnsResolutionResult(
                host = cleanHost,
                blocked = false,
                reason = "空のホスト",
                resolvedIps = emptyList(),
                latencyMs = 0,
                profile = profile,
            )
        }

        if (!isEnabled) {
            return DnsResolutionResult(
                host = cleanHost,
                blocked = false,
                reason = "AdGuard DNS 無効",
                resolvedIps = emptyList(),
                latencyMs = 0,
                profile = profile,
            )
        }

        // Fast check against known ad/tracker patterns before DoH round-trip
        if (AdDomainFilter.isKnownAdHost(cleanHost) && !forceRefresh) {
            val result = DnsResolutionResult(
                host = cleanHost,
                blocked = true,
                reason = "AdGuard ルール一致 (0.0.0.0)",
                resolvedIps = listOf("0.0.0.0"),
                latencyMs = 0,
                profile = profile,
            )
            recordResult(result)
            return result
        }

        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = cache[cleanHost]
            if (cached != null && cached.expiresAtMs > now) {
                return DnsResolutionResult(
                    host = cleanHost,
                    blocked = cached.blocked,
                    reason = cached.reason,
                    resolvedIps = cached.addresses.mapNotNull { it.hostAddress },
                    latencyMs = 0,
                    profile = profile,
                )
            }
        }

        val result = resolveWithAdGuardDoH(cleanHost)
        cache[cleanHost] = CacheEntry(
            addresses = result.resolvedIps.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() },
            blocked = result.blocked,
            reason = result.reason,
            expiresAtMs = now + if (result.blocked) BLOCK_CACHE_TTL_MS else ALLOW_CACHE_TTL_MS,
        )
        recordResult(result)
        return result
    }

    private fun resolveWithAdGuardDoH(cleanHost: String): DnsResolutionResult {
        val profile = activeProfile
        if (AdDomainFilter.isKnownAdHost(cleanHost)) {
            // Still query AdGuard DoH when force-testing or confirm sinkhole quickly
            val dohStart = System.nanoTime()
            val packetResult = queryDoHServer(cleanHost, profile)
            val elapsedMs = ((System.nanoTime() - dohStart) / 1_000_000L).coerceAtLeast(1L)
            return if (packetResult != null && packetResult.isSinkholed) {
                DnsResolutionResult(
                    host = cleanHost,
                    blocked = true,
                    reason = "AdGuard DoH 遮断 (0.0.0.0)",
                    resolvedIps = listOf("0.0.0.0"),
                    latencyMs = elapsedMs,
                    profile = profile,
                )
            } else {
                DnsResolutionResult(
                    host = cleanHost,
                    blocked = true,
                    reason = "AdGuard フィルター遮断 (0.0.0.0)",
                    resolvedIps = listOf("0.0.0.0"),
                    latencyMs = elapsedMs,
                    profile = profile,
                )
            }
        }

        val startNs = System.nanoTime()
        val packetResponse = queryDoHServer(cleanHost, profile)
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        if (packetResponse == null) {
            // Network fallback to system DNS if DoH endpoint is unreachable
            val fallbackIps = runCatching {
                Dns.SYSTEM.lookup(cleanHost).mapNotNull { it.hostAddress }
            }.getOrDefault(emptyList())
            return DnsResolutionResult(
                host = cleanHost,
                blocked = false,
                reason = "システムDNSフォールバック",
                resolvedIps = fallbackIps,
                latencyMs = elapsedMs,
                profile = profile,
            )
        }

        if (packetResponse.isSinkholed) {
            return DnsResolutionResult(
                host = cleanHost,
                blocked = true,
                reason = "AdGuard DoH 遮断 (0.0.0.0)",
                resolvedIps = listOf("0.0.0.0"),
                latencyMs = elapsedMs,
                profile = profile,
            )
        }

        val ips = packetResponse.addresses.mapNotNull { it.hostAddress }
        return DnsResolutionResult(
            host = cleanHost,
            blocked = false,
            reason = "AdGuard DoH 許可",
            resolvedIps = ips,
            latencyMs = elapsedMs,
            profile = profile,
        )
    }

    private fun queryDoHServer(host: String, profile: AdGuardDnsProfile): DnsPacketResponse? {
        return try {
            val wireQuery = DnsPacketCodec.buildQueryPacket(host, DnsPacketCodec.TYPE_A)
            val request = Request.Builder()
                .url(profile.endpointUrl)
                .header("Accept", DNS_MESSAGE_MIME)
                .post(wireQuery.toRequestBody(DNS_MESSAGE_MIME.toMediaType()))
                .build()

            dohClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.bytes() ?: return null
                DnsPacketCodec.parseResponse(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun recordResult(result: DnsResolutionResult) {
        onDnsEvent?.invoke(result)
        _stats.update { current ->
            val newTotal = current.totalQueries + 1
            val newBlocked = if (result.blocked) current.blockedQueries + 1 else current.blockedQueries
            val newAvg = if (result.latencyMs > 0) {
                if (current.averageLatencyMs == 0L) result.latencyMs
                else ((current.averageLatencyMs * 4) + result.latencyMs) / 5
            } else {
                current.averageLatencyMs
            }
            current.copy(
                totalQueries = newTotal,
                blockedQueries = newBlocked,
                averageLatencyMs = newAvg,
                lastQueryDomain = result.host,
                recentEvents = (listOf(result) + current.recentEvents).take(40),
            )
        }
    }

    fun clearSessionStats() {
        cache.clear()
        _stats.update {
            DnsSessionStats(
                activeProfile = activeProfile,
                isEnabled = isEnabled,
            )
        }
    }

    companion object {
        private const val DNS_MESSAGE_MIME = "application/dns-message"
        private const val BLOCK_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val ALLOW_CACHE_TTL_MS = 5 * 60 * 1000L
    }
}
