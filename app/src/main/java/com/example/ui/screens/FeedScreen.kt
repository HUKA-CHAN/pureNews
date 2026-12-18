package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.NewsChannel
import com.example.data.local.ArticleEntity
import com.example.ui.components.CompactNewsCard
import com.example.ui.components.HeroNewsCard
import com.example.ui.components.PureNewsTopHeader
import com.example.ui.components.SmartChannelTabBar
import com.example.ui.theme.AdGuardEmerald
import com.example.viewmodel.NewsViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: NewsViewModel,
    onArticleClick: (ArticleEntity) -> Unit,
    onShieldClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val channels = NewsChannel.entries
    val selectedChannel by viewModel.selectedChannel.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val refreshingChannels by viewModel.refreshingChannels.collectAsStateWithLifecycle()
    val channelErrors by viewModel.channelErrors.collectAsStateWithLifecycle()
    val blockedCount by viewModel.blockedDnsLogsCount.collectAsStateWithLifecycle()
    val filteredPrCount by viewModel.filteredPrCount.collectAsStateWithLifecycle()

    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()

    if (isSearchActive) {
        BackHandler {
            isSearchActive = false
            viewModel.setSearchQuery("")
        }
    }

    val pagerState = rememberPagerState(
        initialPage = channels.indexOf(selectedChannel).coerceAtLeast(0),
        pageCount = { channels.size },
    )
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(pagerState.currentPage) {
        viewModel.selectChannel(channels[pagerState.currentPage])
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (isSearchActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        isSearchActive = false
                        viewModel.setSearchQuery("")
                    },
                    modifier = Modifier.testTag("search_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "検索語をクリア",
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .testTag("search_input"),
                )
            }

            if (searchQuery.isBlank()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "キャッシュされた記事からキーワードで高速検索します",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (searchResults.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "「$searchQuery」に一致する記事はありません",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    items(searchResults, key = { it.id }) { article ->
                        val accent = NewsChannel.fromId(article.channelId).accentColor
                        CompactNewsCard(
                            article = article,
                            channelAccent = accent,
                            onClick = { onArticleClick(article) },
                            onToggleSave = { viewModel.toggleSaved(article) },
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                }
            }
        } else {
            PureNewsTopHeader(
                adguardEnabled = preferences.adguardEnabled,
                blockedTotalCount = blockedCount + filteredPrCount,
                onShieldClick = onShieldClick,
                onSearchClick = { isSearchActive = true },
            )

            SmartChannelTabBar(
                channels = channels,
                selectedIndex = pagerState.currentPage,
                onChannelSelected = { index ->
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(index)
                    }
                },
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val channel = channels[page]
                val articlesFlow = remember(channel.id) { viewModel.observeChannel(channel) }
                val articles by articlesFlow.collectAsStateWithLifecycle()
                val isRefreshing = channel.id in refreshingChannels
                val errorMessage = channelErrors[channel.id]

                PullToRefreshBox(
                    isRefreshing = isRefreshing && articles.isNotEmpty(),
                    onRefresh = { viewModel.refreshChannel(channel) },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        articles.isEmpty() && isRefreshing -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = channel.accentColor)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "AdGuard DNS 経由で${channel.label}を取得中…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        articles.isEmpty() && errorMessage != null -> {
                            EmptyOrErrorState(
                                title = stringResource(R.string.empty_feed_title),
                                subtitle = errorMessage,
                                onRetry = { viewModel.refreshChannel(channel) },
                            )
                        }

                        articles.isEmpty() -> {
                            EmptyOrErrorState(
                                title = "記事がありません",
                                subtitle = "引っ張って更新するか、再読み込みをお試しください。",
                                onRetry = { viewModel.refreshChannel(channel) },
                            )
                        }

                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                item(key = "shield_banner_${channel.id}") {
                                    androidx.compose.animation.AnimatedVisibility(visible = preferences.adguardEnabled) {
                                        Surface(
                                            onClick = onShieldClick,
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                            modifier = Modifier
                                                .widthIn(max = 720.dp)
                                                .fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Shield,
                                                        contentDescription = null,
                                                        tint = AdGuardEmerald,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = "AdGuard DoH 有効 • 広告・PR記事ゼロ表示",
                                                        style = MaterialTheme.typography.labelMedium.copy(
                                                            fontWeight = FontWeight.Bold,
                                                        ),
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    )
                                                }
                                                Text(
                                                    text = "詳細 ›",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = AdGuardEmerald,
                                                )
                                            }
                                        }
                                    }
                                }

                                val hero = articles.first()
                                item(key = "hero_${hero.id}") {
                                    HeroNewsCard(
                                        article = hero,
                                        channelAccent = channel.accentColor,
                                        onClick = { onArticleClick(hero) },
                                        onToggleSave = { viewModel.toggleSaved(hero) },
                                        modifier = Modifier.widthIn(max = 720.dp),
                                    )
                                }

                                items(
                                    items = articles.drop(1),
                                    key = { it.id },
                                ) { article ->
                                    CompactNewsCard(
                                        article = article,
                                        channelAccent = channel.accentColor,
                                        onClick = { onArticleClick(article) },
                                        onToggleSave = { viewModel.toggleSaved(article) },
                                        modifier = Modifier.widthIn(max = 720.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyOrErrorState(
    title: String,
    subtitle: String,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Outlined.Article,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(56.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier.testTag("retry_feed_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.retry))
            }
        }
    }
}
