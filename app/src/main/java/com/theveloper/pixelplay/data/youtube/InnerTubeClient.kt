package com.theveloper.pixelplay.data.youtube

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.serialization.json.JsonObjectBuilder
import com.theveloper.pixelplay.data.youtube.sync.OwnPlaylist
import com.theveloper.pixelplay.data.repository.SearchMatcher
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import android.util.Log
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** A playable YouTube Music track as returned by search / home / radio. */
data class YouTubeTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val artworkUrl: String? = null,
    val durationSeconds: Int? = null,
    /** Every credited artist that has a YouTube Music page. */
    val artists: List<YouTubeArtistCredit> = emptyList(),
    val albumBrowseId: String? = null,
)

data class YouTubeArtistCredit(val name: String, val browseId: String?)

/** Connected YouTube Music account identity, resolved from the account menu. */
data class YoutubeAccountInfo(
    val accountName: String,
    val channelHandle: String? = null,
    val photoUrl: String? = null,
)

/**
 * Minimal, debloated InnerTube (WEB_REMIX) client.
 *
 * Only the read surfaces needed by the PixelPlayer integration are exposed:
 * song search and the personalized home feed. Playback URLs are resolved
 * separately by [YouTubeStreamExtractor] (NewPipe), so none of LastWave's
 * player-client / PoToken machinery is required here.
 *
 * Requests are anonymous by default. When a YouTube Music account is
 * connected the home feed opts into the session cookies plus the
 * SAPISIDHASH `Authorization` header, which is what makes it personal.
 */
