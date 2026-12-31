package com.theveloper.pixelplay.data.ai.voice

import com.theveloper.pixelplay.data.model.Song
import java.util.Locale
import kotlin.math.absoluteValue
import kotlin.math.max
import kotlin.math.min

/**
 * On-device interpretation of short playback utterances.
 *
 * This is the fast path in front of Gemini: a spoken request such as
 * "play chammak challo and queue blinding lights" is split into actions and
 * parsed locally, so the common commands never wait for a network round trip.
 * Only utterances this parser cannot understand are sent to Gemini.
 *
 * The parser is intentionally conservative: when a sentence does not clearly
 * map to a playback action it returns an empty list and the caller falls back
 * to the model instead of guessing.
 */
object VoiceCommandParser {

    const val MAX_COMMANDS = VoiceCommand.MAX_COMMANDS

    fun parse(transcript: String): List<VoiceCommand> {
        val normalized = normalizeSpeech(transcript)
        if (normalized.isBlank()) return emptyList()
        return splitIntoCommands(normalized)
            .mapNotNull(::parseSingle)
            .take(MAX_COMMANDS)
    }

    /** One recognizer hypothesis together with the commands it maps to. */
    data class ParsedUtterance(
        val transcript: String,
        val commands: List<VoiceCommand>,
    )

