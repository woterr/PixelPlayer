package com.theveloper.pixelplay.data.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Test

class ApiKeySanitizerTest {

    @Test
    fun stripsWhitespaceQuotesAndZeroWidthCharacters() {
        assertEquals(
            "AIzaSyExampleKey",
            ApiKeySanitizer.sanitize("\uFEFF  \"AIzaSyExa\u200BmpleKey\"\n"),
        )
    }

    @Test
    fun unwrapsEnvironmentAssignmentsAndUrls() {
        assertEquals(
            "AIzaSyExampleKey",
            ApiKeySanitizer.sanitize("GEMINI_API_KEY=AIzaSyExampleKey"),
        )
        assertEquals(
            "AIzaSyExampleKey",
            ApiKeySanitizer.sanitize("https://example.test/?key=AIzaSyExampleKey&x=1"),
        )
        assertEquals(
            "AIzaSyExampleKey",
            ApiKeySanitizer.sanitize("API key: AIzaSyExampleKey"),
        )
    }

    @Test
    fun removesBearerPrefix() {
        assertEquals("AIzaSyExampleKey", ApiKeySanitizer.sanitize("Bearer AIzaSyExampleKey"))
    }

    @Test
    fun keepsAuthKeysWithDotsAndEquals() {
        assertEquals("AQ.Ab8Example==", ApiKeySanitizer.sanitize("  AQ.Ab8Example==  "))
    }
}
