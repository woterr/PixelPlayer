package com.theveloper.pixelplay.data.lyrics.ml

import android.content.Context
import com.theveloper.pixelplay.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** A file of a model, pinned to one revision and checked against its hash. */
class ModelFile(val name: String, val url: String, val bytes: Long, val sha256: String)

/** The models are too big to ship with the app; they are fetched when first needed. */
enum class LyricsModel(val files: List<ModelFile>) {
    /** Omnilingual ASR CTC 300M, INT8 (Apache-2.0): when is each letter sung? */
    TIMING(
        "https://huggingface.co/OpenVoiceOS-Model-Exports/omnilingual-asr-ctc-300m-onnx/resolve/98c94f141593f68cbd5f180d267ca9b8e92f2a3f".let {
            listOf(
                ModelFile("ctc.onnx", "$it/model.int8.onnx", 328_094_283, "38a6cc569d46eb382f27d85b3208b883e834ff281b2057a606ec79e4ae501545"),
                ModelFile("ctc-tokens.txt", "$it/tokens.txt", 90_630, "7d99997ef207ff14c2cfe825f2aa037528ea250113cc3c6392bfe49326884ba6"),
            )
        }
    ),

    /** Whisper small, INT8 (MIT): what is being sung? */
    WRITING(
        "https://huggingface.co/onnx-community/whisper-small/resolve/36050c46d777d46dc4b5f43f6d90574fc38f8732".let {
            listOf(
                ModelFile("whisper-encoder.onnx", "$it/onnx/encoder_model_int8.onnx", 92_326_127, "2601c9eb2d345c5916d4576d36f663a7c96589740fb2273828c48c3fc2c7db75"),
                ModelFile("whisper-decoder.onnx", "$it/onnx/decoder_model_merged_int8.onnx", 156_750_845, "ec07c3cbb64172c39791e26ee870a65ac22b458c36722bfe2776b3dbf741e0c9"),
                ModelFile("whisper-vocab.json", "$it/vocab.json", 1_036_584, "50d6a919f0a0601d56a04eb583c780d18553aa388254ba3158eb6a00f13e2c1a"),
                ModelFile("whisper-config.json", "$it/generation_config.json", 3_893, "f538b28220c6a6d6f1af1458d4141cacb4ef4963df3de98a19490440c412ddf0"),
            )
        }
    ),
}

@Singleton
class LyricsModelStore internal constructor(private val folder: File, private val http: OkHttpClient) {
    @Inject
    constructor(@ApplicationContext context: Context, http: OkHttpClient) :
        this(File(context.noBackupFilesDir, "lyrics-models"), http)

    fun file(model: LyricsModel, name: String) = File(folder, model.files.first { it.name == name }.name)

    /** A file only gets its final name once its hash was checked. */
    fun missing(models: Collection<LyricsModel>): List<ModelFile> =
        models.flatMap { it.files }.filterNot { File(folder, it.name).length() == it.bytes }

    fun storedBytes(): Long = folder.listFiles().orEmpty().sumOf { it.length() }

    fun deleteAll() {
        folder.listFiles().orEmpty().forEach { it.delete() }
    }

    /** Picks up where an earlier download stopped. */
    suspend fun download(files: List<ModelFile>, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val total = files.sumOf { it.bytes }
        val needed = files.sumOf { it.bytes - partial(it).length() }
        if (folder.usableSpace < needed + SPARE_BYTES) throw LyricsSyncException(R.string.lyrics_sync_error_space)
        var before = 0L
        for (file in files) {
            fetch(file) { onProgress((before + it).toFloat() / total) }
            before += file.bytes
        }
    }

    private fun partial(file: ModelFile) = File(folder, "${file.name}.part")

    private suspend fun fetch(file: ModelFile, onBytes: (Long) -> Unit) {
        val part = partial(file)
        if (part.length() > file.bytes) part.delete()
        if (part.length() < file.bytes) {
            val from = part.length()
            val request = Request.Builder().url(file.url)
                .apply { if (from > 0) header("Range", "bytes=$from-") }
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Model download failed: ${response.code}")
                val resumed = response.code == 206
                var done = if (resumed) from else 0L
                FileOutputStream(part, resumed).use { output ->
                    val input = response.body.byteStream()
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onBytes(done)
                    }
                }
            }
        }
        if (part.length() < file.bytes) throw IOException("Model download was cut short")
        if (part.sha256() != file.sha256) {
            part.delete()
            throw LyricsSyncException(R.string.lyrics_sync_error_damaged)
        }
        if (!part.renameTo(File(folder, file.name))) throw IOException("Could not store ${file.name}")
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val SPARE_BYTES = 200L shl 20
    }
}
