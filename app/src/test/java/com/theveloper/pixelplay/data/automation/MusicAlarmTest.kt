package com.theveloper.pixelplay.data.automation

import com.google.common.truth.Truth.assertThat
import java.time.ZonedDateTime
import org.junit.jupiter.api.Test

class MusicAlarmTest {
    private val alarm = MusicAlarm(id = 1, hour = 7, minute = 0)
    private fun at(text: String) = ZonedDateTime.parse(text)

    @Test
    fun `an alarm without days rings today or tomorrow`() {
        assertThat(alarm.nextRing(at("2026-12-31T06:59:00+01:00[Europe/Berlin]"))).isEqualTo(at("2026-12-31T07:00:00+01:00[Europe/Berlin]"))
        assertThat(alarm.nextRing(at("2026-12-31T07:00:00+01:00[Europe/Berlin]"))).isEqualTo(at("2027-01-01T07:00:00+01:00[Europe/Berlin]"))
    }

    @Test
    fun `a weekly alarm waits for its day and a full week if needed`() {
        // 2026-12-31 is a Thursday.
        val monday = alarm.copy(days = setOf(1))
        assertThat(monday.nextRing(at("2026-12-31T06:00:00Z[UTC]"))).isEqualTo(at("2027-01-04T07:00:00Z[UTC]"))
        val thursday = alarm.copy(days = setOf(4))
        assertThat(thursday.nextRing(at("2026-12-31T08:00:00Z[UTC]"))).isEqualTo(at("2027-01-07T07:00:00Z[UTC]"))
    }

    @Test
    fun `the hour stays the same when the clocks change`() {
        val next = alarm.nextRing(at("2027-03-27T08:00:00+01:00[Europe/Berlin]"))
        assertThat(next).isEqualTo(at("2027-03-28T07:00:00+02:00[Europe/Berlin]"))
    }

    @Test
    fun `a source survives being stored and unknown text is ignored`() {
        val source = MusicSource(MusicSource.Kind.PLAYLIST, "abc", shuffle = false)
        assertThat(MusicSource.decode(source.encode())).isEqualTo(source)
        assertThat(MusicSource.decode("nonsense")).isNull()
        assertThat(MusicSource.decode(null)).isNull()
    }
}
