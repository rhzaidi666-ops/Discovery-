package com.example.model

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.BadgeArchive
import com.example.ui.theme.BadgeAudius
import com.example.ui.theme.BadgeDailymotion
import com.example.ui.theme.BadgeItunes
import com.example.ui.theme.BadgeSoundCloud
import com.example.ui.theme.BadgeVimeo
import com.example.ui.theme.BadgeYouTube

enum class MediaPlatform(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val brandColor: Color
) {
    YOUTUBE("youtube", "YouTube", "YT", BadgeYouTube),
    DAILYMOTION("dailymotion", "Dailymotion", "DM", BadgeDailymotion),
    SOUNDCLOUD("soundcloud", "SoundCloud", "SC", BadgeSoundCloud),
    VIMEO("vimeo", "Vimeo", "VM", BadgeVimeo),
    AUDIUS("audius", "Audius", "AU", BadgeAudius),
    ITUNES("itunes", "iTunes", "iT", BadgeItunes),
    ARCHIVE("archive", "Archive", "IA", BadgeArchive);

    companion object {
        fun fromId(id: String): MediaPlatform =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ARCHIVE
    }
}

enum class PlatformFilterTab(val label: String) {
    ALL("All Sources"),
    YOUTUBE("YouTube"),
    DAILYMOTION("Dailymotion"),
    SOUNDCLOUD("SoundCloud"),
    VIMEO("Vimeo"),
    OPEN_MEDIA("Open Media");

    fun matches(platform: MediaPlatform): Boolean = when (this) {
        ALL -> true
        YOUTUBE -> platform == MediaPlatform.YOUTUBE
        DAILYMOTION -> platform == MediaPlatform.DAILYMOTION
        SOUNDCLOUD -> platform == MediaPlatform.SOUNDCLOUD || platform == MediaPlatform.AUDIUS
        VIMEO -> platform == MediaPlatform.VIMEO
        OPEN_MEDIA -> platform == MediaPlatform.ITUNES || platform == MediaPlatform.ARCHIVE || platform == MediaPlatform.AUDIUS
    }
}

enum class ReleaseYearFilter(
    val label: String,
    val minYear: Int?,
    val maxYear: Int?
) {
    ALL("All Years", null, null),
    Y2026("2026", 2026, 2026),
    Y2025("2025", 2025, 2025),
    Y2024("2024", 2024, 2024),
    D2020S("2020s", 2020, 2029),
    D2010S("2010s", 2010, 2019),
    D2000S("2000s", 2000, 2009),
    D90S("90s", 1990, 1999);

    fun matches(year: Int?): Boolean {
        if (this == ALL) return true
        val y = year ?: return false
        val afterMin = minYear == null || y >= minYear
        val beforeMax = maxYear == null || y <= maxYear
        return afterMin && beforeMax
    }
}

enum class CountryFilter(
    val label: String,
    val isoCode: String?,
    val shortCode: String
) {
    GLOBAL("Global", null, "GL"),
    PAKISTAN("Pakistan", "PK", "PK"),
    INDIA("India", "IN", "IN"),
    USA("USA", "US", "US"),
    UK("UK", "GB", "UK"),
    UAE("UAE", "AE", "AE")
}

enum class MediaType(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio")
}

enum class DownloadStatus {
    QUEUED,
    RESOLVING,
    DOWNLOADING,
    PAUSED,
    SAVING,
    COMPLETED,
    FAILED
}

data class QualityOption(
    val id: String,
    val label: String,
    val format: String,
    val mimeType: String,
    val mediaType: MediaType,
    val resolutionOrBitrate: String,
    val fileSizeBytes: Long,
    val streamUrl: String?,
    val isDirectReady: Boolean,
    val badge: String? = null
)

data class MediaResult(
    val id: String,
    val title: String,
    val creator: String,
    val platform: MediaPlatform,
    val thumbnailUrl: String?,
    val durationSeconds: Long,
    val releaseYear: Int?,
    val countryCode: String,
    val viewCount: Long?,
    val sourceWebUrl: String,
    val qualities: List<QualityOption>,
    val defaultQualityId: String,
    val platformMediaId: String,
    val directDownloadReady: Boolean
) {
    val defaultQuality: QualityOption
        get() = qualities.firstOrNull { it.id == defaultQualityId } ?: qualities.first()
}

object MediaFormatters {
    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "Size N/A"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format("%.2f GB", bytes / gb)
            bytes >= mb -> String.format("%.1f MB", bytes / mb)
            bytes >= kb -> String.format("%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytesPerSec >= mb -> String.format("%.2f MB/s", bytesPerSec / mb)
            bytesPerSec >= kb -> String.format("%.0f KB/s", bytesPerSec / kb)
            else -> "$bytesPerSec B/s"
        }
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "LIVE"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format("%d:%02d:%02d", h, m, s)
        } else {
            String.format("%02d:%02d", m, s)
        }
    }

    fun formatViews(views: Long?): String? {
        if (views == null || views <= 0L) return null
        return when {
            views >= 1_000_000_000L -> String.format("%.1fB views", views / 1_000_000_000.0)
            views >= 1_000_000L -> String.format("%.1fM views", views / 1_000_000.0)
            views >= 1_000L -> String.format("%.1fK views", views / 1_000.0)
            else -> "$views views"
        }
    }

    fun estimateSizeBytes(durationSec: Long, kbps: Int): Long {
        val effectiveDuration = if (durationSec > 0L) durationSec else 180L
        return (effectiveDuration * kbps * 1000L) / 8L
    }
}
