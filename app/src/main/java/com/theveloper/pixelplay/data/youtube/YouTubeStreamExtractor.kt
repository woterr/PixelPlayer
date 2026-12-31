package com.theveloper.pixelplay.data.youtube

import android.net.Uri
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import timber.log.Timber

/**
 * Metadata and signed direct playback URL for an extracted YouTube audio stream.
 */
data class YouTubeAudioStream(
    val videoId: String,
    val url: String,
    val itag: Int? = null,
    val mimeType: String? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val sampleRateHz: Int? = null,
    val durationMs: Long? = null,
    val contentLength: Long? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val expiresAtEpochMs: Long? = null,
    /** Came from YouTube in one answer, without NewPipe. */
    val isDirect: Boolean = false,
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtEpochMs?.let { nowMs >= it - EXPIRY_SAFETY_MARGIN_MS } ?: false

    private companion object {
        const val EXPIRY_SAFETY_MARGIN_MS = 30_000L
    }
}

/**
 * Resolves the signed/ciphered YouTube media URLs that raw InnerTube player
 * responses no longer reliably expose. Extraction happens locally on-device
 * through NewPipe; no proxy or account is used for playback.
 */
@Singleton
class YouTubeStreamExtractor @Inject constructor(
    private val http: OkHttpClient,
) {
    private val downloader = OkHttpNewPipeDownloader(http)

    @Volatile
    private var initialized = false

    private val cache = object : LinkedHashMap<String, YouTubeAudioStream>(CACHED_STREAMS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, YouTubeAudioStream>?): Boolean =
            size > CACHED_STREAMS
    }

    // Lookups outlive the caller that started them: whoever asks next gets the same answer.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = HashMap<String, Deferred<YouTubeAudioStream>>()

    /** Songs whose direct address did not play, and when that was. */
    private val refused = ConcurrentHashMap<String, Long>()

    @Volatile
    private var visitorData: String? = null

    fun cached(videoId: String): YouTubeAudioStream? = synchronized(cache) {
        cache[videoId]?.takeIf { !it.isExpired() }
    }

    fun invalidateCache(videoId: String) {
        synchronized(cache) { cache.remove(videoId) }
    }

    /** Looks a song up once, however many callers want it at the same time. */
    suspend fun resolveAudioStream(
        videoId: String,
        preferM4a: Boolean = false,
        preferOpus: Boolean = false,
    ): YouTubeAudioStream {
        cached(videoId)?.let { return it }
        val key = "$videoId/$preferM4a/$preferOpus"
        val lookup = synchronized(running) {
            running[key] ?: scope.async { find(videoId, preferM4a, preferOpus) }.also { started ->
                running[key] = started
                started.invokeOnCompletion { synchronized(running) { running.remove(key, started) } }
            }
        }
        return lookup.await()
    }

    /** Has the address ready for when the song is played. */
    fun prepare(videoId: String, preferOpus: Boolean) {
        if (cached(videoId) != null) return
        scope.launch {
            try {
                resolveAudioStream(videoId, preferOpus = preferOpus)
            } catch (e: IOException) {
                Timber.tag(TAG).d("Could not prepare %s: %s", videoId, e.message)
            }
        }
    }

    private suspend fun find(videoId: String, preferM4a: Boolean, preferOpus: Boolean): YouTubeAudioStream {
        val started = System.nanoTime()
        val order = compareBy<YouTubeAudioStream> { audioPreference(it, preferM4a, preferOpus) }
            .thenByDescending { it.bitrate ?: 0 }
        val direct = directStreams(videoId).sortedWith(order).firstOrNull()
        val stream = direct ?: findWithNewPipe(videoId, order)
        synchronized(cache) { cache[videoId] = stream }
        Timber.tag(TAG).i(
            "Found %s in %d ms (%s)", videoId, (System.nanoTime() - started) / 1_000_000, if (direct != null) "direct" else "NewPipe",
        )
        return stream
    }

    /**
     * One request that answers with plain addresses, against about seven for NewPipe. Empty when
     * YouTube does not answer this way for a song, or when its last address was refused.
     */
    private fun directStreams(videoId: String): List<YouTubeAudioStream> {
        val refusedAt = refused[videoId]
        if (refusedAt != null && System.currentTimeMillis() - refusedAt < REFUSED_FOR_MS) return emptyList()
        return try {
            val visitor = visitorData ?: fetchVisitorData()
            val answer = postJson(
                "$YOUTUBE_ORIGIN/youtubei/v1/player?prettyPrint=false",
                buildJsonObject {
                    putJsonObject("context") {
                        putJsonObject("client") {
                            put("clientName", "VISIONOS")
                            put("clientVersion", DIRECT_CLIENT_VERSION)
                            put("deviceMake", "Apple")
                            put("deviceModel", "RealityDevice14,1")
                            put("osName", "visionOS")
                            put("osVersion", "1.3.21O771")
                            put("hl", "en")
                            put("visitorData", visitor)
                        }
                    }
                    put("videoId", videoId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                },
                mapOf(
                    "User-Agent" to DIRECT_USER_AGENT,
                    "X-Youtube-Client-Name" to "101",
                    "X-Youtube-Client-Version" to DIRECT_CLIENT_VERSION,
                    "X-Goog-Visitor-Id" to visitor,
                ),
            )
            parseDirectStreams(answer, videoId, System.currentTimeMillis())
        } catch (e: IOException) {
            Timber.tag(TAG).d("No direct address for %s: %s", videoId, e.message)
            emptyList()
        } catch (e: IllegalArgumentException) {
            // Not the JSON it should be; SerializationException is one of these.
            Timber.tag(TAG).w(e, "Unreadable answer for %s", videoId)
            emptyList()
        }
    }

    private fun fetchVisitorData(): String {
        val answer = postJson(
            "$YOUTUBE_ORIGIN/youtubei/v1/visitor_id?prettyPrint=false",
            buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20261201.01.00")
                    }
                }
            },
            emptyMap(),
        )
        val id = ((answer["responseContext"] as? JsonObject)?.get("visitorData") as? JsonPrimitive)?.contentOrNull
            ?: throw IOException("YouTube gave no visitor id")
        visitorData = id
        return id
    }

    private fun postJson(url: String, body: JsonObject, headers: Map<String, String>): JsonObject {
        val request = okhttp3.Request.Builder().url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        val call = http.newCall(request)
        call.timeout().timeout(DIRECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("YouTube answered ${response.code}")
            Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
        }
    }

    private fun findWithNewPipe(videoId: String, order: Comparator<YouTubeAudioStream>): YouTubeAudioStream {
        val now = System.currentTimeMillis()
        initialize()
        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            throw IOException("YouTube stream extraction failed for $videoId", error)
        }

        val candidates = info.audioStreams.map { it.toAudioStream(videoId, info.duration, now) }.sortedWith(order)
        if (candidates.isEmpty()) {
            throw IOException("YouTube returned no playable audio stream for $videoId")
        }
        selectProbedCandidate(
            candidates = candidates,
            urlOf = { it.url },
            probe = ::probePlayable,
            limit = MAX_PROBED_AUDIO_STREAMS,
        )?.let { return it }

        invalidatePlayerState(videoId)
        throw IOException("YouTube audio URLs were rejected for $videoId")
    }

    private fun AudioStream.toAudioStream(
        videoId: String,
        durationSeconds: Long,
        now: Long,
    ): YouTubeAudioStream {
        val reportedBitrate = maxOf(averageBitrate, bitrate)
        return YouTubeAudioStream(
            videoId = videoId,
            url = content,
            itag = itag.takeIf { it >= 0 },
            mimeType = format?.mimeType,
            codec = codec?.takeIf(String::isNotBlank),
            // NewPipe reports kbps; normalize to bps for one truthful value.
            bitrate = if (reportedBitrate in 1..9_999) reportedBitrate * 1_000 else reportedBitrate,
            sampleRateHz = itagItem?.sampleRate?.takeIf { it > 0 },
            durationMs = itagItem?.approxDurationMs?.takeIf { it > 0 }
                ?: durationSeconds.takeIf { it > 0 }?.times(1_000L),
            contentLength = itagItem?.contentLength?.takeIf { it > 0 },
            requestHeaders = mapOf(
                "User-Agent" to YOUTUBE_WEB_USER_AGENT,
                "Origin" to YOUTUBE_ORIGIN,
                "Referer" to "$YOUTUBE_ORIGIN/watch?v=$videoId",
            ),
            expiresAtEpochMs = content.toHttpUrlOrNull()
                ?.queryParameter("expire")
                ?.toLongOrNull()
                ?.times(1_000L)
                ?: (now + UNKNOWN_EXPIRY_TTL_MS),
        )
    }

    private fun audioPreference(
        stream: YouTubeAudioStream,
        preferM4a: Boolean,
        preferOpus: Boolean,
    ): Int {
        val mime = stream.mimeType.orEmpty().lowercase()
        val opus = mime.contains("webm") || stream.codec?.contains("opus", ignoreCase = true) == true
        val m4a = mime.contains("mp4") || mime.contains("m4a")
        return when {
            preferOpus && opus -> 0
            preferM4a && m4a -> 0
            stream.itag == 140 || m4a -> 1
            stream.itag == 251 || opus -> 2
            else -> 3
        }
    }

    /**
     * Opens the URL the way the player does, from the start with no end. A 206 for
     * `bytes=0-1` is not evidence the player can read the stream. The body is
     * closed as soon as the status line is known.
     */
    private fun probePlayable(stream: YouTubeAudioStream): Boolean {
        val request = playbackProbeRequest(stream.url, stream.requestHeaders)
        val call = http.newCall(request)
        call.timeout().timeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return try {
            call.execute().use { response ->
                acceptsPlaybackProbe(response.code, response.header("Content-Type").orEmpty())
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            false
        }
    }

    fun decipherStreamUrl(videoId: String, signatureCipher: String): String? {
        initialize()
        val parameters = "https://cipher.invalid/?$signatureCipher".toHttpUrlOrNull() ?: return null
        var resolvedUrl = parameters.queryParameter("url") ?: return null
        val encryptedSignature = parameters.queryParameter("s")
        if (!encryptedSignature.isNullOrBlank()) {
            val signature = runCatching {
                YoutubeJavaScriptPlayerManager.deobfuscateSignature(videoId, encryptedSignature)
            }.getOrNull() ?: return null
            if (resolvedUrl.toHttpUrlOrNull() == null) return null
            resolvedUrl = appendQueryParameterPreservingUrl(
                url = resolvedUrl,
                name = parameters.queryParameter("sp") ?: "signature",
                value = signature,
            )
        }
        return runCatching {
            YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, resolvedUrl)
        }.getOrDefault(resolvedUrl)
    }

    /** After a refused address the next lookup takes another way: NewPipe if it was a direct
     *  one, and otherwise NewPipe without its cached player script, which is usually stale. */
    fun invalidatePlayerState(videoId: String) {
        val wasDirect = synchronized(cache) { cache.remove(videoId) }?.isDirect == true
        if (wasDirect) {
            refused[videoId] = System.currentTimeMillis()
            visitorData = null
            return
        }
        runCatching { YoutubeJavaScriptPlayerManager.clearAllCaches() }
    }

    /** So the first song does not wait for it. */
    fun preWarm() {
        if (visitorData != null) return
        scope.launch {
            try {
                fetchVisitorData()
            } catch (e: IOException) {
                Timber.tag(TAG).d("Could not warm up: %s", e.message)
            } catch (e: IllegalArgumentException) {
                Timber.tag(TAG).d("Could not warm up: %s", e.message)
            }
        }
    }

    private fun appendQueryParameterPreservingUrl(url: String, name: String, value: String): String {
        val fragmentIndex = url.indexOf('#').takeIf { it >= 0 } ?: url.length
        val base = url.substring(0, fragmentIndex)
        val fragment = url.substring(fragmentIndex)
        val separator = when {
            base.endsWith('?') || base.endsWith('&') -> ""
            '?' in base -> "&"
            else -> "?"
        }
        return "$base$separator${Uri.encode(name)}=${Uri.encode(value)}$fragment"
    }

    private fun initialize() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            NewPipe.init(downloader)
            initialized = true
        }
    }

    private companion object {
        const val UNKNOWN_EXPIRY_TTL_MS = 5 * 60 * 1000L
        const val MAX_PROBED_AUDIO_STREAMS = 4
        const val PROBE_TIMEOUT_MS = 1_500L
        const val TAG = "YouTubeStreams"
        const val CACHED_STREAMS = 50
        const val DIRECT_TIMEOUT_MS = 3_000L
        const val DIRECT_CLIENT_VERSION = "0.1"
        const val REFUSED_FOR_MS = 10 * 60 * 1000L
    }
}

