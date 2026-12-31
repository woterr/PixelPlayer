package com.theveloper.pixelplay.data.playback.haptics

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What is being heard right now, as last told by the player, which asks for it many times a second. */
internal class SinkClock(private val nanoTime: () -> Long = SystemClock::elapsedRealtimeNanos) {
    private class Reading(val positionUs: Long, val atNanos: Long)

    @Volatile private var reading: Reading? = null
    @Volatile var speed = 1f
    @Volatile var volume = 1f
    @Volatile var isRunning = false

    /** Goes up when everything that was queued is thrown away, as after a seek. */
    @Volatile
    var generation = 0
        private set

    fun update(positionUs: Long) {
        reading = Reading(positionUs, nanoTime())
    }

    fun reset() {
        generation++
        reading = null
    }

    /** Null while nothing plays. */
    fun millisUntil(timeUs: Long): Long? {
        val last = reading ?: return null
        if (!isRunning) return null
        val aheadUs = timeUs - last.positionUs
        return (aheadUs / speed / 1_000f).toLong() - (nanoTime() - last.atNanos) / 1_000_000
    }
}

/** Listens to the sound on its way to the speaker and hands its beats to [haptics]. */
@OptIn(UnstableApi::class)
internal class BeatSink(sink: AudioSink, private val haptics: BeatHaptics) : ForwardingAudioSink(sink) {
    private val clock = SinkClock()
    private var detector: BeatDetector? = null
    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var sampleRate = 0
    private var lastBufferUs = C.TIME_UNSET

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        val isPcm = inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW && bytesPerSample(inputFormat.pcmEncoding) > 0
        if (isPcm && sampleRate == inputFormat.sampleRate && encoding == inputFormat.pcmEncoding && channels == inputFormat.channelCount) return
        encoding = if (isPcm) inputFormat.pcmEncoding else C.ENCODING_INVALID
        channels = inputFormat.channelCount
        sampleRate = inputFormat.sampleRate
        detector = null
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // The same buffer comes again until all of it has been taken.
        if (haptics.isOn && presentationTimeUs != lastBufferUs) {
            lastBufferUs = presentationTimeUs
            listen(buffer, presentationTimeUs)
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    private fun listen(buffer: ByteBuffer, startUs: Long) {
        val size = bytesPerSample(encoding)
        if (size == 0 || channels <= 0 || sampleRate <= 0) return
        val beats = detector ?: BeatDetector(sampleRate) { haptics.schedule(it, clock) }.also { detector = it }
        val data = buffer.duplicate().order(ByteOrder.nativeOrder())
        val frames = data.remaining() / (size * channels)
        for (frame in 0 until frames) {
            var sum = 0f
            repeat(channels) { sum += data.sample() }
            beats.add(sum / channels, startUs + frame * 1_000_000L / sampleRate)
        }
    }

    private fun ByteBuffer.sample(): Float = when (encoding) {
        C.ENCODING_PCM_16BIT -> short / 32_768f
        C.ENCODING_PCM_FLOAT -> float
        C.ENCODING_PCM_32BIT -> int / 2_147_483_648f
        // 24 bits, the lowest first.
        else -> ((get().toInt() and 0xFF) or ((get().toInt() and 0xFF) shl 8) or (get().toInt() shl 16)) / 8_388_608f
    }

    private fun bytesPerSample(encoding: Int) = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
        else -> 0
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = super.getCurrentPositionUs(sourceEnded).also {
        if (it != AudioSink.CURRENT_POSITION_NOT_SET) clock.update(it)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        super.setPlaybackParameters(playbackParameters)
        clock.speed = playbackParameters.speed
    }

    override fun setVolume(volume: Float) {
        super.setVolume(volume)
        clock.volume = volume
    }

    override fun play() {
        super.play()
        clock.isRunning = true
    }

    override fun pause() {
        super.pause()
        clock.isRunning = false
    }

    override fun flush() {
        super.flush()
        forget()
    }

    override fun reset() {
        super.reset()
        clock.isRunning = false
        forget()
    }

    private fun forget() {
        clock.reset()
        detector = null
        lastBufferUs = C.TIME_UNSET
    }
}
