package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.ai.provider.AiProvider
import com.theveloper.pixelplay.data.ai.provider.GeminiRequestHeaders
import com.theveloper.pixelplay.data.ai.voice.GeminiVoiceClient
import com.theveloper.pixelplay.data.ai.voice.VoiceCommand
import com.theveloper.pixelplay.data.ai.voice.VoiceCommandParser
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AiPreferencesRepository
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.presentation.voice.VoiceLibraryLookup
import com.theveloper.pixelplay.presentation.voice.VoicePlaylist
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Everything the Gemini voice sheet can show. */
sealed interface GeminiVoiceUiState {
    data object Idle : GeminiVoiceUiState
    data object Listening : GeminiVoiceUiState
    data class Thinking(val transcript: String) : GeminiVoiceUiState
    data class Ready(val transcript: String, val commands: List<VoiceCommand>) : GeminiVoiceUiState
    data class Done(val transcript: String, val message: String) : GeminiVoiceUiState
    data class Error(val message: String) : GeminiVoiceUiState
}

/**
 * Turns a spoken sentence into playback actions.
 *
 * The common commands ("play X", "queue Y next", "pause", "skip"…) are parsed
 * on-device by [VoiceCommandParser], so they are immediate and work without an
 * API key or a network connection. Gemini is only consulted for sentences the
 * local parser does not understand, keeping the previous free-form behaviour
 * as a fallback instead of the hot path.
 *
 * Interpretation only lives here — the returned [VoiceCommand]s are executed by
 * the screen through [com.theveloper.pixelplay.presentation.voice.VoiceCommandRunner],
 * which uses the same PlayerViewModel the UI drives. Library lookups are exposed
 * through [VoiceLibraryLookup] so the runner never touches the repository directly.
 */
