package com.example.data.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.model.MediaType
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class SavedMediaResult(
    val uriString: String,
    val displayPath: String
)

class MediaStoreSaver(private val context: Context) {

    fun saveToScopedStorage(
        sourceFile: File,
        title: String,
        artist: String,
        extension: String,
        mimeType: String,
        mediaType: MediaType
    ): SavedMediaResult {
        val safeBase = sanitizeFilename(title).take(60).ifBlank { "StreamPulse_Media" }
        val ext = extension.lowercase().trimStart('.')
        val fileName = "${safeBase}_${System.currentTimeMillis() % 10000}.$ext"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStoreApi29Plus(sourceFile, fileName, title, artist, mimeType, mediaType)
        } else {
            saveToAppExternalLegacy(sourceFile, fileName, mediaType)
        }
    }

    private fun saveViaMediaStoreApi29Plus(
        sourceFile: File,
        fileName: String,
        title: String,
        artist: String,
        mimeType: String,
        mediaType: MediaType
    ): SavedMediaResult {
        val resolver = context.contentResolver
        val isVideo = mediaType == MediaType.VIDEO

        val collection: Uri = if (isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }

        val relativeFolder = if (isVideo) {
            "${Environment.DIRECTORY_MOVIES}/StreamPulse"
        } else {
            "${Environment.DIRECTORY_MUSIC}/StreamPulse"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (isVideo) {
                put(MediaStore.Video.Media.TITLE, title)
                put(MediaStore.Video.Media.ARTIST, artist)
            } else {
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
        }

        val itemUri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Could not create MediaStore entry in $relativeFolder")

        try {
            resolver.openOutputStream(itemUri)?.use { outStream ->
                FileInputStream(sourceFile).use { inStream ->
                    inStream.copyTo(outStream, bufferSize = 16 * 1024)
                }
            } ?: throw IllegalStateException("Failed to open MediaStore output stream")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)

            val friendly = if (isVideo) {
                "Gallery • $relativeFolder"
            } else {
                "Music Player • $relativeFolder"
            }
            return SavedMediaResult(uriString = itemUri.toString(), displayPath = friendly)
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw e
        }
    }

    private fun saveToAppExternalLegacy(
        sourceFile: File,
        fileName: String,
        mediaType: MediaType
    ): SavedMediaResult {
        val dirType = if (mediaType == MediaType.VIDEO) {
            Environment.DIRECTORY_MOVIES
        } else {
            Environment.DIRECTORY_MUSIC
        }
        val targetDir = File(context.getExternalFilesDir(dirType), "StreamPulse").apply { mkdirs() }
        val destFile = File(targetDir, fileName)
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output, bufferSize = 16 * 1024)
            }
        }
        val label = if (mediaType == MediaType.VIDEO) "Movies/StreamPulse" else "Music/StreamPulse"
        return SavedMediaResult(uriString = Uri.fromFile(destFile).toString(), displayPath = label)
    }

    fun deleteMediaStoreEntry(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null)
            } else if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            }
        }
    }

    private fun sanitizeFilename(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_')
    }
}
