package com.theveloper.pixelplay.data.jam

object JamDeepLinks {
    fun jamUri(code: String): String = "pixelplay://jam?code=${JamCode.normalize(code)}"
}
