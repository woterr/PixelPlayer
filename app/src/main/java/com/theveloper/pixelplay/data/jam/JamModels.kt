package com.theveloper.pixelplay.data.jam

import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.longOrNull

enum class JamMode(val wire: String) {
    COLLABORATIVE("collaborative"),
    HOST_ONLY("host_only");

    companion object {
        fun fromWire(value: String?): JamMode =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: COLLABORATIVE
    }
}

enum class JamLyricsQuality(val rank: Int) {
    PLAIN(0),
    LINE(1),
    WORD_ESTIMATED(2),
    WORD(3);

    companion object {
        fun fromWire(value: String?): JamLyricsQuality =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: LINE
    }
}

@Serializable
data class JamTrackRef(
    val key: String = "",
    val provider: String = "youtube",
    val providerId: String? = null,
    val youtubeId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
) {
    fun normalized(): JamTrackRef = copy(key = JamTrackKeys.of(this))
}

object JamTrackKeys {
    fun of(ref: JamTrackRef): String {
        if (!ref.youtubeId.isNullOrBlank()) return "yt:${ref.youtubeId}"
        val raw = ref.providerId?.takeIf { it.isNotBlank() } ?: "${ref.title}|${ref.artist}"
        return "${ref.provider}:${encode(raw)}"
    }

    fun of(provider: String, providerId: String): String = "$provider:${encode(providerId)}"

    private fun encode(raw: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(Charsets.UTF_8))
}

@Serializable
data class JamPlayback(
    val track: JamTrackRef? = null,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val updatedAt: Long = 0L,
    val updatedBy: String = "",
    val version: Long = 0L,
)

@Serializable
data class JamMember(
    val uid: String = "",
    val name: String = "Listener",
    val joinedAt: Long = 0L,
    val isHost: Boolean = false,
    val isCoHost: Boolean = false,
)

@Serializable
data class JamQueueItem(
    val itemId: String = "",
    val track: JamTrackRef = JamTrackRef(),
    val addedBy: String = "",
    val addedAt: Long = 0L,
    val playNext: Boolean = false,
)

@Serializable
data class JamLyrics(
    val lrc: String = "",
    val quality: String = JamLyricsQuality.LINE.name,
    val updatedAt: Long = 0L,
    val updatedBy: String = "",
) {
    fun qualityEnum(): JamLyricsQuality = JamLyricsQuality.fromWire(quality)
}

@Serializable
data class JamRoom(
    val roomId: String = "",
    val code: String = "",
    val hostUid: String = "",
    val coHostUid: String = "",
    val mode: String = JamMode.COLLABORATIVE.wire,
    val name: String = "Pixel Jam",
    val createdAt: Long = 0L,
    val expiresAt: Long = 0L,
    val hostOnline: Boolean = true,
    val members: Map<String, JamMember> = emptyMap(),
    val playback: JamPlayback = JamPlayback(),
    val queue: Map<String, JamQueueItem> = emptyMap(),
    val currentItemId: String? = null,
    val lyrics: Map<String, JamLyrics> = emptyMap(),
) {
    fun modeEnum(): JamMode = JamMode.fromWire(mode)

    fun queueList(): List<JamQueueItem> = queue.values.sortedBy { it.addedAt }

    fun toSession(myUid: String): JamSession {
        val host = myUid.isNotBlank() && hostUid == myUid
        val coHost = myUid.isNotBlank() && coHostUid == myUid
        val orderedQueue = queueList()
        val current = currentItemId?.let { queue[it] }
            ?: orderedQueue.firstOrNull { it.track.key == playback.track?.key }
        return JamSession(
            room = this,
            myUid = myUid,
            isHost = host,
            isCoHost = coHost,
            mode = modeEnum(),
            members = members.values.sortedWith(
                compareByDescending<JamMember> { it.isHost }
                    .thenByDescending { it.isCoHost }
                    .thenBy { it.joinedAt }
            ),
            queue = orderedQueue,
            playback = playback,
            currentItem = current,
            currentLyrics = playback.track?.key?.let { lyrics[it] },
        )
    }
}

data class JamSession(
    val room: JamRoom,
    val myUid: String,
    val isHost: Boolean,
    val isCoHost: Boolean,
    val mode: JamMode,
    val members: List<JamMember>,
    val queue: List<JamQueueItem>,
    val playback: JamPlayback,
    val currentItem: JamQueueItem?,
    val currentLyrics: JamLyrics?,
) {
    val isController: Boolean = isHost || mode == JamMode.COLLABORATIVE
    val code: String get() = room.code
    val participantCount: Int get() = members.size
}

sealed interface JamConnectionState {
    data object Idle : JamConnectionState
    data object Connecting : JamConnectionState
    data object Connected : JamConnectionState
    data class Disconnected(val reason: String? = null) : JamConnectionState
    data class Error(val message: String) : JamConnectionState
}

sealed interface JamSessionState {
    data object Idle : JamSessionState
    data class Connecting(val code: String? = null) : JamSessionState
    data class Active(val session: JamSession) : JamSessionState
    data class Error(val message: String) : JamSessionState
}

/** Converts kotlinx.serialization values to/from the primitives Realtime Database accepts. */
object JamFirebaseValue {
    @PublishedApi
    internal val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    inline fun <reified T> encode(value: T): Map<String, Any?> {
        val element = json.encodeToJsonElement(value)
        @Suppress("UNCHECKED_CAST")
        return (element.toFirebaseValue() as? Map<String, Any?>).orEmpty()
    }

    inline fun <reified T> decode(value: Any?): T? =
        runCatching { json.decodeFromJsonElement<T>(value.toJsonElement()) }.getOrNull()

    fun JsonElement.toFirebaseValue(): Any? = when (this) {
        is JsonNull -> null
        is JsonPrimitive -> when {
            isString -> content
            booleanOrNull != null -> booleanOrNull!!
            longOrNull != null -> longOrNull!!
            doubleOrNull != null -> doubleOrNull!!
            else -> content
        }
        is JsonArray -> mapNotNull { it.toFirebaseValue() }
        is JsonObject -> buildMap {
            for ((key, element) in this@toFirebaseValue) {
                val converted = element.toFirebaseValue()
                if (converted != null) put(key, converted)
            }
        }
    }

    fun Any?.toJsonElement(): JsonElement = when (this) {
        null -> JsonNull
        is JsonElement -> this
        is String -> JsonPrimitive(this)
        is Boolean -> JsonPrimitive(this)
        is Int -> JsonPrimitive(this)
        is Long -> JsonPrimitive(this)
        is Float -> JsonPrimitive(this)
        is Double -> JsonPrimitive(this)
        is Number -> JsonPrimitive(this)
        is Map<*, *> -> JsonObject(
            entries.mapNotNull { (key, value) ->
                key?.toString()?.let { it to value.toJsonElement() }
            }.toMap()
        )
        is Iterable<*> -> JsonArray(map { it.toJsonElement() })
        is Array<*> -> JsonArray(map { it.toJsonElement() })
        else -> JsonPrimitive(toString())
    }
}
