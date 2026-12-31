package com.theveloper.pixelplay.data.lyrics.ml

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class LyricsModelStoreTest {
    @TempDir
    lateinit var folder: File

    private val content = ByteArray(300_000) { (it * 31).toByte() }
    private val file = ModelFile(
        "model", "https://example.com/model", content.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) },
    )
    private val ranges = mutableListOf<String?>()

    /** Serves [body], honouring ranges, and never touches the network. */
    private fun store(body: ByteArray) = LyricsModelStore(folder, OkHttpClient.Builder().addInterceptor { chain ->
        val range = chain.request().header("Range").also { ranges += it }
        val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
            .code(if (range == null) 200 else 206)
            .body(body.copyOfRange(from, body.size).toResponseBody())
            .build()
    }.build())

    @Test
    fun `downloads and checks a file`() = runTest {
        var progress = 0f
        store(content).download(listOf(file)) { progress = it }
        assertThat(File(folder, "model").readBytes()).isEqualTo(content)
        assertThat(progress).isEqualTo(1f)
        assertThat(folder.list()).hasLength(1)
    }

    @Test
    fun `continues after an interruption`() = runTest {
        assertThrows<IOException> { store(content.copyOf(100_000)).download(listOf(file)) {} }
        assertThat(File(folder, "model").exists()).isFalse()
        store(content).download(listOf(file)) {}
        assertThat(ranges).containsExactly(null, "bytes=100000-").inOrder()
        assertThat(File(folder, "model").readBytes()).isEqualTo(content)
    }

    @Test
    fun `refuses a file with the wrong content and starts over`() = runTest {
        assertThrows<LyricsSyncException> { store(ByteArray(content.size)).download(listOf(file)) {} }
        assertThat(folder.list()).isEmpty()
    }

    @Test
    fun `counts and deletes what is stored`() = runTest {
        val store = store(content)
        store.download(listOf(file)) {}
        assertThat(store.storedBytes()).isEqualTo(content.size)
        assertThat(store.missing(listOf(LyricsModel.TIMING))).hasSize(2)
        store.deleteAll()
        assertThat(store.storedBytes()).isEqualTo(0)
    }
}