@HiltViewModel
class GeminiVoiceViewModel @Inject constructor(
    private val aiPreferencesRepository: AiPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val youTubeRepository: YouTubeRepository,
    private val geminiRequestHeaders: GeminiRequestHeaders,
    private val jamSessionManager: com.theveloper.pixelplay.data.jam.JamSessionManager,
) : ViewModel(), VoiceLibraryLookup, com.theveloper.pixelplay.presentation.voice.VoiceJamHost {

    private companion object {
        const val MAX_LOCAL_CANDIDATES = 60
        const val MAX_RECOGNITION_HINTS = 300
        const val RECOGNITION_HINT_MAX_LENGTH = 48

        /** Only a confident library-wide fuzzy hit beats a YouTube catalogue search. */
        const val STRONG_FUZZY_SCORE = 560
    }

    private val _uiState = MutableStateFlow<GeminiVoiceUiState>(GeminiVoiceUiState.Idle)
    val uiState: StateFlow<GeminiVoiceUiState> = _uiState.asStateFlow()

    /**
     * Song titles and artists fed to the recognizer as [android.speech.RecognizerIntent.EXTRA_BIASING_STRINGS].
     * Biasing the on-device model toward names that exist in this library is
     * what makes "chammak challo" come back as words instead of gibberish.
     */
    private val _recognitionHints = MutableStateFlow<List<String>>(emptyList())
    val recognitionHints: StateFlow<List<String>> = _recognitionHints.asStateFlow()

    private var hintsRequested = false

    fun onListeningStarted() {
        _uiState.value = GeminiVoiceUiState.Listening
    }

    fun onListeningStopped() {
        if (_uiState.value is GeminiVoiceUiState.Listening) {
            _uiState.value = GeminiVoiceUiState.Idle
        }
    }

    fun onListeningError(message: String) {
        _uiState.value = GeminiVoiceUiState.Error(message)
    }

    override suspend fun startJam(): String {
        val result = jamSessionManager.createRoom(
            displayName = "Host",
            mode = com.theveloper.pixelplay.data.jam.JamMode.COLLABORATIVE,
        )
        return result.fold(
            onSuccess = { code -> "Pixel Jam started. Share code $code." },
            onFailure = { error -> error.message ?: "Could not start a Jam." },
        )
    }

    override suspend fun joinJam(code: String?): String {
        if (code.isNullOrBlank()) return "Say the 6-character Jam code."
        val result = jamSessionManager.joinRoom(code, "Listener")
        return result.fold(
            onSuccess = { "Joined the Jam." },
            onFailure = { error -> error.message ?: "Could not join the Jam." },
        )
    }

    override suspend fun leaveJam(): String {
        jamSessionManager.leaveRoom()
        return "Left the Jam."
    }

    override suspend fun syncLyrics(): String =
        "Open the lyrics menu and choose Auto word timing to align this song."

    override suspend fun whoIsListening(): String {
        val session = jamSessionManager.session.value ?: return "You're not in a Jam."
        val names = session.members.map { it.name }.filter { it.isNotBlank() }
        return if (names.isEmpty()) "Nobody is in the Jam yet." else names.joinToString(", ")
    }

    /** Loads recognition hints once; safe to call every time the sheet opens. */
    fun prepareRecognition() {
        if (hintsRequested) return
        hintsRequested = true
        viewModelScope.launch {
            val songs = librarySongsSafely()
            if (songs.isNotEmpty()) {
                _recognitionHints.value = withContext(Dispatchers.Default) {
                    buildRecognitionHints(songs)
                }
            }
        }
    }

    /** Interpret [transcript] and publish either commands to run or a reply. */
    fun submit(transcript: String, alternatives: List<String> = emptyList()) {
        val hypotheses = (listOf(transcript) + alternatives)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (hypotheses.isEmpty()) {
            _uiState.value = GeminiVoiceUiState.Error("I didn't catch that. Try again.")
            return
        }
        val utterance = hypotheses.first()

        // Fast path: understand the request on the device, no network involved.
        // Recognizers sometimes return several hypotheses; the first one may
        // contain only part of the request, so prefer the hypothesis that
        // performs the most actions instead of the first parseable one.
        val parsed = VoiceCommandParser.parseBest(hypotheses)
        if (parsed != null) {
            _uiState.value = GeminiVoiceUiState.Ready(parsed.transcript, parsed.commands)
            return
        }

        // Fallback: free-form requests still go to Gemini when a key is configured.
        _uiState.value = GeminiVoiceUiState.Thinking(utterance)
        viewModelScope.launch {
            val apiKey = aiPreferencesRepository.getApiKey(AiProvider.GEMINI).first()
            if (apiKey.isBlank()) {
                _uiState.value = GeminiVoiceUiState.Error(
                    "I couldn't match that to a playback command. Playback works offline; " +
                        "add a Gemini key to ask general questions.",
                )
                return@launch
            }
            val model = aiPreferencesRepository.getModel(AiProvider.GEMINI).first()
            runCatching {
                GeminiVoiceClient(apiKey, model, geminiRequestHeaders).interpret(utterance)
            }
                .onSuccess { result ->
                    _uiState.value = when {
                        result.commands.isNotEmpty() ->
                            GeminiVoiceUiState.Ready(utterance, result.commands)
                        !result.reply.isNullOrBlank() ->
                            GeminiVoiceUiState.Done(utterance, result.reply)
                        else -> GeminiVoiceUiState.Error("Gemini didn't find something to play.")
                    }
                }
                .onFailure { error ->
                    _uiState.value = GeminiVoiceUiState.Error(
                        error.message?.takeIf { it.isNotBlank() } ?: "Gemini request failed",
                    )
                }
        }
    }

    /** Report the outcome of running the commands for [transcript]. */
    fun onCommandsExecuted(transcript: String, message: String) {
        _uiState.value = GeminiVoiceUiState.Done(transcript, message)
    }

    fun reset() {
        _uiState.value = GeminiVoiceUiState.Idle
    }

    override suspend fun songs(query: String, limit: Int): List<Song> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val target = limit.coerceAtLeast(1)
        val variants = VoiceCommandParser.queryVariants(trimmed)
        if (variants.isEmpty()) return emptyList()

        // 1. Local library through FTS, trying the clean title/artist spellings
        //    before giving up on Room. This covers "play X by Y" and extra fillers.
        val candidates = LinkedHashMap<String, Song>()
        for (variant in variants) {
            val matches = musicRepository.searchSongs(variant).first()
            val pool = if (matches.isEmpty()) {
                musicRepository.searchSongs(variant, titleOnly = true).first()
            } else {
                matches
            }
            pool.forEach { candidates.putIfAbsent(it.id, it) }
            if (candidates.size >= MAX_LOCAL_CANDIDATES) break
        }
        val ranked = VoiceCommandParser.rankSongs(trimmed, candidates.values)
        if (ranked.isNotEmpty()) return ranked.take(target)

        // 2. Library-wide fuzzy scan: FTS uses AND-prefix matching, so a misheard
        //    word ("chamak chalo") never reaches the database. A strong fuzzy hit
        //    still beats streaming a different version from YouTube.
        val allSongs = librarySongsSafely()
        if (allSongs.isNotEmpty()) {
            val fuzzy = withContext(Dispatchers.Default) {
                VoiceCommandParser.rankSongs(
                    rawQuery = trimmed,
                    songs = allSongs,
                    minimumScore = STRONG_FUZZY_SCORE,
                )
            }
            if (fuzzy.isNotEmpty()) return fuzzy.take(target)
        }

        // 3. Catalogue fallback: songs that were never downloaded live on YouTube
        //    Music and are playable through the same PlayerViewModel queue.
        return try {
            youTubeRepository.searchSongs(variants.first(), target)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun album(query: String): Album? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val albums = musicRepository.searchAlbums(trimmed).first()
        if (albums.isEmpty()) return null
        val variants = VoiceCommandParser.queryVariants(trimmed)
            .map(VoiceCommandParser::normalize)
            .filter { it.isNotBlank() }
        return albums.maxByOrNull { VoiceCommandParser.scoreName(it.title, variants) }
            ?.takeIf { VoiceCommandParser.scoreName(it.title, variants) > 0 }
            ?: albums.firstOrNull()
    }

    override suspend fun artist(query: String): Artist? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val artists = musicRepository.searchArtists(trimmed).first()
        if (artists.isEmpty()) return null
        val variants = VoiceCommandParser.queryVariants(trimmed)
            .map(VoiceCommandParser::normalize)
            .filter { it.isNotBlank() }
        return artists.maxByOrNull { VoiceCommandParser.scoreName(it.name, variants) }
            ?.takeIf { VoiceCommandParser.scoreName(it.name, variants) > 0 }
            ?: artists.firstOrNull()
    }

    override suspend fun playlist(query: String): VoicePlaylist? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null

        val playlists = try {
            playlistPreferencesRepository.getPlaylistsOnce()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
        if (playlists.isEmpty()) return null

        val variants = VoiceCommandParser.queryVariants(trimmed)
            .map(VoiceCommandParser::normalize)
            .filter { it.isNotBlank() }
        val exact = playlists.firstOrNull { playlist ->
            variants.any { it == VoiceCommandParser.normalize(playlist.name) }
        }
        val matched = exact ?: playlists
            .map { playlist -> playlist to VoiceCommandParser.scoreName(playlist.name, variants) }
            .filter { (_, score) -> score > 0 }
            .maxByOrNull { (_, score) -> score }
            ?.first
            ?: return null

        val songs = try {
            musicRepository.getSongsByIds(matched.songIds).first()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
        return VoicePlaylist(id = matched.id, name = matched.name, songs = songs)
    }

    private suspend fun librarySongsSafely(): List<Song> = try {
        musicRepository.getAllSongsOnce()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        emptyList()
    }

    private fun buildRecognitionHints(songs: List<Song>): List<String> {
        val hints = ArrayList<String>(MAX_RECOGNITION_HINTS)
        val seen = HashSet<String>(MAX_RECOGNITION_HINTS)
        for (song in songs.sortedByDescending { it.dateAdded }) {
            addHint(hints, seen, song.title)
            addHint(hints, seen, song.displayArtist)
            if (hints.size >= MAX_RECOGNITION_HINTS) break
        }
        return hints
    }

    private fun addHint(target: MutableList<String>, seen: MutableSet<String>, raw: String) {
        val value = raw.trim()
        if (value.length !in 2..RECOGNITION_HINT_MAX_LENGTH) return
        if (target.size >= MAX_RECOGNITION_HINTS) return
        if (seen.add(value.lowercase())) target += value
    }
}
