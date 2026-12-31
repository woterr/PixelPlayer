package com.theveloper.pixelplay.data.update

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class UpdateManifestTest {
    private fun manifest(code: Int = 10, tag: String = "v0.8.0", file: String = "a.apk", abi: String = "arm64-v8a") =
        UpdateManifest.parse(
            """{"versionCode":$code,"versionName":"0.8.0","tag":"$tag","notes":"New","later":1,
               "apks":{"$abi":{"file":"$file","sha256":"ab","size":5}}}"""
        )

    private val phone = listOf("arm64-v8a", "armeabi-v7a")

    @Test
    fun `only a higher version code is an update`() {
        assertThat(manifest(10).updateFor(9, phone)?.versionName).isEqualTo("0.8.0")
        assertThat(manifest(9).updateFor(9, phone)).isNull()
        assertThat(manifest(8).updateFor(9, phone)).isNull()
    }

    @Test
    fun `the build for the phone's processor is used`() {
        assertThat(manifest(abi = "armeabi-v7a").updateFor(9, phone)?.apk?.file).isEqualTo("a.apk")
        assertThat(manifest(abi = "x86_64").updateFor(9, phone)).isNull()
        assertThat(manifest(abi = "universal").updateFor(9, phone)).isNotNull()
    }

    @Test
    fun `names that lead out of the release are refused`() {
        assertThat(manifest(file = "../../other/x.apk").updateFor(9, phone)).isNull()
        assertThat(manifest(tag = "../x").updateFor(9, phone)).isNull()
    }
}
