package com.example.data

import android.util.Base64
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Locale

/**
 * Resolves Google News redirect URLs (`news.google.com/rss/articles/...`, `/articles/...`, `/read/...`)
 * and Yahoo! News topic pickup URLs (`news.yahoo.co.jp/pickup/...`) into direct full-article URLs
 * so SmartView can extract the complete article body.
 */
object ArticleUrlResolver {
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val googleSignatureRegex = Regex("""data-n-a-sg=["']([^"']+)["']""")
    private val googleTimestampRegex = Regex("""data-n-a-ts=["']([^"']+)["']""")
    private val googleDataIdRegex = Regex("""data-n-a-id=["']([^"']+)["']""")
    private val googleGartUrlRegex = Regex("""\["garturlres"\s*,\s*"(https?:[^"\\]+)"""")
    private val yahooArticleLinkRegex = Regex("""https://news\.yahoo\.co\.jp/articles/[0-9a-fA-F]+""")
    private val metaRefreshRegex = Regex(
        """<meta[^>]+http-equiv=["']refresh["'][^>]+content=["'][^"']*url=([^"'\s>]+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val canonicalRegex = Regex(
        """<link[^>]+rel=["']canonical["'][^>]+href=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val externalAnchorRegex = Regex(
        """<a[^>]+href=["'](https?://[^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )

    fun resolveDirectUrl(url: String, okHttpClient: OkHttpClient): String {
        val step1 = when {
            url.contains("news.google.com/") -> resolveGoogleNewsUrl(url, okHttpClient)
            else -> url
        }
        return if (step1.contains("news.yahoo.co.jp/pickup/")) {
            resolveYahooPickupUrl(step1, okHttpClient)
        } else {
            step1
        }
    }

    internal fun extractGoogleArticleId(url: String): String {
        val afterArticles = url.substringAfter("/articles/", "")
        val raw = if (afterArticles.isNotEmpty()) {
            afterArticles
        } else {
            url.substringAfter("/read/", "")
        }
        return raw.substringBefore("?").substringBefore("#").trim()
    }

    internal fun tryDecodeClassicGoogleToken(url: String): String? {
        return try {
            val token = extractGoogleArticleId(url)
            if (token.isEmpty()) return null
            val padded = when (token.length % 4) {
                2 -> "$token=="
                3 -> "$token="
                else -> token
            }
            val bytes = Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP)
            val str = String(bytes, Charsets.ISO_8859_1)
            val httpIdx = str.indexOf("http")
            if (httpIdx < 0) return null

            // Classic Google News protobuf uses length-delimited field (0x22 <varint_len> <url_bytes>).
            // Using the exact protobuf byte length avoids appending trailing field tags (like 0x32 '2').
            val exactLen = extractProtobufStringLength(bytes, httpIdx)
            val candidate = if (exactLen != null && httpIdx + exactLen <= bytes.size) {
                String(bytes, httpIdx, exactLen, Charsets.UTF_8)
            } else {
                buildString {
                    for (i in httpIdx until str.length) {
                        val ch = str[i]
                        if (ch.code < 0x20 || ch.code > 0x7E || ch == '"' || ch == '<' || ch == '>') break
                        append(ch)
                    }
                }
            }

            if ((candidate.startsWith("https://") || candidate.startsWith("http://")) &&
                !isGoogleUtilityHost(candidate) &&
                !candidate.startsWith("https://AU_yqL")
            ) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractProtobufStringLength(bytes: ByteArray, httpIdx: Int): Int? {
        if (httpIdx < 2) return null
        val bPrev1 = bytes[httpIdx - 1].toInt() and 0xFF
        if ((bPrev1 and 0x80) == 0 && bPrev1 in 10..127 && httpIdx + bPrev1 <= bytes.size) {
            return bPrev1
        }
        if (httpIdx >= 3) {
            val low = bytes[httpIdx - 2].toInt() and 0xFF
            val high = bytes[httpIdx - 1].toInt() and 0xFF
            if ((low and 0x80) != 0 && (high and 0x80) == 0) {
                val len = (low and 0x7F) or (high shl 7)
                if (len in 128..2048 && httpIdx + len <= bytes.size) {
                    return len
                }
            }
        }
        return null
    }

    private fun resolveGoogleNewsUrl(url: String, okHttpClient: OkHttpClient): String {
        tryDecodeClassicGoogleToken(url)?.let { return it }

        return try {
            val articleId = extractGoogleArticleId(url)
            if (articleId.isEmpty()) return url

            val cookieMap = mutableMapOf(
                "SOCS" to Cookie.Builder()
                    .name("SOCS")
                    .value("CAESHAgBEhJnd3NfMjAyNDAxMDEtMF9SQzEaAmphIAEaBgiA_LyaBg")
                    .domain("google.com")
                    .path("/")
                    .build(),
                "CONSENT" to Cookie.Builder()
                    .name("CONSENT")
                    .value("YES+cb.20210328-17-p0.ja+FX+417")
                    .domain("google.com")
                    .path("/")
                    .build(),
            )
            val sessionClient = okHttpClient.newBuilder()
                .cookieJar(
                    object : CookieJar {
                        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                            for (c in cookies) {
                                cookieMap[c.name] = c
                            }
                        }

                        override fun loadForRequest(url: HttpUrl): List<Cookie> {
                            return if (url.host.endsWith("google.com") || url.host.endsWith("google.co.jp")) {
                                cookieMap.values.toList()
                            } else {
                                emptyList()
                            }
                        }
                    },
                )
                .build()

            val candidatePages = listOf(
                "https://news.google.com/articles/$articleId?hl=ja&gl=JP&ceid=JP:ja",
                "https://news.google.com/rss/articles/$articleId?hl=ja&gl=JP&ceid=JP:ja",
                url,
            ).distinct()

            var sg: String? = null
            var ts: String? = null
            var effectiveId: String = articleId
            var fallbackAnchor: String? = null

            for (pageUrl in candidatePages) {
                val getReq = Request.Builder()
                    .url(pageUrl)
                    .header("User-Agent", MOBILE_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "ja,en-US;q=0.9,en;q=0.8")
                    .build()

                val (finalUrl, html) = sessionClient.newCall(getReq).execute().use { resp ->
                    resp.request.url.toString() to (resp.body?.string()?.take(600_000) ?: "")
                }

                if (!isGoogleUtilityHost(finalUrl)) {
                    return finalUrl
                }

                metaRefreshRegex.find(html)?.groupValues?.getOrNull(1)?.let { refreshed ->
                    if (refreshed.startsWith("http") && !isGoogleUtilityHost(refreshed)) return refreshed
                }

                canonicalRegex.find(html)?.groupValues?.getOrNull(1)?.let { canonical ->
                    if (canonical.startsWith("http") && !isGoogleUtilityHost(canonical)) return canonical
                }

                if (fallbackAnchor == null) {
                    fallbackAnchor = externalAnchorRegex.findAll(html)
                        .map { it.groupValues[1] }
                        .firstOrNull { href ->
                            !isGoogleUtilityHost(href) && (runCatching { URI(href).path.length > 1 }.getOrDefault(false))
                        }
                }

                val foundSg = googleSignatureRegex.find(html)?.groupValues?.getOrNull(1)
                val foundTs = googleTimestampRegex.find(html)?.groupValues?.getOrNull(1)
                val foundId = googleDataIdRegex.find(html)?.groupValues?.getOrNull(1)
                if (!foundId.isNullOrBlank()) {
                    effectiveId = foundId
                }
                if (!foundSg.isNullOrEmpty() && !foundTs.isNullOrEmpty()) {
                    sg = foundSg
                    ts = foundTs
                    break
                }
            }

            if (!sg.isNullOrEmpty() && !ts.isNullOrEmpty()) {
                val payloadJson =
                    """[[["Fbv4je","[\"garturlreq\",[[\"ja\",\"JP\",[\"FINANCE_TOP_INDICES\",\"WEB_TEST_1_0_0\"],null,null,1,1,\"JP:ja\",null,180,null,null,null,null,null,0,null,null,[1608992183,723341000]],\"ja\",\"JP\",1,[2,3,4,8],1,0,\"655000234\",0,0,null,0],\"$effectiveId\",$ts,\"$sg\"]"]]]"""
                val formBody = FormBody.Builder()
                    .add("f.req", payloadJson)
                    .build()
                val batchReq = Request.Builder()
                    .url("https://news.google.com/_/DotsSplashUi/data/batchexecute?rpcids=Fbv4je&hl=ja&gl=JP")
                    .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                    .header("User-Agent", MOBILE_UA)
                    .header("Origin", "https://news.google.com")
                    .header("Referer", "https://news.google.com/")
                    .post(formBody)
                    .build()

                sessionClient.newCall(batchReq).execute().use { batchResp ->
                    val body = batchResp.body?.string() ?: ""
                    val decodedUrl = extractGartUrlFromBatchResponse(body)
                    if (!decodedUrl.isNullOrBlank() &&
                        decodedUrl.startsWith("http") &&
                        !isGoogleUtilityHost(decodedUrl)
                    ) {
                        return decodedUrl
                    }
                }
            }

            fallbackAnchor ?: url
        } catch (_: Exception) {
            url
        }
    }

    internal fun extractGartUrlFromBatchResponse(body: String): String? {
        if (body.isBlank()) return null
        val unescaped = body
            .replace("\\\\/", "/")
            .replace("\\/", "/")
            .replace("\\\"", "\"")
            .replace("\\\\u003d", "=")
            .replace("\\u003d", "=")
            .replace("\\\\u0026", "&")
            .replace("\\u0026", "&")
            .replace("\\\\u003a", ":")
            .replace("\\u003a", ":")
            .replace("\\\\u002f", "/")
            .replace("\\u002f", "/")
        return googleGartUrlRegex.find(unescaped)?.groupValues?.getOrNull(1)
    }

    internal fun isGoogleUtilityHost(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull()
            ?: return true
        return host == "google.com" ||
            host.endsWith(".google.com") ||
            host == "google.co.jp" ||
            host.endsWith(".google.co.jp") ||
            host.endsWith(".gstatic.com") ||
            host.endsWith(".googleapis.com") ||
            host.endsWith(".googleusercontent.com") ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            host.endsWith(".doubleclick.net") ||
            host.endsWith(".googlesyndication.com") ||
            host.endsWith(".googletagmanager.com") ||
            host == "blog.google" ||
            host == "about.google" ||
            host == "schema.org" ||
            host.endsWith(".schema.org") ||
            host == "www.w3.org"
    }

    private fun resolveYahooPickupUrl(pickupUrl: String, okHttpClient: OkHttpClient): String {
        return try {
            val req = Request.Builder()
                .url(pickupUrl)
                .header("User-Agent", MOBILE_UA)
                .header("Accept-Language", "ja,en;q=0.9")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (finalUrl.contains("/articles/")) return finalUrl
                val html = resp.body?.string()?.take(250_000) ?: return pickupUrl
                yahooArticleLinkRegex.find(html)?.value ?: pickupUrl
            }
        } catch (_: Exception) {
            pickupUrl
        }
    }
}
