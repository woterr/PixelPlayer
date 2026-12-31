package com.theveloper.pixelplay.data.ai

import com.theveloper.pixelplay.data.ai.provider.AiProviderException
import com.theveloper.pixelplay.data.ai.provider.AiProviderSupport
import com.theveloper.pixelplay.data.ai.provider.ApiKeySanitizer
import com.theveloper.pixelplay.data.ai.provider.GeminiRequestHeaders
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.worker.AiWorkerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class GeminiModel(
    val name: String,
    val displayName: String
)

@Singleton
class GeminiModelService @Inject constructor(
    private val handler: AiHandler,
    private val digestGenerator: UserProfileDigestGenerator,
    private val musicRepository: MusicRepository,
    private val workerManager: AiWorkerManager,
    private val requestHeaders: GeminiRequestHeaders,
) {

    companion object {
        private const val MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000"
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun fetchAvailableModels(apiKey: String): Result<List<GeminiModel>> {
        return withContext(Dispatchers.IO) {
            try {
                val cleanKey = ApiKeySanitizer.sanitize(apiKey)
                if (cleanKey.isBlank()) {
                    return@withContext Result.failure(Exception("API Key is required"))
                }
                val response = makeModelsListRequest(cleanKey)
                Result.success(response)
            } catch (e: Exception) {
                Timber.e(e, "Error fetching Gemini models")
                Result.failure(e)
            }
        }
    }

    private suspend fun makeModelsListRequest(apiKey: String): List<GeminiModel> {
        return withContext(Dispatchers.IO) {
            val requestBuilder = Request.Builder()
                .url(MODELS_URL)
                .header("x-goog-api-key", apiKey)
            requestHeaders.apply(requestBuilder)
            val request = requestBuilder.get().build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body.string()
                    if (!response.isSuccessful) {
                        // Never hide an auth rejection behind the default model
                        // list: models.list is what makes Settings look healthy
                        // while generation fails later.
                        throw AiProviderSupport.createException(
                            providerName = "Gemini",
                            statusCode = response.code,
                            transportMessage = response.message,
                            responseBody = body,
                            requestedModel = null,
                        )
                    }

                    val apiModels = parseModelsResponse(body)
                    val defaults = getDefaultModels()
                    (apiModels + defaults).distinctBy { it.name }.sortedWith(
                        compareBy<GeminiModel> { model ->
                            val preferred = defaults.map { it.name }
                            preferred.indexOf(model.name).takeIf { it >= 0 } ?: Int.MAX_VALUE
                        }.thenBy { it.displayName.lowercase() }
                    )
                }
            } catch (e: AiProviderException) {
                throw e
            } catch (e: IOException) {
                // Offline is not a key failure; keep the list usable and let
                // generation report the network error when it runs.
                Timber.w(e, "Could not reach Gemini models endpoint")
                getDefaultModels()
            } catch (e: Exception) {
                Timber.w(e, "Unexpected Gemini models error")
                getDefaultModels()
            }
        }
    }

    private fun parseModelsResponse(jsonResponse: String): List<GeminiModel> {
        try {
            val models = mutableListOf<GeminiModel>()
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
                    models.add(GeminiModel(
                        name = modelName,
                        displayName = formatDisplayName(modelName)
                    ))
                }
            }
            return models
        } catch (e: Exception) {
            return emptyList()
        }
    }

    fun estimateTokens(text: String): Int {
        return (text.length / 4).coerceAtLeast(1)
    }

    suspend fun performAiTask(
        prompt: String,
        type: AiSystemPromptType,
        runInBackground: Boolean = false,
        temperature: Float = 0.7f
    ): String? {
        if (runInBackground) {
            workerManager.enqueueAiTask(prompt, type, temperature)
            return null
        } else {
            val allSongs = musicRepository.getAllSongsOnce()
            val context = if (type == AiSystemPromptType.PLAYLIST || 
                            type == AiSystemPromptType.TAGGING || 
                            type == AiSystemPromptType.PERSONA) {
                digestGenerator.generateDigest(allSongs)
            } else ""

            return handler.generateContent(
                prompt = prompt,
                type = type,
                temperature = temperature,
                context = context
            )
        }
    }

    private fun isNonChatModel(modelName: String): Boolean =
        !com.theveloper.pixelplay.data.ai.provider.UnifiedModelFilter.isModelUsableForChat(modelName)

    private fun formatDisplayName(modelName: String): String {
        return modelName
            .split("-")
            .joinToString(" ") { word ->
                word.replaceFirstChar { it.uppercase() }
            }
    }

    private fun getDefaultModels(): List<GeminiModel> {
        return listOf(
            GeminiModel("gemini-3.1-flash-lite", "Gemini 3.1 Flash Lite (Recommended Default)"),
            GeminiModel("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"),
            GeminiModel("gemini-3.8-flash", "Gemini 3.8 Flash"),
            GeminiModel("gemini-3.1-pro-preview", "Gemini 3.1 Pro (Preview)"),
            GeminiModel("gemini-4-argon", "Gemini 4 Argon"),
            GeminiModel("gemini-flash-lite-latest", "Gemini Flash Lite Latest"),
            GeminiModel("gemini-flash-latest", "Gemini Flash Latest"),
            GeminiModel("gemma-4-31b-it", "Gemma 4 31B IT"),
            GeminiModel("gemma-4-26b-a4b-it", "Gemma 4 26B MoE"),
        )
    }
}
