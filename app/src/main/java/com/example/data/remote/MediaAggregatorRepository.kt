package com.example.data.remote

import com.example.model.CountryFilter
import com.example.model.MediaFormatters
import com.example.model.MediaPlatform
import com.example.model.MediaResult
import com.example.model.MediaType
import com.example.model.QualityOption
import com.example.model.ReleaseYearFilter
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.net.URLEncoder
import java.util.Calendar
import java.util.concurrent.TimeUnit

class MediaAggregatorRepository(
    private val okHttpClient: OkHttpClient
) {
    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val dailymotionApi: DailymotionApi = Retrofit.Builder()
        .baseUrl("https://api.dailymotion.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(DailymotionApi::class.java)

    private val itunesApi: ItunesApi = Retrofit.Builder()
        .baseUrl("https://itunes.apple.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(ItunesApi::class.java)

    private val archiveApi: ArchiveApi = Retrofit.Builder()
        .baseUrl("https://archive.org/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(ArchiveApi::class.java)

    private val vimeoApi: VimeoPublicApi = Retrofit.Builder()
        .baseUrl("https://vimeo.com/api/v2/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(VimeoPublicApi::class.java)

    val dynamicClient = DynamicMediaClient(okHttpClient)

    suspend fun searchAllPlatforms(
        query: String,
        yearFilter: ReleaseYearFilter,
        countryFilter: CountryFilter,
        customBackendUrl: String
    ): List<MediaResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().ifBlank { "Live Music" }
        val countryCode = countryFilter.isoCode
        val itunesCountry = countryCode ?: "US"

        val yearBounds = buildUnixYearBounds(yearFilter)

        val buckets: List<List<MediaResult>> = coroutineScope {
            val jobs = mutableListOf(
                async { fetchYouTube(cleanQuery, countryCode, yearFilter) },
                async { fetchDailymotion(cleanQuery, countryCode, yearBounds.first, yearBounds.second, yearFilter) },
                async { fetchItunesVideos(cleanQuery, itunesCountry, yearFilter) },
                async { fetchItunesAudio(cleanQuery, itunesCountry, yearFilter) },
                async { fetchAudius(cleanQuery, countryCode, yearFilter) },
                async { fetchVimeo(cleanQuery, yearFilter) },
                async { fetchArchive(cleanQuery, yearFilter) }
            )
            if (customBackendUrl.isNotBlank()) {
                jobs.add(0, async { fetchCustomBackend(customBackendUrl, cleanQuery, yearFilter, countryFilter) })
            }
            jobs.awaitAll()
        }

        // Interleave across platforms so users can compare results side by side in All Sources
        val interleaved = mutableListOf<MediaResult>()
        val maxLen = buckets.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (bucket in buckets) {
                if (i < bucket.size) {
                    interleaved.add(bucket[i])
                }
            }
        }
        interleaved.distinctBy { it.id }
    }

    private suspend fun fetchYouTube(
        query: String,
        countryCode: String?,
        yearFilter: ReleaseYearFilter
    ): List<MediaResult> {
        val raw = dynamicClient.searchYouTube(query, limit = 10)
        return raw.mapNotNull { item ->
            if (yearFilter != ReleaseYearFilter.ALL && item.releaseYear != null && !yearFilter.matches(item.releaseYear)) {
                return@mapNotNull null
            }
            val qualities = buildStandardVideoQualities(
                durationSec = item.durationSec,
                directVideoUrl = null,
                directAudioUrl = null,
                platformDirectResolvable = true
            )
            MediaResult(
                id = "yt_${item.videoId}",
                title = item.title,
                creator = item.uploader,
                platform = MediaPlatform.YOUTUBE,
                thumbnailUrl = item.thumbnailUrl,
                durationSeconds = item.durationSec,
                releaseYear = item.releaseYear,
                countryCode = countryCode ?: "GL",
                viewCount = item.views,
                sourceWebUrl = item.watchUrl,
                qualities = qualities,
                defaultQualityId = "v_720p",
                platformMediaId = item.videoId,
                directDownloadReady = true
            )
        }
    }

    private suspend fun fetchDailymotion(
        query: String,
        countryCode: String?,
        createdAfter: Long?,
        createdBefore: Long?,
        yearFilter: ReleaseYearFilter
    ): List<MediaResult> {
        return runCatching {
            val response = dailymotionApi.searchVideos(
                search = query,
                limit = 10,
                country = countryCode?.lowercase(),
                createdAfter = createdAfter,
                createdBefore = createdBefore
            )
            response.list.mapNotNull { dto ->
                if (dto.id.isBlank() || dto.title.isBlank()) return@mapNotNull null
                val year = dto.createdTime?.let { unixSec ->
                    Calendar.getInstance().apply { timeInMillis = unixSec * 1000L }.get(Calendar.YEAR)
                }
                if (yearFilter != ReleaseYearFilter.ALL && year != null && !yearFilter.matches(year)) {
                    return@mapNotNull null
                }
                val qualities = buildStandardVideoQualities(
                    durationSec = dto.duration,
                    directVideoUrl = null,
                    directAudioUrl = null,
                    platformDirectResolvable = false
                )
                MediaResult(
                    id = "dm_${dto.id}",
                    title = dto.title,
                    creator = dto.ownerName?.ifBlank { "Dailymotion Creator" } ?: "Dailymotion Creator",
                    platform = MediaPlatform.DAILYMOTION,
                    thumbnailUrl = dto.thumbnailUrl,
                    durationSeconds = dto.duration,
                    releaseYear = year,
                    countryCode = dto.country?.uppercase()?.takeIf { it.isNotBlank() } ?: (countryCode ?: "GL"),
                    viewCount = dto.viewsTotal,
                    sourceWebUrl = dto.url ?: "https://www.dailymotion.com/video/${dto.id}",
                    qualities = qualities,
                    defaultQualityId = "v_720p",
                    platformMediaId = dto.id,
                    directDownloadReady = false
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchItunesVideos(
        query: String,
        country: String,
        yearFilter: ReleaseYearFilter
    ): List<MediaResult> {
        return runCatching {
            val response = itunesApi.searchMedia(term = query, country = country, media = "musicVideo", limit = 8)
            response.results.mapNotNull { item ->
                val id = item.trackId ?: return@mapNotNull null
                val title = item.trackName ?: return@mapNotNull null
                val previewUrl = item.previewUrl?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val year = extractYear(item.releaseDate)
                if (!yearFilter.matches(year)) return@mapNotNull null
                val durationSec = (item.trackTimeMillis ?: 180_000L) / 1000L
                val highResThumb = item.artworkUrl100?.replace("100x100bb", "600x600bb")
                val qualities = buildStandardVideoQualities(
                    durationSec = durationSec,
                    directVideoUrl = previewUrl,
                    directAudioUrl = previewUrl,
                    platformDirectResolvable = true
                )
                MediaResult(
                    id = "itv_$id",
                    title = title,
                    creator = item.artistName ?: "Artist",
                    platform = MediaPlatform.ITUNES,
                    thumbnailUrl = highResThumb,
                    durationSeconds = durationSec,
                    releaseYear = year,
                    countryCode = country.uppercase(),
                    viewCount = null,
                    sourceWebUrl = item.trackViewUrl ?: previewUrl,
                    qualities = qualities,
                    defaultQualityId = "v_720p",
                    platformMediaId = id.toString(),
                    directDownloadReady = true
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchItunesAudio(
        query: String,
        country: String,
        yearFilter: ReleaseYearFilter
    ): List<MediaResult> {
        return runCatching {
            val response = itunesApi.searchMedia(term = query, country = country, media = "music", limit = 8)
            response.results.mapNotNull { item ->
                val id = item.trackId ?: return@mapNotNull null
                val title = item.trackName ?: return@mapNotNull null
                val previewUrl = item.previewUrl?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val year = extractYear(item.releaseDate)
                if (!yearFilter.matches(year)) return@mapNotNull null
                val durationSec = (item.trackTimeMillis ?: 210_000L) / 1000L
                val highResThumb = item.artworkUrl100?.replace("100x100bb", "600x600bb")
                val qualities = buildStandardAudioQualities(
                    durationSec = durationSec,
                    directAudioUrl = previewUrl,
                    mimeType = "audio/mp4",
                    format = "M4A"
                )
                MediaResult(
                    id = "ita_$id",
                    title = title,
                    creator = item.artistName ?: "Music Artist",
                    platform = MediaPlatform.ITUNES,
                    thumbnailUrl = highResThumb,
                    durationSeconds = durationSec,
                    releaseYear = year,
                    countryCode = country.uppercase(),
                    viewCount = null,
                    sourceWebUrl = item.trackViewUrl ?: previewUrl,
                    qualities = qualities,
                    defaultQualityId = "a_320k",
                    platformMediaId = id.toString(),
                    directDownloadReady = true
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchAudius(
        query: String,
        countryCode: String?,
        yearFilter: ReleaseYearFilter
    ): List<MediaResult> {
        val tracks = dynamicClient.searchAudiusTracks(query, limit = 8)
        return tracks.mapNotNull { track ->
            if (yearFilter != ReleaseYearFilter.ALL && track.releaseYear != null && !yearFilter.matches(track.releaseYear)) {
                return@mapNotNull null
            }
            val qualities = buildStandardAudioQualities(
                durationSec = track.durationSec,
                directAudioUrl = track.streamUrl,
                mimeType = "audio/mpeg",
                format = "MP3"
            )
            MediaResult(
                id = "au_${track.id}",
                title = track.title,
                creator = track.artist,
                platform = MediaPlatform.AUDIUS,
                thumbnailUrl = track.artworkUrl,
                durationSeconds = track.durationSec,
                releaseYear = track.releaseYear,
                countryCode = countryCode ?: "GL",
                viewCount = track.playCount,
                sourceWebUrl = track.permalink,
                qualities = qualities,
                defaultQualityId = "a_320k",
                platformMediaId = track.id,
                directDownloadReady = true
            )
        }
    }

    private suspend fun fetchVimeo(
        query: String,
        yearFilter: ReleaseYearFilter
    ): List<MediaResult> {
        return runCatching {
            val channels = listOf("staffpicks", "music")
            val combined = channels.flatMap { ch ->
                runCatching { vimeoApi.getChannelVideos(ch) }.getOrDefault(emptyList())
            }.distinctBy { it.id }

            val tokens = query.lowercase().split(" ").filter { it.length > 2 }
            val matched = combined.filter { v ->
                if (tokens.isEmpty()) true
                else {
                    val hay = "${v.title} ${v.userName.orEmpty()} ${v.tags.orEmpty()} ${v.description.orEmpty()}".lowercase()
                    tokens.any { hay.contains(it) }
                }
            }.ifEmpty { combined.take(4) }

            matched.take(6).mapNotNull { v ->
                val year = extractYear(v.uploadDate)
                if (yearFilter != ReleaseYearFilter.ALL && year != null && !yearFilter.matches(year)) {
                    return@mapNotNull null
                }
                val qualities = buildStandardVideoQualities(
                    durationSec = v.duration,
                    directVideoUrl = null,
                    directAudioUrl = null,
                    platformDirectResolvable = false
                )
                MediaResult(
                    id = "vm_${v.id}",
                    title = v.title,
                    creator = v.userName ?: "Vimeo Filmmaker",
                    platform = MediaPlatform.VIMEO,
                    thumbnailUrl = v.thumbnailLarge,
                    durationSeconds = v.duration,
                    releaseYear = year,
                    countryCode = "GL",
                    viewCount = v.plays,
                    sourceWebUrl = v.url ?: "https://vimeo.com/${v.id}",
                    qualities = qualities,
                    defaultQualityId = "v_1080p",
                    platformMediaId = v.id.toString(),
                    directDownloadReady = false
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchArchive(
        query: String,
        yearFilter: ReleaseYearFilter
    ): List<MediaResult> {
        return runCatching {
            val yearClause = when {
                yearFilter.minYear != null && yearFilter.maxYear != null ->
                    " AND year:[${yearFilter.minYear} TO ${yearFilter.maxYear}]"
                else -> ""
            }
            val safeQ = query.replace("\"", "").trim()
            val fullQuery = "($safeQ) AND mediatype:(movies OR audio)$yearClause"
            val response = archiveApi.searchArchive(query = fullQuery, rows = 8)
            val docs = response.response?.docs.orEmpty()
            docs.mapNotNull { doc ->
                if (doc.identifier.isBlank() || doc.title.isNullOrBlank()) return@mapNotNull null
                val yearInt = doc.year?.toString()?.let { extractYear(it) }
                val isAudio = doc.mediatype.equals("audio", ignoreCase = true)
                val creatorStr = when (val c = doc.creator) {
                    is List<*> -> c.firstOrNull()?.toString()
                    else -> c?.toString()
                }?.ifBlank { "Internet Archive" } ?: "Internet Archive"

                val qualities = if (isAudio) {
                    buildStandardAudioQualities(
                        durationSec = 240L,
                        directAudioUrl = null,
                        mimeType = "audio/mpeg",
                        format = "MP3",
                        isResolvable = true
                    )
                } else {
                    buildStandardVideoQualities(
                        durationSec = 300L,
                        directVideoUrl = null,
                        directAudioUrl = null,
                        platformDirectResolvable = true
                    )
                }

                MediaResult(
                    id = "ia_${doc.identifier}",
                    title = doc.title,
                    creator = creatorStr,
                    platform = MediaPlatform.ARCHIVE,
                    thumbnailUrl = "https://archive.org/services/img/${doc.identifier}",
                    durationSeconds = if (isAudio) 240L else 300L,
                    releaseYear = yearInt,
                    countryCode = "GL",
                    viewCount = doc.downloads,
                    sourceWebUrl = "https://archive.org/details/${doc.identifier}",
                    qualities = qualities,
                    defaultQualityId = if (isAudio) "a_320k" else "v_720p",
                    platformMediaId = doc.identifier,
                    directDownloadReady = true
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchCustomBackend(
        backendBaseUrl: String,
        query: String,
        yearFilter: ReleaseYearFilter,
        countryFilter: CountryFilter
    ): List<MediaResult> {
        return runCatching {
            val q = URLEncoder.encode(query, "UTF-8")
            val yearParam = yearFilter.minYear?.toString().orEmpty()
            val countryParam = countryFilter.isoCode.orEmpty()
            val url = "${backendBaseUrl.trimEnd('/')}/api/search?q=$q&year=$yearParam&country=$countryParam"
            val req = Request.Builder().url(url).build()
            okHttpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()
                .newCall(req)
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val body = resp.body?.string().orEmpty()
                    val arr = if (body.trimStart().startsWith("[")) {
                        JSONArray(body)
                    } else {
                        JSONObject(body).optJSONArray("results") ?: JSONArray()
                    }
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val id = o.optString("id").ifBlank { "custom_$i" }
                            val title = o.optString("title")
                            if (title.isBlank()) continue
                            val platform = MediaPlatform.fromId(o.optString("platform", "youtube"))
                            val duration = o.optLong("duration", 180L)
                            val streamUrl = o.optString("stream_url").takeIf { it.isNotBlank() }
                            val webUrl = o.optString("webpage_url").ifBlank { o.optString("url") }
                            val qualities = buildStandardVideoQualities(
                                durationSec = duration,
                                directVideoUrl = streamUrl,
                                directAudioUrl = streamUrl,
                                platformDirectResolvable = true
                            )
                            add(
                                MediaResult(
                                    id = "cb_${platform.id}_$id",
                                    title = title,
                                    creator = o.optString("uploader").ifBlank { platform.displayName },
                                    platform = platform,
                                    thumbnailUrl = o.optString("thumbnail").takeIf { it.isNotBlank() },
                                    durationSeconds = duration,
                                    releaseYear = o.optInt("release_year", 0).takeIf { it > 1900 },
                                    countryCode = o.optString("country").ifBlank { countryFilter.shortCode },
                                    viewCount = o.optLong("view_count", 0L).takeIf { it > 0L },
                                    sourceWebUrl = webUrl,
                                    qualities = qualities,
                                    defaultQualityId = "v_720p",
                                    platformMediaId = id,
                                    directDownloadReady = true
                                )
                            )
                        }
                    }
                }
        }.getOrDefault(emptyList())
    }

    private fun buildStandardVideoQualities(
        durationSec: Long,
        directVideoUrl: String?,
        directAudioUrl: String?,
        platformDirectResolvable: Boolean
    ): List<QualityOption> {
        val ready = !directVideoUrl.isNullOrBlank() || platformDirectResolvable
        return listOf(
            QualityOption(
                id = "v_2160p",
                label = "4K UHD",
                format = "MP4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                resolutionOrBitrate = "2160p • 60fps",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 14_000),
                streamUrl = directVideoUrl,
                isDirectReady = ready,
                badge = "4K"
            ),
            QualityOption(
                id = "v_1080p",
                label = "1080p FHD",
                format = "MP4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                resolutionOrBitrate = "1080p • Full HD",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 4_500),
                streamUrl = directVideoUrl,
                isDirectReady = ready,
                badge = "FHD"
            ),
            QualityOption(
                id = "v_720p",
                label = "720p HD",
                format = "MP4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                resolutionOrBitrate = "720p • Fast HD",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 2_200),
                streamUrl = directVideoUrl,
                isDirectReady = ready,
                badge = "HD"
            ),
            QualityOption(
                id = "v_480p",
                label = "480p SD",
                format = "MP4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                resolutionOrBitrate = "480p • Standard",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 1_100),
                streamUrl = directVideoUrl,
                isDirectReady = ready
            ),
            QualityOption(
                id = "v_360p",
                label = "360p Lite",
                format = "MP4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                resolutionOrBitrate = "360p • Data Saver",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 650),
                streamUrl = directVideoUrl,
                isDirectReady = ready
            ),
            QualityOption(
                id = "v_144p",
                label = "144p Mini",
                format = "MP4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                resolutionOrBitrate = "144p • Ultra Light",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 220),
                streamUrl = directVideoUrl,
                isDirectReady = ready
            ),
            QualityOption(
                id = "a_320k",
                label = "MP3 320kbps",
                format = "MP3",
                mimeType = "audio/mpeg",
                mediaType = MediaType.AUDIO,
                resolutionOrBitrate = "320 kbps • Studio",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 320),
                streamUrl = directAudioUrl,
                isDirectReady = ready,
                badge = "HQ"
            ),
            QualityOption(
                id = "a_128k",
                label = "MP3 128kbps",
                format = "MP3",
                mimeType = "audio/mpeg",
                mediaType = MediaType.AUDIO,
                resolutionOrBitrate = "128 kbps • Compact",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 128),
                streamUrl = directAudioUrl,
                isDirectReady = ready
            )
        )
    }

    private fun buildStandardAudioQualities(
        durationSec: Long,
        directAudioUrl: String?,
        mimeType: String,
        format: String,
        isResolvable: Boolean = false
    ): List<QualityOption> {
        val ready = !directAudioUrl.isNullOrBlank() || isResolvable
        return listOf(
            QualityOption(
                id = "a_320k",
                label = "MP3 320kbps",
                format = format,
                mimeType = mimeType,
                mediaType = MediaType.AUDIO,
                resolutionOrBitrate = "320 kbps • Hi-Fi Audio",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 320),
                streamUrl = directAudioUrl,
                isDirectReady = ready,
                badge = "HQ"
            ),
            QualityOption(
                id = "a_256k",
                label = "M4A 256kbps",
                format = "M4A",
                mimeType = "audio/mp4",
                mediaType = MediaType.AUDIO,
                resolutionOrBitrate = "256 kbps • AAC Master",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 256),
                streamUrl = directAudioUrl,
                isDirectReady = ready
            ),
            QualityOption(
                id = "a_128k",
                label = "MP3 128kbps",
                format = format,
                mimeType = mimeType,
                mediaType = MediaType.AUDIO,
                resolutionOrBitrate = "128 kbps • Fast Save",
                fileSizeBytes = MediaFormatters.estimateSizeBytes(durationSec, 128),
                streamUrl = directAudioUrl,
                isDirectReady = ready
            )
        )
    }

    private fun buildUnixYearBounds(filter: ReleaseYearFilter): Pair<Long?, Long?> {
        if (filter == ReleaseYearFilter.ALL) return null to null
        val min = filter.minYear?.let { year ->
            Calendar.getInstance().apply {
                set(year, Calendar.JANUARY, 1, 0, 0, 0)
            }.timeInMillis / 1000L
        }
        val max = filter.maxYear?.let { year ->
            Calendar.getInstance().apply {
                set(year, Calendar.DECEMBER, 31, 23, 59, 59)
            }.timeInMillis / 1000L
        }
        return min to max
    }

    private fun extractYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return Regex("(19|20)\\d{2}").find(raw)?.value?.toIntOrNull()
    }
}
