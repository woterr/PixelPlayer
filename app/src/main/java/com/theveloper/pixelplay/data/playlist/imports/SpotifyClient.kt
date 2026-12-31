package com.theveloper.pixelplay.data.playlist.imports

import android.net.Uri
import android.util.Base64
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

data class SpotifyPlaylist(val id: String, val name: String, val trackCount: Int)

/**
 * Reads the playlists of a Spotify account through the official Web API.
 *
 * Spotify only lets small apps in with a client id of their own, so the person enters the one
 * from their developer dashboard. Its rules allow taking along one's own playlists, not others'.
 */
@Singleton
class SpotifyClient @Inject constructor(
    private val http: OkHttpClient,
    private val dataStore: DataStore<Preferences>,
) {
    class NotConnectedException : IOException("Spotify is not connected")
    class RequestException(val code: Int) : IOException("Spotify HTTP $code")

    private val json = Json { ignoreUnknownKeys = true }
    private val tokenLock = Mutex()

    val clientId: Flow<String> = dataStore.data.map { it[CLIENT_ID].orEmpty() }.distinctUntilChanged()
    val isConnected: Flow<Boolean> = dataStore.data.map { it[REFRESH_TOKEN] != null }.distinctUntilChanged()

    /** The page to open in a browser. Spotify then calls [REDIRECT]. */
    suspend fun loginPage(clientId: String): Uri {
        val verifier = randomText()
        val state = randomText()
        dataStore.edit {
            it[CLIENT_ID] = clientId.trim()
            it[VERIFIER] = verifier
            it[STATE] = state
        }
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        return "https://accounts.spotify.com/authorize".toUri().buildUpon()
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("scope", "playlist-read-private playlist-read-collaborative")
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .build()
    }

    /** False when the person declined, or the answer does not belong to a login started here. */
    suspend fun finishLogin(answer: Uri): Boolean {
        val saved = dataStore.data.first()
        val code = answer.getQueryParameter("code")
        val verifier = saved[VERIFIER]
        if (code == null || verifier == null || answer.getQueryParameter("state") != saved[STATE]) return false
        requestToken(
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", REDIRECT)
                .add("client_id", saved[CLIENT_ID].orEmpty())
                .add("code_verifier", verifier)
                .build()
        )
        dataStore.edit {
            it.remove(VERIFIER)
            it.remove(STATE)
        }
        return true
    }

    suspend fun disconnect() {
        dataStore.edit {
            it.remove(ACCESS_TOKEN)
            it.remove(REFRESH_TOKEN)
            it.remove(EXPIRES_AT)
        }
    }

    suspend fun ownPlaylists(): List<SpotifyPlaylist> {
        val me = get("$API/me").text("id")
        return pages("$API/me/playlists?limit=50") { item ->
            val id = item.text("id") ?: return@pages null
            if ((item["owner"] as? JsonObject)?.text("id") != me) return@pages null
            val songs = (item["items"] ?: item["tracks"]) as? JsonObject
            SpotifyPlaylist(id, item.text("name").orEmpty().ifBlank { "Spotify" }, songs?.long("total")?.toInt() ?: 0)
        }
    }

    suspend fun tracks(playlistId: String): List<ImportTrack> =
        pages("$API/playlists/$playlistId/items?limit=100") { parseTrack(it) }

    private suspend fun <T : Any> pages(first: String, read: (JsonObject) -> T?): List<T> {
        val result = mutableListOf<T>()
        var next: String? = first
        while (next != null) {
            val page = get(next)
            (page["items"] as? JsonArray).orEmpty().forEach { item -> (item as? JsonObject)?.let(read)?.let(result::add) }
            // The token goes along, so never follow a link to somewhere else.
            next = page.text("next")?.takeIf { it.startsWith("$API/") }
        }
        return result
    }

    private suspend fun get(url: String): JsonObject {
        val token = accessToken()
        return send(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
    }

    private suspend fun accessToken(): String = tokenLock.withLock {
        val saved = dataStore.data.first()
        val current = saved[ACCESS_TOKEN]
        if (current != null && (saved[EXPIRES_AT] ?: 0L) > System.currentTimeMillis() + 60_000L) return@withLock current
        val refresh = saved[REFRESH_TOKEN] ?: throw NotConnectedException()
        try {
            requestToken(
                FormBody.Builder()
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refresh)
                    .add("client_id", saved[CLIENT_ID].orEmpty())
                    .build()
            )
        } catch (e: RequestException) {
            if (e.code != 400) throw e
            // Expired or withdrawn.
            disconnect()
            throw NotConnectedException()
        }
    }

    private suspend fun requestToken(form: FormBody): String {
        val answer = send(Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build())
        val access = answer.text("access_token") ?: throw IOException("Spotify sent no token")
        dataStore.edit { prefs ->
            prefs[ACCESS_TOKEN] = access
            prefs[EXPIRES_AT] = System.currentTimeMillis() + (answer.long("expires_in") ?: 3_600L) * 1_000L
            // Left out when the old one stays valid.
            answer.text("refresh_token")?.let { prefs[REFRESH_TOKEN] = it }
        }
        return access
    }

    private suspend fun send(request: Request): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RequestException(response.code)
            runCatching { json.parseToJsonElement(response.body.string()).jsonObject }
                .getOrElse { throw IOException("Unreadable answer from Spotify", it) }
        }
    }

    private fun randomText(): String = encode(ByteArray(48).also(SecureRandom()::nextBytes))

    private fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    companion object {
        const val REDIRECT = "pixelplay://spotify/callback"
        private const val API = "https://api.spotify.com/v1"
        private val CLIENT_ID = stringPreferencesKey("spotify_client_id")
        private val VERIFIER = stringPreferencesKey("spotify_verifier")
        private val STATE = stringPreferencesKey("spotify_state")
        private val ACCESS_TOKEN = stringPreferencesKey("spotify_access_token")
        private val REFRESH_TOKEN = stringPreferencesKey("spotify_refresh_token")
        private val EXPIRES_AT = longPreferencesKey("spotify_expires_at")

        fun isAnswer(uri: Uri?): Boolean = uri?.scheme == "pixelplay" && uri.host == "spotify"

        /** Podcasts and files from someone's computer cannot be found elsewhere. */
        internal fun parseTrack(entry: JsonObject): ImportTrack? {
            val track = (entry["item"] ?: entry["track"]) as? JsonObject ?: return null
            if ((track.text("type") ?: "track") != "track") return null
            val title = track.text("name")?.takeIf { it.isNotBlank() } ?: return null
            val artist = ((track["artists"] as? JsonArray)?.firstOrNull() as? JsonObject)?.text("name").orEmpty()
            return ImportTrack(title, artist, track.long("duration_ms") ?: 0L)
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    }
}
