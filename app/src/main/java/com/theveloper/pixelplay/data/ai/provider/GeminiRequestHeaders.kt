package com.theveloper.pixelplay.data.ai.provider

import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.Request
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Adds the Android application identity Google expects for API keys that are
 * restricted to this app.
 *
 * Keys created without restrictions are rejected for inference by the Gemini
 * API, and keys restricted to Android apps are accepted only when the request
 * proves which package and signing certificate sent it. Without these headers
 * a perfectly valid key looks invalid on the device even though `models.list`
 * still succeeds.
 */
@Singleton
class GeminiRequestHeaders @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val packageName: String = context.packageName

    private val certSha1: String? by lazy {
        runCatching {
            val packageInfo = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
            val signer = packageInfo.signingInfo?.apkContentsSigners?.firstOrNull()
                ?: return@runCatching null
            MessageDigest.getInstance("SHA-1")
                .digest(signer.toByteArray())
                .joinToString("") { byte -> "%02X".format(Locale.US, byte) }
        }.getOrNull()
    }

    fun apply(builder: Request.Builder): Request.Builder {
        builder.addHeader("X-Android-Package", packageName)
        certSha1?.let { builder.addHeader("X-Android-Cert", it) }
        return builder
    }
}
