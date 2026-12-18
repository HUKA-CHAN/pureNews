package com.example.data

import androidx.compose.ui.graphics.Color

data class RssSource(
    val name: String,
    val url: String,
)

enum class NewsChannel(
    val id: String,
    val label: String,
    val accentColor: Color,
    val sources: List<RssSource>,
) {
    TOP(
        id = "top",
        label = "トップ",
        accentColor = Color(0xFFD92B2B),
        sources = listOf(
            RssSource("Yahoo!ニュース", "https://news.yahoo.co.jp/rss/topics/top-picks.xml"),
            RssSource("Google ニュース", "https://news.google.com/rss?hl=ja&gl=JP&ceid=JP:ja"),
            RssSource("ライブドアニュース", "https://news.livedoor.com/topics/rss/top.xml"),
        ),
    ),
    DOMESTIC(
        id = "domestic",
        label = "国内",
        accentColor = Color(0xFFE65100),
        sources = listOf(
            RssSource("Yahoo! 国内", "https://news.yahoo.co.jp/rss/topics/domestic.xml"),
            RssSource("Google 国内", "https://news.google.com/rss/headlines/section/topic/NATION?hl=ja&gl=JP&ceid=JP:ja"),
            RssSource("ライブドア 国内", "https://news.livedoor.com/topics/rss/dom.xml"),
        ),
    ),
    TECH(
        id = "tech",
        label = "テクノロジー",
        accentColor = Color(0xFF0066FF),
        sources = listOf(
            RssSource("Yahoo! IT", "https://news.yahoo.co.jp/rss/topics/it.xml"),
            RssSource("Google テクノロジー", "https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=ja&gl=JP&ceid=JP:ja"),
            RssSource("GIGAZINE", "https://gigazine.net/news/rss_2.0/"),
        ),
    ),
    ECONOMY(
        id = "economy",
        label = "経済",
        accentColor = Color(0xFF0A8754),
        sources = listOf(
            RssSource("Yahoo! 経済", "https://news.yahoo.co.jp/rss/topics/business.xml"),
            RssSource("Google ビジネス", "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=ja&gl=JP&ceid=JP:ja"),
            RssSource("ライブドア 経済", "https://news.livedoor.com/topics/rss/eco.xml"),
        ),
    ),
    WORLD(
        id = "world",
        label = "国際",
        accentColor = Color(0xFF00897B),
        sources = listOf(
            RssSource("Yahoo! 国際", "https://news.yahoo.co.jp/rss/topics/world.xml"),
            RssSource("Google 国際", "https://news.google.com/rss/headlines/section/topic/WORLD?hl=ja&gl=JP&ceid=JP:ja"),
            RssSource("ライブドア 海外", "https://news.livedoor.com/topics/rss/int.xml"),
        ),
    ),
    SCIENCE(
        id = "science",
        label = "科学",
        accentColor = Color(0xFF5E35B1),
        sources = listOf(
            RssSource("Yahoo! 科学", "https://news.yahoo.co.jp/rss/topics/science.xml"),
            RssSource("Google 科学", "https://news.google.com/rss/headlines/section/topic/SCIENCE?hl=ja&gl=JP&ceid=JP:ja"),
        ),
    ),
    SPORTS(
        id = "sports",
        label = "スポーツ",
        accentColor = Color(0xFFD97706),
        sources = listOf(
            RssSource("Yahoo! スポーツ", "https://news.yahoo.co.jp/rss/topics/sports.xml"),
            RssSource("Google スポーツ", "https://news.google.com/rss/headlines/section/topic/SPORTS?hl=ja&gl=JP&ceid=JP:ja"),
            RssSource("ライブドア スポーツ", "https://news.livedoor.com/topics/rss/spo.xml"),
        ),
    ),
    ENTERTAINMENT(
        id = "entertainment",
        label = "エンタメ",
        accentColor = Color(0xFFC2185B),
        sources = listOf(
            RssSource("Yahoo! エンタメ", "https://news.yahoo.co.jp/rss/topics/entertainment.xml"),
            RssSource("Google エンタメ", "https://news.google.com/rss/headlines/section/topic/ENTERTAINMENT?hl=ja&gl=JP&ceid=JP:ja"),
            RssSource("ライブドア エンタメ", "https://news.livedoor.com/topics/rss/ent.xml"),
        ),
    ),
    ;

    companion object {
        fun fromId(id: String): NewsChannel =
            entries.firstOrNull { it.id == id } ?: TOP
    }
}