internal const val YOUTUBE_ORIGIN = "https://www.youtube.com"

internal const val YOUTUBE_WEB_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

/** Without a range YouTube sends a song hardly faster than it plays; with this one, at full speed. */
internal const val FULL_SPEED_RANGE = "bytes=0-"

/** Same request as the player makes. */
internal fun playbackProbeRequest(url: String, headers: Map<String, String>): okhttp3.Request =
    okhttp3.Request.Builder()
        .url(url)
        .header("Accept", "audio/*,*/*;q=0.8")
        .header("Accept-Encoding", "identity")
        .header("Range", FULL_SPEED_RANGE)
        .apply {
            headers.forEach { (name, value) -> header(name, value) }
        }
        .build()

internal const val DIRECT_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"

/** The audio in a player answer that can be opened as it is. Dubs and loudness variants are left out. */
internal fun parseDirectStreams(answer: JsonObject, videoId: String, nowMs: Long): List<YouTubeAudioStream> {
    fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    if ((answer["playabilityStatus"] as? JsonObject)?.text("status") != "OK") return emptyList()
    val formats = (answer["streamingData"] as? JsonObject)?.get("adaptiveFormats") as? JsonArray ?: return emptyList()
    return formats.filterIsInstance<JsonObject>().mapNotNull { format ->
        val type = format.text("mimeType")?.takeIf { it.startsWith("audio/") } ?: return@mapNotNull null
        val url = format.text("url") ?: return@mapNotNull null
        if ((format["audioTrack"] as? JsonObject)?.text("audioIsDefault") == "false") return@mapNotNull null
        if (format.text("isDrc") == "true") return@mapNotNull null
        YouTubeAudioStream(
            videoId = videoId,
            url = url,
            itag = format.text("itag")?.toIntOrNull(),
            mimeType = type.substringBefore(';').trim(),
            codec = type.substringAfter("codecs=\"", "").substringBefore('"').ifBlank { null },
            bitrate = (format.text("averageBitrate") ?: format.text("bitrate"))?.toIntOrNull(),
            sampleRateHz = format.text("audioSampleRate")?.toIntOrNull(),
            durationMs = format.text("approxDurationMs")?.toLongOrNull(),
            contentLength = format.text("contentLength")?.toLongOrNull(),
            requestHeaders = mapOf("User-Agent" to DIRECT_USER_AGENT),
            expiresAtEpochMs = url.toHttpUrlOrNull()?.queryParameter("expire")?.toLongOrNull()?.times(1_000L)
                ?: (nowMs + 5 * 60 * 1000L),
            isDirect = true,
        )
    }
}

