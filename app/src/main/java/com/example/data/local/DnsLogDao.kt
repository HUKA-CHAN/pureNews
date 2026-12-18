package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DnsLogDao {
    @Query("SELECT * FROM dns_logs ORDER BY timestamp DESC LIMIT 100")
    fun observeRecentLogs(): Flow<List<DnsLogEntity>>

    @Query("SELECT COUNT(*) FROM dns_logs")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM dns_logs WHERE blocked = 1")
    fun observeBlockedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: DnsLogEntity)

    @Query("DELETE FROM dns_logs WHERE id NOT IN (SELECT id FROM dns_logs ORDER BY timestamp DESC LIMIT 300)")
    suspend fun trimOldLogs()

    @Query("DELETE FROM dns_logs")
    suspend fun clearAll()
}
