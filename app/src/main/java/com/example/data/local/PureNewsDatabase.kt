package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ArticleEntity::class, DnsLogEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PureNewsDatabase : RoomDatabase() {
    abstract fun articleDao(): ArticleDao
    abstract fun dnsLogDao(): DnsLogDao

    companion object {
        @Volatile
        private var instance: PureNewsDatabase? = null

        fun getInstance(context: Context): PureNewsDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PureNewsDatabase::class.java,
                    "pure_news_cache.db",
                ).build().also { instance = it }
            }
        }
    }
}
