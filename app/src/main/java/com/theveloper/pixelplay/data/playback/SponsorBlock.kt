package com.theveloper.pixelplay.data.playback

import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Non-music parts of music videos, from the community database at sponsor.ajay.app.
 * Only the first four characters of the video id's hash are sent, so the service does not
 * learn which video is playing.
 */
@Singleton
class SponsorBlock @Inject constructor(
    private val http: OkHttpClient,
) {
    data class Segment(val startMs: Long, val endMs: Long, val videoDurationMs: Long)

    @Serializable
    private data class VideoDto(val videoID: String, val segments: List<SegmentDto> = emptyList())

    @Serializable
    private data class SegmentDto(
        val segment: List<Double> = emptyList(),
        @SerialName("videoDuration") val videoDuration: Double = 0.0,
        val actionType: String = "skip",
    )

    suspend fun segments(videoId: String): List<Segment> = withContext(Dispatchers.IO) {
        val url = "https://sponsor.ajay.app/api/skipSegments/${hashPrefix(videoId)}".toHttpUrl().newBuilder()
            .addQueryParameter("categories", """["music_offtopic","sponsor","selfpromo","interaction"]""")
            .build()
        val call = http.newCall(Request.Builder().url(url).build())
        call.timeout().timeout(8, TimeUnit.SECONDS)
        call.execute().use { response ->
            // 404 means that nobody marked a segment.
            if (!response.isSuccessful) return@withContext emptyList()
            parse(response.body.string(), videoId)
        }
    }

    internal companion object {
        private const val MIN_SEGMENT_MS = 1_000L
        private const val DURATION_TOLERANCE_MS = 2_000L
        private val json = Json { ignoreUnknownKeys = true }

        fun hashPrefix(videoId: String): String =
            MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray())
                .joinToString("") { "%02x".format(it) }.take(4)

        fun parse(body: String, videoId: String): List<Segment> =
            json.decodeFromString<List<VideoDto>>(body).firstOrNull { it.videoID == videoId }?.segments.orEmpty()
                .filter { it.actionType == "skip" && it.segment.size == 2 }
                .map { Segment((it.segment[0] * 1000).toLong(), (it.segment[1] * 1000).toLong(), (it.videoDuration * 1000).toLong()) }
                .filter { it.endMs - it.startMs >= MIN_SEGMENT_MS }
                .sortedBy { it.startMs }

        /**
         * Where to jump from [positionMs], or null. The marks fit one cut of the video only: a
         * lossless replacement or a re-upload has another length and is left alone.
         */
        fun skipTarget(segments: List<Segment>, positionMs: Long, durationMs: Long): Long? =
            segments.firstOrNull { segment ->
                positionMs in segment.startMs until segment.endMs - 250L &&
                    (segment.videoDurationMs <= 0L || abs(segment.videoDurationMs - durationMs) <= DURATION_TOLERANCE_MS)
            }?.endMs?.coerceAtMost(durationMs)
    }
}
