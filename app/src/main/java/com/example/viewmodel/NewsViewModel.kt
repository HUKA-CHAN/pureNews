package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.NewsChannel
import com.example.data.NewsRepository
import com.example.data.SmartViewArticleContent
import com.example.data.local.AppPreferences
import com.example.data.local.ArticleEntity
import com.example.data.local.DnsLogEntity
import com.example.data.local.ReaderThemeMode
import com.example.dns.AdGuardDnsProfile
import com.example.dns.DnsResolutionResult
import com.example.dns.DnsSessionStats
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SmartViewUiState {
    data object Idle : SmartViewUiState
    data object Loading : SmartViewUiState
    data class Ready(val content: SmartViewArticleContent) : SmartViewUiState
    data class Error(val message: String) : SmartViewUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class NewsViewModel(application: Application) : AndroidViewModel(application) {
    val repository = NewsRepository(application)

    val preferences: StateFlow<AppPreferences> = repository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppPreferences(),
        )

    val dnsSessionStats: StateFlow<DnsSessionStats> = repository.dnsSessionStats

    val savedArticles: StateFlow<List<ArticleEntity>> = repository.savedArticlesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val recentDnsLogs: StateFlow<List<DnsLogEntity>> = repository.recentDnsLogsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val totalDnsLogsCount: StateFlow<Int> = repository.totalDnsLogsCountFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0,
        )

    val blockedDnsLogsCount: StateFlow<Int> = repository.blockedDnsLogsCountFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0,
        )

    private val _selectedChannel = MutableStateFlow(NewsChannel.TOP)
    val selectedChannel: StateFlow<NewsChannel> = _selectedChannel.asStateFlow()

    private val _refreshingChannels = MutableStateFlow<Set<String>>(emptySet())
    val refreshingChannels: StateFlow<Set<String>> = _refreshingChannels.asStateFlow()

    private val _channelErrors = MutableStateFlow<Map<String, String?>>(emptyMap())
    val channelErrors: StateFlow<Map<String, String?>> = _channelErrors.asStateFlow()

    private val _filteredPrCount = MutableStateFlow(0)
    val filteredPrCount: StateFlow<Int> = _filteredPrCount.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val searchResults: StateFlow<List<ArticleEntity>> = _searchQuery
        .flatMapLatest { query ->
            if (query.isBlank()) flowOf(emptyList())
            else repository.searchArticles(query)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    // Active Article Reader State
    private val _activeArticle = MutableStateFlow<ArticleEntity?>(null)
    val activeArticle: StateFlow<ArticleEntity?> = _activeArticle.asStateFlow()

    private val _smartViewState = MutableStateFlow<SmartViewUiState>(SmartViewUiState.Idle)
    val smartViewState: StateFlow<SmartViewUiState> = _smartViewState.asStateFlow()

    private val _webViewBlockedCount = MutableStateFlow(0)
    val webViewBlockedCount: StateFlow<Int> = _webViewBlockedCount.asStateFlow()

    private val _webViewBlockedDomains = MutableStateFlow<List<String>>(emptyList())
    val webViewBlockedDomains: StateFlow<List<String>> = _webViewBlockedDomains.asStateFlow()

    // Live DNS Tester State
    private val _liveTestResult = MutableStateFlow<DnsResolutionResult?>(null)
    val liveTestResult: StateFlow<DnsResolutionResult?> = _liveTestResult.asStateFlow()

    private val _isTestingDomain = MutableStateFlow(false)
    val isTestingDomain: StateFlow<Boolean> = _isTestingDomain.asStateFlow()

    private val channelFlowCache = mutableMapOf<String, StateFlow<List<ArticleEntity>>>()
    private val loadedOnceChannels = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            preferences.collect { prefs ->
                repository.applyDnsConfig(prefs.adguardEnabled, prefs.dohProfile)
            }
        }
        refreshChannel(NewsChannel.TOP)
    }

    fun observeChannel(channel: NewsChannel): StateFlow<List<ArticleEntity>> {
        return channelFlowCache.getOrPut(channel.id) {
            repository.observeChannelArticles(channel)
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5000),
                    initialValue = emptyList(),
                )
        }
    }

    fun selectChannel(channel: NewsChannel) {
        _selectedChannel.value = channel
        if (channel.id !in loadedOnceChannels) {
            refreshChannel(channel)
        }
    }

    fun refreshChannel(channel: NewsChannel = _selectedChannel.value) {
        if (channel.id in _refreshingChannels.value) return
        viewModelScope.launch {
            _refreshingChannels.update { it + channel.id }
            _channelErrors.update { it - channel.id }
            val result = repository.refreshChannel(
                channel = channel,
                filterNativePr = preferences.value.filterNativePr,
            )
            loadedOnceChannels.add(channel.id)
            if (result.filteredPrCount > 0) {
                _filteredPrCount.update { it + result.filteredPrCount }
            }
            if (result.hadError) {
                _channelErrors.update {
                    it + (channel.id to "ニュースの取得に失敗しました。通信環境をご確認ください。")
                }
            }
            _refreshingChannels.update { it - channel.id }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun openArticle(article: ArticleEntity) {
        _activeArticle.value = article
        _webViewBlockedCount.value = 0
        _webViewBlockedDomains.value = emptyList()
        loadSmartViewForArticle(article)
    }

    fun openArticleById(articleId: String) {
        viewModelScope.launch {
            val found = repository.getArticleById(articleId)
            if (found != null) {
                openArticle(found)
            }
        }
    }

    private fun loadSmartViewForArticle(article: ArticleEntity) {
        viewModelScope.launch {
            _smartViewState.value = SmartViewUiState.Loading
            try {
                val content = repository.loadSmartView(article)
                _activeArticle.update { current ->
                    if (current?.id == article.id) current.copy(isRead = true) else current
                }
                _smartViewState.value = SmartViewUiState.Ready(content)
            } catch (_: Exception) {
                _smartViewState.value = SmartViewUiState.Error("スマートビューの解析に失敗しました。")
            }
        }
    }

    fun toggleSaved(article: ArticleEntity) {
        viewModelScope.launch {
            repository.toggleSaved(article)
            _activeArticle.update { current ->
                if (current?.id == article.id) current.copy(isSaved = !article.isSaved) else current
            }
        }
    }

    fun recordWebViewBlockedHost(host: String) {
        _webViewBlockedCount.update { it + 1 }
        _webViewBlockedDomains.update { existing ->
            if (host in existing) existing else (listOf(host) + existing).take(50)
        }
    }

    fun testDomainWithAdGuard(domain: String) {
        val cleaned = domain.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
        if (cleaned.isEmpty()) return

        viewModelScope.launch {
            _isTestingDomain.value = true
            val result = repository.inspectDomainLive(cleaned)
            _liveTestResult.value = result
            _isTestingDomain.value = false
        }
    }

    fun setAdGuardEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAdGuardEnabled(enabled) }
    }

    fun setDohProfile(profile: AdGuardDnsProfile) {
        viewModelScope.launch { repository.setDohProfile(profile) }
    }

    fun setDefaultSmartView(smartView: Boolean) {
        viewModelScope.launch { repository.setDefaultSmartView(smartView) }
    }

    fun setFilterNativePr(filter: Boolean) {
        viewModelScope.launch { repository.setFilterNativePr(filter) }
    }

    fun setReaderFontSizeSp(sizeSp: Int) {
        viewModelScope.launch { repository.setReaderFontSizeSp(sizeSp) }
    }

    fun setReaderTheme(theme: ReaderThemeMode) {
        viewModelScope.launch { repository.setReaderTheme(theme) }
    }

    fun clearArticleCache() {
        viewModelScope.launch {
            repository.clearArticleCache()
            loadedOnceChannels.clear()
            refreshChannel(_selectedChannel.value)
        }
    }

    fun clearDnsLogs() {
        viewModelScope.launch {
            repository.clearDnsLogs()
            _liveTestResult.value = null
        }
    }
}
