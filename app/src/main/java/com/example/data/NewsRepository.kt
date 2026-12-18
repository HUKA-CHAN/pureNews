package com.example.data

import android.content.Context
import coil.Coil
import coil.request.ImageRequest
import com.example.data.local.AppPreferences
import com.example.data.local.ArticleEntity
import com.example.data.local.DnsLogEntity
import com.example.data.local.PureNewsDatabase
import com.example.data.local.ReaderThemeMode
import com.example.data.local.SettingsDataStore
import com.example.dns.AdGuardDnsProfile
import com.example.dns.AdGuardDnsResolver
import com.example.dns.DnsResolutionResult
import com.example.dns.DnsSessionStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ChannelRefreshResult(
    val fetchedCount: Int,
    val filteredPrCount: Int,
    val hadError: Boolean,
)

class NewsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = PureNewsDatabase.getInstance(appContext)
    private val articleDao = db.articleDao()
    private val dnsLogDao = db.dnsLogDao()
    private val settingsStore = SettingsDataStore(appContext)
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val dnsResolver: AdGuardDnsResolver = AdGuardDnsResolver { event ->
        repoScope.launch {
            dnsLogDao.insertLog(
                DnsLogEntity(
                    host = event.host,
                    blocked = event.blocked,
                    reason = event.reason,
                    latencyMs = event.latencyMs,
                    profileId = event.profile.id,
                    timestamp = event.timestamp,
                ),
            )
            if (event.timestamp % 25L == 0L) {
                dnsLogDao.trimOldLogs()
            }
        }
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(dnsResolver)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val headlessWebExtractor = HeadlessWebExtractor(appContext, dnsResolver)
    private val articleExtractor = ArticleExtractor(okHttpClient, headlessWebExtractor)
    private val prefetchJobs = ConcurrentHashMap<String, Job>()
    private val thumbnailHttpSemaphore = Semaphore(4)

    val preferencesFlow: Flow<AppPreferences> = settingsStore.preferencesFlow
    val dnsSessionStats: StateFlow<DnsSessionStats> = dnsResolver.stats
    val savedArticlesFlow: Flow<List<ArticleEntity>> = articleDao.observeSavedArticles()
    val recentDnsLogsFlow: Flow<List<DnsLogEntity>> = dnsLogDao.observeRecentLogs()
    val totalDnsLogsCountFlow: Flow<Int> = dnsLogDao.observeTotalCount()
    val blockedDnsLogsCountFlow: Flow<Int> = dnsLogDao.observeBlockedCount()

    fun observeChannelArticles(channel: NewsChannel): Flow<List<ArticleEntity>> =
        articleDao.observeArticlesByChannel(channel.id)

    fun searchArticles(query: String): Flow<List<ArticleEntity>> =
        articleDao.searchArticles(query.trim())

    suspend fun getArticleById(id: String): ArticleEntity? = articleDao.getArticleById(id)

    suspend fun refreshChannel(
        channel: NewsChannel,
        filterNativePr: Boolean,
    ): ChannelRefreshResult = withContext(Dispatchers.IO) {
        var totalFiltered = 0
        var allSuccess = false

        val fetchedLists = coroutineScope {
            channel.sources.map { source ->
                async {
                    try {
                        val request = Request.Builder()
                            .url(source.url)
                            .header("User-Agent", "PureNews/1.0 (Android; AdGuard-DoH)")
                            .build()
                        okHttpClient.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) return@async null
                            val bytes = response.body?.bytes() ?: return@async null
                            val headerCharset = response.body?.contentType()?.charset()
                            val probe = String(bytes.copyOf(bytes.size.coerceAtMost(512)), Charsets.ISO_8859_1)
                            val xmlEncoding = Regex("""encoding=["']([A-Za-z0-9_\-]+)["']""", RegexOption.IGNORE_CASE)
                                .find(probe)?.groupValues?.getOrNull(1)
                                ?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() }
                            val xml = String(bytes, headerCharset ?: xmlEncoding ?: Charsets.UTF_8)
                            if (xml.isBlank()) return@async null
                            allSuccess = true
                            RssFeedParser.parse(
                                xmlContent = xml,
                                channelId = channel.id,
                                sourceName = source.name,
                                filterNativePr = filterNativePr,
                            )
                        }
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll()
        }

        val entities = mutableListOf<ArticleEntity>()
        val seenLinks = HashSet<String>()
        for (output in fetchedLists.filterNotNull()) {
            totalFiltered += output.filteredAdItemsCount
            for (item in output.articles) {
                if (seenLinks.add(item.link)) {
                    entities.add(
                        ArticleEntity(
                            id = item.id,
                            channelId = item.channelId,
                            title = item.title,
                            summary = item.summary,
                            link = item.link,
                            imageUrl = item.imageUrl,
                            sourceName = item.sourceName,
                            publishedAt = item.publishedAt,
                        ),
                    )
                }
            }
        }

        if (entities.isNotEmpty()) {
            articleDao.upsertChannelArticles(channel.id, entities.sortedByDescending { it.publishedAt })
        }

        launchChannelThumbnailPrefetch(channel.id)

        ChannelRefreshResult(
            fetchedCount = entities.size,
            filteredPrCount = totalFiltered,
            hadError = !allSuccess && entities.isEmpty(),
        )
    }

    private fun launchChannelThumbnailPrefetch(channelId: String) {
        prefetchJobs[channelId]?.cancel()
        val job = repoScope.launch {
            val topArticles = articleDao.getTopArticlesForChannel(channelId, 24)
            if (topArticles.isEmpty()) return@launch

            // Warm Coil memory + disk cache immediately for all feed thumbnails already present
            for (article in topArticles) {
                enqueueCoilPrefetch(article.imageUrl)
            }

            // Enrich top articles that lack an RSS thumbnail via pure HTTP (no background WebView)
            val missing = topArticles.filter { it.imageUrl.isNullOrBlank() }.take(18)
            if (missing.isEmpty()) return@launch

            coroutineScope {
                missing.map { article ->
                    async {
                        val foundUrl = thumbnailHttpSemaphore.withPermit {
                            articleExtractor.fetchPreviewImageUrl(
                                url = article.link,
                                allowWebRedirect = false,
                            )
                        }
                        if (!foundUrl.isNullOrBlank()) {
                            articleDao.updateImageUrl(article.id, foundUrl)
                            enqueueCoilPrefetch(foundUrl)
                        }
                    }
                }.awaitAll()
            }
        }
        prefetchJobs[channelId] = job
    }

    private fun enqueueCoilPrefetch(imageUrl: String?) {
        if (imageUrl.isNullOrBlank()) return
        runCatching {
            val request = ImageRequest.Builder(appContext)
                .data(imageUrl)
                .build()
            Coil.imageLoader(appContext).enqueue(request)
        }
    }

    suspend fun loadSmartView(article: ArticleEntity): SmartViewArticleContent {
        articleDao.markAsRead(article.id)
        if (!article.cachedSmartViewText.isNullOrBlank()) {
            val rawCached = article.cachedSmartViewText.split("\n\n").filter { it.isNotBlank() }
            val cachedParagraphs = JapaneseParagraphFormatter.format(rawCached)
            if (cachedParagraphs.size >= 2) {
                val chars = cachedParagraphs.sumOf { it.length }
                return SmartViewArticleContent(
                    title = article.title,
                    heroImageUrl = article.imageUrl,
                    paragraphs = cachedParagraphs,
                    strippedAdElementsCount = article.cachedStrippedAdsCount,
                    readTimeMinutes = (chars / 450).coerceIn(1, 20),
                    resolvedUrl = article.link,
                    extractedFullBody = true,
                )
            }
        }

        val extracted = articleExtractor.extract(
            url = article.link,
            fallbackTitle = article.title,
            fallbackSummary = article.summary,
            fallbackImageUrl = article.imageUrl,
        )

        if (extracted.extractedFullBody && extracted.paragraphs.isNotEmpty()) {
            articleDao.updateSmartViewCache(
                id = article.id,
                bodyText = extracted.paragraphs.joinToString("\n\n"),
                strippedCount = extracted.strippedAdElementsCount,
                heroImage = extracted.heroImageUrl,
            )
        }
        return extracted
    }

    suspend fun toggleSaved(article: ArticleEntity) {
        articleDao.setSaved(article.id, !article.isSaved)
    }

    suspend fun markAsRead(articleId: String) {
        articleDao.markAsRead(articleId)
    }

    suspend fun inspectDomainLive(domain: String): DnsResolutionResult = withContext(Dispatchers.IO) {
        dnsResolver.inspectDomain(domain, forceRefresh = true)
    }

    fun applyDnsConfig(enabled: Boolean, profile: AdGuardDnsProfile) {
        dnsResolver.updateConfig(enabled, profile)
    }

    suspend fun setAdGuardEnabled(enabled: Boolean) = settingsStore.setAdGuardEnabled(enabled)
    suspend fun setDohProfile(profile: AdGuardDnsProfile) = settingsStore.setDohProfile(profile)
    suspend fun setDefaultSmartView(smartView: Boolean) = settingsStore.setDefaultSmartView(smartView)
    suspend fun setFilterNativePr(filter: Boolean) = settingsStore.setFilterNativePr(filter)
    suspend fun setReaderFontSizeSp(sizeSp: Int) = settingsStore.setReaderFontSizeSp(sizeSp)
    suspend fun setReaderTheme(theme: ReaderThemeMode) = settingsStore.setReaderTheme(theme)

    suspend fun clearArticleCache() = articleDao.clearUnsavedCache()
    suspend fun clearDnsLogs() {
        dnsLogDao.clearAll()
        dnsResolver.clearSessionStats()
    }
}
