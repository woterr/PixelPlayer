package com.theveloper.pixelplay.data.ai.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Gemini provider implementation.
 *
 * Generation talks directly to the Generative Language REST API (the same endpoint
 * used for model listing) instead of the deprecated `com.google.ai.client.generativeai`
 * SDK. This keeps generation in lockstep with whatever models the API actually serves,
 * so any model the user selects works as long as their key supports it.
 */
class GeminiAiClient(
    apiKey: String,
    private val requestHeaders: GeminiRequestHeaders? = null,
) : AiClient {

    private val apiKey = ApiKeySanitizer.sanitize(apiKey)

    companion object {
        private const val DEFAULT_GEMINI_MODEL = "gemini-3.1-flash-lite"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"

        /**
         * Gemini 4 and 3.6+ ignore sampling parameters and will reject them in
         * a future API version, so they are omitted for those models.
         */
        private val MODERN_MODEL = Regex("""^gemini-(?:4(?:[.-]|$)|3\.(?:6|7|8)(?:[.-]|$))""")
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    @Serializable
    private data class Part(
        val text: String? = null,
        /** Gemini 3.x can return internal reasoning parts alongside the answer. */
        val thought: Boolean? = null,
    )

    @Serializable
    private data class Content(val role: String? = null, val parts: List<Part>)

    @Serializable
    private data class GenerationConfig(
        val temperature: Double? = null,
        val topK: Int? = null,
        val topP: Double? = null,
        @SerialName("maxOutputTokens") val maxOutputTokens: Int = 8192,
        @SerialName("presencePenalty") val presencePenalty: Double? = null,
        @SerialName("frequencyPenalty") val frequencyPenalty: Double? = null
    )

    @Serializable
    private data class GenerateRequest(
        val contents: List<Content>,
        val systemInstruction: Content? = null,
        val generationConfig: GenerationConfig
    )

    @Serializable
    private data class Candidate(
        val content: Content? = null,
        val finishReason: String? = null
    )

    @Serializable
    private data class PromptFeedback(
        val blockReason: String? = null
    )

    @Serializable
    private data class GenerateResponse(
        val candidates: List<Candidate> = emptyList(),
        val promptFeedback: PromptFeedback? = null
    )

    override suspend fun generateContent(
        model: String,
        systemPrompt: String,
        prompt: String,
        temperature: Float,
        topP: Float,
        topK: Int,
        maxTokens: Int,
        presencePenalty: Float,
        frequencyPenalty: Float
    ): String {
        return withContext(Dispatchers.IO) {
            val resolvedModel = model.ifBlank { DEFAULT_GEMINI_MODEL }
            val includeSampling = !MODERN_MODEL.containsMatchIn(resolvedModel)

            val requestBody = GenerateRequest(
                contents = listOf(Content(role = "user", parts = listOf(Part(prompt)))),
                systemInstruction = systemPrompt
                    .takeIf { it.isNotBlank() }
                    ?.let { Content(parts = listOf(Part(it))) },
                generationConfig = GenerationConfig(
                    temperature = temperature.toDouble().takeIf { includeSampling },
                    topK = topK.takeIf { includeSampling },
                    topP = topP.toDouble().takeIf { includeSampling },
                    maxOutputTokens = maxTokens,
                    presencePenalty = presencePenalty.toDouble().takeIf { it != 0.0 },
                    frequencyPenalty = frequencyPenalty.toDouble().takeIf { it != 0.0 }
                )
            )

            val jsonBody = json.encodeToString(GenerateRequest.serializer(), requestBody)
            val body = jsonBody.toRequestBody("application/json".toMediaType())

            val request = requestBuilder("$BASE_URL/models/$resolvedModel:generateContent")
                .post(body)
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val responseBody = response.body.string()

                    if (!response.isSuccessful) {
                        throw AiProviderSupport.createException(
                            providerName = "Gemini",
                            statusCode = response.code,
                            transportMessage = response.message,
                            responseBody = responseBody,
                            requestedModel = resolvedModel
                        )
                    }

                    val parsed = json.decodeFromString<GenerateResponse>(responseBody)

                    parsed.promptFeedback?.blockReason?.let { reason ->
                        throw AiProviderSupport.createException(
                            providerName = "Gemini",
                            statusCode = response.code,
                            transportMessage = "Request was blocked by Gemini (reason: $reason). Try rephrasing your prompt.",
                            responseBody = responseBody,
                            requestedModel = resolvedModel
                        )
                    }

                    val candidate = parsed.candidates.firstOrNull()
                    val text = candidate
                        ?.content
                        ?.parts
                        ?.asSequence()
                        ?.filter { it.thought != true }
                        ?.mapNotNull { it.text }
                        ?.joinToString("")
                        ?.takeIf { it.isNotBlank() }

                    text ?: throw AiProviderSupport.createException(
                        providerName = "Gemini",
                        statusCode = response.code,
                        transportMessage = buildString {
                            append("Gemini returned no visible text")
                            candidate?.finishReason?.let { append(" (finish reason: $it)") }
                            append(". The model may have spent the token budget on internal reasoning, filtered the content, or returned a tool call.")
                        },
                        responseBody = responseBody,
                        requestedModel = resolvedModel
                    )
                }
            } catch (e: Exception) {
                throw AiProviderSupport.wrapThrowable("Gemini", e, resolvedModel)
            }
        }
    }

    override suspend fun countTokens(model: String, systemPrompt: String, prompt: String): Int {
        return withContext(Dispatchers.IO) {
            val resolvedModel = model.ifBlank { DEFAULT_GEMINI_MODEL }
            try {
                val requestBody = GenerateRequest(
                    contents = listOf(Content(role = "user", parts = listOf(Part(prompt)))),
                    systemInstruction = systemPrompt
                        .takeIf { it.isNotBlank() }
                        ?.let { Content(parts = listOf(Part(it))) },
                    generationConfig = GenerationConfig(temperature = 0.0)
                )
                val jsonBody = json.encodeToString(GenerateRequest.serializer(), requestBody)
                val body = jsonBody.toRequestBody("application/json".toMediaType())

                val request = requestBuilder("$BASE_URL/models/$resolvedModel:countTokens")
                    .post(body)
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext (prompt.length / 4) + (systemPrompt.length / 4)
                    }
                    val totalTokens = Regex(""""totalTokens"\s*:\s*(\d+)""")
                        .find(response.body.string())
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.toIntOrNull()
                    totalTokens ?: ((prompt.length / 4) + (systemPrompt.length / 4))
                }
            } catch (e: Exception) {
                (prompt.length / 4) + (systemPrompt.length / 4)
            }
        }
    }

    override suspend fun getAvailableModels(apiKey: String): List<String> {
        return withContext(Dispatchers.IO) {
            try {
                val request = requestBuilder("$BASE_URL/models?pageSize=1000")
                    .header("x-goog-api-key", ApiKeySanitizer.sanitize(apiKey).ifBlank { this@GeminiAiClient.apiKey })
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        parseModelsFromResponse(response.body.string())
                    } else {
                        getDefaultModels()
                    }
                }
            } catch (e: Exception) {
                getDefaultModels()
            }
        }
    }

    override suspend fun validateApiKey(apiKey: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val request = requestBuilder("$BASE_URL/models?pageSize=1")
                    .header("x-goog-api-key", ApiKeySanitizer.sanitize(apiKey).ifBlank { this@GeminiAiClient.apiKey })
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { it.isSuccessful }
            } catch (e: Exception) {
                false
            }
        }
    }

    override fun getDefaultModel(): String = DEFAULT_GEMINI_MODEL

    private fun requestBuilder(url: String): Request.Builder {
        // Add the key first; callers that validate another key override it.
        val builder = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
        requestHeaders?.apply(builder)
        return builder
    }

    private fun parseModelsFromResponse(jsonResponse: String): List<String> {
        try {
            val models = mutableListOf<String>()
            val modelPattern = """"name":\s*"(models/[^"]+)"""".toRegex()
            val matches = modelPattern.findAll(jsonResponse)

            for (match in matches) {
                val fullName = match.groupValues[1]
                val modelName = fullName.removePrefix("models/")

                // Only exclude models that can't do text generation. Never filter by
                // version — let the user pick any chat-capable model their key supports.
                if ((modelName.startsWith("gemini", ignoreCase = true) ||
                     modelName.startsWith("gemma", ignoreCase = true)) &&
                    !isNonChatModel(modelName)) {
                    models.add(modelName)
                }
            }

            val defaults = getDefaultModels()
            return (models + defaults).distinct().sorted()
        } catch (e: Exception) {
            return getDefaultModels()
        }
    }

    private fun isNonChatModel(modelName: String): Boolean {
        return !UnifiedModelFilter.isModelUsableForChat(modelName)
    }

    private fun getDefaultModels(): List<String> {
        return listOf(
            "gemini-3.1-flash-lite",
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-3.1-pro-preview",
            "gemini-4-argon",
            "gemini-flash-latest",
        )
    }
}
