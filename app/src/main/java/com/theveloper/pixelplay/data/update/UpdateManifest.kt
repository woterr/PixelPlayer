package com.theveloper.pixelplay.data.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `update.json`, published next to the APKs of every release (see scripts/make-update-manifest.sh). */
@Serializable
data class UpdateManifest(
    @SerialName("versionCode") val versionCode: Int,
    @SerialName("versionName") val versionName: String,
    @SerialName("tag") val tag: String,
    @SerialName("notes") val notes: String = "",
    /** By processor type, such as `arm64-v8a`. */
    @SerialName("apks") val apks: Map<String, Apk>,
) {
    @Serializable
    data class Apk(
        @SerialName("file") val file: String,
        @SerialName("sha256") val sha256: String,
        @SerialName("size") val size: Long,
    )

    /** The update for this phone, or null when it is not newer or has no build for its processor. */
    fun updateFor(installedCode: Int, abis: List<String>): AppUpdate? {
        if (versionCode <= installedCode || !SAFE_NAME.matches(tag)) return null
        val apk = (abis + UNIVERSAL).firstNotNullOfOrNull(apks::get) ?: return null
        if (!SAFE_NAME.matches(apk.file) || apk.size !in 1..MAX_APK_BYTES) return null
        return AppUpdate(versionCode, versionName, notes, tag, apk)
    }

    companion object {
        private const val UNIVERSAL = "universal"
        private const val MAX_APK_BYTES = 500L * 1024 * 1024
        private val SAFE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._+-]*")
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): UpdateManifest = json.decodeFromString(serializer(), text)
    }
}

data class AppUpdate(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val tag: String,
    val apk: UpdateManifest.Apk,
)
