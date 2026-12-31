package com.theveloper.pixelplay.data.ai.provider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedModelFilterTest {

    @Test
    fun keepsChatModels() {
        listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.1-flash-lite",
            "gemini-4-argon",
            "gemini-2.5-flash",
            "gemma-4-31b-it",
            "gpt-4o",
            "llama-3.2-90b-vision-instruct",
        ).forEach { model ->
            assertTrue("$model should be usable for chat", UnifiedModelFilter.isModelUsableForChat(model))
        }
    }

    @Test
    fun filtersNonChatEndpoints() {
        listOf(
            "gemini-3.8-live",
            "gemini-3.8-flash-tts",
            "gemini-3.5-transcribe",
            "gemini-nano-banana-2.1",
            "gemini-omni-1.1-flash",
            "gemini-3.1-flash-image",
            "text-embedding-004",
            "gpt-4o-audio-preview",
        ).forEach { model ->
            assertFalse("$model should not be offered for chat", UnifiedModelFilter.isModelUsableForChat(model))
        }
    }
}
