package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// --- Dailymotion Public API ---
@JsonClass(generateAdapter = true)
data class DailymotionResponse(
    val list: List<DailymotionVideoDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class DailymotionVideoDto(
    val id: String = "",
    val title: String = "",
    @Json(name = "thumbnail_480_url") val thumbnailUrl: String? = null,
    val duration: Long = 0L,
    @Json(name = "views_total") val viewsTotal: Long? = null,
    @Json(name = "created_time") val createdTime: Long? = null,
    val country: String? = null,
    @Json(name = "owner.screenname") val ownerName: String? = null,
    val url: String? = null
)

interface DailymotionApi {
    @GET("videos")
    suspend fun searchVideos(
        @Query("search") search: String,
        @Query("fields") fields: String = "id,title,thumbnail_480_url,duration,views_total,created_time,country,owner.screenname,url",
        @Query("limit") limit: Int = 12,
        @Query("country") country: String? = null,
        @Query("created_after") createdAfter: Long? = null,
        @Query("created_before") createdBefore: Long? = null,
        @Query("sort") sort: String = "relevance"
    ): DailymotionResponse
}

// --- iTunes Search API (Direct Downloadable Music Videos & Songs) ---
@JsonClass(generateAdapter = true)
data class ItunesSearchResponse(
    val resultCount: Int = 0,
    val results: List<ItunesItemDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ItunesItemDto(
    val trackId: Long? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val artworkUrl100: String? = null,
    val previewUrl: String? = null,
    val trackViewUrl: String? = null,
    val trackTimeMillis: Long? = null,
    val releaseDate: String? = null,
    val country: String? = null,
    val kind: String? = null
)

interface ItunesApi {
    @GET("search")
    suspend fun searchMedia(
        @Query("term") term: String,
        @Query("country") country: String = "US",
        @Query("media") media: String = "musicVideo",
        @Query("limit") limit: Int = 10
    ): ItunesSearchResponse
}

// --- Internet Archive API (Full-Length Direct MP4 & MP3 Streams) ---
@JsonClass(generateAdapter = true)
data class ArchiveSearchResponse(
    val response: ArchiveDocsWrapper? = null
)

@JsonClass(generateAdapter = true)
data class ArchiveDocsWrapper(
    val docs: List<ArchiveDocDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ArchiveDocDto(
    val identifier: String = "",
    val title: String? = null,
    val creator: Any? = null,
    val year: Any? = null,
    val mediatype: String? = null,
    val downloads: Long? = null
)

interface ArchiveApi {
    @GET("advancedsearch.php")
    suspend fun searchArchive(
        @Query("q") query: String,
        @Query("fl[]") fields: List<String> = listOf("identifier", "title", "creator", "year", "mediatype", "downloads"),
        @Query("rows") rows: Int = 10,
        @Query("output") output: String = "json",
        @Query("sort[]") sort: String = "downloads desc"
    ): ArchiveSearchResponse
}

// --- Vimeo Public Channels API ---
@JsonClass(generateAdapter = true)
data class VimeoVideoDto(
    val id: Long = 0L,
    val title: String = "",
    @Json(name = "user_name") val userName: String? = null,
    @Json(name = "thumbnail_large") val thumbnailLarge: String? = null,
    val duration: Long = 0L,
    @Json(name = "upload_date") val uploadDate: String? = null,
    @Json(name = "stats_number_of_plays") val plays: Long? = null,
    val url: String? = null,
    val tags: String? = null,
    val description: String? = null
)

interface VimeoPublicApi {
    @GET("channel/{channel}/videos.json")
    suspend fun getChannelVideos(@Path("channel") channel: String): List<VimeoVideoDto>
}

// --- Lightweight OkHttp Clients for Dynamic Discovery / Failover APIs ---
data class AudiusTrackRaw(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationSec: Long,
    val playCount: Long?,
    val releaseYear: Int?,
    val permalink: String,
    val streamUrl: String
)

data class YouTubeItemRaw(
    val videoId: String,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val views: Long?,
    val releaseYear: Int?,
    val watchUrl: String
)

data class ResolvedStreamInfo(
    val url: String,
    val mimeType: String,
    val format: String,
    val fileSizeBytes: Long
)

class DynamicMediaClient(private val baseClient: OkHttpClient) {

    private val fastClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedAudiusHost: String? = null

    private val pipedInstances = listOf(
        "https://api.piped.private.coffee",
        "https://pipedapi.kavin.rocks"
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://yewtu.be"
    )

    private fun resolveAudiusHost(): String? {
        cachedAudiusHost?.let { return it }
        return runCatching {
            val req = Request.Builder()
                .url("https://api.audius.co")
                .header("Accept", "application/json")
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                val arr = JSONObject(body).optJSONArray("data")
                val host = if (arr != null && arr.length() > 0) arr.optString(0) else null
                if (!host.isNullOrBlank()) {
                    cachedAudiusHost = host.trimEnd('/')
                }
                cachedAudiusHost
            }
        }.getOrNull()
    }

    fun searchAudiusTracks(query: String, limit: Int = 10): List<AudiusTrackRaw> {
        val host = resolveAudiusHost() ?: return emptyList()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$host/v1/tracks/search?query=$encoded&app_name=StreamPulse&limit=$limit"
        return runCatching {
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val data = root.optJSONArray("data") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until data.length()) {
                        val item = data.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val title = item.optString("title")
                        if (id.isBlank() || title.isBlank()) continue
                        val user = item.optJSONObject("user")
                        val artist = user?.optString("name")?.takeIf { it.isNotBlank() } ?: "Audius Artist"
                        val artwork = item.optJSONObject("artwork")
                        val thumb = artwork?.optString("480x480")?.takeIf { it.isNotBlank() }
                            ?: artwork?.optString("150x150")?.takeIf { it.isNotBlank() }
                        val duration = item.optLong("duration", 0L)
                        val plays = item.optLong("play_count", 0L).takeIf { it > 0L }
                        val releaseDate = item.optString("release_date")
                        val year = extractYear(releaseDate)
                        val permalink = item.optString("permalink").let {
                            if (it.startsWith("http")) it else "https://audius.co$it"
                        }
                        add(
                            AudiusTrackRaw(
                                id = id,
                                title = title,
                                artist = artist,
                                artworkUrl = thumb,
                                durationSec = duration,
                                playCount = plays,
                                releaseYear = year,
                                permalink = permalink,
                                streamUrl = "$host/v1/tracks/$id/stream?app_name=StreamPulse"
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun searchYouTube(query: String, limit: Int = 10): List<YouTubeItemRaw> {
        val encoded = URLEncoder.encode(query, "UTF-8")

        // Try Piped API instances first
        for (instance in pipedInstances) {
            val pipedResults = runCatching {
                val req = Request.Builder()
                    .url("$instance/search?q=$encoded&filter=videos")
                    .header("User-Agent", "StreamPulse-Android/1.0")
                    .build()
                fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val items = root.optJSONArray("items") ?: return@runCatching emptyList()
                    buildList {
                        for (i in 0 until minOf(items.length(), limit)) {
                            val obj = items.optJSONObject(i) ?: continue
                            val urlPath = obj.optString("url")
                            val videoId = urlPath.substringAfter("v=", "").substringBefore("&")
                            val title = obj.optString("title")
                            if (videoId.isBlank() || title.isBlank()) continue
                            val uploaded = obj.optLong("uploaded", 0L)
                            val year = if (uploaded > 0L) {
                                java.util.Calendar.getInstance().apply {
                                    timeInMillis = uploaded
                                }.get(java.util.Calendar.YEAR)
                            } else {
                                inferYearFromRelative(obj.optString("uploadedDate"))
                            }
                            add(
                                YouTubeItemRaw(
                                    videoId = videoId,
                                    title = title,
                                    uploader = obj.optString("uploaderName").ifBlank { "YouTube" },
                                    thumbnailUrl = obj.optString("thumbnail").takeIf { it.isNotBlank() }
                                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                    durationSec = obj.optLong("duration", 0L),
                                    views = obj.optLong("views", 0L).takeIf { it > 0L },
                                    releaseYear = year,
                                    watchUrl = "https://www.youtube.com/watch?v=$videoId"
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
            if (pipedResults.isNotEmpty()) return pipedResults
        }

        // Failover to Invidious API instances
        for (instance in invidiousInstances) {
            val invResults = runCatching {
                val req = Request.Builder()
                    .url("$instance/api/v1/search?q=$encoded&type=video")
                    .header("User-Agent", "StreamPulse-Android/1.0")
                    .build()
                fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    buildList {
                        for (i in 0 until minOf(arr.length(), limit)) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val videoId = obj.optString("videoId")
                            val title = obj.optString("title")
                            if (videoId.isBlank() || title.isBlank()) continue
                            val published = obj.optLong("published", 0L)
                            val year = if (published > 0L) {
                                java.util.Calendar.getInstance().apply {
                                    timeInMillis = published * 1000L
                                }.get(java.util.Calendar.YEAR)
                            } else null
                            add(
                                YouTubeItemRaw(
                                    videoId = videoId,
                                    title = title,
                                    uploader = obj.optString("author").ifBlank { "YouTube" },
                                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                    durationSec = obj.optLong("lengthSeconds", 0L),
                                    views = obj.optLong("viewCount", 0L).takeIf { it > 0L },
                                    releaseYear = year,
                                    watchUrl = "https://www.youtube.com/watch?v=$videoId"
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
            if (invResults.isNotEmpty()) return invResults
        }

        return emptyList()
    }

    fun resolveYouTubeStream(videoId: String, preferAudio: Boolean, targetHeight: Int): ResolvedStreamInfo? {
        for (instance in pipedInstances) {
            val resolved = runCatching {
                val req = Request.Builder()
                    .url("$instance/streams/$videoId")
                    .header("User-Agent", "StreamPulse-Android/1.0")
                    .build()
                fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val root = JSONObject(resp.body?.string().orEmpty())
                    if (preferAudio) {
                        val audioArr = root.optJSONArray("audioStreams") ?: return@runCatching null
                        var bestUrl: String? = null
                        var bestBitrate = -1
                        var bestMime = "audio/mp4"
                        var bestSize = 0L
                        for (i in 0 until audioArr.length()) {
                            val s = audioArr.optJSONObject(i) ?: continue
                            val url = s.optString("url")
                            val bitrate = s.optInt("bitrate", 0)
                            val mime = s.optString("mimeType", "audio/mp4")
                            if (url.isNotBlank() && bitrate > bestBitrate) {
                                bestUrl = url
                                bestBitrate = bitrate
                                bestMime = mime.substringBefore(";")
                                bestSize = s.optLong("contentLength", 0L)
                            }
                        }
                        bestUrl?.let {
                            ResolvedStreamInfo(
                                url = it,
                                mimeType = bestMime,
                                format = if (bestMime.contains("mpeg")) "MP3" else "M4A",
                                fileSizeBytes = bestSize
                            )
                        }
                    } else {
                        val videoArr = root.optJSONArray("videoStreams") ?: return@runCatching null
                        var bestUrl: String? = null
                        var bestDiff = Int.MAX_VALUE
                        var bestSize = 0L
                        for (i in 0 until videoArr.length()) {
                            val s = videoArr.optJSONObject(i) ?: continue
                            val url = s.optString("url")
                            val videoOnly = s.optBoolean("videoOnly", true)
                            val height = s.optInt("height", 360)
                            val mime = s.optString("mimeType", "video/mp4")
                            if (url.isNotBlank() && !videoOnly && mime.contains("mp4", ignoreCase = true)) {
                                val diff = kotlin.math.abs(height - targetHeight)
                                if (diff < bestDiff) {
                                    bestDiff = diff
                                    bestUrl = url
                                    bestSize = s.optLong("contentLength", 0L)
                                }
                            }
                        }
                        bestUrl?.let {
                            ResolvedStreamInfo(
                                url = it,
                                mimeType = "video/mp4",
                                format = "MP4",
                                fileSizeBytes = bestSize
                            )
                        }
                    }
                }
            }.getOrNull()
            if (resolved != null) return resolved
        }
        return null
    }

    fun resolveArchiveStream(identifier: String, preferAudio: Boolean): ResolvedStreamInfo? {
        return runCatching {
            val req = Request.Builder()
                .url("https://archive.org/metadata/$identifier")
                .header("Accept", "application/json")
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val root = JSONObject(resp.body?.string().orEmpty())
                val files = root.optJSONArray("files") ?: return@runCatching null
                var mp4Candidate: Triple<String, Long, String>? = null
                var mp3Candidate: Triple<String, Long, String>? = null

                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    val name = f.optString("name")
                    val size = f.optString("size").toLongOrNull() ?: 0L
                    if (name.endsWith(".mp4", ignoreCase = true) && mp4Candidate == null) {
                        mp4Candidate = Triple(name, size, "video/mp4")
                    } else if (
                        (name.endsWith(".mp3", ignoreCase = true) || name.endsWith(".m4a", ignoreCase = true)) &&
                        mp3Candidate == null
                    ) {
                        val mime = if (name.endsWith(".mp3", true)) "audio/mpeg" else "audio/mp4"
                        mp3Candidate = Triple(name, size, mime)
                    }
                }

                val chosen = if (preferAudio) (mp3Candidate ?: mp4Candidate) else (mp4Candidate ?: mp3Candidate)
                chosen?.let { (fileName, size, mime) ->
                    val encodedName = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
                    val ext = fileName.substringAfterLast('.', "mp4").uppercase()
                    ResolvedStreamInfo(
                        url = "https://archive.org/download/$identifier/$encodedName",
                        mimeType = mime,
                        format = ext,
                        fileSizeBytes = size
                    )
                }
            }
        }.getOrNull()
    }

    fun resolveCustomBackendStream(
        backendBaseUrl: String,
        sourceWebUrl: String,
        qualityLabel: String,
        preferAudio: Boolean
    ): ResolvedStreamInfo? {
        if (backendBaseUrl.isBlank()) return null
        val encodedUrl = URLEncoder.encode(sourceWebUrl, "UTF-8")
        val encodedQuality = URLEncoder.encode(qualityLabel, "UTF-8")
        val type = if (preferAudio) "audio" else "video"
        val endpoint = "${backendBaseUrl.trimEnd('/')}/api/streams?url=$encodedUrl&quality=$encodedQuality&type=$type"
        return runCatching {
            val req = Request.Builder().url(endpoint).build()
            baseClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val root = JSONObject(resp.body?.string().orEmpty())
                val streamUrl = root.optString("stream_url").ifBlank { root.optString("url") }
                if (streamUrl.isBlank()) return@runCatching null
                ResolvedStreamInfo(
                    url = streamUrl,
                    mimeType = root.optString("mime_type").ifBlank {
                        if (preferAudio) "audio/mpeg" else "video/mp4"
                    },
                    format = root.optString("format").ifBlank { if (preferAudio) "MP3" else "MP4" },
                    fileSizeBytes = root.optLong("filesize", 0L)
                )
            }
        }.getOrNull()
    }

    fun testCustomBackendHealth(backendBaseUrl: String): Result<String> {
        val clean = backendBaseUrl.trim().trimEnd('/')
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("URL must start with http:// or https://"))
        }
        return runCatching {
            val req = Request.Builder().url("$clean/health").build()
            fastClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    "Connected to aggregator engine (HTTP ${resp.code})"
                } else {
                    error("Server responded with HTTP ${resp.code}")
                }
            }
        }
    }

    private fun extractYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("(19|20)\\d{2}").find(raw)
        return match?.value?.toIntOrNull()
    }

    private fun inferYearFromRelative(relative: String?): Int? {
        if (relative.isNullOrBlank()) return null
        val currentYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val lower = relative.lowercase()
        val num = Regex("\\d+").find(lower)?.value?.toIntOrNull() ?: 1
        return when {
            lower.contains("year") -> currentYear - num
            lower.contains("month") || lower.contains("week") || lower.contains("day") || lower.contains("hour") -> currentYear
            else -> extractYear(relative)
        }
    }
}
