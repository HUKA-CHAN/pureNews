package com.example.dns

import java.util.Locale

/**
 * Fast local pre-screen & URL-path detector paired with live AdGuard DNS over HTTPS verification.
 * Catches ad/tracker paths (even on first-party domains) and well-known JP/global ad networks immediately.
 */
object AdDomainFilter {
    private val knownAdHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "adservice.google.co.jp",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "googletagmanager.com",
        "google-analytics.com",
        "analytics.google.com",
        "amazon-adsystem.com",
        "criteo.com",
        "criteo.net",
        "outbrain.com",
        "taboola.com",
        "popin.cc",
        "logly.co.jp",
        "adingo.jp",
        "fluct.jp",
        "microad.jp",
        "microad.net",
        "gmossp-sp.jp",
        "i-mobile.co.jp",
        "nend.net",
        "ladsp.com",
        "geniee.jp",
        "genieessp.jp",
        "adstir.com",
        "kauli.net",
        "impact-ad.jp",
        "yads.yahoo.co.jp",
        "yads.c.yimg.jp",
        "b92.yahoo.co.jp",
        "b97.yahoo.co.jp",
        "ads-twitter.com",
        "static.ads-twitter.com",
        "connect.facebook.net",
        "an.facebook.com",
        "scorecardresearch.com",
        "imrworldwide.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "adnxs.com",
        "casalemedia.com",
        "smartadserver.com",
        "teads.tv",
        "fout.jp",
        "bypass.jp",
        "ad-cloud.jp",
        "assoc-amazon.jp",
        "a8.net",
        "valuecommerce.com",
        "accesstrade.net",
        "moshimo.com",
        "rakuten.co.jp/affiliate",
        "adblockanalytics.com",
        "sentry.io",
        "branch.io",
        "appsflyer.com",
        "adjust.com",
        "chartbeat.com",
        "quantserve.com",
        "moatads.com",
        "doubleverify.com",
        "adsafeprotected.com",
        "hotjar.com",
        "clarity.ms",
        "piano.io",
        "tinypass.com",
    )

    private val adSubdomainPrefixes = listOf(
        "ad.",
        "ads.",
        "adx.",
        "adserver.",
        "adsystem.",
        "pagead.",
        "tracking.",
        "tracker.",
        "analytics.",
        "metrics.",
        "pixel.",
        "beacon.",
        "ssp.",
        "dsp.",
        "rtb.",
        "prebid.",
    )

    private val adUrlKeywords = listOf(
        "/ads/",
        "/adserver",
        "/pagead/",
        "/doubleclick/",
        "/googlesyndication",
        "/prebid",
        "/sponsored/",
        "/affiliate/",
        "ad_unit=",
        "adslot=",
        "google_ads",
        "yads_",
    )

    private val prTitleRegex = Regex(
        pattern = """^(\s*[\[\(【]?\s*(PR|AD|広告|タイアップ|Sponsored)\s*[\]\)】]?[\s:：\-]|.*【PR】)""",
        option = RegexOption.IGNORE_CASE,
    )

    fun isKnownAdHost(host: String): Boolean {
        val lower = host.lowercase(Locale.ROOT).trimEnd('.')
        if (lower.isEmpty()) return false
        if (knownAdHosts.any { lower == it || lower.endsWith(".$it") }) return true
        return adSubdomainPrefixes.any { lower.startsWith(it) }
    }

    fun isAdRequestUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return adUrlKeywords.any { lower.contains(it) }
    }

    fun isPromotionalHeadline(title: String): Boolean = prTitleRegex.containsMatchIn(title)
}
