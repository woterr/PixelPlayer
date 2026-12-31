package com.theveloper.pixelplay.data.lyrics.ml

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.service.wear.PhoneDirectWatchTransferCoordinator
import com.theveloper.pixelplay.data.youtube.YouTubeAudioStream
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Decodes any song the app can play, wherever it is stored, to 16 kHz mono. */
class SongAudioLoader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val youTube: YouTubeRepository,
    private val songSources: dagger.Lazy<PhoneDirectWatchTransferCoordinator>,
    private val http: OkHttpClient,
) {
    suspend fun load(song: Song): FloatArray = withContext(Dispatchers.IO) {
        localUri(song)?.let { return@withContext decode(it) }
        val file = File.createTempFile("lyrics_sync_", ".audio", context.cacheDir)
        try {
            val stream = youTube.takeIf { song.isYouTube }?.resolveStream(song)
            if (stream != null) {
                download(stream, file)
            } else {
                val source = songSources.get().openSongSource(song, allowProxyStreaming = true)
                    ?: throw LyricsSyncException(R.string.lyrics_sync_error_audio)
                source.use { it.inputStream.copyCancellable(file) }
            }
            decode(Uri.fromFile(file))
        } finally {
            file.delete()
        }
    }

    private fun localUri(song: Song): Uri? {
        song.path.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile && it.canRead() }
            ?.let { return Uri.fromFile(it) }
        val uri = song.contentUriString.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: return null
        return uri.takeIf { it.scheme == "content" || it.scheme == "file" }
    }

    /** In parts: YouTube slows a request for a whole song down to playback speed. */
    private suspend fun download(stream: YouTubeAudioStream, target: File) {
        val length = stream.contentLength
            ?: Uri.parse(stream.url).getQueryParameter("clen")?.toLongOrNull()
            ?: Long.MAX_VALUE
        target.delete()
        var from = 0L
        while (from < length) {
            val request = Request.Builder().url(stream.url)
                .apply { stream.requestHeaders.forEach { (name, value) -> header(name, value) } }
                .header("Range", "bytes=$from-${minOf(from + PART_BYTES, length) - 1}")
                .build()
            val received = http.newCall(request).execute().use { response ->
                // Past the end, when the length was not known.
                if (response.code == 416 && from > 0) return
                if (!response.isSuccessful) throw IOException("Audio download failed: ${response.code}")
                val size = response.body.byteStream().copyCancellable(target, append = from > 0)
                if (response.code == 200) return
                size
            }
            if (received == 0L) return
            from += received
        }
    }

    private suspend fun InputStream.copyCancellable(target: File, append: Boolean = false): Long {
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        java.io.FileOutputStream(target, append).use { output ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = read(buffer)
                if (read < 0) return total
                output.write(buffer, 0, read)
                total += read
            }
        }
    }

    private suspend fun decode(uri: Uri): FloatArray {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw LyricsSyncException(R.string.lyrics_sync_error_audio)
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            if (format.containsKey(MediaFormat.KEY_DURATION) &&
                format.getLong(MediaFormat.KEY_DURATION) > MAX_SECONDS * 1_000_000L
            ) throw LyricsSyncException(R.string.lyrics_sync_error_too_long)
            val codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                return drain(extractor, codec, format)
            } finally {
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    private suspend fun drain(extractor: MediaExtractor, codec: MediaCodec, source: MediaFormat): FloatArray {
        // What comes out can differ from what the file claims: HE-AAC doubles its rate.
        var format = source
        var resampler: MonoResampler? = null
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val size = codec.getInputBuffer(index)?.let { extractor.readSampleData(it, 0) } ?: -1
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
            if (index < 0) continue
            val buffer = codec.getOutputBuffer(index)
            if (buffer != null && info.size > 0) {
                val into = resampler ?: MonoResampler(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), 5 * 60 * SAMPLE_RATE)
                    .also { resampler = it }
                buffer.position(info.offset).limit(info.offset + info.size)
                buffer.order(ByteOrder.nativeOrder()).addTo(into, format)
                if (into.size > MAX_SECONDS * SAMPLE_RATE) throw LyricsSyncException(R.string.lyrics_sync_error_too_long)
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        return resampler?.finish() ?: throw LyricsSyncException(R.string.lyrics_sync_error_audio)
    }

    private fun ByteBuffer.addTo(resampler: MonoResampler, format: MediaFormat) {
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        val bytes = when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            else -> 2
        }
        while (remaining() >= bytes * channels) {
            var sum = 0f
            repeat(channels) {
                sum += when (encoding) {
                    AudioFormat.ENCODING_PCM_FLOAT -> getFloat()
                    AudioFormat.ENCODING_PCM_32BIT -> getInt() / 2.1474836E9f
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val low = get().toInt() and 0xFF
                        val mid = get().toInt() and 0xFF
                        ((get().toInt() shl 16) or (mid shl 8) or low) / 8_388_608f
                    }
                    else -> getShort() / 32_768f
                }
            }
            resampler.add(sum / channels)
        }
    }

    private companion object {
        const val TIMEOUT_US = 5_000L
        const val PART_BYTES = 1L shl 20
        const val MAX_SECONDS = 12 * 60
    }
}
