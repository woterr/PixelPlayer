package com.theveloper.pixelplay.data.preferences

/**
 * Look of the expanded player. [CLASSIC] is PixelPlayer's own layout; the rest are
 * ports of Koda's player styles. [storageKey] is persisted, so never rename one.
 */
enum class PlayerStyle(val storageKey: String) {
    CLASSIC("classic"),
    EDITORIAL("editorial"),
    GESTURE("gesture"),
    CANVAS("canvas"),
    BENTO("bento"),
    STICKER("sticker"),
    MORPH("morph"),
    DIAL("dial"),
    HERO("hero");

    companion object {
        fun fromStorageKey(key: String?): PlayerStyle =
            entries.firstOrNull { it.storageKey == key } ?: CLASSIC
    }
}
