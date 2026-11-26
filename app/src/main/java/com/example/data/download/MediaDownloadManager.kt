package com.example.data.download

import android.content.Context
import com.example.data.local.DownloadDao
import com.example.data.local.DownloadTaskEntity
import com.example.data.remote.DynamicMediaClient
import com.example.model.DownloadStatus
import com.example.model.MediaPlatform
import com.example.model.MediaResult
import com.example.model.MediaType
import com.example.model.QualityOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class MediaDownloadManager(
    context: Context,
    private val dao: DownloadDao,
    private val okHttpClient: OkHttpClient,
    private val dynamicClient: DynamicMediaClient,
    private val mediaStoreSaver: MediaStoreSaver
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tempDir = File(context.cacheDir, "streampulse_parts").apply { mkdirs() }
    private val activeJobs = ConcurrentHashMap<String, Job>()

    // taskId -> bytes per second
    private val _liveSpeeds = MutableStateFlow<Map<String, Long>>(emptyMap())
    val liveSpeeds: StateFlow<Map<String, Long>> = _liveSpeeds.asStateFlow()

    fun enqueueDownload(
        media: MediaResult,
        quality: QualityOption,
        customBackendUrl: String
    ): String {
        val taskId = "${media.id}_${quality.id}_${UUID.randomUUID().toString().take(6)}"
        val partFile = File(tempDir, "$taskId.part")

        val entity = DownloadTaskEntity(
            id = taskId,
            mediaId = media.id,
            platformId = media.platform.id,
            platformMediaId = media.platformMediaId,
            title = media.title,
            creator = media.creator,
            thumbnailUrl = media.thumbnailUrl,
            qualityId = quality.id,
            qualityLabel = quality.label,
            format = quality.format,
            mimeType = quality.mimeType,
            mediaType = quality.mediaType.name,
            streamUrl = quality.streamUrl,
            sourceWebUrl = media.sourceWebUrl,
            tempFilePath = partFile.absolutePath,
            downloadedBytes = 0L,
            totalBytes = quality.fileSizeBytes,
            status = DownloadStatus.QUEUED.name
        )

        scope.launch {
            dao.upsertTask(entity)
            startWorker(taskId, customBackendUrl)
        }
        return taskId
    }

    fun pauseDownload(taskId: String) {
        activeJobs.remove(taskId)?.cancel()
        clearSpeed(taskId)
        scope.launch {
            val task = dao.getTaskById(taskId) ?: return@launch
            if (task.status == DownloadStatus.DOWNLOADING.name ||
                task.status == DownloadStatus.QUEUED.name ||
                task.status == DownloadStatus.RESOLVING.name
            ) {
                val existingBytes = File(task.tempFilePath).takeIf { it.exists() }?.length() ?: task.downloadedBytes
                dao.updateProgress(
                    id = taskId,
                    downloaded = existingBytes,
                    total = task.totalBytes,
                    status = DownloadStatus.PAUSED.name
                )
            }
        }
    }

    fun resumeDownload(taskId: String, customBackendUrl: String) {
        if (activeJobs[taskId]?.isActive == true) return
        startWorker(taskId, customBackendUrl)
    }

    fun retryDownload(taskId: String, customBackendUrl: String) {
        activeJobs.remove(taskId)?.cancel()
        clearSpeed(taskId)
        startWorker(taskId, customBackendUrl)
    }

    fun cancelOrDelete(taskId: String, deleteMediaStoreFile: Boolean = false) {
        activeJobs.remove(taskId)?.cancel()
        clearSpeed(taskId)
        scope.launch {
            val task = dao.getTaskById(taskId)
            if (task != null) {
                runCatching { File(task.tempFilePath).delete() }
                if (deleteMediaStoreFile) {
                    mediaStoreSaver.deleteMediaStoreEntry(task.mediaStoreUri)
                }
            }
            dao.deleteTaskById(taskId)
        }
    }

    private fun startWorker(taskId: String, customBackendUrl: String) {
        val job = scope.launch {
            try {
                var task = dao.getTaskById(taskId) ?: return@launch
                var streamUrl = task.streamUrl
                var resolvedMime = task.mimeType
                var resolvedFormat = task.format

                if (streamUrl.isNullOrBlank()) {
                    dao.updateStatus(taskId, DownloadStatus.RESOLVING.name, null)
                    val resolved = resolveDynamicStream(task, customBackendUrl)
                    if (resolved == null) {
                        val hint = if (customBackendUrl.isBlank()) {
                            "Direct stream protected by ${MediaPlatform.fromId(task.platformId).displayName}. Connect your yt-dlp FastAPI server in Settings or open source."
                        } else {
                            "Could not extract stream from configured backend or public mirror."
                        }
                        dao.updateStatus(taskId, DownloadStatus.FAILED.name, hint)
                        return@launch
                    }
                    streamUrl = resolved.url
                    resolvedMime = resolved.mimeType
                    resolvedFormat = resolved.format
                    dao.updateStreamUrl(taskId, streamUrl)
                    if (resolved.fileSizeBytes > 0L) {
                        task = task.copy(totalBytes = resolved.fileSizeBytes)
                    }
                }

                val partFile = File(task.tempFilePath)
                partFile.parentFile?.mkdirs()
                var existingBytes = if (partFile.exists()) partFile.length() else 0L

                val requestBuilder = Request.Builder()
                    .url(streamUrl)
                    .header("User-Agent", "StreamPulse-Android/1.0")
                if (existingBytes > 0L) {
                    requestBuilder.header("Range", "bytes=$existingBytes-")
                }

                dao.updateProgress(taskId, existingBytes, task.totalBytes, DownloadStatus.DOWNLOADING.name)

                okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        dao.updateStatus(
                            taskId,
                            DownloadStatus.FAILED.name,
                            "Stream returned HTTP ${response.code}"
                        )
                        return@launch
                    }

                    val body = response.body ?: run {
                        dao.updateStatus(taskId, DownloadStatus.FAILED.name, "Empty media stream")
                        return@launch
                    }

                    val isPartialResume = response.code == 206 && existingBytes > 0L
                    if (!isPartialResume && existingBytes > 0L) {
                        // Server ignored Range header; restart cleanly from 0
                        existingBytes = 0L
                    }

                    val contentLength = body.contentLength()
                    val totalBytes = when {
                        contentLength > 0L && isPartialResume -> existingBytes + contentLength
                        contentLength > 0L -> contentLength
                        task.totalBytes > 0L -> task.totalBytes
                        else -> 0L
                    }

                    var downloaded = existingBytes
                    var windowBytes = 0L
                    var lastReportTime = System.currentTimeMillis()
                    val buffer = ByteArray(16 * 1024)

                    FileOutputStream(partFile, isPartialResume).use { output ->
                        body.byteStream().use { input ->
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                windowBytes += read

                                val now = System.currentTimeMillis()
                                val elapsed = now - lastReportTime
                                if (elapsed >= 350L) {
                                    val speedBps = (windowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                    updateSpeed(taskId, speedBps)
                                    dao.updateProgress(
                                        id = taskId,
                                        downloaded = downloaded,
                                        total = maxOf(totalBytes, downloaded),
                                        status = DownloadStatus.DOWNLOADING.name
                                    )
                                    windowBytes = 0L
                                    lastReportTime = now
                                }
                            }
                        }
                    }

                    if (!isActive) return@launch

                    clearSpeed(taskId)
                    val finalBytes = partFile.length()
                    dao.updateProgress(taskId, finalBytes, finalBytes, DownloadStatus.SAVING.name)

                    val mediaType = if (task.mediaType == MediaType.AUDIO.name) {
                        MediaType.AUDIO
                    } else {
                        MediaType.VIDEO
                    }

                    val saved = mediaStoreSaver.saveToScopedStorage(
                        sourceFile = partFile,
                        title = task.title,
                        artist = task.creator,
                        extension = resolvedFormat,
                        mimeType = resolvedMime,
                        mediaType = mediaType
                    )

                    runCatching { partFile.delete() }

                    dao.markCompleted(
                        id = taskId,
                        totalBytes = finalBytes,
                        uri = saved.uriString,
                        displayPath = saved.displayPath,
                        completedAt = System.currentTimeMillis()
                    )
                }
            } catch (ce: CancellationException) {
                clearSpeed(taskId)
                throw ce
            } catch (e: Exception) {
                clearSpeed(taskId)
                dao.updateStatus(
                    taskId,
                    DownloadStatus.FAILED.name,
                    e.localizedMessage ?: "Network interruption during download"
                )
            } finally {
                activeJobs.remove(taskId)
                clearSpeed(taskId)
            }
        }
        activeJobs[taskId] = job
    }

    private fun resolveDynamicStream(
        task: DownloadTaskEntity,
        customBackendUrl: String
    ): com.example.data.remote.ResolvedStreamInfo? {
        val preferAudio = task.mediaType == MediaType.AUDIO.name
        val targetHeight = when {
            task.qualityId.contains("2160") -> 2160
            task.qualityId.contains("1080") -> 1080
            task.qualityId.contains("720") -> 720
            task.qualityId.contains("480") -> 480
            task.qualityId.contains("360") -> 360
            task.qualityId.contains("144") -> 144
            else -> 720
        }

        // 1. User's custom yt-dlp FastAPI backend takes priority if configured
        if (customBackendUrl.isNotBlank()) {
            val fromCustom = dynamicClient.resolveCustomBackendStream(
                backendBaseUrl = customBackendUrl,
                sourceWebUrl = task.sourceWebUrl,
                qualityLabel = task.qualityLabel,
                preferAudio = preferAudio
            )
            if (fromCustom != null) return fromCustom
        }

        // 2. Built-in open resolvers
        return when (MediaPlatform.fromId(task.platformId)) {
            MediaPlatform.ARCHIVE -> dynamicClient.resolveArchiveStream(task.platformMediaId, preferAudio)
            MediaPlatform.YOUTUBE -> dynamicClient.resolveYouTubeStream(task.platformMediaId, preferAudio, targetHeight)
            else -> null
        }
    }

    private fun updateSpeed(taskId: String, bytesPerSec: Long) {
        _liveSpeeds.update { current -> current + (taskId to bytesPerSec) }
    }

    private fun clearSpeed(taskId: String) {
        _liveSpeeds.update { current -> current - taskId }
    }
}
