package com.theveloper.pixelplay.data.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.TreeSet
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * Keeps streamed songs on the device, so a song played again needs no network.
 *
 * Signed stream URLs change on every resolve, so entries are keyed by video id and the
 * rendition that was fetched, never by URL. Both players of the crossfade engine share it.
 */
@OptIn(UnstableApi::class)
@Singleton
class StreamCache @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val evictor = ResizableLruEvictor(PlaybackExtras.DEFAULT_CACHE_MB.toLong() * MB)

    private val cache: SimpleCache? by lazy {
        runCatching {
            SimpleCache(File(context.cacheDir, "streams"), evictor, StandaloneDatabaseProvider(context))
        }.onFailure { Timber.w(it, "Stream cache unavailable; streaming directly") }.getOrNull()
    }

    @Volatile
    private var enabled = true

    fun configure(maxMb: Int) {
        enabled = maxMb > 0
        evictor.resize(maxMb.toLong() * MB)
        cache?.let(evictor::trim)
    }

    fun usedBytes(): Long = cache?.cacheSpace ?: 0L

    fun clear() {
        val current = cache ?: return
        current.keys.toList().forEach(current::removeResource)
    }

    fun key(videoId: String, rendition: String): String = "yt/$videoId/$rendition"

    /** A key whose song is stored from start to end, or null. */
    fun completeKey(videoId: String): String? {
        val current = cache?.takeIf { enabled } ?: return null
        val prefix = "yt/$videoId/"
        return current.keys.firstOrNull { key ->
            key.startsWith(prefix) &&
                ContentMetadata.getContentLength(current.getContentMetadata(key))
                    .let { length -> length > 0 && current.isCached(key, 0, length) }
        }
    }

    /** Reads specs that carry a cache key through the cache and everything else directly. */
    fun wrap(upstream: DataSource.Factory): DataSource.Factory = DataSource.Factory {
        KeyedDataSource(upstream.createDataSource(), cache?.let { cached(it, upstream).createDataSource() })
    }

    /** Fetches the start of a song, or all of it with a null [maxBytes]. Blocks until done. */
    fun preload(spec: DataSpec, maxBytes: Long?, onWriter: (CacheWriter) -> Unit) {
        val current = cache?.takeIf { enabled } ?: return
        val source = cached(current, DefaultDataSource.Factory(context)).createDataSource()
        val bounded = if (maxBytes == null) spec else spec.subrange(0, maxBytes)
        CacheWriter(source, bounded, null, null).also(onWriter).cache()
    }

    private fun cached(cache: SimpleCache, upstream: DataSource.Factory) = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(upstream)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    private inner class KeyedDataSource(
        private val direct: DataSource,
        private val cached: DataSource?,
    ) : DataSource {
        private var active: DataSource = direct

        override fun addTransferListener(transferListener: TransferListener) {
            direct.addTransferListener(transferListener)
            cached?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            active = if (dataSpec.key != null && enabled && cached != null) cached else direct
            return active.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active.read(buffer, offset, length)
        override fun getUri(): Uri? = active.uri
        override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders
        override fun close() = active.close()
    }

    companion object {
        const val MB = 1024L * 1024L
    }
}

/** Media3's LRU evictor has a fixed size; this one follows the setting. */
@OptIn(UnstableApi::class)
internal class ResizableLruEvictor(maxBytes: Long) : CacheEvictor {
    private val spans = TreeSet<CacheSpan> { a, b ->
        compareValuesBy(a, b, { it.lastTouchTimestamp }, { it.key }, { it.position })
    }
    private var size = 0L

    @Volatile
    private var limit = maxBytes

    fun resize(maxBytes: Long) {
        limit = maxBytes
    }

    fun trim(cache: Cache) = synchronized(cache) { evict(cache, 0) }

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length > 0) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        spans.add(span)
        size += span.length
        evict(cache, 0)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        spans.remove(span)
        size -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    private fun evict(cache: Cache, needed: Long) {
        while (size + needed > limit && spans.isNotEmpty()) cache.removeSpan(spans.first())
    }
}
