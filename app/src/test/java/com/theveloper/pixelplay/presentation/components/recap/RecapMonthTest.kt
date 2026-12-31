package com.theveloper.pixelplay.presentation.components.recap

import com.google.common.truth.Truth.assertThat
import java.time.YearMonth
import java.time.ZonedDateTime
import org.junit.jupiter.api.Test

class RecapMonthTest {
    @Test
    fun `the first week still looks back on the month before`() {
        assertThat(recapMonth(ZonedDateTime.parse("2027-01-07T10:00:00Z"))).isEqualTo(YearMonth.of(2026, 12))
        assertThat(recapMonth(ZonedDateTime.parse("2027-01-08T10:00:00Z"))).isEqualTo(YearMonth.of(2027, 1))
    }
}
