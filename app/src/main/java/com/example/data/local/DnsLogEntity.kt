package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "dns_logs")
data class DnsLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val host: String,
    val blocked: Boolean,
    val reason: String,
    val latencyMs: Long,
    val profileId: String,
    val timestamp: Long = System.currentTimeMillis(),
)
