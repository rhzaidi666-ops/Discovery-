package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val mediaId: String,
    val platformId: String,
    val platformMediaId: String,
    val title: String,
    val creator: String,
    val thumbnailUrl: String?,
    val qualityId: String,
    val qualityLabel: String,
    val format: String,
    val mimeType: String,
    val mediaType: String, // "VIDEO" or "AUDIO"
    val streamUrl: String?,
    val sourceWebUrl: String,
    val tempFilePath: String,
    val mediaStoreUri: String? = null,
    val savedDisplayPath: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val status: String, // DownloadStatus.name
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long = System.currentTimeMillis()
)
