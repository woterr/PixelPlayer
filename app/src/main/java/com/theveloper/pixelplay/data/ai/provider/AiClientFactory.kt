package com.theveloper.pixelplay.data.ai.provider

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Factory for creating AI client instances based on provider type
 */
@Singleton
class AiClientFactory @Inject constructor(
    private val geminiRequestHeaders: GeminiRequestHeaders,
) {
    
    /**
     * Create an AI client for the specified provider
     * @param provider The AI provider type
     * @param apiKey The API key for the provider
     * @return AiClient instance
     */
    fun createClient(provider: AiProvider, apiKey: String): AiClient {
        val cleanKey = ApiKeySanitizer.sanitize(apiKey)
        if (cleanKey.isBlank()) {
            throw IllegalArgumentException("API Key cannot be blank for ${provider.displayName}")
        }
        
        return when (provider) {
            AiProvider.GEMINI -> GeminiAiClient(cleanKey, geminiRequestHeaders)
            AiProvider.DEEPSEEK -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://api.deepseek.com",
                defaultModelId = "deepseek-chat",
                providerName = "DeepSeek"
            )
            AiProvider.GROQ -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://api.groq.com/openai/v1",
                defaultModelId = "llama-3.1-8b-instant",
                providerName = "Groq"
            )
            AiProvider.MISTRAL -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://api.mistral.ai/v1",
                defaultModelId = "mistral-large-latest",
                providerName = "Mistral"
            )
            AiProvider.NVIDIA -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://integrate.api.nvidia.com/v1",
                defaultModelId = "meta/llama-3.1-8b-instruct",
                providerName = "NVIDIA NIM"
            )
            AiProvider.KIMI -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://api.moonshot.cn/v1",
                defaultModelId = "moonshot-v1-8k",
                providerName = "Moonshot Kimi"
            )
            AiProvider.GLM -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://open.bigmodel.cn/api/paas/v4",
                defaultModelId = "glm-4",
                providerName = "Zhipu GLM"
            )
            AiProvider.OPENAI -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://api.openai.com/v1",
                defaultModelId = "gpt-4o-mini",
                providerName = "OpenAI"
            )
            AiProvider.OPENROUTER -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://openrouter.ai/api/v1",
                defaultModelId = "google/gemini-2.0-flash-lite-preview-02-05:free",
                providerName = "OpenRouter"
            )
            AiProvider.OLLAMA -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "https://api.ollama.ai/v1",
                defaultModelId = "llama3",
                providerName = "Ollama"
            )
            AiProvider.CUSTOM -> GenericOpenAiClient(
                apiKey = cleanKey,
                baseUrl = "",
                defaultModelId = "",
                providerName = "Custom Provider"
            )
        }
    }

    fun createClientWithUrl(provider: AiProvider, apiKey: String, baseUrl: String): AiClient {
        val displayName = provider.displayName
        return GenericOpenAiClient(
            apiKey = ApiKeySanitizer.sanitize(apiKey),
            baseUrl = baseUrl.trimEnd('/'),
            defaultModelId = "",
            providerName = displayName,
        )
    }
}
