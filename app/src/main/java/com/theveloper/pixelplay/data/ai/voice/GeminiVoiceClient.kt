package com.theveloper.pixelplay.data.ai.voice

import com.theveloper.pixelplay.data.preferences.FeatureFlagsRepository
import com.theveloper.pixelplay.data.ai.provider.ApiKeySanitizer
import com.theveloper.pixelplay.data.ai.provider.GeminiRequestHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** What Gemini made of a spoken request: commands to run, plus any spoken text. */
data class VoiceInterpretation(
    val commands: List<VoiceCommand>,
    val reply: String?,
)

/**
 * Turns one spoken sentence into [VoiceCommand]s through Gemini function calling.
 *
 * This is deliberately a separate client from [com.theveloper.pixelplay.data.ai.provider.GeminiAiClient]:
 * that one is text-in/text-out for prompts and playlists, while this one always
 * sends the playback tool declarations and reads `functionCall` parts back. Both
 * talk to the same Generative Language REST endpoint and use the key the user
 * already configured in AI settings.
 */
class GeminiVoiceClient(
    apiKey: String,
    private val model: String,
    private val requestHeaders: GeminiRequestHeaders? = null,
) {

    private val apiKey = ApiKeySanitizer.sanitize(apiKey)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun interpret(utterance: String): VoiceInterpretation = withContext(Dispatchers.IO) {
        val requestBuilder = Request.Builder()
            .url("$BASE_URL/models/${model.ifBlank { DEFAULT_MODEL }}:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
        requestHeaders?.apply(requestBuilder)
        val request = requestBuilder
            .post(buildRequest(utterance).toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw IllegalStateException(formatError(response.code, body))
            }
            parseResponse(body)
        }
    }

    private fun buildRequest(utterance: String): JsonObject = buildJsonObject {
        putJsonArray("contents") {
            add(
                buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { add(buildJsonObject { put("text", utterance) }) }
                },
            )
        }
        putJsonObject("systemInstruction") {
            putJsonArray("parts") {
                add(
                    buildJsonObject {
                        put(
                            "text",
                            "You are the playback assistant inside the PixelPlayer music app. " +
                                "Translate the user's spoken request into the provided functions and call them. " +
                                "Prefer acting over replying: when the request maps to a function, call it. " +
                                "For song requests put the title in `query` and add the artist name when the user said it. " +
                                "Keep queries short — no words like \"song\", \"track\" or \"by\". " +
                                "If the user says \"my <name> playlist\", \"the <name> playlist\" or \"playlist <name>\", " +
                                "call play_playlist with the playlist name; never treat that name as a song. " +
                                "Multiple actions in one sentence become multiple calls, in the order the user said them. " +
                                (if (FeatureFlagsRepository.JAM_AVAILABLE) {
                                    "Jam requests use start_jam, join_jam (with the 6-character code), leave_jam and who_is_listening. "
                                } else "") +
                                "Lyric timing requests use sync_lyrics. " +
                                "Only answer with text when the request is not an action at all.",
                        )
                    },
                )
            }
        }
        putJsonArray("tools") {
            add(buildJsonObject { put("functionDeclarations", functionDeclarations()) })
        }
        putJsonObject("toolConfig") {
            putJsonObject("functionCallingConfig") { put("mode", "AUTO") }
        }
        putJsonObject("generationConfig") { put("temperature", 0.2) }
    }

    private fun functionDeclarations(): JsonArray = buildJsonArray {
        add(declaration("play_song", "Play a song from the user's library now.", queryParam("The song title, optionally followed by the artist.")))
        add(
            declaration(
                "queue_song",
                "Add a song to the queue without interrupting playback.",
                queryParam("The song title, optionally followed by the artist."),
                boolParam("play_next", "True to insert right after the current song, false to append to the end."),
            ),
        )
        add(declaration("play_album", "Play an album from the library.", queryParam("The album title, optionally followed by the artist.")))
        add(declaration("play_artist", "Play everything by an artist.", queryParam("The artist name.")))
        add(
            declaration(
                "play_playlist",
                "Play one of the user's saved playlists from this device. Use this for \"my gym playlist\" or \"playlist road trip\", not for a song.",
                queryParam("The saved playlist name."),
            ),
        )
        add(declaration("play_favorites", "Play the user's liked songs."))
        add(declaration("shuffle_library", "Shuffle the whole library."))
        add(declaration("pause_playback", "Pause the current playback."))
        add(declaration("resume_playback", "Resume playback of the current queue."))
        add(declaration("skip_next", "Skip to the next track."))
        add(declaration("skip_previous", "Go back to the previous track."))
        add(declaration("toggle_favorite", "Add or remove the current song from liked songs."))
        add(
            declaration(
                "set_shuffle",
                "Turn queue shuffling on or off.",
                boolParam("enabled", "True to enable shuffle, false to disable it."),
            ),
        )
        add(
            declaration(
                "set_repeat",
                "Change the repeat mode.",
                buildJsonObject {
                    put("name", "mode")
                    put("type", "STRING")
                    put("description", "One of: off, all, one.")
                },
            ),
        )
        add(
            declaration(
                "set_volume",
                "Set the player volume.",
                intParam("percent", "Volume from 0 to 100."),
            ),
        )
        add(
            declaration(
                "seek",
                "Jump to a position, or move forward/backwards inside the current song.",
                intParam("position_seconds", "Absolute position in seconds."),
                intParam("offset_seconds", "Seconds to move; negative rewinds, positive fast-forwards."),
            ),
        )
        add(declaration("sync_lyrics", "Generate word-level timing for the current song's lyrics."))
        if (FeatureFlagsRepository.JAM_AVAILABLE) {
            add(declaration("start_jam", "Start a Pixel Jam listening session on this device."))
            add(
                declaration(
                    "join_jam",
                    "Join a Pixel Jam by its 6-character code.",
                    stringParam("code", "The 6-character Jam code."),
                ),
            )
            add(declaration("leave_jam", "Leave the current Pixel Jam."))
            add(declaration("who_is_listening", "List the people in the current Pixel Jam."))
        }
    }

    private fun declaration(name: String, description: String, vararg params: JsonObject): JsonObject =
        buildJsonObject {
            put("name", name)
            put("description", description)
            if (params.isNotEmpty()) {
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        params.forEach { param ->
                            val paramName = param.getValue("name").jsonPrimitive.content
                            put(paramName, buildJsonObject {
                                put("type", param.getValue("type").jsonPrimitive.content)
                                (param["description"] as? JsonPrimitive)?.let { put("description", it.content) }
                            })
                        }
                    }
                    putJsonArray("required") {
                        params.filter { it["required"]?.jsonPrimitive?.content == "true" }
                            .forEach { add(it.getValue("name").jsonPrimitive.content) }
                    }
                }
            }
        }

    private fun queryParam(description: String): JsonObject = buildJsonObject {
        put("name", "query")
        put("type", "STRING")
        put("description", description)
        put("required", "true")
    }

    private fun stringParam(name: String, description: String): JsonObject = buildJsonObject {
        put("name", name)
        put("type", "STRING")
        put("description", description)
        put("required", "true")
    }

    private fun boolParam(name: String, description: String): JsonObject = buildJsonObject {
        put("name", name)
        put("type", "BOOLEAN")
        put("description", description)
    }

    private fun intParam(name: String, description: String): JsonObject = buildJsonObject {
        put("name", name)
        put("type", "INTEGER")
        put("description", description)
    }

    private fun parseResponse(body: String): VoiceInterpretation {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return VoiceInterpretation(emptyList(), null)

        root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.content?.let { reason ->
            throw IllegalStateException("Gemini blocked the request ($reason)")
        }

        val commands = mutableListOf<VoiceCommand>()
        val texts = mutableListOf<String>()
        root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray
            ?.forEach { part ->
                val partObject = part.jsonObject
                partObject["functionCall"]?.jsonObject?.let { call ->
                    val name = call["name"]?.jsonPrimitive?.content.orEmpty()
                    val args = call["args"]?.jsonObject ?: JsonObject(emptyMap())
                    VoiceCommand.fromFunctionCall(name, args)?.let(commands::add)
                }
                partObject["text"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let(texts::add)
            }

        return VoiceInterpretation(
            commands = commands.take(VoiceCommand.MAX_COMMANDS),
            reply = texts.joinToString(" ").trim().takeIf { it.isNotEmpty() },
        )
    }

    private fun formatError(code: Int, body: String): String {
        val snippet = body.replace(Regex("\\s+"), " ").trim().take(180)
        return when (code) {
            401, 403 -> "Gemini rejected the API key. Check it in Settings → AI."
            429 -> "Gemini is rate limiting this key. Try again in a moment."
            in 500..599 -> "Gemini is unavailable right now (HTTP $code)."
            else -> "Gemini request failed (HTTP $code)${if (snippet.isNotEmpty()) ": $snippet" else ""}"
        }
    }

    private companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        const val DEFAULT_MODEL = "gemini-3.1-flash-lite"
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
