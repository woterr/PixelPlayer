package com.theveloper.pixelplay.data.youtube

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test

class DirectStreamsTest {
    private fun parse(text: String) = parseDirectStreams(Json.parseToJsonElement(text).jsonObject, "abc", nowMs = 1_000L)

    @Test
    fun `reads the audio that can be opened as it is`() {
        val streams = parse(
            """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[
              {"itag":137,"mimeType":"video/mp4; codecs=\"avc1\"","url":"https://r1.googlevideo.com/v?expire=9"},
              {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","url":"https://r1.googlevideo.com/a?expire=1798770000",
               "bitrate":130000,"averageBitrate":129500,"audioSampleRate":"44100","approxDurationMs":"218000","contentLength":"3533188"},
              {"itag":140,"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","url":"https://r1.googlevideo.com/dub","audioTrack":{"audioIsDefault":false}},
              {"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","url":"https://r1.googlevideo.com/loud","isDrc":true},
              {"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","signatureCipher":"s=1"}
            ]}}""",
        )

        val stream = streams.single()
        assertThat(stream.itag).isEqualTo(140)
        assertThat(stream.mimeType).isEqualTo("audio/mp4")
        assertThat(stream.codec).isEqualTo("mp4a.40.2")
        assertThat(stream.bitrate).isEqualTo(129_500)
        assertThat(stream.contentLength).isEqualTo(3_533_188L)
        assertThat(stream.durationMs).isEqualTo(218_000L)
        assertThat(stream.expiresAtEpochMs).isEqualTo(1_798_770_000_000L)
        assertThat(stream.isDirect).isTrue()
    }

    @Test
    fun `a song YouTube holds back is left to NewPipe`() {
        assertThat(parse("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")).isEmpty()
        assertThat(parse("""{"playabilityStatus":{"status":"OK"}}""")).isEmpty()
    }

    @Test
    fun `the player and the check ask for the song at full speed`() {
        val request = playbackProbeRequest("https://r1.googlevideo.com/a", mapOf("User-Agent" to "x"))
        assertThat(request.header("Range")).isEqualTo("bytes=0-")
    }
}
