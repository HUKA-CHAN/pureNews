package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.NewsChannel
import com.example.data.local.ArticleEntity
import com.example.data.local.ReaderThemeMode
import com.example.dns.AdDomainFilter
import com.example.ui.components.ArticleThumbnail
import com.example.ui.components.formatRelativeJapaneseTime
import com.example.ui.theme.AdGuardEmerald
import com.example.ui.theme.NotoSerifJpFontFamily
import com.example.ui.theme.PaperBackground
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.SepiaBackground
import com.example.ui.theme.SepiaInkPrimary
import com.example.ui.theme.SepiaInkSecondary
import com.example.ui.theme.SlateBackground
import com.example.ui.theme.SlateInkPrimary
import com.example.ui.theme.SlateInkSecondary
import com.example.viewmodel.NewsViewModel
import com.example.viewmodel.SmartViewUiState
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleReaderScreen(
    viewModel: NewsViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val article by viewModel.activeArticle.collectAsStateWithLifecycle()
    val smartViewState by viewModel.smartViewState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val webBlockedCount by viewModel.webViewBlockedCount.collectAsStateWithLifecycle()
    val webBlockedDomains by viewModel.webViewBlockedDomains.collectAsStateWithLifecycle()

    var useSmartView by rememberSaveable(article?.id) { mutableStateOf(preferences.defaultSmartView) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var showBlockedDomainsSheet by remember { mutableStateOf(false) }

    val currentArticle = article
    if (currentArticle == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val channel = NewsChannel.fromId(currentArticle.channelId)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("reader_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                title = {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.testTag("reader_mode_toggle"),
                    ) {
                        SegmentedButton(
                            selected = useSmartView,
                            onClick = { useSmartView = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) {
                            Text("SmartView", style = MaterialTheme.typography.labelMedium)
                        }
                        SegmentedButton(
                            selected = !useSmartView,
                            onClick = { useSmartView = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) {
                            Text("Web(遮断)", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                actions = {
                    if (useSmartView) {
                        IconButton(
                            onClick = { showReaderSettings = true },
                            modifier = Modifier.testTag("reader_typography_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.TextFields,
                                contentDescription = "文字サイズ・テーマ設定",
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.toggleSaved(currentArticle) },
                        modifier = Modifier.testTag("reader_bookmark_button"),
                    ) {
                        Icon(
                            imageVector = if (currentArticle.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (currentArticle.isSaved) "保存解除" else "記事を保存",
                            tint = if (currentArticle.isSaved) channel.accentColor else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                putExtra(Intent.EXTRA_TEXT, "${currentArticle.title}\n${currentArticle.link}")
                                type = "text/plain"
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "記事を共有"))
                        },
                        modifier = Modifier.testTag("reader_share_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = stringResource(R.string.share_article),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val resolvedArticleUrl = (smartViewState as? SmartViewUiState.Ready)?.content?.resolvedUrl
                ?.takeIf { it.startsWith("http") }
                ?: currentArticle.link

            if (useSmartView) {
                SmartViewReaderContent(
                    article = currentArticle,
                    channel = channel,
                    smartViewState = smartViewState,
                    fontSizeSp = preferences.readerFontSizeSp,
                    readerTheme = preferences.readerTheme,
                    adguardEnabled = preferences.adguardEnabled,
                    onSwitchToWebView = { useSmartView = false },
                )
            } else {
                AdGuardWebViewContent(
                    url = resolvedArticleUrl,
                    viewModel = viewModel,
                    blockedCount = webBlockedCount,
                    adguardEnabled = preferences.adguardEnabled,
                    onShowBlockedList = { showBlockedDomainsSheet = true },
                    onOpenExternalBrowser = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(resolvedArticleUrl)))
                        }
                    },
                )
            }
        }
    }

    if (showReaderSettings) {
        ModalBottomSheet(onDismissRequest = { showReaderSettings = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "SmartView 表示設定",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "文字サイズ: ${preferences.readerFontSizeSp}sp",
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(
                    value = preferences.readerFontSizeSp.toFloat(),
                    onValueChange = { viewModel.setReaderFontSizeSp(it.roundToInt()) },
                    valueRange = 14f..24f,
                    steps = 9,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "背景テーマ",
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ReaderThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.readerTheme == mode,
                            onClick = { viewModel.setReaderTheme(mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showBlockedDomainsSheet) {
        ModalBottomSheet(onDismissRequest = { showBlockedDomainsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "AdGuard DNS で遮断したドメイン (${webBlockedCount}件)",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (webBlockedDomains.isEmpty()) {
                    Text(
                        text = "このページで広告・トラッカードメインは検出されませんでした。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.height(260.dp),
                    ) {
                        items(webBlockedDomains) { host ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = host,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = "0.0.0.0",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AdGuardEmerald,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SmartViewReaderContent(
    article: ArticleEntity,
    channel: NewsChannel,
    smartViewState: SmartViewUiState,
    fontSizeSp: Int,
    readerTheme: ReaderThemeMode,
    adguardEnabled: Boolean,
    onSwitchToWebView: () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val (bgColor, textColor, mutedColor) = when (readerTheme) {
        ReaderThemeMode.AUTO -> if (systemDark) {
            Triple(SlateBackground, SlateInkPrimary, SlateInkSecondary)
        } else {
            Triple(PaperBackground, InkPrimary, InkSecondary)
        }
        ReaderThemeMode.PAPER -> Triple(PaperBackground, InkPrimary, InkSecondary)
        ReaderThemeMode.SEPIA -> Triple(SepiaBackground, SepiaInkPrimary, SepiaInkSecondary)
        ReaderThemeMode.DARK -> Triple(SlateBackground, SlateInkPrimary, SlateInkSecondary)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = channel.accentColor,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = channel.label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Text(
                    text = "${article.sourceName} • ${formatRelativeJapaneseTime(article.publishedAt)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = mutedColor,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = article.title,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = NotoSerifJpFontFamily,
                    fontSize = (fontSizeSp + 7).sp,
                    lineHeight = (fontSizeSp + 15).sp,
                ),
                color = textColor,
            )

            Spacer(modifier = Modifier.height(16.dp))

            val heroUrl = (smartViewState as? SmartViewUiState.Ready)?.content?.heroImageUrl ?: article.imageUrl
            if (!heroUrl.isNullOrBlank()) {
                ArticleThumbnail(
                    imageUrl = heroUrl,
                    contentDescription = article.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp)),
                )
                Spacer(modifier = Modifier.height(18.dp))
            }

            when (smartViewState) {
                SmartViewUiState.Idle,
                SmartViewUiState.Loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = channel.accentColor)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "広告要素を除去してSmartViewを構築中…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = mutedColor,
                        )
                    }
                }

                is SmartViewUiState.Error -> {
                    Text(
                        text = smartViewState.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = onSwitchToWebView) {
                        Text("AdGuard Web表示モードで開く")
                    }
                }

                is SmartViewUiState.Ready -> {
                    val content = smartViewState.content
                    Surface(
                        color = AdGuardEmerald.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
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
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (adguardEnabled) {
                                        "AdGuard DoH + 広告タグ ${content.strippedAdElementsCount}件 除去済み"
                                    } else {
                                        "SmartView 広告タグ ${content.strippedAdElementsCount}件 除去済み"
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = AdGuardEmerald,
                                )
                            }
                            Text(
                                text = "約${content.readTimeMinutes}分",
                                style = MaterialTheme.typography.labelMedium,
                                color = mutedColor,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    content.paragraphs.forEach { paragraph ->
                        val isHeading = paragraph.startsWith("■ ")
                        if (isHeading) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(bottom = 10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(channel.accentColor),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = paragraph.removePrefix("■ ").trim(),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = (fontSizeSp + 2).sp,
                                        lineHeight = (fontSizeSp * 1.55f + 4).sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = textColor,
                                )
                            }
                        } else {
                            Text(
                                text = paragraph,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = (fontSizeSp * 1.75f).sp,
                                    letterSpacing = 0.3.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                color = textColor,
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                        }
                    }

                    if (!content.extractedFullBody) {
                        androidx.compose.material3.Button(
                            onClick = onSwitchToWebView,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp),
                        ) {
                            Text("広告ブロックWeb表示で記事全文を読む")
                        }
                    }

                    HorizontalDivider(color = mutedColor.copy(alpha = 0.25f))
                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = mutedColor.copy(alpha = 0.08f),
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "元記事ページを確認しますか？",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = textColor,
                                )
                                Text(
                                    text = "WebモードでもAdGuard DNSが広告を遮断します",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = mutedColor,
                                )
                            }
                            TextButton(onClick = onSwitchToWebView) {
                                Text("Web表示へ")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(28.dp))
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AdGuardWebViewContent(
    url: String,
    viewModel: NewsViewModel,
    blockedCount: Int,
    adguardEnabled: Boolean,
    onShowBlockedList: () -> Unit,
    onOpenExternalBrowser: () -> Unit,
) {
    var loadProgress by remember { mutableIntStateOf(0) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            val target = webViewRef
            webViewRef = null
            if (target != null) {
                mainHandler.post {
                    runCatching {
                        target.stopLoading()
                        target.onPause()
                        target.loadUrl("about:blank")
                        target.removeAllViews()
                    }
                    mainHandler.postDelayed({ runCatching { target.destroy() } }, 80L)
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onShowBlockedList)
                .testTag("webview_adguard_strip"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = AdGuardEmerald,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (adguardEnabled) {
                            "AdGuard DNS 遮断: ${blockedCount}件 (タップで詳細)"
                        } else {
                            "DNSフィルター停止中"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                IconButton(
                    onClick = onOpenExternalBrowser,
                    modifier = Modifier.testTag("open_external_browser"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.OpenInBrowser,
                        contentDescription = stringResource(R.string.open_in_browser),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        if (loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = AdGuardEmerald,
            )
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef = this
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? {
                            if (!adguardEnabled || request == null) {
                                return super.shouldInterceptRequest(view, request)
                            }
                            val reqUrl = request.url.toString()
                            val host = request.url.host.orEmpty()
                            if (host.isNotEmpty() && !request.isForMainFrame) {
                                val isAdUrl = AdDomainFilter.isAdRequestUrl(reqUrl)
                                val dnsResult = if (isAdUrl) null else viewModel.repository.dnsResolver.inspectDomain(host)
                                if (isAdUrl || (dnsResult != null && dnsResult.blocked)) {
                                    mainHandler.post {
                                        viewModel.recordWebViewBlockedHost(host)
                                    }
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0)),
                                    )
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (adguardEnabled) {
                                view?.evaluateJavascript(
                                    """
                                    (function() {
                                      var style = document.createElement('style');
                                      style.innerHTML = 'ins.adsbygoogle, [id^="google_ads"], [class*="ad-banner"], [class*="ad_banner"], [class*="adsbox"], .popin_recommend, .outbrain-widget, .taboola-widget, [data-ad-slot] { display: none !important; height: 0 !important; visibility: hidden !important; }';
                                      document.head.appendChild(style);
                                    })();
                                    """.trimIndent(),
                                    null,
                                )
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?,
                        ): Boolean {
                            val target = webViewRef
                            webViewRef = null
                            if (target != null) {
                                mainHandler.post {
                                    runCatching {
                                        target.removeAllViews()
                                        target.destroy()
                                    }
                                }
                            }
                            return true
                        }
                    }
                    loadUrl(url)
                }
            },
        )
    }
}
