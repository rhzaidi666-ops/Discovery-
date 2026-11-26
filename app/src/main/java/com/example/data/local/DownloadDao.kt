package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM download_tasks WHERE status != 'COMPLETED' ORDER BY createdAt DESC")
    fun observeActiveTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE status = 'COMPLETED' AND mediaType = 'VIDEO' ORDER BY completedAt DESC")
    fun observeCompletedVideos(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE status = 'COMPLETED' AND mediaType = 'AUDIO' ORDER BY completedAt DESC")
    fun observeCompletedAudio(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: DownloadTaskEntity)

    @Query("UPDATE download_tasks SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, errorMessage: String? = null)

    @Query("UPDATE download_tasks SET downloadedBytes = :downloaded, totalBytes = :total, status = :status WHERE id = :id")
    suspend fun updateProgress(id: String, downloaded: Long, total: Long, status: String)

    @Query("UPDATE download_tasks SET streamUrl = :streamUrl WHERE id = :id")
    suspend fun updateStreamUrl(id: String, streamUrl: String)

    @Query(
        "UPDATE download_tasks SET status = 'COMPLETED', downloadedBytes = :totalBytes, " +
            "totalBytes = :totalBytes, mediaStoreUri = :uri, savedDisplayPath = :displayPath, " +
            "completedAt = :completedAt, errorMessage = NULL WHERE id = :id"
    )
    suspend fun markCompleted(
        id: String,
        totalBytes: Long,
        uri: String,
        displayPath: String,
        completedAt: Long
    )

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteTaskById(id: String)

    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 8")
    fun observeRecentSearches(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearch(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearch(query: String)
}
