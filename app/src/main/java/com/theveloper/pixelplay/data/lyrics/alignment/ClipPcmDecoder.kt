package com.theveloper.pixelplay.data.lyrics.alignment

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PcmClip(
    val samples: FloatArray,
    val sampleRate: Int,
)

private class FloatAccumulator(initialCapacity: Int) {
    private var data = FloatArray(initialCapacity.coerceAtLeast(1024))
    var size: Int = 0
        private set

    fun add(value: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

/**
 * Decodes a local audio file to mono floats while preserving its native sample
 * rate. The alignment pipeline downmixes/resamples afterwards; doing it here
 * keeps MediaCodec's interleaved layout out of the higher layers.
 */
object ClipPcmDecoder {

    private const val TIMEOUT_US = 10_000L
    private const val ENCODING_PCM_16BIT = 2
    private const val ENCODING_PCM_FLOAT = 4

    suspend fun decode(
        context: Context,
        uri: Uri,
        maxSeconds: Int = 6 * 60,
    ): Result<PcmClip> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                val trackIndex = findAudioTrack(extractor)
                if (trackIndex < 0) error("No audio track found")
                extractor.selectTrack(trackIndex)
                val format = extractor.getTrackFormat(trackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Audio MIME missing")
                val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)
                val pcmEncoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, ENCODING_PCM_16BIT)
                val maxSamples = sampleRate.toLong() * maxSeconds

                val decoder = MediaCodec.createDecoderByType(mime)
                decoder.configure(format, null, null, 0)
                decoder.start()
                val output = FloatAccumulator(sampleRate * 30)
                val info = MediaCodec.BufferInfo()
                var endOfStream = false
                try {
                    while (!endOfStream && output.size.toLong() < maxSamples) {
                        val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inputIndex >= 0) {
                            val input = decoder.getInputBuffer(inputIndex)
                            if (input == null) {
                                decoder.queueInputBuffer(
                                    inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                endOfStream = true
                            } else {
                                val size = extractor.readSampleData(input, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(
                                        inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    endOfStream = true
                                } else {
                                    decoder.queueInputBuffer(
                                        inputIndex, 0, size, extractor.sampleTime, 0,
                                    )
                                    extractor.advance()
                                }
                            }
                        }

                        var outputIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                        while (outputIndex >= 0) {
                            val buffer = decoder.getOutputBuffer(outputIndex)
                            if (buffer != null && info.size > 0) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                appendMono(buffer, pcmEncoding, channels, output, maxSamples)
                            }
                            decoder.releaseOutputBuffer(outputIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                endOfStream = true
                            }
                            outputIndex = decoder.dequeueOutputBuffer(info, 0)
                        }
                    }
                } finally {
                    runCatching { decoder.stop() }
                    decoder.release()
                }
                if (output.size == 0) error("Decoder produced no samples")
                PcmClip(samples = output.toArray(), sampleRate = sampleRate)
            } finally {
                extractor.release()
            }
        }
    }

    private fun appendMono(
        buffer: java.nio.ByteBuffer,
        pcmEncoding: Int,
        channels: Int,
        output: FloatAccumulator,
        maxSamples: Long,
    ) {
        when (pcmEncoding) {
            ENCODING_PCM_FLOAT -> {
                val floats = buffer.asFloatBuffer()
                while (floats.hasRemaining()) {
                    var sum = 0f
                    var count = 0
                    repeat(channels) {
                        if (floats.hasRemaining()) {
                            sum += floats.get()
                            count++
                        }
                    }
                    if (count > 0) output.add(sum / count)
                    if (output.size.toLong() >= maxSamples) return
                }
            }

            else -> {
                val shorts = buffer.asShortBuffer()
                while (shorts.hasRemaining()) {
                    var sum = 0f
                    var count = 0
                    repeat(channels) {
                        if (shorts.hasRemaining()) {
                            sum += shorts.get() / Short.MAX_VALUE.toFloat()
                            count++
                        }
                    }
                    if (count > 0) output.add(sum / count)
                    if (output.size.toLong() >= maxSamples) return
                }
            }
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
            if (mime?.startsWith("audio/") == true) return index
        }
        return -1
    }
}
