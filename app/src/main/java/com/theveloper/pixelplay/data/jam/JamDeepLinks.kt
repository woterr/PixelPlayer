package com.theveloper.pixelplay.data.jam

import android.net.Uri

sealed interface JamDeepLink {
    data class Join(val code: String) : JamDeepLink
    data class Track(val youtubeId: String) : JamDeepLink
}

object JamDeepLinks {
    const val SCHEME = "pixelplay"
    const val HOST_JAM = "jam"
    const val HOST_TRACK = "track"

    fun jamUri(code: String): String = "$SCHEME://$HOST_JAM?code=${JamCode.normalize(code)}"

    fun trackUri(youtubeId: String): String = "$SCHEME://$HOST_TRACK?yt=$youtubeId"

    fun parse(uri: Uri?): JamDeepLink? {
        if (uri == null || uri.scheme?.lowercase() != SCHEME) return null
        return when (uri.host?.lowercase()) {
            HOST_JAM -> {
                val code = uri.getQueryParameter("code")
                    ?: uri.pathSegments.firstOrNull()
                    ?: return null
                JamCode.normalize(code).takeIf(JamCode::isValid)?.let(JamDeepLink::Join)
            }

            HOST_TRACK -> uri.getQueryParameter("yt")
                ?.takeIf { it.isNotBlank() }
                ?.let(JamDeepLink::Track)

            else -> null
        }
    }
}