@Singleton
class InnerTubeClient @Inject constructor(
    private val http: OkHttpClient,
    private val auth: YtMusicAuthManager,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val configMutex = Mutex()

    @Volatile
    private var webConfig: WebConfig? = null

    @Volatile
    private var lastConfigAttemptMs = 0L

    private val searchCache = object : LinkedHashMap<String, List<YouTubeTrack>>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<YouTubeTrack>>?): Boolean =
            size > 24
    }

    suspend fun searchSongs(query: String, limit: Int = 30): List<YouTubeTrack> = withContext(Dispatchers.IO) {
        val normalized = query.trim()
        if (normalized.isBlank()) return@withContext emptyList()
        synchronized(searchCache) { searchCache[normalized] }?.let { return@withContext it.take(limit) }

        val config = getWebConfig()
        suspend fun runSearch(params: String?): List<YouTubeTrack> {
            val body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
                put("query", normalized)
                if (params != null) put("params", params)
            }
            val root = post(
                url = "$MUSIC_API/search?key=${config.apiKey}&prettyPrint=false",
                body = body,
                clientName = "WEB_REMIX",
                clientVersion = config.clientVersion,
                visitorData = config.visitorData,
                callTimeoutMs = 10_000L,
            )
            return parseSongRenderers(root)
        }

        val filtered = runCatching { runSearch(SONG_SEARCH_FILTER) }.getOrDefault(emptyList())
        val result = if (filtered.isNotEmpty()) filtered else runCatching { runSearch(null) }.getOrDefault(emptyList())
        val tracks = result.distinctBy { it.videoId }.filter { it.videoId.isNotBlank() }.take(limit)
        // An empty list may just be a dropped connection; remembering it would hide the song for good.
        if (tracks.isNotEmpty()) synchronized(searchCache) { searchCache[normalized] = tracks }
        tracks
    }

    private val pageCache = object : LinkedHashMap<Pair<String, YouTubeSearchCategory>, YouTubeSearchPage>(24, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<String, YouTubeSearchCategory>, YouTubeSearchPage>?
        ): Boolean = size > 24
    }

    /**
     * Searches YouTube Music the way its own search page does, one [category] at a time or
     * all together. Unlike [searchSongs] this throws when YouTube Music cannot be reached,
     * so that "offline" and "no such song" can be told apart.
     */
    suspend fun search(query: String, category: YouTubeSearchCategory): YouTubeSearchPage {
        val text = query.trim()
        if (text.isEmpty()) return YouTubeSearchPage()
        val key = text.lowercase() to category
        synchronized(pageCache) { pageCache[key] }?.let { return it }
        val page = when (category) {
            YouTubeSearchCategory.SONGS -> YouTubeSearchPage(tracks = parseSongRows(searchRequest(text, SONG_SEARCH_FILTER)))
            YouTubeSearchCategory.ALBUMS -> YouTubeSearchPage(collections = parseCollections(searchRequest(text, ALBUM_SEARCH_FILTER)))
            YouTubeSearchCategory.ARTISTS -> YouTubeSearchPage(collections = parseCollections(searchRequest(text, ARTIST_SEARCH_FILTER)))
            YouTubeSearchCategory.PLAYLISTS -> both(
                { parseCollections(searchRequest(text, FEATURED_PLAYLIST_SEARCH_FILTER)) },
                { parseCollections(searchRequest(text, COMMUNITY_PLAYLIST_SEARCH_FILTER)) },
            ).let { (featured, community) ->
                // The featured answer is padded with popular playlists that have nothing to do with the query.
                val related = featured.orEmpty().filter { sharesWord(text, it.title) }
                YouTubeSearchPage(collections = (related + community.orEmpty()).distinctBy { it.browseId })
            }
            // The mixed page is mostly videos, so its songs come from the songs filter instead.
            YouTubeSearchCategory.ALL -> both(
                { parseSongRows(searchRequest(text, SONG_SEARCH_FILTER)) },
                { parseCollections(searchRequest(text, null)) },
            ).let { (tracks, collections) -> YouTubeSearchPage(tracks.orEmpty(), collections.orEmpty()) }
        }
        if (page.tracks.isNotEmpty() || page.collections.isNotEmpty()) {
            synchronized(pageCache) { pageCache[key] = page }
        }
        return page
    }

    /** Runs both at once. One may fail (null); when both do, the first failure is thrown. */
    private suspend fun <A, B> both(first: suspend () -> A, second: suspend () -> B): Pair<A?, B?> = coroutineScope {
        val a = async { runCatching { first() } }
        val b = async { runCatching { second() } }
        val one = a.await()
        val two = b.await()
        // runCatching also caught a cancellation of this search; let it through.
        coroutineContext.ensureActive()
        if (one.isFailure && two.isFailure) one.getOrThrow()
        one.getOrNull() to two.getOrNull()
    }

    private suspend fun searchRequest(query: String, params: String?): JsonObject = withContext(Dispatchers.IO) {
        val config = getWebConfig()
        post(
            url = "$MUSIC_API/search?key=${config.apiKey}&prettyPrint=false",
            body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
                put("query", query)
                if (params != null) put("params", params)
            },
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            callTimeoutMs = 10_000L,
        )
    }

    /** What YouTube Music would complete [input] to; empty when it cannot be reached. */
    suspend fun searchSuggestions(input: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val config = getWebConfig()
            val root = post(
                url = "$MUSIC_API/music/get_search_suggestions?key=${config.apiKey}&prettyPrint=false",
                body = buildJsonObject {
                    put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
                    put("input", input)
                },
                clientName = "WEB_REMIX",
                clientVersion = config.clientVersion,
                visitorData = config.visitorData,
                callTimeoutMs = 5_000L,
            )
            val rows = mutableListOf<JsonObject>()
            collectObjects(root, "searchSuggestionRenderer", rows)
            rows.mapNotNull { it.obj("suggestion")?.runsText() }
        } catch (e: IOException) {
            emptyList()
        }
    }

    /**
     * Songs of an album, playlist or artist. An artist page lists only five of its top
     * songs and links to the rest, so that link is followed.
     */
    suspend fun fetchCollectionSongs(browseId: String, maxTracks: Int = 1_000): List<YouTubeTrack> {
        if (!browseId.startsWith("UC")) return fetchPlaylistSongs(browseId, maxTracks)
        val topSongsId = topSongsId(browseArtist(browseId))
        return topSongsId?.let { fetchPlaylistSongs(it, maxTracks) }.orEmpty()
            .ifEmpty { fetchPlaylistSongs(browseId, maxTracks) }
    }

    /** Null when the page is not that of an artist. */
    suspend fun fetchArtist(browseId: String): YouTubeArtistPage? = parseArtist(browseArtist(browseId))

    private suspend fun browseArtist(browseId: String): JsonObject = withContext(Dispatchers.IO) {
        val config = getWebConfig()
        post(
            url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
            body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
                put("browseId", browseId)
            },
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            callTimeoutMs = 12_000L,
        )
    }

    private fun topSongsId(root: JsonObject): String? {
        val shelves = mutableListOf<JsonObject>().also { collectObjects(root, "musicShelfRenderer", it) }
        return shelves.firstNotNullOfOrNull { shelf ->
            shelf.obj("title")?.array("runs")?.firstOrNull()
                ?.obj("navigationEndpoint")?.obj("browseEndpoint")?.string("browseId")
        }
    }

    /**
     * The personalized YouTube Music home feed. When connected, YouTube
     * answers with the same shelves the official app shows (recent listens,
     * favourites, related songs); anonymously it returns generic mixes.
     */
    suspend fun fetchHomeSongs(limit: Int = 40): List<YouTubeTrack> = withContext(Dispatchers.IO) {
        val config = getWebConfig()
        val connected = auth.connection.value.isConnected
        suspend fun browse(authenticated: Boolean): JsonObject = post(
            url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
            body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = authenticated))
                put("browseId", HOME_BROWSE_ID)
            },
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            authenticated = authenticated,
            callTimeoutMs = 12_000L,
        )

        val root = runCatching { browse(connected) }
            .recoverCatching { if (connected) browse(false) else throw it }
            .getOrNull()
            ?: return@withContext emptyList()

        val tracks = parseHomeFeedSongs(root).ifEmpty { parseSongRenderers(root) }
        tracks.distinctBy { it.videoId }.filter { it.videoId.isNotBlank() }.take(limit)
    }

    /**
     * YouTube Music public charts (FEmusic_charts) — the anonymous "top
     * tracks" pool behind the Top Tracks generator source.
     */
    suspend fun fetchCharts(limit: Int = 50): List<YouTubeTrack> = withContext(Dispatchers.IO) {
        runCatching {
            val config = getWebConfig()
            val root = post(
                url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
                body = buildJsonObject {
                    put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
                    put("browseId", CHARTS_BROWSE_ID)
                },
                clientName = "WEB_REMIX",
                clientVersion = config.clientVersion,
                visitorData = config.visitorData,
                callTimeoutMs = 12_000L,
            )
            parseSongRenderers(root)
        }.getOrDefault(emptyList())
            .distinctBy { it.videoId }
            .take(limit)
    }

    /**
     * The connected account's listening history (FEmusic_history) for the
     * Recent Tracks generator source. Read-only browsing — playback is
     * never recorded here. Falls back to empty when not connected.
     */
    suspend fun fetchHistory(limit: Int = 50): List<YouTubeTrack> = withContext(Dispatchers.IO) {
        if (!auth.connection.value.isConnected) return@withContext emptyList()
        runCatching {
            val config = getWebConfig()
            val root = post(
                url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
                body = buildJsonObject {
                    put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = true))
                    put("browseId", HISTORY_BROWSE_ID)
                },
                clientName = "WEB_REMIX",
                clientVersion = config.clientVersion,
                visitorData = config.visitorData,
                authenticated = true,
                callTimeoutMs = 12_000L,
            )
            parseSongRenderers(root)
        }.getOrDefault(emptyList())
            .distinctBy { it.videoId }
            .take(limit)
    }

    /**
     * YouTube Music's native radio for a seed videoId
     * (`playlistId = RDAMVM<videoId>` via the `next` endpoint). Works for
     * both authenticated users and guests and returns tracks in YouTube
     * Music order — the Song Radio the generator builds on. [limit] tracks
     * are pulled across at most two continuation pages.
     */
    suspend fun fetchRadio(videoId: String, limit: Int = 35): List<YouTubeTrack> = withContext(Dispatchers.IO) {
        val trimmed = videoId.trim()
        if (trimmed.isBlank()) return@withContext emptyList()
        val config = getWebConfig()
        val connected = auth.connection.value.isConnected

        fun nextBody(playlistId: String, continuation: String?): JsonObject = buildJsonObject {
            put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = connected))
            put("videoId", trimmed)
            put("playlistId", playlistId)
            if (continuation != null) {
                put("continuation", continuation)
            } else {
                put("params", "wAEB")
                put("isAudioOnly", true)
            }
        }

        suspend fun fetch(continuation: String? = null): JsonObject = post(
            url = "$MUSIC_API/next?key=${config.apiKey}&prettyPrint=false",
            body = nextBody("RDAMVM$trimmed", continuation),
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            authenticated = connected,
            callTimeoutMs = 15_000L,
        )

        val collected = mutableListOf<YouTubeTrack>()
        val root = runCatching { fetch() }.getOrNull() ?: return@withContext emptyList()
        collected += parseSongRenderers(root).filter { it.videoId != trimmed }
        // One bounce onto the automix/continuation keeps short radios from
        // starving the pool; more than that would slow generation for a pool
        // the curation step trims anyway.
        if (collected.size < limit) {
            val token = genericContinuationToken(root)
            if (!token.isNullOrBlank()) {
                val page = runCatching { fetch(token) }.getOrNull()
                if (page != null) {
                    collected += parseSongRenderers(page)
                        .filter { it.videoId != trimmed }
                }
            }
        }
        collected.distinctBy { it.videoId }.filter { it.videoId.isNotBlank() }.take(limit)
    }

    /** Title, artist and cover of one song or video. Null when YouTube does not know it. */
    suspend fun fetchTrack(videoId: String): YouTubeTrack? = withContext(Dispatchers.IO) {
        val config = getWebConfig()
        val root = post(
            url = "$MUSIC_API/next?key=${config.apiKey}&prettyPrint=false",
            body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
                put("videoId", videoId)
                put("isAudioOnly", true)
            },
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            callTimeoutMs = 12_000L,
        )
        parseSongRenderers(root).firstOrNull { it.videoId == videoId }
    }

    /** Name and cover of an artist, album or playlist page. */
    suspend fun fetchPage(browseId: String): YouTubeCollection? = withContext(Dispatchers.IO) {
        val config = getWebConfig()
        val connected = auth.connection.value.isConnected
        val root = post(
            url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
            body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = connected))
                put("browseId", browseId)
            },
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            authenticated = connected,
            callTimeoutMs = 12_000L,
        )
        parsePage(browseId, root)
    }

    /** The channel behind `@name`. */
    suspend fun resolveHandle(handle: String): String? = withContext(Dispatchers.IO) {
        val config = getWebConfig()
        val root = post(
            url = "$MUSIC_API/navigation/resolve_url?key=${config.apiKey}&prettyPrint=false",
            body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
                put("url", "$MUSIC_ORIGIN/$handle")
            },
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            callTimeoutMs = 12_000L,
        )
        root.obj("endpoint")?.obj("browseEndpoint")?.string("browseId")
    }

    /**
     * Track list for a youtube music playlist (incl. Mix/My Mix/Radio
     * `RD*` ids and Liked Music which browses as the "VLM" id). Bounded by
     * [maxTracks] with at most a few continuation pages.
     */
    suspend fun fetchPlaylistSongs(playlistId: String, maxTracks: Int = 40): List<YouTubeTrack> =
        withContext(Dispatchers.IO) {
            val rawId = playlistId.trim()
            if (rawId.isBlank()) return@withContext emptyList()
            val predicted = extractPlaylistId(rawId)
            if (predicted.isNullOrBlank()) return@withContext emptyList()

            val browseId = when {
                predicted == "LM" -> "VLM"
                predicted.startsWith("VL") ||
                    predicted.startsWith("RDCLAK") ||
                    predicted.startsWith("FE") ||
                    predicted.startsWith("MPRE") ||
                    predicted.startsWith("UC") -> predicted
                else -> "VL$predicted"
            }

            val config = getWebConfig()
            val connected = auth.connection.value.isConnected

            val root = runCatching {
                post(
                    url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
                    body = buildJsonObject {
                        put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = connected))
                        put("browseId", browseId)
                    },
                    clientName = "WEB_REMIX",
                    clientVersion = config.clientVersion,
                    visitorData = config.visitorData,
                    authenticated = connected,
                    callTimeoutMs = 15_000L,
                )
            }.recoverCatching { rootError ->
                if (predicted.startsWith("RD") || predicted.startsWith("PL")) {
                    // Radio and playlist ids that browse cannot serve still
                    // answer through `next` unauthenticated.
                    lastResortNextPlaylist(browseId, config, 15_000L)
                } else {
                    throw rootError
                }
            }.getOrNull() ?: return@withContext emptyList()

            val songs = LinkedHashMap<String, YouTubeTrack>()
            fun add(tracks: List<YouTubeTrack>): Boolean {
                val before = songs.size
                tracks.forEach { if (it.videoId.isNotBlank()) songs.putIfAbsent(it.videoId, it) }
                return songs.size > before
            }
            add(playlistTrackContainers(root).flatMap(::parseSongRenderers).ifEmpty { parseSongRenderers(root) })

            var token = playlistContinuationToken(root)
            while (songs.size < maxTracks && token != null) {
                val nextPage = runCatching {
                    post(
                        url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
                        body = buildJsonObject {
                            put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = connected))
                            put("continuation", token)
                        },
                        clientName = "WEB_REMIX",
                        clientVersion = config.clientVersion,
                        visitorData = config.visitorData,
                        authenticated = connected,
                        callTimeoutMs = 10_000L,
                    )
                }.getOrNull() ?: break
                if (!add(playlistTrackContainers(nextPage).flatMap(::parseSongRenderers))) break
                token = playlistContinuationToken(nextPage)
            }

            songs.values.take(maxTracks)
        }

    /** Mix playlist summaries surfaced on the home feed (My Mix chips). */
    suspend fun fetchHomeMixes(limit: Int = 4): List<YouTubePlaylistSummary> = withContext(Dispatchers.IO) {
        val config = getWebConfig()
        val connected = auth.connection.value.isConnected
        val root = runCatching {
            post(
                url = "$MUSIC_API/browse?key=${config.apiKey}&prettyPrint=false",
                body = buildJsonObject {
                    put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = connected))
                    put("browseId", HOME_BROWSE_ID)
                },
                clientName = "WEB_REMIX",
                clientVersion = config.clientVersion,
                visitorData = config.visitorData,
                authenticated = connected,
                callTimeoutMs = 12_000L,
            )
        }.getOrNull() ?: return@withContext emptyList()

        parsePlaylistSummaries(root).take(limit)
    }

    /** One home-feed shelf row that points at a mix/playlist. */
    data class YouTubePlaylistSummary(
        val playlistId: String,
        val title: String,
        val artworkUrl: String? = null,
    )

    private fun parsePlaylistSummaries(root: JsonElement): List<YouTubePlaylistSummary> {
        val twoRows = mutableListOf<JsonObject>()
        collectObjects(root, "musicTwoRowItemRenderer", twoRows)
        val summaries = twoRows.mapNotNull { row ->
            val playlistId = row.obj("navigationEndpoint")?.obj("watchEndpoint")?.string("playlistId")
                ?: row.obj("navigationEndpoint")?.obj("watchPlaylistEndpoint")?.string("playlistId")
                ?: return@mapNotNull null
            if (playlistId.isBlank()) return@mapNotNull null
            val title = row.obj("title")?.array("runs")
                ?.joinToString("") { it.asObject()?.string("text").orEmpty() }
                ?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            YouTubePlaylistSummary(playlistId, title, extractArtwork(row))
        }
        // Mix ids (RD*) are what "My Mix" means; RDCLAK5yy editorial mixes and
        // PL* user playlists are read for diversity but never required.
        return summaries.distinctBy { it.playlistId }
    }

    private suspend fun lastResortNextPlaylist(
        playlistId: String,
        config: WebConfig,
        callTimeoutMs: Long,
    ): JsonObject = post(
        url = "$MUSIC_API/next?key=${config.apiKey}&prettyPrint=false",
        body = buildJsonObject {
            put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = false))
            put("playlistId", playlistId)
            put("params", "wAEB")
            put("isAudioOnly", true)
        },
        clientName = "WEB_REMIX",
        clientVersion = config.clientVersion,
        visitorData = config.visitorData,
        callTimeoutMs = callTimeoutMs,
    )

    /** Private pages lack the page description, so their header is the second source. */
    internal fun parsePage(browseId: String, root: JsonObject): YouTubeCollection? {
        val meta = root.obj("microformat")?.obj("microformatDataRenderer")
        val headers = mutableListOf<JsonObject>().also { collectObjects(root, "musicResponsiveHeaderRenderer", it) }
        val title = meta?.string("title")?.takeIf { it.isNotBlank() }
            ?: headers.firstOrNull()?.obj("title")?.runsText()
            ?: return null
        val kind = when {
            browseId.startsWith("UC") -> YouTubeCollection.Kind.ARTIST
            browseId.startsWith("MPRE") -> YouTubeCollection.Kind.ALBUM
            else -> YouTubeCollection.Kind.PLAYLIST
        }
        return YouTubeCollection(
            browseId = browseId,
            title = title,
            subtitle = meta?.string("description").orEmpty(),
            artistName = headers.firstOrNull()?.obj("straplineTextOne")?.runsText()
                .takeIf { kind == YouTubeCollection.Kind.ALBUM },
            artworkUrl = (meta?.obj("thumbnail") ?: headers.firstOrNull()?.obj("thumbnail")
                ?.obj("musicThumbnailRenderer")?.obj("thumbnail"))
                ?.array("thumbnails")?.lastOrNull()?.string("url"),
            kind = kind,
        )
    }

    internal fun parseArtist(root: JsonObject): YouTubeArtistPage? {
        val header = root.obj("header")?.let { it.obj("musicImmersiveHeaderRenderer") ?: it.obj("musicVisualHeaderRenderer") }
            ?: return null
        val subscribe = header.obj("subscriptionButton")?.obj("subscribeButtonRenderer")
        val about = mutableListOf<JsonObject>().also { collectObjects(root, "musicDescriptionShelfRenderer", it) }
            .firstNotNullOfOrNull { it.obj("description")?.runsText() }
        val topSongs = mutableListOf<JsonObject>().also { collectObjects(root, "musicShelfRenderer", it) }
        val carousels = mutableListOf<JsonObject>().also { collectObjects(root, "musicCarouselShelfRenderer", it) }
        return YouTubeArtistPage(
            name = header.obj("title")?.runsText() ?: return null,
            about = about ?: header.obj("description")?.runsText(),
            audience = header.obj("monthlyListenerCount")?.runsText(),
            subscribers = (subscribe?.obj("longSubscriberCountText") ?: subscribe?.obj("subscriberCountText"))?.runsText(),
            artworkUrl = (header.obj("thumbnail") ?: header.obj("foregroundThumbnail"))
                ?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.array("thumbnails")?.lastOrNull()?.string("url")
                ?.replace(Regex("=w\\d+-h\\d+"), "=w1080-h810"),
            topTracks = topSongs.firstOrNull()?.let(::parseSongRows).orEmpty(),
            allSongsId = topSongsId(root),
            shelves = carousels.mapNotNull { carousel ->
                val title = carousel.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")?.obj("title")?.runsText()
                    ?: return@mapNotNull null
                val cards = carousel.array("contents").orEmpty().mapNotNull { it.obj("musicTwoRowItemRenderer") }
                val collections = cards.mapNotNull { card ->
                    val name = card.obj("title") ?: return@mapNotNull null
                    parseCollection(card, name, card.obj("subtitle"), card.obj("navigationEndpoint"))
                }
                // A card that opens a page may also have a play button, which does not make it a video.
                val videos = if (collections.isEmpty()) cards.filter { it.obj("navigationEndpoint")?.obj("watchEndpoint") != null }.mapNotNull(::parseTwoRowSong) else emptyList()
                YouTubeArtistPage.Shelf(title, collections.distinctBy { it.browseId }, videos.distinctBy { it.videoId })
                    .takeIf { collections.isNotEmpty() || videos.isNotEmpty() }
            },
        )
    }

    /** Song lists on a browse page or on one of its continuation pages. */
    private fun playlistTrackContainers(page: JsonElement): List<JsonObject> {
        val playlist = mutableListOf<JsonObject>()
        collectObjects(page, "musicPlaylistShelfRenderer", playlist)
        collectObjects(page, "appendContinuationItemsAction", playlist)
        if (playlist.isNotEmpty()) return playlist
        return mutableListOf<JsonObject>().also { collectObjects(page, "musicShelfRenderer", it) }
    }

    /** Only the list's own token: the page has another one that leads to suggestions. */
    internal fun playlistContinuationToken(page: JsonElement): String? {
        val items = mutableListOf<JsonObject>()
        playlistTrackContainers(page).forEach { collectObjects(it, "continuationItemRenderer", items) }
        return items.firstNotNullOfOrNull { findString(it, "token") }
    }

    private fun genericContinuationToken(page: JsonElement): String? =
        findString(page, "continuation")?.takeIf { it.isNotBlank() }

    /**
     * Strips a watch URL / VL prefix down to the bare playlist id, mirroring
     * LastWave's PlaylistImportManager input handling.
     */
    private fun extractPlaylistId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null
        val explicit = Regex("(?:playlist\\?|&|/)list=([A-Za-z0-9_-]+)\\b")
            .find(trimmed)?.groupValues?.getOrNull(1)
        return explicit ?: trimmed
    }


    suspend fun fetchConnectionIdentity(): String? = withContext(Dispatchers.IO) {
        if (!auth.connection.value.isConnected) return@withContext null
        // The account menu is the authoritative probe: unlike the home feed
        // (which silently falls back to anonymous), it returns null when the
        // session cookies are rejected.
        fetchAccountInfo()?.accountName
    }

    /** Display name / handle / avatar for the connected account. */
    suspend fun fetchAccountInfo(): YoutubeAccountInfo? = withContext(Dispatchers.IO) {
        if (!auth.connection.value.isConnected) return@withContext null
        val config = getWebConfig()
        val root = runCatching {
            post(
                url = "$MUSIC_API/account/account_menu?key=${config.apiKey}&prettyPrint=false",
                body = buildJsonObject {
                    put(
                        "context",
                        context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = true)
                    )
                },
                clientName = "WEB_REMIX",
                clientVersion = config.clientVersion,
                visitorData = config.visitorData,
                authenticated = true,
                callTimeoutMs = 8_000L,
            )
        }.getOrNull() ?: return@withContext null

        val headers = mutableListOf<JsonObject>()
        collectObjects(root, "activeAccountHeaderRenderer", headers)
        val header = headers.firstOrNull() ?: return@withContext null
        val accountName = header.obj("accountName")?.array("runs")?.firstOrNull()
            ?.asObject()?.string("text")?.trim().orEmpty()
        if (accountName.isBlank()) return@withContext null
        YoutubeAccountInfo(
            accountName = accountName,
            channelHandle = header.obj("channelHandle")?.array("runs")?.firstOrNull()
                ?.asObject()?.string("text"),
            photoUrl = header.obj("accountPhoto")?.obj("thumbnails")?.array("thumbnails")
                ?.lastOrNull()?.asObject()?.string("url")
                ?.highResolutionArtwork(),
        )
    }

    // ── The account's own library ───────────────────────────────────────────

    /** The session is not accepted any more. An empty answer would look like an empty library. */
    class SignedOutException : IOException("YouTube session is not signed in")

    /** YouTube understood the request and said no. */
    class RefusedException(message: String) : IOException(message)

    /** Never falls back to an anonymous request, unlike [post]. */
    private suspend fun postSignedIn(endpoint: String, body: JsonObjectBuilder.() -> Unit): JsonObject {
        if (!auth.connection.value.isConnected) throw SignedOutException()
        val config = getWebConfig()
        val root = post(
            url = "$MUSIC_API/$endpoint?key=${config.apiKey}&prettyPrint=false",
            body = buildJsonObject {
                put("context", context("WEB_REMIX", config.clientVersion, config.visitorData, authenticated = true))
                body()
            },
            clientName = "WEB_REMIX",
            clientVersion = config.clientVersion,
            visitorData = config.visitorData,
            authenticated = true,
            callTimeoutMs = 20_000L,
            anonymousFallback = false,
        )
        if (isSignedOut(root)) throw SignedOutException()
        return root
    }

    internal fun isSignedOut(root: JsonObject): Boolean =
        root.obj("responseContext")?.array("serviceTrackingParams").orEmpty()
            .flatMap { it.array("params").orEmpty() }
            .any { it.string("key") == "logged_in" && it.string("value") == "0" }

    /** Own and saved playlists. */
    suspend fun fetchLibraryPlaylists(): List<YouTubePlaylistSummary> {
        val found = LinkedHashMap<String, YouTubePlaylistSummary>()
        var page = postSignedIn("browse") { put("browseId", LIBRARY_PLAYLISTS_BROWSE_ID) }
        for (round in 0 until MAX_LIBRARY_PAGES) {
            val before = found.size
            parseLibraryPlaylists(page).forEach { found.putIfAbsent(it.playlistId, it) }
            if (found.size == before) break
            val items = mutableListOf<JsonObject>()
            collectObjects(page, "continuationItemRenderer", items)
            collectObjects(page, "nextContinuationData", items)
            val token = items.firstNotNullOfOrNull { findString(it, "token") ?: it.string("continuation") } ?: break
            page = postSignedIn("browse") { put("continuation", token) }
        }
        return found.values.toList()
    }

    internal fun parseLibraryPlaylists(root: JsonElement): List<YouTubePlaylistSummary> {
        val rows = mutableListOf<JsonObject>().also { collectObjects(root, "musicTwoRowItemRenderer", it) }
        return rows.mapNotNull { row ->
            val browseId = row.obj("navigationEndpoint")?.obj("browseEndpoint")?.string("browseId")
                ?.takeIf { it.startsWith("VL") } ?: return@mapNotNull null
            val title = row.obj("title")?.runsText()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            YouTubePlaylistSummary(browseId.removePrefix("VL"), title, extractArtwork(row))
        }
    }

    /** A playlist of the account, or its likes ("LM"), with what is needed to change it. */
    suspend fun fetchOwnPlaylist(playlistId: String): OwnPlaylist {
        val pages = mutableListOf(postSignedIn("browse") { put("browseId", "VL$playlistId") })
        var token = playlistContinuationToken(pages.last())
        val seen = HashSet<String>()
        while (token != null && pages.size < MAX_OWN_PLAYLIST_PAGES && seen.add(token)) {
            val next: String = token
            pages += postSignedIn("browse") { put("continuation", next) }
            token = playlistContinuationToken(pages.last())
        }
        return parseOwnPlaylist(pages, hasMore = token != null)
    }

    internal fun parseOwnPlaylist(pages: List<JsonObject>, hasMore: Boolean): OwnPlaylist {
        // Not playlistTrackContainers: an empty playlist shows a shelf of suggestions instead.
        val shelves = mutableListOf<JsonObject>()
        pages.forEach {
            collectObjects(it, "musicPlaylistShelfRenderer", shelves)
            collectObjects(it, "appendContinuationItemsAction", shelves)
        }
        val tracks = shelves.flatMap(::parseSongRenderers).filter { it.videoId.isNotBlank() }.distinctBy { it.videoId }
        val items = mutableListOf<JsonObject>().also { list -> shelves.forEach { collectObjects(it, "playlistItemData", list) } }
        val otherPaging = mutableListOf<JsonObject>()
        shelves.forEach { collectObjects(it, "nextContinuationData", otherPaging) }
        val noSongs = mutableListOf<JsonObject>().also { collectObjects(pages.first(), "messageRenderer", it) }
        val editable = mutableListOf<JsonObject>()
        collectObjects(pages.first(), "musicEditablePlaylistDetailHeaderRenderer", editable)
        return OwnPlaylist(
            tracks = tracks,
            videoIds = tracks.mapTo(LinkedHashSet()) { it.videoId } + items.mapNotNull { it.string("videoId") },
            setVideoIds = items.mapNotNull { item ->
                val video = item.string("videoId") ?: return@mapNotNull null
                item.string("playlistSetVideoId")?.let { video to it }
            }.toMap(),
            isComplete = !hasMore && otherPaging.isEmpty() && (shelves.isNotEmpty() || noSongs.isNotEmpty()),
            isEditable = editable.isNotEmpty(),
        )
    }

    suspend fun rate(videoId: String, liked: Boolean) {
        postSignedIn(if (liked) "like/like" else "like/removelike") {
            put("target", buildJsonObject { put("videoId", videoId) })
        }
    }

    /** Creates a private playlist and returns its id. */
    suspend fun createPlaylist(title: String, videoIds: List<String>): String? = postSignedIn("playlist/create") {
        // YouTube does not accept these two in a title.
        put("title", title.filterNot { it == '<' || it == '>' }.ifBlank { "PixelPlayer" }.take(150))
        put("privacyStatus", "PRIVATE")
        put("videoIds", JsonArray(videoIds.map(::JsonPrimitive)))
    }.string("playlistId")

    suspend fun addToPlaylist(playlistId: String, videoIds: List<String>) = editPlaylist(
        playlistId,
        videoIds.map { video ->
            buildJsonObject {
                put("action", "ACTION_ADD_VIDEO")
                put("addedVideoId", video)
                put("dedupeOption", "DEDUPE_OPTION_SKIP")
            }
        },
    )

    /** [setVideoIds] by video id, from [fetchOwnPlaylist]. */
    suspend fun removeFromPlaylist(playlistId: String, setVideoIds: Map<String, String>) = editPlaylist(
        playlistId,
        setVideoIds.map { (video, setVideo) ->
            buildJsonObject {
                put("action", "ACTION_REMOVE_VIDEO")
                put("removedVideoId", video)
                put("setVideoId", setVideo)
            }
        },
    )

    private suspend fun editPlaylist(playlistId: String, actions: List<JsonObject>) {
        val status = postSignedIn("browse/edit_playlist") {
            put("playlistId", playlistId)
            put("actions", JsonArray(actions))
        }.string("status")
        if (status != "STATUS_SUCCEEDED") throw RefusedException("Playlist edit: $status")
    }

    /** Puts a song into the account's history, the way the web player reports a play. */
    suspend fun reportPlayed(videoId: String) = withContext(Dispatchers.IO) {
        val account = auth.connection.value
        val root = postSignedIn("player") {
            put("videoId", videoId)
            put("playbackContext", buildJsonObject {
                put("contentPlaybackContext", buildJsonObject {
                    put("signatureTimestamp", System.currentTimeMillis() / 86_400_000L - 1)
                })
            })
        }
        val address = root.obj("playbackTracking")?.obj("videostatsPlaybackUrl")?.string("baseUrl")
            ?.replace("s.youtube.com", "music.youtube.com")?.toHttpUrlOrNull()
            ?.takeIf { it.host == "music.youtube.com" || it.host.endsWith(".youtube.com") }
            ?: throw RefusedException("No playback address")
        val nonce = (1..16).map { NONCE_LETTERS.random() }.joinToString("")
        val request = Request.Builder()
            .url(
                address.newBuilder()
                    .setQueryParameter("ver", "2")
                    .setQueryParameter("c", "WEB_REMIX")
                    .setQueryParameter("cpn", nonce)
                    .build()
            )
            .header("User-Agent", WEB_USER_AGENT)
            .header("Origin", MUSIC_ORIGIN)
            .apply {
                auth.cookieHeaderValue(account)?.let { header("Cookie", it) }
                auth.authorizationHeaderValue(account = account)?.let { header("Authorization", it) }
            }
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RefusedException("History HTTP ${response.code}")
        }
    }

    // ── Transport ───────────────────────────────────────────────────────────

    private suspend fun getWebConfig(): WebConfig {
        webConfig?.takeIf { it.hasRealVisitorData() }?.let { return it }
        return configMutex.withLock {
            webConfig?.takeIf { it.hasRealVisitorData() }?.let { return@withLock it }
            val now = System.currentTimeMillis()
            if (webConfig == null || now - lastConfigAttemptMs >= CONFIG_RETRY_COOLDOWN_MS) {
                lastConfigAttemptMs = now
                val fetched = runCatching { fetchWebConfig() }.getOrNull()
                if (fetched != null) webConfig = fetched
            }
            webConfig ?: WebConfig(FALLBACK_WEB_KEY, FALLBACK_WEB_VERSION, null)
        }
    }

    private suspend fun fetchWebConfig(): WebConfig = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$MUSIC_ORIGIN/")
            .header("User-Agent", WEB_USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cookie", "SOCS=CAESEwgDEgk2ODE4NDk5NzAaAmVuIAEaBgiA_LyaBg; CONSENT=YES+cb.20210328-17-p0.en+FX+999")
            .build()
        val call = http.newCall(request).apply {
            timeout().timeout(6, TimeUnit.SECONDS)
        }
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("YouTube Music config HTTP ${response.code}")
            val html = response.body?.string().orEmpty()
            WebConfig(
                apiKey = findConfig(html, "INNERTUBE_API_KEY") ?: FALLBACK_WEB_KEY,
                clientVersion = findConfig(html, "INNERTUBE_CONTEXT_CLIENT_VERSION") ?: FALLBACK_WEB_VERSION,
                visitorData = findConfig(html, "VISITOR_DATA") ?: findConfig(html, "EOM_VISITOR_DATA"),
            )
        }
    }

    private fun findConfig(html: String, key: String): String? {
        if (html.isBlank()) return null
        return Regex("\\\"$key\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace("\\u003d", "=")
            ?.replace("\\x3d", "=")
            ?.replace("\\/", "/")
    }

    private suspend fun post(
        url: String,
        body: JsonObject,
        clientName: String,
        clientVersion: String,
        visitorData: String? = null,
        authenticated: Boolean = false,
        callTimeoutMs: Long? = null,
        anonymousFallback: Boolean = true,
    ): JsonObject = withContext(Dispatchers.IO) {
        val account = auth.connection.value
        val useAuth = authenticated && account.isConnected
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("User-Agent", WEB_USER_AGENT)
            .header("Origin", MUSIC_ORIGIN)
            .header("X-Origin", MUSIC_ORIGIN)
            .header("Referer", "$MUSIC_ORIGIN/")
            .header("X-Goog-Api-Format-Version", "1")
            .header("X-YouTube-Client-Name", CLIENT_IDS[clientName] ?: clientName)
            .header("X-YouTube-Client-Version", clientVersion)
            .header("Accept-Language", acceptLanguage())
            .apply {
                if (!visitorData.isNullOrBlank()) header("X-Goog-Visitor-Id", visitorData)
                if (useAuth) {
                    auth.cookieHeaderValue(account)?.let { header("Cookie", it) }
                    auth.authorizationHeaderValue(account = account)?.let { header("Authorization", it) }
                }
            }
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))

        val call = http.newCall(builder.build()).apply {
            callTimeoutMs?.let { timeout().timeout(it, TimeUnit.MILLISECONDS) }
        }
        call.execute().use { response ->
            if (!response.isSuccessful) {
                if (useAuth && (response.code == 401 || response.code == 403)) {
                    if (!anonymousFallback) {
                        throw if (response.code == 401) SignedOutException() else RefusedException("HTTP 403")
                    }
                    // Session expired mid-flight: fall back to anonymous once.
                    return@withContext post(
                        url = url,
                        body = body,
                        clientName = clientName,
                        clientVersion = clientVersion,
                        visitorData = visitorData,
                        authenticated = false,
                        callTimeoutMs = callTimeoutMs,
                    )
                }
                if (!anonymousFallback && response.code in 400..499 && response.code != 429) {
                    throw RefusedException("HTTP ${response.code}")
                }
                throw IOException("InnerTube HTTP ${response.code}")
            }
            val text = response.body?.string().orEmpty()
            runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw IOException("Invalid InnerTube response", it) }
        }
    }

    private fun context(
        name: String,
        version: String,
        visitorData: String?,
        authenticated: Boolean,
    ): JsonObject = buildJsonObject {
        put("client", buildJsonObject {
            put("clientName", name)
            put("clientVersion", version)
            put("hl", Locale.getDefault().language.ifBlank { "en" })
            put("gl", Locale.getDefault().country.takeIf { it.length == 2 } ?: "US")
            if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
        })
        if (authenticated) {
            auth.connection.value.cookies["LOGIN_INFO"]?.let {
                put("user", buildJsonObject {
                    put("lockedSafetyMode", false)
                })
            }
        }
    }

    private fun acceptLanguage(): String {
        val locale = Locale.getDefault()
        val language = locale.language.ifBlank { "en" }
        val country = locale.country.takeIf { it.length == 2 } ?: "US"
        return "$language-$country,$language;q=0.9,en;q=0.8"
    }

    // ── Parsing ─────────────────────────────────────────────────────────────

    private fun parseSongRenderers(root: JsonElement): List<YouTubeTrack> {
        val songs = mutableListOf<YouTubeTrack>()

        val cards = mutableListOf<JsonObject>()
        collectObjects(root, "musicCardShelfRenderer", cards)
        songs += cards.mapNotNull(::parseCardShelfSong)

        val rows = mutableListOf<JsonObject>()
        collectObjects(root, "musicResponsiveListItemRenderer", rows)
        songs += rows.mapNotNull(::parseSong)

        val queueRows = mutableListOf<JsonObject>()
        collectObjects(root, "playlistPanelVideoRenderer", queueRows)
        songs += queueRows.mapNotNull(::parsePlaylistPanelSong)

        if (songs.isEmpty()) {
            val videos = mutableListOf<JsonObject>()
            collectObjects(root, "videoRenderer", videos)
            collectObjects(root, "compactVideoRenderer", videos)
            songs += videos.mapNotNull(::parseVideoRenderer)
        }
        return songs.distinctBy { it.videoId }.filter { it.videoId.isNotBlank() }
    }

    private fun parseHomeFeedSongs(root: JsonElement): List<YouTubeTrack> {
        val rows = mutableListOf<JsonObject>()
        collectObjects(root, "musicResponsiveListItemRenderer", rows)
        val songs = rows.mapNotNull(::parseSong).toMutableList()

        // Home shelves also surface songs as two-row cards (single tracks,
        // mixes, "start radio" tiles) and as the hero card shelf. Parsing all
        // three shapes keeps "Your Mix" populated when the feed's first
        // carousel is album artwork rather than a track list.
        val cards = mutableListOf<JsonObject>()
        collectObjects(root, "musicCardShelfRenderer", cards)
        songs += cards.mapNotNull(::parseCardShelfSong)

        val twoRowCards = mutableListOf<JsonObject>()
        collectObjects(root, "musicTwoRowItemRenderer", twoRowCards)
        songs += twoRowCards.mapNotNull(::parseTwoRowSong)

        val queueRows = mutableListOf<JsonObject>()
        collectObjects(root, "playlistPanelVideoRenderer", queueRows)
        songs += queueRows.mapNotNull(::parsePlaylistPanelSong)

        return songs.distinctBy { it.videoId }.filter { it.videoId.isNotBlank() }
    }

    /** Only rows that play: an album or artist row also carries a video id somewhere inside. */
    internal fun parseSongRows(root: JsonObject): List<YouTubeTrack> {
        val rows = mutableListOf<JsonObject>()
        collectObjects(root, "musicResponsiveListItemRenderer", rows)
        return rows.filter { it.obj("navigationEndpoint")?.obj("browseEndpoint") == null }
            .mapNotNull(::parseSong)
            .distinctBy { it.videoId }
            .filter { it.videoId.isNotBlank() }
    }

    internal fun sharesWord(query: String, title: String): Boolean {
        val words = SearchMatcher.normalize(title).split(' ')
        return SearchMatcher.normalize(query).split(' ').any { typed ->
            typed.length > 2 && words.any { it.startsWith(typed) }
        }
    }

    internal fun parseCollections(root: JsonObject): List<YouTubeCollection> {
        val cards = mutableListOf<JsonObject>()
        collectObjects(root, "musicCardShelfRenderer", cards)
        val top = cards.mapNotNull { card ->
            val title = card.obj("title") ?: return@mapNotNull null
            parseCollection(card, title, card.obj("subtitle"), title.array("runs")?.firstOrNull()?.obj("navigationEndpoint"))
        }
        val rows = mutableListOf<JsonObject>()
        collectObjects(root, "musicResponsiveListItemRenderer", rows)
        return (top + rows.mapNotNull { row ->
            val columns = row.array("flexColumns").orEmpty().mapNotNull {
                it.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")
            }
            val title = columns.firstOrNull() ?: return@mapNotNull null
            parseCollection(row, title, columns.getOrNull(1), row.obj("navigationEndpoint"))
        }).distinctBy { it.browseId }
    }

    /** Null for podcasts, profiles and anything else that has no songs to play. */
    private fun parseCollection(
        renderer: JsonObject,
        title: JsonObject,
        subtitle: JsonObject?,
        navigation: JsonObject?,
    ): YouTubeCollection? {
        val browse = navigation?.obj("browseEndpoint") ?: return null
        val kind = when (
            browse.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")?.string("pageType")
        ) {
            "MUSIC_PAGE_TYPE_ALBUM" -> YouTubeCollection.Kind.ALBUM
            "MUSIC_PAGE_TYPE_ARTIST" -> YouTubeCollection.Kind.ARTIST
            "MUSIC_PAGE_TYPE_PLAYLIST" -> YouTubeCollection.Kind.PLAYLIST
            else -> return null
        }
        val name = title.runsText() ?: return null
        val artist = subtitle?.array("runs").orEmpty().firstOrNull { run ->
            run.obj("navigationEndpoint")?.obj("browseEndpoint")?.string("browseId")?.startsWith("UC") == true
        }?.string("text")
        return YouTubeCollection(
            browseId = browse.string("browseId") ?: return null,
            title = name,
            subtitle = subtitle?.runsText().orEmpty(),
            artistName = if (kind == YouTubeCollection.Kind.ARTIST) name else artist,
            artworkUrl = extractArtwork(renderer),
            kind = kind,
        )
    }

    private class Credits(val artists: List<YouTubeArtistCredit>, val album: String?, val albumBrowseId: String?)

    /** The runs of a subtitle that link to an artist or album page. */
    private fun creditsOf(runs: List<JsonObject>): Credits {
        val links = runs.mapNotNull { run ->
            val id = run.obj("navigationEndpoint")?.obj("browseEndpoint")?.string("browseId") ?: return@mapNotNull null
            val text = run.string("text")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            id to text
        }
        val album = links.firstOrNull { it.first.startsWith("MPRE") }
        return Credits(
            artists = links.filter { it.first.startsWith("UC") }.distinctBy { it.first }
                .map { YouTubeArtistCredit(name = it.second, browseId = it.first) },
            album = album?.second,
            albumBrowseId = album?.first,
        )
    }

    private fun partsOf(runs: List<JsonObject>): List<String> =
        runs.joinToString("") { it.string("text").orEmpty() }.split('•').map(String::trim).filter(String::isNotEmpty)

    /** What a list row says under its title, one entry for each fact. */
    private fun partsOf(row: JsonObject): List<String> = row.array("flexColumns").orEmpty().drop(1).flatMap { column ->
        partsOf(
            column.asObject()?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.array("runs")
                ?.mapNotNull { it.asObject() }.orEmpty(),
        )
    }

    /** Some visitors get rows whose text has no links. The row's menu still has them. */
    private fun Credits.orFromMenu(renderer: JsonObject, parts: List<String> = partsOf(renderer)): Credits {
        if (artists.isNotEmpty() && albumBrowseId != null) return this
        val pages = renderer.obj("menu")?.obj("menuRenderer")?.array("items").orEmpty().mapNotNull {
            it.asObject()?.obj("menuNavigationItemRenderer")?.obj("navigationEndpoint")?.obj("browseEndpoint")?.string("browseId")
        }
        val artistAt = parts.indexOfFirst { it.isLikelyArtist() }
        val artistName = parts.getOrNull(artistAt)
        val albumId = pages.firstOrNull { it.startsWith("MPRE") }
        // The album follows the artist, and the length follows the album.
        val albumName = parts.getOrNull(artistAt + 1)?.takeIf { artistAt >= 0 && it.isNotEmpty() && (':' !in it || parseDuration(it) == null) }
        val artistIds = pages.filter { it.startsWith("UC") }.distinct()
        return Credits(
            // A menu with several artists does not say which is which.
            artists = artists.ifEmpty {
                if (artistName != null && artistIds.size == 1) listOf(YouTubeArtistCredit(artistName, artistIds.single())) else emptyList()
            },
            album = album ?: albumName.takeIf { albumId != null },
            albumBrowseId = albumBrowseId ?: albumId.takeIf { albumName != null },
        )
    }

    private fun parseSong(renderer: JsonObject): YouTubeTrack? {
        val videoId = directWatchVideoId(renderer)
            ?: findString(renderer, "videoId")
            ?: return null
        val columns = renderer.array("flexColumns")
        val titleRuns = columns?.getOrNull(0)?.asObject()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.array("runs")
        val title = titleRuns?.joinToString("") { it.asObject()?.string("text").orEmpty() }
            ?.trim()?.takeIf { it.isNotBlank() }
            ?: columns?.getOrNull(0)?.asObject()
                ?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")
                ?.string("simpleText")?.trim()?.takeIf { it.isNotBlank() }
            ?: renderer.obj("title")?.array("runs")
                ?.joinToString("") { it.asObject()?.string("text").orEmpty() }
                ?.trim()?.takeIf { it.isNotBlank() }
            ?: renderer.obj("title")?.string("simpleText")?.trim()?.takeIf { it.isNotBlank() }
            ?: return null

        val detailRuns = (1 until (columns?.size ?: 0)).flatMap { index ->
            columns?.getOrNull(index)?.asObject()
                ?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.array("runs")
                ?.mapNotNull { it.asObject() }.orEmpty()
        }
        val fixedRuns = renderer.array("fixedColumns")?.flatMap { column ->
            column.asObject()?.obj("musicResponsiveListItemFixedColumnRenderer")?.obj("text")
                ?.array("runs")?.mapNotNull { it.asObject() }.orEmpty()
        }.orEmpty()
        val allDetails = detailRuns + fixedRuns +
            renderer.obj("subtitle")?.array("runs")?.mapNotNull { it.asObject() }.orEmpty()

        val credits = creditsOf(allDetails).orFromMenu(renderer)
        val artist = credits.artists.firstOrNull()?.name
            ?: allDetails.mapNotNull { it.string("text") }.firstOrNull { it.isLikelyArtist() }
            ?: "Unknown artist"
        val duration = allDetails.mapNotNull { it.string("text") }
            .filter { ':' in it }.firstNotNullOfOrNull(::parseDuration)
            ?: renderer.string("lengthSeconds")?.toIntOrNull()
        return YouTubeTrack(
            videoId, title, artist, credits.album, extractArtwork(renderer), duration, credits.artists, credits.albumBrowseId,
        )
    }

    private fun parseCardShelfSong(renderer: JsonObject): YouTubeTrack? {
        val videoId = directWatchVideoId(renderer)
            ?: renderer.obj("title")?.array("runs")?.firstOrNull()?.asObject()
                ?.obj("navigationEndpoint")?.obj("watchEndpoint")?.string("videoId")
            ?: renderer.obj("onTap")?.obj("watchEndpoint")?.string("videoId")
            ?: findString(renderer, "videoId")
            ?: return null
        val title = renderer.obj("title")?.array("runs")
            ?.joinToString("") { it.asObject()?.string("text").orEmpty() }
            ?.trim()?.takeIf { it.isNotBlank() }
            ?: renderer.obj("title")?.string("simpleText")?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val details = renderer.obj("subtitle")?.array("runs")?.mapNotNull { it.asObject() }.orEmpty()
        val credits = creditsOf(details).orFromMenu(renderer, partsOf(details))
        val artist = credits.artists.firstOrNull()?.name
            ?: details.mapNotNull { it.string("text") }.firstOrNull { it.isLikelyArtist() }
            ?: "Unknown artist"
        val duration = details.mapNotNull { it.string("text") }.filter { ':' in it }.firstNotNullOfOrNull(::parseDuration)
        return YouTubeTrack(
            videoId, title, artist, credits.album, extractArtwork(renderer), duration, credits.artists, credits.albumBrowseId,
        )
    }

    private fun parseTwoRowSong(renderer: JsonObject): YouTubeTrack? {
        val titleRuns = renderer.obj("title")?.array("runs")
        val videoId = directWatchVideoId(renderer)
            ?: titleRuns?.firstOrNull()?.asObject()
                ?.obj("navigationEndpoint")?.obj("watchEndpoint")?.string("videoId")
            ?: return null
        val title = titleRuns?.joinToString("") { it.asObject()?.string("text").orEmpty() }
            ?.trim()?.takeIf { it.isNotBlank() }
            ?: renderer.obj("title")?.string("simpleText")?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val details = renderer.obj("subtitle")?.array("runs")?.mapNotNull { it.asObject() }.orEmpty()
        val credits = creditsOf(details).orFromMenu(renderer, partsOf(details))
        val artist = credits.artists.firstOrNull()?.name
            ?: details.mapNotNull { it.string("text") }.firstOrNull { it.isLikelyArtist() }
            ?: "Unknown artist"
        val duration = details.mapNotNull { it.string("text") }.filter { ':' in it }.firstNotNullOfOrNull(::parseDuration)
        return YouTubeTrack(
            videoId, title, artist, credits.album, extractArtwork(renderer), duration, credits.artists, credits.albumBrowseId,
        )
    }

    private fun parsePlaylistPanelSong(renderer: JsonObject): YouTubeTrack? {
        val videoId = renderer.string("videoId") ?: return null
        val title = renderer.obj("title")?.string("simpleText")
            ?: renderer.obj("title")?.array("runs")
                ?.joinToString("") { it.asObject()?.string("text").orEmpty() }
                ?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val credits = creditsOf(renderer.obj("longBylineText")?.array("runs")?.mapNotNull { it.asObject() }.orEmpty())
            .let { it.orFromMenu(renderer, partsOf(renderer.obj("longBylineText")?.array("runs")?.mapNotNull { run -> run.asObject() }.orEmpty())) }
        val artist = credits.artists.firstOrNull()?.name
            ?: renderer.obj("longBylineText")?.array("runs")?.firstOrNull()?.asObject()?.string("text")
            ?: renderer.obj("shortBylineText")?.array("runs")
                ?.firstOrNull()?.asObject()?.string("text")
            ?: "Unknown artist"
        val duration = lengthOf(renderer)
            ?: renderer.string("lengthSeconds")?.toIntOrNull()
        return YouTubeTrack(
            videoId, title, artist, credits.album, extractArtwork(renderer), duration, credits.artists, credits.albumBrowseId,
        )
    }

    private fun parseVideoRenderer(renderer: JsonObject): YouTubeTrack? {
        val videoId = renderer.string("videoId") ?: return null
        val title = renderer.obj("title")?.array("runs")
            ?.joinToString("") { it.asObject()?.string("text").orEmpty() }?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: renderer.obj("title")?.string("simpleText")?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val artist = renderer.obj("ownerText")?.array("runs")?.firstOrNull()?.asObject()?.string("text")
            ?: renderer.obj("shortBylineText")?.array("runs")?.firstOrNull()?.asObject()?.string("text")
            ?: "Unknown artist"
        val duration = lengthOf(renderer)
            ?: renderer.string("lengthSeconds")?.toIntOrNull()
        return YouTubeTrack(videoId, title, artist, null, extractArtwork(renderer), duration)
    }

    private fun directWatchVideoId(renderer: JsonObject): String? =
        renderer.obj("playlistItemData")?.string("videoId")
            ?: renderer.obj("navigationEndpoint")?.obj("watchEndpoint")?.string("videoId")
            ?: (renderer.obj("overlay") ?: renderer.obj("thumbnailOverlay"))
                ?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")?.obj("watchEndpoint")?.string("videoId")
            ?: renderer.obj("onTap")?.obj("watchEndpoint")?.string("videoId")
            ?: renderer.array("flexColumns")?.firstOrNull()?.asObject()
                ?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")
                ?.array("runs")?.firstOrNull()?.asObject()
                ?.obj("navigationEndpoint")?.obj("watchEndpoint")?.string("videoId")
            ?: renderer.obj("doubleTapCommand")?.obj("watchEndpoint")?.string("videoId")

    private fun extractArtwork(renderer: JsonObject): String? {
        val thumbnails = renderer.obj("thumbnail")?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")?.array("thumbnails")
            ?: renderer.obj("thumbnail")?.obj("croppedSquareThumbnailRenderer")
                ?.obj("thumbnail")?.array("thumbnails")
            ?: renderer.obj("thumbnail")?.array("thumbnails")
            ?: renderer.obj("thumbnailRenderer")?.obj("musicThumbnailRenderer")
                ?.obj("thumbnail")?.array("thumbnails")
        return thumbnails?.lastOrNull()?.asObject()?.string("url")?.highResolutionArtwork()
    }

    private fun lengthOf(renderer: JsonObject): Int? {
        val length = renderer.obj("lengthText") ?: return null
        val text = length.string("simpleText") ?: length.array("runs")?.joinToString("") { it.asObject()?.string("text").orEmpty() }
        return text?.let(::parseDuration)
    }

    private fun parseDuration(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (':' !in text) return text.toIntOrNull()
        val parts = text.split(':').mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    private data class WebConfig(
        val apiKey: String,
        val clientVersion: String,
        val visitorData: String?,
    ) {
        fun hasRealVisitorData(): Boolean = !visitorData.isNullOrBlank()
    }

    private companion object {
        const val MUSIC_ORIGIN = "https://music.youtube.com"
        const val MUSIC_API = "$MUSIC_ORIGIN/youtubei/v1"
        const val HOME_BROWSE_ID = "FEmusic_home"
        const val HISTORY_BROWSE_ID = "FEmusic_history"
        const val LIBRARY_PLAYLISTS_BROWSE_ID = "FEmusic_liked_playlists"
        const val MAX_LIBRARY_PAGES = 20
        const val MAX_OWN_PLAYLIST_PAGES = 60
        val NONCE_LETTERS = ('a'..'z') + ('A'..'Z') + ('0'..'9')
        const val CHARTS_BROWSE_ID = "FEmusic_charts"
        /** Bounded: exists only to cap a pathological continuation loop. */
        const val SONG_SEARCH_FILTER = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
        const val ALBUM_SEARCH_FILTER = "EgWKAQIYAWoKEAkQChAFEAMQBA=="
        const val ARTIST_SEARCH_FILTER = "EgWKAQIgAWoKEAkQChAFEAMQBA=="
        const val COMMUNITY_PLAYLIST_SEARCH_FILTER = "EgeKAQQoAEABagoQAxAEEAoQCRAF"
        const val FEATURED_PLAYLIST_SEARCH_FILTER = "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ="
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
        const val FALLBACK_WEB_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
        const val FALLBACK_WEB_VERSION = "1.20260707.12.00"
        const val CONFIG_RETRY_COOLDOWN_MS = 30_000L
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val CLIENT_IDS = mapOf("WEB_REMIX" to "67", "WEB" to "1")
    }
}