/** HTTP 403 and 410 are not playable. A tiny 206 is only accepted when the
 *  open itself succeeded. */
internal fun acceptsPlaybackProbe(code: Int, contentType: String): Boolean {
    if (code == 403 || code == 410) return false
    val type = contentType.lowercase()
    val playableType = !type.contains("text/html") &&
        !type.contains("application/json") &&
        !type.contains("text/plain")
    return (code == 200 || code == 206) && playableType
}

/**
 * Probes at most [limit] distinct URLs. A failed candidate is not retried.
 * [probe] may throw [kotlinx.coroutines.CancellationException].
 */
internal fun <T> selectProbedCandidate(
    candidates: List<T>,
    urlOf: (T) -> String,
    probe: (T) -> Boolean,
    limit: Int,
): T? {
    val seen = HashSet<String>()
    var probed = 0
    for (candidate in candidates) {
        if (probed >= limit) break
        val url = urlOf(candidate)
        if (url.isBlank() || !seen.add(url)) continue
        probed++
        if (probe(candidate)) return candidate
    }
    return null
}

private class OkHttpNewPipeDownloader(
    private val http: OkHttpClient,
) : Downloader() {
    override fun execute(request: Request): Response {
        val headers = request.headers()
        val requestBuilder = okhttp3.Request.Builder()
            .url(request.url())
            .method(request.httpMethod(), request.dataToSend()?.toRequestBody())

        headers.forEach { (name, values) ->
            values.forEach { value -> requestBuilder.addHeader(name, value) }
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            requestBuilder.header("User-Agent", YOUTUBE_WEB_USER_AGENT)
        }
        if (headers.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            requestBuilder.header("Accept-Language", "en-US,en;q=0.9")
        }
        val origin = if (request.url().contains("music.youtube.com", ignoreCase = true)) {
            "https://music.youtube.com"
        } else {
            YOUTUBE_ORIGIN
        }
        if (headers.keys.none { it.equals("Origin", ignoreCase = true) }) {
            requestBuilder.header("Origin", origin)
        }
        if (headers.keys.none { it.equals("Referer", ignoreCase = true) }) {
            requestBuilder.header("Referer", "$origin/")
        }

        return http.newCall(requestBuilder.build()).execute().use { response ->
            Response(
                response.code,
                response.message,
                response.headers.names().associateWith(response.headers::values),
                response.body?.string().orEmpty(),
                response.request.url.toString(),
            )
        }
    }
}
