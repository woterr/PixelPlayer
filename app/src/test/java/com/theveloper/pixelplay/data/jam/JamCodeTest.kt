package com.theveloper.pixelplay.data.jam

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JamCodeTest {

    @Test
    fun `generates valid codes`() {
        repeat(200) {
            val code = JamCode.generate()
            assertEquals(JamCode.LENGTH, code.length)
            assertTrue(JamCode.isValid(code))
        }
    }

    @Test
    fun `normalizes pasted invite codes`() {
        assertEquals("ABC234", JamCode.normalize(" abc-234 "))
        assertEquals("ABCDEF", JamCode.normalize("pixelplay://jam?code=ABCDEF"))
    }

    @Test
    fun `rejects ambiguous or short codes`() {
        assertFalse(JamCode.isValid("ABC"))
        assertFalse(JamCode.isValid("AB0O12"))
    }
}
