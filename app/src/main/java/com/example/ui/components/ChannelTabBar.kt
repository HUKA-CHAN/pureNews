package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.NewsChannel
import com.example.ui.theme.AdGuardEmerald
import com.example.ui.theme.NotoSerifJpFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

@Composable
fun PureNewsTopHeader(
    adguardEnabled: Boolean,
    blockedTotalCount: Int,
    onShieldClick: () -> Unit,
    onSearchClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "PureNews",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = NotoSerifJpFontFamily,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = onShieldClick,
                shape = RoundedCornerShape(24.dp),
                color = if (adguardEnabled) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("header_shield_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (adguardEnabled) Icons.Filled.Shield else Icons.Outlined.Shield,
                        contentDescription = if (adguardEnabled) "AdGuard DNS 有効" else "AdGuard DNS 無効",
                        tint = if (adguardEnabled) AdGuardEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (adguardEnabled) {
                            if (blockedTotalCount > 0) "遮断 $blockedTotalCount" else "AdGuard"
                        } else {
                            "DNS OFF"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (adguardEnabled) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            IconButton(
                onClick = onSearchClick,
                modifier = Modifier.testTag("search_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "ニュースを検索",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

/**
 * SmartNews-inspired colored channel tab strip with top color bar accent on the active channel.
 */
@Composable
fun SmartChannelTabBar(
    channels: List<NewsChannel>,
    selectedIndex: Int,
    onChannelSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()

    LaunchedEffect(selectedIndex) {
        val approxTabWidthPx = 210
        val targetScroll = (selectedIndex * approxTabWidthPx - approxTabWidthPx).coerceAtLeast(0)
        scrollState.animateScrollTo(targetScroll)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            channels.forEachIndexed { index, channel ->
                val isSelected = index == selectedIndex
                val containerColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        channel.accentColor.copy(alpha = 0.14f)
                    } else {
                        Color.Transparent
                    },
                    label = "tab_bg",
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        channel.accentColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "tab_text",
                )

                Column(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .background(containerColor)
                        .clickable { onChannelSelected(index) }
                        .testTag("channel_tab_${channel.id}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Signature SmartNews top color bar
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(if (isSelected) 4.dp else 2.dp)
                            .clip(RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp))
                            .background(if (isSelected) channel.accentColor else Color.Transparent),
                    )
                    Text(
                        text = channel.label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = textColor,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
        val activeColor = channels.getOrNull(selectedIndex)?.accentColor ?: MaterialTheme.colorScheme.primary
        HorizontalDivider(
            thickness = 2.dp,
            color = activeColor,
        )
    }
}