    /**
     * Picks the interpretation that performs the most actions.
     *
     * Speech recognizers often return the tail of a sentence as their first
     * hypothesis. For "play X and add Y to the queue" hypothesis #1 can be just
     * "play X"; taking the first non-empty parse silently drops the queueing
     * half. Comparing every hypothesis keeps the full request instead.
     */
    fun parseBest(candidates: Collection<String>): ParsedUtterance? {
        var best: ParsedUtterance? = null
        for (candidate in candidates) {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) continue
            val commands = parse(trimmed)
            if (commands.isEmpty()) continue
            if (best == null || commands.size > best.commands.size) {
                best = ParsedUtterance(trimmed, commands)
            }
        }
        return best
    }

    // ---------------------------------------------------------------- splitting

    /** Separators that can join two spoken commands. */
    private val SEPARATOR = Regex("""\s*(?:,|;|\band then\b|\bthen\b|\band\b|\balso\b|\bplus\b)\s*""")

    private val COMMAND_START = Regex(
        "^(?:(?:please|kindly|hey|ok|okay|yo|pixel\\s?player|pixelplay|" +
            "can you|could you|would you|will you|also)\\s+)*" +
            "(?:play|queue|add|put|listen|start|spin|pause|stop|resume|continue|unpause|" +
            "skip|next|previous|go\\s+back|last|shuffle|repeat|loop|volume|mute|like|unlike|" +
            "favorite|unfavorite|seek|jump|restart)\\b",
    )

    private val LEAD_INS = listOf(
        Regex("^(?:please|kindly|hey|ok|okay|yo|um|uh)\\b[\\s,]*"),
        Regex("^pixel\\s?player\\b[\\s,]*"),
        Regex("^(?:can|could|would|will) you(?: also)?\\b[\\s,]*"),
        Regex("^i (?:also )?(?:want|need|would like) (?:you )?to\\b[\\s,]*"),
        Regex("^i(?:'d| would) (?:also )?like (?:you )?to\\b[\\s,]*"),
        Regex("^go ahead and\\b[\\s,]*"),
        Regex("^(?:and )?(?:then|after that)\\b[\\s,]*"),
    )

    private fun splitIntoCommands(text: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        SEPARATOR.findAll(text).forEach { match ->
            val next = text.substring(match.range.last + 1).trimStart(' ', ',')
            if (next.isNotBlank() && COMMAND_START.containsMatchIn(stripLeadIns(next))) {
                parts += text.substring(start, match.range.first).trim()
                start = match.range.last + 1
            }
        }
        parts += text.substring(start).trim()
        return parts.filter { it.isNotBlank() }
    }

    // ---------------------------------------------------------------- commands

    // Transport controls are matched before song search, so a request like
    // "play the next song" moves the queue instead of looking for a track with
    // that literal title. Every pattern stays anchored, which keeps real titles
    // such as "Next to Me" or "The Next Episode" on the song-search path.
    private val PAUSE = Regex(
        """^(?:pause(?: (?:the )?(?:music|playback|song|track|it))?|""" +
            """stop(?: (?:the )?(?:music|playback|song|track|playing)|\s+it)?|""" +
            """halt(?: (?:the )?(?:music|playback|song|track))?)(?:\s*,?\s*(?:please|for me|for us))?$""",
    )
    private val RESUME = Regex(
        """^(?:resume(?: (?:the )?(?:music|playback|song|track|playing))?|""" +
            """continue(?: (?:the )?(?:music|playback|song|track|playing))?|""" +
            """keep (?:playing|going)|""" +
            """unpause(?: (?:the )?(?:music|playback|song|track))?|""" +
            """start (?:(?:the )?(?:music|playback)|playing)|""" +
            """play)(?:\s*,?\s*(?:please|for me|for us))?$""",
    )
    private val NEXT = Regex(
        """^(?:next(?: (?:song|track|one))?|""" +
            """skip(?: forward| (?:this|it)| (?:this|the current) (?:song|track|one)|""" +
            """ next(?: (?:song|track|one))?| to (?:the )?(?:next|following)(?: (?:song|track|one))?|""" +
            """ (?:this |the )?(?:song|track|one))?|""" +
            """play (?:the )?(?:next|following)(?: (?:song|track|one))?|""" +
            """play next(?: (?:song|track|one))?|""" +
            """go to (?:the )?(?:next|following)(?: (?:song|track|one))?|""" +
            """move to (?:the )?(?:next|following)(?: (?:song|track|one))?|""" +
            """go forward|forward|""" +
            """advance(?: to (?:the )?next(?: (?:song|track|one))?)?)(?:\s*,?\s*(?:please|for me|for us))?$""",
    )
    private val PREVIOUS = Regex(
        """^(?:previous(?: (?:song|track|one))?|last(?: (?:song|track|one))?|""" +
            """skip(?: (?:back|backward)| (?:this|it)| (?:this|the current) (?:song|track|one)|""" +
            """ previous(?: (?:song|track|one))?| to (?:the )?(?:previous|last)(?: (?:song|track|one))?|""" +
            """ (?:this |the )?(?:song|track|one))?|""" +
            """go back(?: (?:one|a)(?: (?:song|track))?)?|""" +
            """go back to (?:the )?(?:previous|last)(?: (?:song|track|one))?|""" +
            """go backward|backward|back|""" +
            """play (?:the )?(?:previous|last)(?: (?:song|track|one))?|""" +
            """play previous(?: (?:song|track|one))?|""" +
            """go to (?:the )?(?:previous|last)(?: (?:song|track|one))?|""" +
            """move to (?:the )?(?:previous|last)(?: (?:song|track|one))?)(?:\s*,?\s*(?:please|for me|for us))?$""",
    )

    private val SHUFFLE_ON = Regex(
        """^(?:(?:turn|switch|set) )?shuffle(?: mode)? (?:on|up)$|^(?:turn|switch|set) on shuffle(?: mode)?$|^enable shuffle$""",
    )
    private val SHUFFLE_OFF = Regex(
        """^(?:(?:turn|switch|set) )?shuffle(?: mode)? (?:off|down)$|^(?:turn|switch|set) off shuffle(?: mode)?$|^disable shuffle$""",
    )
    private val SHUFFLE_LIBRARY = Regex(
        """^(?:shuffle(?: (?:my |the |all )?(?:library|songs|music|everything|all))?|""" +
            """play (?:my |the |all )?(?:library|songs|music|everything|all songs)(?: on shuffle)?|""" +
            """start (?:my )?library shuffle)$""",
    )

    private val REPEAT_OFF = Regex(
        """^(?:(?:turn|switch|set) )?(?:repeat|loop)(?: mode)? (?:off|none)$|^(?:stop|end) (?:repeating|looping)$|^(?:turn|switch|set) off (?:repeat|loop)$|^(?:disable|no) (?:repeat|looping)$""",
    )
    private val REPEAT_ONE = Regex(
        """^(?:(?:turn|switch|set) )?(?:repeat|loop)(?: mode)? (?:this |the |a )?(?:song|track|one)$|^(?:turn|switch|set) (?:repeat|loop) (?:to )?one$|^loop this$""",
    )
    private val REPEAT_ALL = Regex(
        """^(?:(?:turn|switch|set) )?(?:repeat|loop)(?: mode)? (?:all|everything|queue|playlist|the queue|the playlist)$|^(?:turn|switch|set) (?:repeat|loop) (?:to )?all$|^(?:repeat|loop)$|^loop (?:the )?(?:queue|playlist)$""",
    )

    private val VOLUME = Regex(
        """^(?:(?:set|change|turn) )?(?:the )?volume(?: level)?(?: to)? (\d{1,3})(?: ?(?:percent|%))?$|^(\d{1,3}) ?(?:percent|%) volume$""",
    )
    private val MUTE = Regex("""^(?:mute|mute (?:the )?(?:music|sound|volume)|volume (?:to )?0)$""")

    private val SEEK_CLOCK = Regex("""^(?:seek|jump|scrub|go|skip) (?:to )?(\d{1,3}):([0-5]\d)$""")
    private val SEEK_SECONDS = Regex("""^(?:seek|jump|go) to (?:the )?(\d{1,4}) (?:seconds?|secs?)$""")
    private val SEEK_MINUTES = Regex(
        """^(?:seek|jump|go) to (?:the )?(\d{1,3}) (?:minutes?|mins?)(?: (?:and )?(\d{1,2}) (?:seconds?|secs?))?$""",
    )
    private val SEEK_OFFSET = Regex(
        """^(?:seek|jump|go|skip) (ahead|forward|back|backward) (?:by )?(\d{1,3}) (?:seconds?|secs?)$|^rewind (?:by )?(\d{1,3}) (?:seconds?|secs?)$""",
    )
    private val START_JAM = Regex(
        """^(?:start|begin|create|open)(?: a| the)?(?: pixel)? jam(?: session)?$""",
    )
    private val JOIN_JAM = Regex(
        """^(?:join|enter)(?: the| a)?(?: pixel)? jam(?: session)?(?: (?:with |using )?code)?\s*([a-z0-9\-]{4,12})?$""",
    )
    private val LEAVE_JAM = Regex(
        """^(?:leave|quit|exit)(?: the| this)?(?: pixel)? jam(?: session)?$""",
    )
    private val END_JAM = Regex(
        """^(?:end|stop|close)(?: the| this)?(?: pixel)? jam(?: session)?$""",
    )
    private val SYNC_LYRICS = Regex(
        """^(?:sync|align|auto[- ]?sync|fix|improve)(?: the| these| my| up)?(?: synced)? lyrics(?: timing)?$""",
    )
    private val WHO_LISTENING = Regex(
        """^(?:who(?:'s|s| is| are)?(?: listening| here| in (?:the|this) jam)|who(?:'s| is) in (?:the|this) jam)$""",
    )

    private val RESTART = Regex(
        """^(?:restart|start over|from the beginning|restart (?:the )?(?:song|track))$""",
    )

    private val LIKE = Regex(
        """^(?:(?:add|put) (?:this |the current )?(?:song )?to (?:my )?(?:liked songs|favorites|favourites)|like(?: this)?(?: song)?|favorite(?: this)?(?: song)?|heart(?: this)?(?: song)?)$""",
    )
    private val UNLIKE = Regex(
        """^(?:(?:remove|delete) (?:this |the current )?(?:song )?from (?:my )?(?:liked songs|favorites|favourites)|unlike(?: this)?(?: song)?|unfavorite(?: this)?(?: song)?|unheart(?: this)?(?: song)?)$""",
    )
    private val PLAY_FAVORITES = Regex(
        """^(?:play|start|open) (?:my |the )?(?:liked songs|favorites|favourites|liked music)$""",
    )

    private val QUEUE_APPEND_NEXT = Regex(
        """^(?:queue|add|put) (?:up )?(.+?) (?:to|in|on) (?:the |my )?(?:play)?queue next$""",
    )
    private val QUEUE_APPEND = Regex(
        """^(?:queue|add|put) (?:up )?(.+?) (?:to|in|on) (?:the |my )?(?:play)?queue(?: as well| too| please)?$|""" +
            """^(?:queue|add) (?:up )?(.+?)(?: as well| too| please)?$""",
    )
    private val QUEUE_NEXT = Regex(
        """^(?:queue|add|put) (?:up )?(.+?)(?: to play)? next(?: up)?$|^play (.+?) next$""",
    )

    private val PLAY_PLAYLIST = Regex(
        """^(?:play|put on|start|listen to) (?:the )?playlist(?: called| named)? (.+?)(?: (?:on shuffle|shuffled))?$|""" +
            """^(?:play|put on|start|listen to) (?:my |the )?(.+?) playlist(?: (?:on shuffle|shuffled))?$""",
    )

    private val PLAY_ALBUM = Regex(
        """^(?:play|put on|listen to|start) (?:the )?album(?: called| named)? (.+)$|^(?:play|put on|listen to|start) (.+?) album$""",
    )
    private val PLAY_ARTIST = Regex(
        """^(?:play|put on|listen to|start) (?:songs?|music|tracks?) (?:by|from) (.+)$|""" +
            """^(?:play|put on|listen to|start) (?:the )?artist (.+)$|""" +
            """^(?:play|put on) (.+?) (?:songs|tracks)$""",
    )
    private val PLAY_SONG = Regex(
        """^(?:play|put on|listen to|start|spin) (?:the )?(?:song |track )?(.+)$""",
    )

    private fun parseSingle(segment: String): VoiceCommand? {
        val text = stripLeadIns(segment).trim().trim(' ', '.', ',', '!', '?', ';', ':', '"')
        if (text.isBlank()) return null
        return parsePlaybackControl(text)
            ?: parseShuffle(text)
            ?: parseRepeat(text)
            ?: parseVolume(text)
            ?: parseSeek(text)
            ?: parseJam(text)
            ?: parseLyricsSync(text)
            ?: parsePresence(text)
            ?: parseFavorite(text)
            ?: parseFavorites(text)
            ?: parseQueue(text)
            ?: parsePlaylist(text)
            ?: parseAlbum(text)
            ?: parseArtist(text)
            ?: parseSong(text)
    }

    private fun parsePlaybackControl(text: String): VoiceCommand? = when {
        PAUSE.matches(text) -> VoiceCommand.Pause
        RESUME.matches(text) -> VoiceCommand.Resume
        NEXT.matches(text) -> VoiceCommand.SkipNext
        PREVIOUS.matches(text) -> VoiceCommand.SkipPrevious
        else -> null
    }

    private fun parseShuffle(text: String): VoiceCommand? = when {
        SHUFFLE_ON.matches(text) -> VoiceCommand.SetShuffle(enabled = true)
        SHUFFLE_OFF.matches(text) -> VoiceCommand.SetShuffle(enabled = false)
        SHUFFLE_LIBRARY.matches(text) -> VoiceCommand.ShuffleLibrary
        else -> null
    }

    private fun parseRepeat(text: String): VoiceCommand? = when {
        REPEAT_OFF.matches(text) -> VoiceCommand.SetRepeat(mode = "off")
        REPEAT_ONE.matches(text) -> VoiceCommand.SetRepeat(mode = "one")
        REPEAT_ALL.matches(text) -> VoiceCommand.SetRepeat(mode = "all")
        else -> null
    }

    private fun parseVolume(text: String): VoiceCommand? {
        if (MUTE.matches(text)) return VoiceCommand.SetVolume(percent = 0)
        val match = VOLUME.find(text) ?: return null
        val value = (match.groupValues[1].takeIf { it.isNotEmpty() }
            ?: match.groupValues[2]).toIntOrNull() ?: return null
        return VoiceCommand.SetVolume(percent = value.coerceIn(0, 100))
    }

    private fun parseSeek(text: String): VoiceCommand? {
        if (RESTART.matches(text)) return VoiceCommand.Seek(positionSeconds = 0, offsetSeconds = null)

        SEEK_CLOCK.find(text)?.let { match ->
            val minutes = match.groupValues[1].toIntOrNull() ?: return null
            val seconds = match.groupValues[2].toIntOrNull() ?: return null
            return VoiceCommand.Seek(positionSeconds = minutes * 60 + seconds, offsetSeconds = null)
        }
        SEEK_MINUTES.find(text)?.let { match ->
            val minutes = match.groupValues[1].toIntOrNull() ?: return null
            val seconds = match.groupValues[2].toIntOrNull() ?: 0
            return VoiceCommand.Seek(positionSeconds = minutes * 60 + seconds, offsetSeconds = null)
        }
        SEEK_SECONDS.find(text)?.let { match ->
            val seconds = match.groupValues[1].toIntOrNull() ?: return null
            return VoiceCommand.Seek(positionSeconds = seconds, offsetSeconds = null)
        }
        SEEK_OFFSET.find(text)?.let { match ->
            val direction = match.groupValues[1]
            val amount = (match.groupValues[2].takeIf { it.isNotEmpty() }
                ?: match.groupValues[3]).toIntOrNull() ?: return null
            val backwards = direction == "back" || direction == "backward" || match.groupValues[3].isNotEmpty()
            return VoiceCommand.Seek(
                positionSeconds = null,
                offsetSeconds = if (backwards) -amount else amount,
            )
        }
        return null
    }

    private fun parseJam(text: String): VoiceCommand? {
        if (START_JAM.matches(text)) return VoiceCommand.StartJam()
        if (LEAVE_JAM.matches(text) || END_JAM.matches(text)) return VoiceCommand.LeaveJam
        JOIN_JAM.find(text)?.let { match ->
            val raw = match.groupValues.getOrNull(1).orEmpty()
            val code = com.theveloper.pixelplay.data.jam.JamCode
                .normalize(raw)
                .takeIf(com.theveloper.pixelplay.data.jam.JamCode::isValid)
            return VoiceCommand.JoinJam(code)
        }
        return null
    }

    private fun parseLyricsSync(text: String): VoiceCommand? =
        if (SYNC_LYRICS.matches(text)) VoiceCommand.SyncLyrics else null

    private fun parsePresence(text: String): VoiceCommand? =
        if (WHO_LISTENING.matches(text)) VoiceCommand.WhoIsListening else null

    private fun parseFavorite(text: String): VoiceCommand? =
        if (LIKE.matches(text) || UNLIKE.matches(text)) VoiceCommand.ToggleFavorite else null

    private fun parseFavorites(text: String): VoiceCommand? =
        if (PLAY_FAVORITES.matches(text)) VoiceCommand.PlayFavorites else null

    private fun parseQueue(text: String): VoiceCommand? {
        // "add X to the queue next" is more specific than "add X next": keep the
        // queue wording out of the song query.
        QUEUE_APPEND_NEXT.find(text)?.let { match ->
            val query = match.groupValues[1].cleanQuery() ?: return null
            return VoiceCommand.QueueSong(query = query, playNext = true)
        }
        QUEUE_NEXT.find(text)?.let { match ->
            val query = (match.groupValues[1].takeIf { it.isNotEmpty() }
                ?: match.groupValues[2]).cleanQuery() ?: return null
            return VoiceCommand.QueueSong(query = query, playNext = true)
        }
        QUEUE_APPEND.find(text)?.let { match ->
            val query = (match.groupValues[1].takeIf { it.isNotEmpty() }
                ?: match.groupValues[2]).cleanQuery() ?: return null
            return VoiceCommand.QueueSong(query = query, playNext = false)
        }
        return null
    }

    private fun parsePlaylist(text: String): VoiceCommand? {
        val match = PLAY_PLAYLIST.find(text) ?: return null
        val query = (match.groupValues[1].takeIf { it.isNotEmpty() }
            ?: match.groupValues[2]).cleanQuery() ?: return null
        return VoiceCommand.PlayPlaylist(query = query)
    }

    private fun parseAlbum(text: String): VoiceCommand? {
        val match = PLAY_ALBUM.find(text) ?: return null
        val query = (match.groupValues[1].takeIf { it.isNotEmpty() }
            ?: match.groupValues[2]).cleanQuery() ?: return null
        return VoiceCommand.PlayAlbum(query = query)
    }

    private fun parseArtist(text: String): VoiceCommand? {
        val match = PLAY_ARTIST.find(text) ?: return null
        val query = (match.groupValues[1].takeIf { it.isNotEmpty() }
            ?: match.groupValues[2].takeIf { it.isNotEmpty() }
            ?: match.groupValues[3]).cleanQuery() ?: return null
        return VoiceCommand.PlayArtist(query = query)
    }

    private fun parseSong(text: String): VoiceCommand? {
        val match = PLAY_SONG.find(text) ?: return null
        val query = match.groupValues[1].cleanQuery() ?: return null
        return VoiceCommand.PlaySong(query = query)
    }

    // ---------------------------------------------------------------- helpers

    private val SOURCE_SUFFIX = Regex("""\s+(?:on|from) youtube(?: music)?$""")
    private val FOR_ME_SUFFIX = Regex("""\s+(?:for me|please|as well|too)$""")

    private fun String.cleanQuery(): String? =
        trim()
            .trim('"', '\'', ' ', '.', ',', '!', '?')
            .replace(SOURCE_SUFFIX, "")
            .replace(FOR_ME_SUFFIX, "")
            .trim()
            .takeIf { it.isNotBlank() && it !in NON_SONG_QUERIES }

    private val NON_SONG_QUERIES = setOf(
        "something", "anything", "some music", "music", "songs", "a song",
    )

    private fun stripLeadIns(text: String): String {
        var result = text.trim()
        var changed = true
        while (changed) {
            changed = false
            for (leadIn in LEAD_INS) {
                val match = leadIn.find(result)
                if (match != null && match.range.first == 0) {
                    result = result.substring(match.range.last + 1).trimStart(' ', ',')
                    changed = true
                }
            }
        }
        return result
    }

    private fun normalizeSpeech(transcript: String): String =
        transcript
            .lowercase(Locale.ROOT)
            .replace('’', '\'')
            .replace("&", " and ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim { it in ".,!?;:" }

    // ---------------------------------------------------------------- query matching

    /**
     * Normalizes text for fuzzy matching: removes bracketed suffixes (remix,
     * "from ..." credits), lowercases and drops punctuation. Letters from any
     * script are preserved.
     */
    fun normalize(text: String): String {
        val stripped = text.replace(Regex("""[\(\[].*?[\)\]]"""), " ")
        val builder = StringBuilder(stripped.length)
        var lastWasSpace = true
        for (char in stripped) {
            if (char.isLetterOrDigit()) {
                builder.append(char.lowercaseChar())
                lastWasSpace = false
            } else if (!lastWasSpace) {
                builder.append(' ')
                lastWasSpace = true
            }
        }
        return builder.toString().trim()
    }

    /**
     * Search spellings for a spoken query, most specific first: the original,
     * the title without a "by <artist>" tail, without parenthetical credits and
     * without filler words. Trying these keeps local FTS matches alive when the
     * recognizer transcribed "play X by Y" or an extra "the".
     */
    fun queryVariants(raw: String): List<String> {
        val cleaned = raw
            .lowercase(Locale.ROOT)
            .replace('’', '\'')
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('"', '\'', ' ', '.', ',', '!', '?', ';', ':')
        if (cleaned.isBlank()) return emptyList()

        val variants = LinkedHashSet<String>()

        fun add(value: String) {
            val normalized = value
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trim('"', '\'', ' ', '.', ',', '!', '?', ';', ':', '-')
            if (normalized.isNotBlank()) variants += normalized
        }

        val withoutBrackets = cleaned.replace(Regex("""\s*[\(\[].*?[\)\]]\s*"""), " ")
        val withoutSource = cleaned.replace(SOURCE_SUFFIX, "")
        val baseForms = listOf(
            cleaned,
            withoutBrackets,
            withoutSource,
            withoutBrackets.replace(SOURCE_SUFFIX, ""),
        ).map { it.replace(Regex("""\s+"""), " ").trim() }.distinct()

        baseForms.forEach(::add)

        // "title by artist" -> try the title alone and title + artist without fillers.
        Regex("""^(.+?)\s+by\s+(.+)$""").find(cleaned)?.let { byMatch ->
            add(byMatch.groupValues[1])
            add("${byMatch.groupValues[1]} ${byMatch.groupValues[2]}")
        }
        baseForms.forEach { form ->
            Regex("""^(.+?)\s+by\s+(.+)$""").find(form)?.let { byMatch ->
                add(byMatch.groupValues[1])
                add("${byMatch.groupValues[1]} ${byMatch.groupValues[2]}")
            }
        }

        val stopWords = Regex("""\b(?:the|a|an|song|track|music)\b""")
        variants.toList().forEach { add(it.replace(stopWords, " ")) }

        return variants.toList()
    }

    fun rankSongs(
        rawQuery: String,
        songs: Collection<Song>,
        minimumScore: Int = 1,
    ): List<Song> {
        val variants = queryVariants(rawQuery).map(::normalize).filter { it.isNotBlank() }
        if (variants.isEmpty()) return emptyList()
        return songs
            .map { song -> song to scoreSong(song, variants) }
            .filter { (_, score) -> score >= minimumScore }
            .sortedWith(compareByDescending<Pair<Song, Int>> { it.second }.thenBy { it.first.title.length })
            .map { (song, _) -> song }
    }

    fun scoreName(name: String, variants: List<String>): Int {
        val normalized = normalize(name)
        return variants.maxOfOrNull { scoreAgainst(it, normalized) } ?: 0
    }

    private fun scoreSong(song: Song, variants: List<String>): Int {
        val title = normalize(song.title)
        val artist = normalize(song.displayArtist)
        val album = normalize(song.album)
        return variants.maxOfOrNull { query ->
            scoreAgainst(query, title, artist, album)
        } ?: 0
    }

    private fun scoreAgainst(query: String, title: String, artist: String = "", album: String = ""): Int {
        if (query.isBlank() || title.isBlank()) return 0
        if (title == query) return 1_000
        if (title.startsWith("$query ")) return 920 - (title.length - query.length).absoluteValue
        if (title.startsWith(query)) return 900
        if (query.startsWith("$title ")) return 880
        if (title.contains(query)) return 850
        if (query.contains(title) && title.length >= 3) return 800

        val queryTokens = query.split(' ').filter { it.isNotBlank() }
        val titleTokens = title.split(' ').filter { it.isNotBlank() }
        if (queryTokens.isNotEmpty() && queryTokens.all { qt -> titleTokens.any { tt -> tokenMatches(qt, tt) } }) {
            return 720 - (titleTokens.size - queryTokens.size).absoluteValue * 4
        }

        val allTokens = buildList {
            addAll(titleTokens)
            addAll(artist.split(' ').filter { it.isNotBlank() })
            addAll(album.split(' ').filter { it.isNotBlank() })
        }
        if (queryTokens.isNotEmpty() && queryTokens.all { qt -> allTokens.any { tt -> tokenMatches(qt, tt) } }) {
            return 600 - (titleTokens.size - queryTokens.size).absoluteValue * 3
        }

        val compactTitle = title.replace(" ", "")
        val compactQuery = query.replace(" ", "")
        if (compactTitle.length >= 3 && compactQuery.length >= 3) {
            val distance = levenshtein(compactTitle, compactQuery)
            val allowed = max(1, min(compactTitle.length, compactQuery.length) / 4)
            if (distance <= allowed) return 540 - distance * 25
        }
        return 0
    }

    private fun tokenMatches(queryToken: String, candidate: String): Boolean {
        if (queryToken == candidate) return true
        if (queryToken.length >= 3 && candidate.length >= 3 &&
            (queryToken.startsWith(candidate) || candidate.startsWith(queryToken))
        ) {
            return true
        }
        if (queryToken.length >= 4 && candidate.length >= 4) {
            val allowed = if (min(queryToken.length, candidate.length) >= 7) 2 else 1
            return levenshtein(queryToken, candidate) <= allowed
        }
        return false
    }

    private fun levenshtein(first: String, second: String): Int {
        if (first == second) return 0
        if (first.isEmpty()) return second.length
        if (second.isEmpty()) return first.length
        var previous = IntArray(second.length + 1) { it }
        var current = IntArray(second.length + 1)
        for (i in first.indices) {
            current[0] = i + 1
            for (j in second.indices) {
                val substitution = previous[j] + if (first[i] == second[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    substitution,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[second.length]
    }
}
