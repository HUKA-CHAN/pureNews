package com.example

import com.example.data.ArticleUrlResolver
import com.example.data.RssFeedParser
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RssFeedParserRobolectricTest {

    @Test
    fun parse_filtersPromotionalArticlesAndKeepsRealNews() {
        val sampleRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Test Feed</title>
                <item>
                  <title>【PR】今だけの特別セール開催中</title>
                  <link>https://example.com/pr-1</link>
                  <description>広告記事です。</description>
                </item>
                <item>
                  <title>国内の再生可能エネルギー導入が過去最高を更新</title>
                  <link>https://example.com/news-1</link>
                  <description>&lt;img src="https://example.com/cover.jpg"/&gt;太陽光発電の導入が進んでいます。</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val output = RssFeedParser.parse(
            xmlContent = sampleRss,
            channelId = "top",
            sourceName = "テストメディア",
            filterNativePr = true,
        )

        assertEquals(1, output.filteredAdItemsCount)
        assertEquals(1, output.articles.size)
        assertEquals("国内の再生可能エネルギー導入が過去最高を更新", output.articles.first().title)
        assertEquals("https://example.com/cover.jpg", output.articles.first().imageUrl)
    }

    @Test
    fun parse_supportsYahooImageTagAndGoogleNewsSourceAttribution() {
        val yahooAndGoogleStyleRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <item>
                  <title>新幹線の新型車両を公開</title>
                  <link>https://news.yahoo.co.jp/pickup/1234567?source=rss</link>
                  <image>https://newsatcl-pctr.c.yimg.jp/t/sample.jpg</image>
                  <description>新型車両が公開されました。</description>
                </item>
                <item>
                  <title>半導体工場の稼働を開始 - 朝日新聞デジタル</title>
                  <link>https://news.google.com/rss/articles/CBMiKmh0dHBzOi8vZXhhbXBsZS5jb20vYXJ0aWNsZS8xMjM0NTY3ODkw0gEA</link>
                  <source url="https://www.asahi.com">朝日新聞デジタル</source>
                  <description>半導体工場の稼働を開始 - 朝日新聞デジタル</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val yahooOut = RssFeedParser.parse(yahooAndGoogleStyleRss, "top", "Yahoo!ニュース")
        assertEquals("https://newsatcl-pctr.c.yimg.jp/t/sample.jpg", yahooOut.articles[0].imageUrl)

        val googleOut = RssFeedParser.parse(yahooAndGoogleStyleRss, "top", "Google ニュース")
        assertEquals("半導体工場の稼働を開始", googleOut.articles[1].title)
        assertEquals("Google / 朝日新聞デジタル", googleOut.articles[1].sourceName)
        assertEquals("", googleOut.articles[1].summary)
    }

    @Test
    fun articleUrlResolver_decodesClassicGoogleNewsToken() {
        val tokenUrl = "https://news.google.com/rss/articles/CBMiJmh0dHBzOi8vZXhhbXBsZS5jb20vbmV3cy9pdGVtLTEyMy5odG1s0gEA"
        val decoded = ArticleUrlResolver.tryDecodeClassicGoogleToken(tokenUrl)
        assertEquals("https://example.com/news/item-123.html", decoded)

        // Token where protobuf field 6 (0x32 = ASCII '2') immediately follows the URL bytes
        val urlBytes = "https://example.com/a/123".toByteArray(Charsets.UTF_8)
        val proto = byteArrayOf(0x08, 0x13, 0x22, urlBytes.size.toByte()) +
            urlBytes +
            byteArrayOf(0x32, 0x05, 0x68, 0x74, 0x74, 0x70, 0x73)
        val encoded = android.util.Base64.encodeToString(proto, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        val decodedWithTrailingAsciiTag = ArticleUrlResolver.tryDecodeClassicGoogleToken("https://news.google.com/rss/articles/$encoded")
        assertEquals("https://example.com/a/123", decodedWithTrailingAsciiTag)
    }

    @Test
    fun japaneseParagraphFormatter_preservesLineBreaksAndSplitsLongText() {
        val raw = listOf(
            "第一段落の文章です。\n第二段落の文章です。",
            "政府は新しいデジタル戦略を発表し、全国の自治体におけるシステム標準化を今年度内に完了させる方針を明らかにしました。" +
                "総務省の担当者は「利用者の利便性向上とセキュリティ強化を同時に進めることが重要だ。」と説明しています。" +
                "今後は各地域での実証実験を重ねながら、来春からの本格運用を目指すとしています。",
        )

        val formatted = com.example.data.JapaneseParagraphFormatter.format(raw)
        assertEquals("第一段落の文章です。", formatted[0])
        assertEquals("第二段落の文章です。", formatted[1])
        org.junit.Assert.assertTrue("Expected long wall of text to split into readable paragraphs", formatted.size >= 4)
    }

    @Test
    fun articleExtractor_extractOgImageSupportsTwitterImageAndSkipsAds() {
        val extractor = com.example.data.ArticleExtractor(okhttp3.OkHttpClient())

        val htmlWithOg = """
            <html><head>
              <meta property="og:image" content="http://cdn.example.com/thumb.jpg?w=600&amp;q=80" />
            </head></html>
        """.trimIndent()
        assertEquals("https://cdn.example.com/thumb.jpg?w=600&q=80", extractor.extractOgImage(htmlWithOg))

        val htmlWithTwitterFallback = """
            <html><head>
              <meta property="og:image" content="https://doubleclick.net/pixel/1x1.png" />
              <meta content="https://media.example.com/hero.webp" name="twitter:image" />
            </head></html>
        """.trimIndent()
        assertEquals("https://media.example.com/hero.webp", extractor.extractOgImage(htmlWithTwitterFallback))
    }

    @Test
    fun articleUrlResolver_identifiesGoogleUtilityHostsAndParsesBatchResponse() {
        assertEquals("AU_yqLTestId123", ArticleUrlResolver.extractGoogleArticleId("https://news.google.com/read/AU_yqLTestId123?hl=ja"))
        assertEquals("CBMiTest456", ArticleUrlResolver.extractGoogleArticleId("https://news.google.com/rss/articles/CBMiTest456?oc=5"))

        org.junit.Assert.assertTrue(ArticleUrlResolver.isGoogleUtilityHost("https://www.google.com/intl/ja/about"))
        org.junit.Assert.assertTrue(ArticleUrlResolver.isGoogleUtilityHost("https://play.google.com/store/apps"))
        org.junit.Assert.assertFalse(ArticleUrlResolver.isGoogleUtilityHost("https://www.asahi.com/articles/ASD123.html"))

        val batchPayload = """
            )]}'
            120
            [["wrb.fr","Fbv4je","[\"garturlres\",\"https:\\/\\/www3.nhk.or.jp\\/news\\/html\\/20261218\\/k1001.html?utm_source\\u003dgn\",1]",null]]
        """.trimIndent()
        assertEquals(
            "https://www3.nhk.or.jp/news/html/20261218/k1001.html?utm_source=gn",
            ArticleUrlResolver.extractGartUrlFromBatchResponse(batchPayload),
        )
    }

    @Test
    fun articleExtractor_extractsNestedDivContainersAndJsonLdBody() {
        val extractor = com.example.data.ArticleExtractor(okhttp3.OkHttpClient())

        val nestedHtml = """
            <html><body>
              <div class="article-body">
                <div class="photo-box"><div class="caption">${"あ".repeat(160)}</div></div>
                <div class="main-text-wrap">
                  <p>政府は本日、新たな半導体支援策を閣議決定したと発表しました。</p>
                  <p>経済産業省によると、国内の研究開発拠点の整備に向けて複数年度での補助を実施する方針です。</p>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val (paragraphs, _) = extractor.extractParagraphsFromHtml(nestedHtml, "https://example.com/news/1")
        org.junit.Assert.assertTrue(paragraphs.any { it.contains("半導体支援策") })
        org.junit.Assert.assertTrue(paragraphs.any { it.contains("経済産業省") })

        val jsonLdHtml = """
            <html><head>
              <script type="application/ld+json">
                {
                  "@context": "https://schema.org",
                  "@type": "NewsArticle",
                  "articleBody": "第一の段落として、最新の技術動向や開発状況について詳細な報告が行われました。\n第二の段落として、来月からの全国的な実用化が予定されていることが明らかにされました。"
                }
              </script>
            </head><body><div id="app"></div></body></html>
        """.trimIndent()
        val (ldParagraphs, _) = extractor.extractParagraphsFromHtml(jsonLdHtml, "https://example.com/spa/2")
        assertEquals(2, ldParagraphs.size)
        org.junit.Assert.assertTrue(ldParagraphs[0].contains("最新の技術動向"))
    }
}
