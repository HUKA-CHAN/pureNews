package com.example.data

import android.text.Html
import com.example.dns.AdDomainFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Locale

data class SmartViewArticleContent(
    val title: String,
    val heroImageUrl: String?,
    val paragraphs: List<String>,
    val strippedAdElementsCount: Int,
    val readTimeMinutes: Int,
    val resolvedUrl: String,
    val extractedFullBody: Boolean,
)

/**
 * Resolves Yahoo! News pickup links & Google News redirect URLs, fetches article HTML through
 * the AdGuard-DNS-backed OkHttpClient (following multi-page Yahoo articles when present),
 * and falls back to [HeadlessWebExtractor] when Google News uses JS redirects or a site is JS-rendered.
 */
class ArticleExtractor(
    private val okHttpClient: OkHttpClient,
    private val headlessWebExtractor: HeadlessWebExtractor? = null,
) {
    private val ogImageRegex = Regex(
        """<meta[^>]+(?:property|name)=["'](?:og:image|og:image:secure_url|twitter:image|twitter:image:src)["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val ogImageAltRegex = Regex(
        """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:image|og:image:secure_url|twitter:image|twitter:image:src)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val metaCharsetRegex = Regex(
        """charset\s*=\s*["']?([A-Za-z0-9_\-]+)""",
        RegexOption.IGNORE_CASE,
    )
    private val noiseBlockRegex = Regex(
        """<(script|style|noscript|iframe|ins|aside|nav|footer|form)[^>]*>[\s\S]*?</\1>""",
        RegexOption.IGNORE_CASE,
    )
    private val ldJsonScriptRegex = Regex(
        """<script[^>]+type=["']application/ld\+json["'][^>]*>([\s\S]*?)</script>""",
        RegexOption.IGNORE_CASE,
    )
    private val articleContainerOpenRegex = Regex(
        """<(div|section|article)\b[^>]+(?:(?:class|id)=["'][^"']*(?:article_body|article-body|articleBody|article-text|article_text|article-content|article_content|article__body|article__content|article-main|article_main|entry-content|entry_content|post-content|post_content|story-body|story_body|main_body|main-body|main-text|news-body|news_body|detail-body|detail_body|content--detail-body|body-text|p-main-contents|yjDirectSLinkTarget|cms-body)[^"']*["']|itemprop=["']articleBody["'])[^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val articleOpenRegex = Regex("""<(article)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val mainOpenRegex = Regex("""<(main)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val paragraphRegex = Regex(
        """<(p|h2|h3|blockquote)[^>]*>([\s\S]*?)</\1>""",
        RegexOption.IGNORE_CASE,
    )
    private val yahooNextPageRegex = Regex(
        """href=["'](https://news\.yahoo\.co\.jp/articles/[0-9a-fA-F]+\?page=2)["']""",
    )
    private val yahooJsonParagraphRegex = Regex(
        """"paragraphs"\s*:\s*\[(.*?)\]""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val jsonTextValueRegex = Regex(""""text"\s*:\s*"((?:[^"\\]|\\.)*)"""")

    suspend fun extract(
        url: String,
        fallbackTitle: String,
        fallbackSummary: String,
        fallbackImageUrl: String?,
    ): SmartViewArticleContent = withContext(Dispatchers.IO) {
        var resolvedUrl = ArticleUrlResolver.resolveDirectUrl(url, okHttpClient)

        if (ArticleUrlResolver.isGoogleUtilityHost(resolvedUrl) && headlessWebExtractor != null) {
            val unwrapped = headlessWebExtractor.resolveRedirectUrlOnly(resolvedUrl)
            if (unwrapped.startsWith("http") && !ArticleUrlResolver.isGoogleUtilityHost(unwrapped)) {
                resolvedUrl = if (unwrapped.contains("news.yahoo.co.jp/pickup/")) {
                    ArticleUrlResolver.resolveDirectUrl(unwrapped, okHttpClient)
                } else {
                    unwrapped
                }
            }
        }

        var httpHero: String? = fallbackImageUrl
        var httpParagraphs: List<String> = emptyList()
        var httpStripped = 0
        var hasFullBody = false

        if (!ArticleUrlResolver.isGoogleUtilityHost(resolvedUrl)) {
            try {
                val html = fetchHtml(resolvedUrl)
                if (!html.isNullOrBlank()) {
                    httpHero = extractOgImage(html) ?: fallbackImageUrl

                    val (collectedRaw, strippedCount) = extractParagraphsFromHtml(html, resolvedUrl)
                    httpStripped = strippedCount
                    val collected = collectedRaw.toMutableList()

                    if (resolvedUrl.contains("news.yahoo.co.jp/articles/")) {
                        val page2Url = yahooNextPageRegex.find(html)?.groupValues?.getOrNull(1)
                        if (!page2Url.isNullOrBlank()) {
                            val page2Html = fetchHtml(page2Url)
                            if (!page2Html.isNullOrBlank()) {
                                val (page2Paragraphs, _) = extractParagraphsFromHtml(page2Html, page2Url)
                                collected.addAll(page2Paragraphs)
                            }
                        }
                    }

                    httpParagraphs = JapaneseParagraphFormatter.format(collected).take(80)
                    val charCount = httpParagraphs.sumOf { it.length }
                    hasFullBody = (httpParagraphs.size >= 2 && charCount >= 120) || charCount >= 180
                }
            } catch (_: Exception) {
                // Fall through to HeadlessWebExtractor
            }
        }

        if (hasFullBody) {
            val charCount = httpParagraphs.sumOf { it.length }
            return@withContext SmartViewArticleContent(
                title = fallbackTitle,
                heroImageUrl = httpHero,
                paragraphs = httpParagraphs,
                strippedAdElementsCount = httpStripped,
                readTimeMinutes = (charCount / 450).coerceIn(1, 20),
                resolvedUrl = resolvedUrl,
                extractedFullBody = true,
            )
        }

        // Layer 3: Headless AdGuard-DNS WebView fallback for Google News JS redirects & SPA sites
        val webExtracted = headlessWebExtractor?.resolveAndExtract(resolvedUrl)
        if (webExtracted != null && webExtracted.paragraphs.isNotEmpty()) {
            val charCount = webExtracted.paragraphs.sumOf { it.length }
            val webFull = webExtracted.paragraphs.size >= 2 ||
                (webExtracted.paragraphs.firstOrNull()?.length ?: 0) >= 140
            return@withContext SmartViewArticleContent(
                title = fallbackTitle,
                heroImageUrl = webExtracted.heroImageUrl ?: httpHero,
                paragraphs = webExtracted.paragraphs,
                strippedAdElementsCount = webExtracted.strippedCount,
                readTimeMinutes = (charCount / 450).coerceIn(1, 20),
                resolvedUrl = webExtracted.resolvedUrl,
                extractedFullBody = webFull,
            )
        }

        if (httpParagraphs.isNotEmpty()) {
            val charCount = httpParagraphs.sumOf { it.length }
            return@withContext SmartViewArticleContent(
                title = fallbackTitle,
                heroImageUrl = httpHero,
                paragraphs = httpParagraphs,
                strippedAdElementsCount = httpStripped,
                readTimeMinutes = (charCount / 450).coerceIn(1, 20),
                resolvedUrl = resolvedUrl,
                extractedFullBody = false,
            )
        }

        fallbackContent(
            title = fallbackTitle,
            summary = fallbackSummary,
            imageUrl = httpHero,
            resolvedUrl = resolvedUrl,
        )
    }

    /**
     * Lightweight preview image resolver for feed cards: unwraps redirect URLs and streams only
     * the HTML `<head>` (up to 64 KB) to extract `og:image` / `twitter:image`.
     */
    suspend fun fetchPreviewImageUrl(
        url: String,
        allowWebRedirect: Boolean,
    ): String? = withContext(Dispatchers.IO) {
        try {
            var resolvedUrl = ArticleUrlResolver.resolveDirectUrl(url, okHttpClient)
            if (allowWebRedirect &&
                ArticleUrlResolver.isGoogleUtilityHost(resolvedUrl) &&
                headlessWebExtractor != null
            ) {
                val unwrapped = headlessWebExtractor.resolveRedirectUrlOnly(resolvedUrl)
                if (unwrapped.startsWith("http") && !ArticleUrlResolver.isGoogleUtilityHost(unwrapped)) {
                    resolvedUrl = if (unwrapped.contains("news.yahoo.co.jp/pickup/")) {
                        ArticleUrlResolver.resolveDirectUrl(unwrapped, okHttpClient)
                    } else {
                        unwrapped
                    }
                }
            }
            if (ArticleUrlResolver.isGoogleUtilityHost(resolvedUrl)) {
                return@withContext null
            }
            val headHtml = fetchHeadHtml(resolvedUrl) ?: return@withContext null
            extractOgImage(headHtml)
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchHeadHtml(targetUrl: String): String? {
        val request = Request.Builder()
            .url(targetUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ja,en-US;q=0.9,en;q=0.8")
            .build()

        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val headerCharset = body.contentType()?.charset()
            val stream = body.byteStream()
            val buffer = ByteArray(4096)
            val out = ByteArrayOutputStream()
            val maxBytes = 65_536
            while (out.size() < maxBytes) {
                val read = stream.read(buffer, 0, minOf(buffer.size, maxBytes - out.size()))
                if (read <= 0) break
                out.write(buffer, 0, read)
                val probeTail = String(out.toByteArray(), Charsets.ISO_8859_1)
                if (probeTail.contains("</head>", ignoreCase = true)) {
                    break
                }
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) return null
            val probe = String(bytes.copyOf(bytes.size.coerceAtMost(4096)), Charsets.ISO_8859_1)
            val metaCharset = metaCharsetRegex.find(probe)?.groupValues?.getOrNull(1)?.let { name ->
                runCatching { Charset.forName(name) }.getOrNull()
            }
            String(bytes, headerCharset ?: metaCharset ?: Charsets.UTF_8)
        }
    }

    private fun fetchHtml(targetUrl: String): String? {
        val request = Request.Builder()
            .url(targetUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ja,en-US;q=0.9,en;q=0.8")
            .build()

        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            val maxBytes = if (bytes.size > 700_000) bytes.copyOf(700_000) else bytes
            val headerCharset = response.body?.contentType()?.charset()
            val probe = String(maxBytes.copyOf(maxBytes.size.coerceAtMost(4096)), Charsets.ISO_8859_1)
            val metaCharset = metaCharsetRegex.find(probe)?.groupValues?.getOrNull(1)?.let { name ->
                runCatching { Charset.forName(name) }.getOrNull()
            }
            val charset = headerCharset ?: metaCharset ?: Charsets.UTF_8
            String(maxBytes, charset)
        }
    }

    internal fun extractParagraphsFromHtml(
        html: String,
        resolvedUrl: String,
    ): Pair<List<String>, Int> {
        val yahooJsonParagraphs = if (resolvedUrl.contains("news.yahoo.co.jp/articles/")) {
            extractYahooPreloadedParagraphs(html)
        } else {
            emptyList()
        }
        val jsonLdParagraphs = extractJsonLdArticleBody(html)

        var stripped = 0
        val withoutNoise = noiseBlockRegex.replace(html) {
            stripped++
            ""
        }

        if (yahooJsonParagraphs.size >= 2) {
            return yahooJsonParagraphs to stripped
        }

        val domParagraphs = extractBestParagraphSet(withoutNoise)
        val domLen = domParagraphs.sumOf { it.length }
        val jsonLdLen = jsonLdParagraphs.sumOf { it.length }

        val best = if (jsonLdLen > domLen && (domLen == 0 || jsonLdLen >= 80)) {
            jsonLdParagraphs
        } else {
            domParagraphs
        }
        return best to stripped
    }

    private fun extractJsonLdArticleBody(html: String): List<String> {
        val bodies = mutableListOf<String>()
        for (match in ldJsonScriptRegex.findAll(html)) {
            val jsonRaw = match.groupValues[1].trim()
            if (jsonRaw.isEmpty()) continue
            runCatching {
                val parsed = JSONTokener(jsonRaw).nextValue()
                collectArticleBodyFromJson(parsed, bodies)
            }
        }
        val longest = bodies.maxByOrNull { it.length } ?: return emptyList()
        return longest
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split(Regex("""\n+"""))
            .map { it.trim() }
            .filter { it.length >= 10 && !isBoilerplate(it) }
    }

    private fun collectArticleBodyFromJson(node: Any?, out: MutableList<String>) {
        when (node) {
            is JSONObject -> {
                val body = node.optString("articleBody").trim()
                if (body.length >= 40) {
                    out.add(body)
                }
                val graph = node.optJSONArray("@graph")
                if (graph != null) collectArticleBodyFromJson(graph, out)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectArticleBodyFromJson(node.opt(i), out)
                }
            }
        }
    }

    private fun extractYahooPreloadedParagraphs(html: String): List<String> {
        val result = mutableListOf<String>()
        for (block in yahooJsonParagraphRegex.findAll(html)) {
            val inner = block.groupValues[1]
            for (textMatch in jsonTextValueRegex.findAll(inner)) {
                val decoded = unescapeJsonString(textMatch.groupValues[1]).trim()
                for (line in decoded.split(Regex("""\n+"""))) {
                    val cleanLine = line.trim()
                    if (cleanLine.length >= 14 && !isBoilerplate(cleanLine)) {
                        result.add(cleanLine)
                    }
                }
            }
        }
        return result
    }

    private fun extractBestParagraphSet(cleanHtml: String): List<String> {
        val candidates = mutableListOf<List<String>>()

        extractBalancedContainers(cleanHtml, articleContainerOpenRegex).forEach { inner ->
            candidates.add(extractParagraphsFromScope(inner, minLen = 10))
        }
        extractBalancedContainers(cleanHtml, articleOpenRegex).forEach { inner ->
            candidates.add(extractParagraphsFromScope(inner, minLen = 12))
        }
        extractBalancedContainers(cleanHtml, mainOpenRegex).forEach { inner ->
            candidates.add(extractParagraphsFromScope(inner, minLen = 14))
        }
        candidates.add(extractParagraphsFromScope(cleanHtml, minLen = 16))

        return candidates.maxByOrNull { list ->
            list.sumOf { it.length }
        }.orEmpty()
    }

    private fun extractBalancedContainers(html: String, openRegex: Regex): List<String> {
        val blocks = mutableListOf<String>()
        for (match in openRegex.findAll(html)) {
            val tagName = match.groupValues[1].lowercase(Locale.ROOT)
            val contentStart = match.range.last + 1
            val contentEnd = findBalancedClosingTag(html, tagName, contentStart)
            if (contentEnd > contentStart) {
                blocks.add(html.substring(contentStart, contentEnd))
            }
        }
        return blocks
    }

    private fun findBalancedClosingTag(html: String, tagName: String, startIndex: Int): Int {
        val tagRegex = Regex("""<(/?)$tagName(?=[\s>/])[^>]*>""", RegexOption.IGNORE_CASE)
        var depth = 1
        for (m in tagRegex.findAll(html, startIndex)) {
            val isClosing = m.groupValues[1] == "/"
            val isSelfClosing = !isClosing && m.value.endsWith("/>")
            if (isClosing) {
                depth--
                if (depth == 0) return m.range.first
            } else if (!isSelfClosing) {
                depth++
            }
        }
        return html.length
    }

    private fun extractParagraphsFromScope(scope: String, minLen: Int): List<String> {
        val output = mutableListOf<String>()
        for (match in paragraphRegex.findAll(scope)) {
            val tag = match.groupValues[1].lowercase(Locale.ROOT)
            val textWithBreaks = cleanTextPreservingLineBreaks(match.groupValues[2])
            if (textWithBreaks.isBlank()) continue
            if (tag == "h2" || tag == "h3") {
                val singleLine = textWithBreaks.replace("\n", " ").trim()
                if (singleLine.length >= 6 && !isBoilerplate(singleLine)) {
                    output.add("■ $singleLine")
                }
            } else {
                for (line in textWithBreaks.split(Regex("""\n+"""))) {
                    val trimmed = line.trim()
                    if (trimmed.length >= minLen && !isBoilerplate(trimmed)) {
                        output.add(trimmed)
                    }
                }
            }
        }
        return output.distinct()
    }

    private fun unescapeJsonString(raw: String): String {
        return raw
            .replace("\\n", "\n")
            .replace("\\r", "")
            .replace("\\t", " ")
            .replace("\\\"", "\"")
            .replace("\\/", "/")
            .replace("\\\\", "\\")
            .replace(Regex("""\n+"""), "\n")
    }

    internal fun extractOgImage(html: String): String? {
        val candidates = sequenceOf(
            ogImageRegex.findAll(html).map { it.groupValues[1] },
            ogImageAltRegex.findAll(html).map { it.groupValues[1] },
        ).flatten()

        for (raw in candidates) {
            val trimmed = raw.trim().replace("&amp;", "&")
            val normalized = when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("http://") -> trimmed.replaceFirst("http://", "https://")
                trimmed.startsWith("https://") -> trimmed
                else -> continue
            }
            val lower = normalized.lowercase(Locale.ROOT)
            if (lower.endsWith(".svg") || lower.contains("1x1") || AdDomainFilter.isAdRequestUrl(normalized)) {
                continue
            }
            return normalized
        }
        return null
    }

    private fun cleanTextPreservingLineBreaks(html: String): String {
        val withExplicitNewlines = html.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        val text = Html.fromHtml(withExplicitNewlines, Html.FROM_HTML_MODE_COMPACT).toString()
        return text
            .replace("\uFFFC", "")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .lines()
            .map { it.replace(Regex("""[ \t\u00A0]+"""), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun isBoilerplate(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return lower.contains("cookie") ||
            lower.contains("javascript") ||
            lower.contains("all rights reserved") ||
            lower.contains("copyright ©") ||
            lower.contains("プライバシーポリシー") ||
            lower.contains("利用規約") ||
            lower.contains("会員登録") ||
            lower.contains("ログインすると") ||
            lower.contains("有料会員") ||
            lower.contains("関連記事") ||
            lower.contains("yahoo! japan id") ||
            lower.contains("あなたの閲覧履歴") ||
            lower.startsWith("pr:") ||
            lower.startsWith("【pr】")
    }

    private fun fallbackContent(
        title: String,
        summary: String,
        imageUrl: String?,
        resolvedUrl: String,
    ): SmartViewArticleContent {
        val paragraphs = if (summary.isNotBlank()) {
            listOf(summary)
        } else {
            listOf("Web表示モードで記事の全文を開けます。")
        }
        return SmartViewArticleContent(
            title = title,
            heroImageUrl = imageUrl,
            paragraphs = paragraphs,
            strippedAdElementsCount = 0,
            readTimeMinutes = 1,
            resolvedUrl = resolvedUrl,
            extractedFullBody = false,
        )
    }
}
