package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "articles")
data class ArticleEntity(
    @PrimaryKey val id: String,
    val channelId: String,
    val title: String,
    val summary: String,
    val link: String,
    val imageUrl: String?,
    val sourceName: String,
    val publishedAt: Long,
    val isSaved: Boolean = false,
    val isRead: Boolean = false,
    val cachedSmartViewText: String? = null,
    val cachedStrippedAdsCount: Int = 0,
    val fetchedAt: Long = System.currentTimeMillis(),
)
