package com.example.dns

enum class AdGuardDnsProfile(
    val id: String,
    val displayName: String,
    val endpointUrl: String,
    val description: String,
) {
    STANDARD(
        id = "standard",
        displayName = "AdGuard DNS 標準",
        endpointUrl = "https://dns.adguard-dns.com/dns-query",
        description = "広告・トラッカー・フィッシングサイトをDNSレベルで完全に遮断します。",
    ),
    FAMILY(
        id = "family",
        displayName = "AdGuard DNS ファミリー保護",
        endpointUrl = "https://family.adguard-dns.com/dns-query",
        description = "広告・トラッカーに加え、アダルトコンテンツや不適切なサイトも遮断します。",
    ),
    ;

    companion object {
        fun fromId(id: String?): AdGuardDnsProfile =
            entries.firstOrNull { it.id == id } ?: STANDARD
    }
}
