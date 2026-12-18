package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ReaderThemeMode
import com.example.ui.theme.NotoSerifJpFontFamily
import com.example.viewmodel.NewsViewModel
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: NewsViewModel,
    modifier: Modifier = Modifier,
) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            ) {
                Text(
                    text = "アプリ設定",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = NotoSerifJpFontFamily,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Text(
                    text = "記事の閲覧モード・広告除去・キャッシュを管理します",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "閲覧と広告ブロック",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    SettingToggleRow(
                        title = "AdGuard DNS (DoH) 保護",
                        subtitle = "アプリ内の全通信とWeb表示の広告・トラッカーを遮断",
                        checked = preferences.adguardEnabled,
                        onCheckedChange = { viewModel.setAdGuardEnabled(it) },
                        testTag = "setting_adguard_toggle",
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    SettingToggleRow(
                        title = "記事をデフォルトで SmartView で開く",
                        subtitle = "広告要素を取り除いた高速・クリーンな紙面表示",
                        checked = preferences.defaultSmartView,
                        onCheckedChange = { viewModel.setDefaultSmartView(it) },
                        testTag = "setting_smartview_toggle",
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    SettingToggleRow(
                        title = "PR・タイアップ記事を自動除外",
                        subtitle = "フィード内の [PR] / 広告記事見出しを表示しません",
                        checked = preferences.filterNativePr,
                        onCheckedChange = { viewModel.setFilterNativePr(it) },
                        testTag = "setting_pr_filter_toggle",
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "SmartView 表示スタイル",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "本文文字サイズ: ${preferences.readerFontSizeSp}sp",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = preferences.readerFontSizeSp.toFloat(),
                        onValueChange = { viewModel.setReaderFontSizeSp(it.roundToInt()) },
                        valueRange = 14f..24f,
                        steps = 9,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "リーダー背景テーマ",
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
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "キャッシュとデータ",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.clearArticleCache() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("clear_cache_button"),
                        ) {
                            Text("記事キャッシュを削除")
                        }
                        OutlinedButton(
                            onClick = { viewModel.clearDnsLogs() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("clear_logs_settings_button"),
                        ) {
                            Text("DNSログを削除")
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "PureNews は VPN 権限を使わず、アプリ内部の OkHttp DoH リゾルバおよび WebView リクエスト検査によって AdGuard DNS (dns.adguard-dns.com) で広告・トラッカーを遮断します。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}
