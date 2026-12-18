package com.example.data

import android.text.Html
import android.util.Xml
import com.example.dns.AdDomainFilter
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class ParsedRssArticle(
    val id: String,
    val channelId: String,
    val title: String,
    val summary: String,
    val link: String,
    val imageUrl: String?,
    val sourceName: String,
    val publishedAt: Long,
)

data class RssParseOutput(
    val articles: List<ParsedRssArticle>,
    val filteredAdItemsCount: Int,
)

/**
 * Supports RSS 2.0, RSS 1.0 (RDF), and Atom 1.0 feeds (including Yahoo! News & Google News RSS)
 * while automatically dropping PR/sponsored items.
 */
object RssFeedParser {
    private val imgSrcRegex = Regex("""<img[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd HH:mm:ss",
    )

    fun parse(
        xmlContent: String,
        channelId: String,
        sourceName: String,
        filterNativePr: Boolean = true,
    ): RssParseOutput {
        val articles = mutableListOf<ParsedRssArticle>()
        var filteredCount = 0

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xmlContent))

        var insideEntry = false
        var title = ""
        var link = ""
        var summary = ""
        var imageUrl: String? = null
        var pubDateRaw = ""
        var itemSourceName = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tagName = parser.name.lowercase(Locale.ROOT)
                    if (tagName == "item" || tagName == "entry") {
                        insideEntry = true
                        title = ""
                        link = ""
                        summary = ""
                        imageUrl = null
                        pubDateRaw = ""
                        itemSourceName = ""
                    } else if (insideEntry) {
                        when (tagName) {
                            "title" -> title = readSafeText(parser)
                            "source" -> {
                                val srcText = readSafeText(parser)
                                if (srcText.isNotBlank()) itemSourceName = srcText
                            }
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                val rel = parser.getAttributeValue(null, "rel")
                                if (!href.isNullOrBlank()) {
                                    if (rel == null || rel == "alternate") {
                                        link = href.trim()
                                    }
                                } else {
                                    val text = readSafeText(parser)
                                    if (text.isNotBlank()) link = text
                                }
                            }
                            "description", "summary", "content", "content:encoded" -> {
                                val raw = readSafeText(parser)
                                if (imageUrl == null) {
                                    imageUrl = extractImageFromHtml(raw)
                                }
                                if (summary.isBlank() || tagName == "description" || tagName == "summary") {
                                    val cleaned = cleanHtmlText(raw)
                                    if (cleaned.isNotBlank()) {
                                        summary = cleaned
                                    }
                                }
                            }
                            "image" -> {
                                val url = readSafeText(parser)
                                if (url.startsWith("http") && imageUrl == null && !AdDomainFilter.isAdRequestUrl(url)) {
                                    imageUrl = normalizeUrl(url)
                                }
                            }
                            "media:thumbnail", "media:content", "enclosure" -> {
                                val url = parser.getAttributeValue(null, "url")
                                val type = parser.getAttributeValue(null, "type")
                                if (!url.isNullOrBlank() &&
                                    (type == null || type.startsWith("image/") || tagName != "enclosure")
                                ) {
                                    if (imageUrl == null && !AdDomainFilter.isAdRequestUrl(url)) {
                                        imageUrl = normalizeUrl(url)
                                    }
                                }
                            }
                            "pubdate", "published", "updated", "dc:date" -> {
                                if (pubDateRaw.isBlank()) {
                                    pubDateRaw = readSafeText(parser)
                                }
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tagName = parser.name.lowercase(Locale.ROOT)
                    if ((tagName == "item" || tagName == "entry") && insideEntry) {
                        insideEntry = false
                        var cleanTitle = cleanHtmlText(title)
                        val cleanLink = normalizeUrl(link)

                        // Google News titles often end with " - 配信元名"; trim duplicate suffix if <source> exists
                        if (itemSourceName.isNotBlank() && cleanTitle.endsWith(" - $itemSourceName")) {
                            cleanTitle = cleanTitle.removeSuffix(" - $itemSourceName").trim()
                        }

                        val displaySource = when {
                            itemSourceName.isNotBlank() && sourceName.startsWith("Google") ->
                                "Google / $itemSourceName"
                            itemSourceName.isNotBlank() -> itemSourceName
                            else -> sourceName
                        }

                        // Clean Google News noisy <ol><li> summary repeating the title
                        val cleanSummary = if (sourceName.startsWith("Google") && summary.startsWith(cleanTitle)) {
                            ""
                        } else {
                            summary.take(220)
                        }

                        if (cleanTitle.isNotBlank() && cleanLink.startsWith("http")) {
                            val isAdTitle = filterNativePr && AdDomainFilter.isPromotionalHeadline(cleanTitle)
                            val isAdLink = AdDomainFilter.isAdRequestUrl(cleanLink)
                            if (isAdTitle || isAdLink) {
                                filteredCount++
                            } else {
                                val finalImage = imageUrl?.takeIf {
                                    !AdDomainFilter.isAdRequestUrl(it)
                                }
                                val id = "${channelId}_${cleanLink.hashCode()}"
                                articles.add(
                                    ParsedRssArticle(
                                        id = id,
                                        channelId = channelId,
                                        title = cleanTitle,
                                        summary = cleanSummary,
                                        link = cleanLink,
                                        imageUrl = finalImage,
                                        sourceName = displaySource,
                                        publishedAt = parseDate(pubDateRaw),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return RssParseOutput(articles = articles, filteredAdItemsCount = filteredCount)
    }

    private fun readSafeText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text ?: "")
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString().trim()
    }

    private fun extractImageFromHtml(html: String): String? {
        val match = imgSrcRegex.find(html) ?: return null
        val url = match.groupValues.getOrNull(1)?.trim() ?: return null
        if (url.startsWith("data:") || url.contains("1x1") || AdDomainFilter.isAdRequestUrl(url)) {
            return null
        }
        return normalizeUrl(url)
    }

    private fun normalizeUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://") -> "https://${trimmed.removePrefix("http://")}"
            else -> trimmed
        }
    }

    private fun cleanHtmlText(raw: String): String {
        if (raw.isBlank()) return ""
        val stripped = Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT).toString()
        return stripped
            .replace("\uFFFC", "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun parseDate(raw: String): Long {
        if (raw.isBlank()) return System.currentTimeMillis()
        for (pattern in dateFormats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val date = sdf.parse(raw.trim())
                if (date != null) return date.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return System.currentTimeMillis()
    }
}
