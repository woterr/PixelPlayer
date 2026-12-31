package com.theveloper.pixelplay.data.download

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Finds the downloaded file of a YouTube song, so playing it needs no connection. */
@Singleton
class DownloadedSongs @Inject constructor(@ApplicationContext private val context: Context) {

    /** Not for the main thread. */
    fun find(title: String, artist: String): Uri? {
        val names = TrackDownloadManager.candidateFilenames(artist, title).toList()
        val marks = names.joinToString(",") { "?" }
        return runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.IS_PENDING} = 0 AND ${MediaStore.Audio.Media.SIZE} > 0 AND " +
                    "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} IN ($marks)",
                arrayOf("Music/${TrackDownloadManager.PUBLIC_DIR_NAME}%") + names,
                null,
            )?.use { rows ->
                if (rows.moveToFirst()) {
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, rows.getLong(0))
                } else null
            }
        }.getOrNull()
    }
}
