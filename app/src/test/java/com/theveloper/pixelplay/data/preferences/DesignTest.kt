package com.theveloper.pixelplay.data.preferences

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class DesignTest {
    @Test
    fun `a theme survives its own code`() {
        val theme = DesignTheme(
            seed = 0xFFEC407A.toInt(), palette = AlbumArtPaletteStyle.RAINBOW, contrast = 0.75f, pureBlack = true, corners = 1.6f,
            motion = MotionStyle.BOUNCY, fontWeight = -150, fontWidth = 125, fontRoundness = 30, cover = CoverShape.GEM,
        )
        assertThat(DesignTheme.decode(theme.encode())).isEqualTo(theme)
        assertThat(DesignTheme.decode(DesignTheme().encode())).isEqualTo(DesignTheme())
    }

    @Test
    fun `every choice has a code`() {
        AlbumArtPaletteStyle.entries.forEach { assertThat(DesignTheme.decode(DesignTheme(palette = it).encode())?.palette).isEqualTo(it) }
        CoverShape.entries.forEach { assertThat(DesignTheme.decode(DesignTheme(cover = it).encode())?.cover).isEqualTo(it) }
    }

    @Test
    fun `codes fit in a link`() {
        assertThat(DesignTheme(seed = -1, fontWeight = -200).encode()).matches("[A-Za-z0-9_~.-]+")
    }

    @Test
    fun `broken codes are refused`() {
        val good = DesignTheme().encode()
        listOf(null, "", "hello", good.dropLast(8), "$good~1", good.replaceFirst("1", "2"), good.replaceFirst("-", "zzzzzz"))
            .forEach { assertThat(DesignTheme.decode(it)).isNull() }
    }

    @Test
    fun `values outside the studio's range are pulled back`() {
        val palette = AlbumArtPaletteStyle.default.storageKey
        val theme = DesignTheme.decode("1~-~$palette~900~0~99999~calm~9000~1~-5~heart")!!
        assertThat(theme.contrast).isEqualTo(1f)
        assertThat(theme.corners).isEqualTo(2f)
        assertThat(theme.fontWeight).isEqualTo(300)
        assertThat(theme.fontWidth).isEqualTo(75)
        assertThat(theme.fontRoundness).isEqualTo(0)
    }

    @Test
    fun `battery saver pauses only the expensive effects`() {
        val design = Design(powerSave = true)
        assertThat(design.has(DesignEffect.RIPPLE)).isFalse()
        assertThat(design.has(DesignEffect.COLOR_FADE)).isTrue()
        assertThat(Design(enabled = emptySet()).has(DesignEffect.COLOR_FADE)).isFalse()
    }

    @Test
    fun `effect ids are unique`() {
        assertThat(NewSettings.EFFECTS).hasSize(DesignEffect.entries.size)
    }

    @Test
    fun `a group keeps its dot until all of it was seen`() {
        assertThat(NewSettings.hasNew(NewSettings.APPEARANCE, emptySet())).isTrue()
        assertThat(NewSettings.hasNew(NewSettings.APPEARANCE, NewSettings.EFFECTS)).isTrue()
        assertThat(NewSettings.hasNew(NewSettings.APPEARANCE, NewSettings.APPEARANCE)).isFalse()
    }
}
