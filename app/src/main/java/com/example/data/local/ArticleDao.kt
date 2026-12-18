package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ArticleDao {
    @Query("SELECT * FROM articles WHERE channelId = :channelId ORDER BY publishedAt DESC LIMIT 80")
    fun observeArticlesByChannel(channelId: String): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE isSaved = 1 ORDER BY fetchedAt DESC")
    fun observeSavedArticles(): Flow<List<ArticleEntity>>

    @Query(
        """
        SELECT * FROM articles
        WHERE title LIKE '%' || :query || '%'
           OR summary LIKE '%' || :query || '%'
           OR sourceName LIKE '%' || :query || '%'
        GROUP BY link
        ORDER BY publishedAt DESC
        LIMIT 60
        """,
    )
    fun searchArticles(query: String): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE id = :id LIMIT 1")
    suspend fun getArticleById(id: String): ArticleEntity?

    @Query("SELECT id, isSaved, isRead, cachedSmartViewText, cachedStrippedAdsCount, imageUrl FROM articles WHERE channelId = :channelId")
    suspend fun getPreservedFlagsForChannel(channelId: String): List<ArticleFlagsProjection>

    @Query("SELECT * FROM articles WHERE channelId = :channelId ORDER BY publishedAt DESC LIMIT :limit")
    suspend fun getTopArticlesForChannel(channelId: String, limit: Int): List<ArticleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(articles: List<ArticleEntity>)

    @Query("DELETE FROM articles WHERE channelId = :channelId AND isSaved = 0")
    suspend fun deleteUnsavedByChannel(channelId: String)

    @Transaction
    suspend fun upsertChannelArticles(channelId: String, freshArticles: List<ArticleEntity>) {
        val existingFlags = getPreservedFlagsForChannel(channelId).associateBy { it.id }
        deleteUnsavedByChannel(channelId)
        val merged = freshArticles.map { item ->
            val prev = existingFlags[item.id]
            if (prev != null) {
                item.copy(
                    imageUrl = item.imageUrl ?: prev.imageUrl,
                    isSaved = prev.isSaved,
                    isRead = prev.isRead,
                    cachedSmartViewText = prev.cachedSmartViewText ?: item.cachedSmartViewText,
                    cachedStrippedAdsCount = if (prev.cachedStrippedAdsCount > 0) prev.cachedStrippedAdsCount else item.cachedStrippedAdsCount,
                )
            } else {
                item
            }
        }
        insertAll(merged)
    }

    @Query("UPDATE articles SET isSaved = :saved WHERE id = :id")
    suspend fun setSaved(id: String, saved: Boolean)

    @Query("UPDATE articles SET isRead = 1 WHERE id = :id")
    suspend fun markAsRead(id: String)

    @Query("UPDATE articles SET imageUrl = :imageUrl WHERE id = :id")
    suspend fun updateImageUrl(id: String, imageUrl: String)

    @Query("UPDATE articles SET cachedSmartViewText = :bodyText, cachedStrippedAdsCount = :strippedCount, imageUrl = COALESCE(:heroImage, imageUrl) WHERE id = :id")
    suspend fun updateSmartViewCache(id: String, bodyText: String, strippedCount: Int, heroImage: String?)

    @Query("DELETE FROM articles WHERE isSaved = 0")
    suspend fun clearUnsavedCache()
}

data class ArticleFlagsProjection(
    val id: String,
    val isSaved: Boolean,
    val isRead: Boolean,
    val cachedSmartViewText: String?,
    val cachedStrippedAdsCount: Int,
    val imageUrl: String?,
)