/** Views, plays and lengths, which stand where the artist does in some rows. */
private val COUNTED = Regex(""" views|^\d[\d.,]*\s?[KMB]? plays?$|^\d+(:\d\d)+$""", RegexOption.IGNORE_CASE)

internal fun String.isLikelyArtist(): Boolean {
    val value = trim()
    if (value.none(Char::isLetterOrDigit) || value.length > 80) return false
    if (value.all { it.isDigit() } || COUNTED.containsMatchIn(value)) return false
    val lower = value.lowercase()
    return lower !in setOf("song", "video", "album", "single", "ep", "playlist")
}

private fun String.highResolutionArtwork(): String {
    var url = this
    if (url.startsWith("//")) url = "https:$url"
    url = url.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")
    url = url.replace(Regex("=s\\d+(-c)?$"), "=s544")
    return url
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.runsText(): String? = array("runs")
    ?.joinToString("") { it.string("text").orEmpty() }?.trim()?.takeIf { it.isNotEmpty() }
private fun JsonElement.asObject(): JsonObject? = this as? JsonObject
private fun JsonElement.obj(key: String): JsonObject? = (this as? JsonObject)?.obj(key)
private fun JsonElement.array(key: String): JsonArray? = (this as? JsonObject)?.array(key)
private fun JsonElement.string(key: String): String? = (this as? JsonObject)?.string(key)

private fun collectObjects(element: JsonElement, key: String, output: MutableList<JsonObject>) {
    when (element) {
        is JsonObject -> element.forEach { (name, child) ->
            if (name == key && child is JsonObject) output += child
            collectObjects(child, key, output)
        }
        is JsonArray -> element.forEach { collectObjects(it, key, output) }
        else -> Unit
    }
}

private fun findString(element: JsonElement, key: String): String? {
    when (element) {
        is JsonObject -> {
            (element[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
            element.values.forEach { child -> findString(child, key)?.let { return it } }
        }
        is JsonArray -> element.forEach { child -> findString(child, key)?.let { return it } }
        else -> Unit
    }
    return null
}
