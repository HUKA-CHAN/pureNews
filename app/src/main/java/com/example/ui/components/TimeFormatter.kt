package com.example.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatRelativeJapaneseTime(timestampMs: Long): String {
    val now = System.currentTimeMillis()
    val diffMs = (now - timestampMs).coerceAtLeast(0L)
    val minutes = diffMs / 60_000L
    val hours = diffMs / 3_600_000L
    val days = diffMs / 86_400_000L

    return when {
        minutes < 1 -> "たった今"
        minutes < 60 -> "${minutes}分前"
        hours < 24 -> "${hours}時間前"
        days == 1L -> "昨日"
        days < 7 -> "${days}日前"
        else -> SimpleDateFormat("M月d日", Locale.JAPAN).format(Date(timestampMs))
    }
}

fun formatLogTime(timestampMs: Long): String {
    return SimpleDateFormat("HH:mm:ss", Locale.JAPAN).format(Date(timestampMs))
}
