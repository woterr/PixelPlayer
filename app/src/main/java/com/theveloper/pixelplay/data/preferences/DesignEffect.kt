package com.theveloper.pixelplay.data.preferences

import androidx.annotation.StringRes
import com.theveloper.pixelplay.R

/**
 * Every visual extra with its own switch. The effects screen is built from this list.
 * [id] is stored, so it must stay the same.
 */
enum class DesignEffect(
    val id: String,
    val group: Group,
    @StringRes val title: Int,
    @StringRes val text: Int,
    val default: Boolean = true,
    /** Costs enough that battery saver turns it off. */
    val pausedInPowerSave: Boolean = false,
) {
    COLOR_FADE("color_fade", Group.PLAYER, R.string.effect_color_fade, R.string.effect_color_fade_text),
    SONG_SHAPES("song_shapes", Group.PLAYER, R.string.effect_song_shapes, R.string.effect_song_shapes_text),
    LIKE_BURST("like_burst", Group.PLAYER, R.string.effect_like_burst, R.string.effect_like_burst_text, pausedInPowerSave = true),
    TITLE_ROLL("title_roll", Group.PLAYER, R.string.effect_title_roll, R.string.effect_title_roll_text),
    PLAY_MORPH("play_morph", Group.PLAYER, R.string.effect_play_morph, R.string.effect_play_morph_text),
    PLAYER_TAP_SHARE("player_tap_share", Group.PLAYER, R.string.effect_player_tap_share, R.string.effect_player_tap_share_text),
    COVER_GROW("cover_grow", Group.APP, R.string.effect_cover_grow, R.string.effect_cover_grow_text, pausedInPowerSave = true),
    RIPPLE("ripple", Group.APP, R.string.effect_ripple, R.string.effect_ripple_text, pausedInPowerSave = true),
    PRESS_BOUNCE("press_bounce", Group.APP, R.string.effect_press_bounce, R.string.effect_press_bounce_text),
    BOLD_HEADINGS("bold_headings", Group.APP, R.string.effect_bold_headings, R.string.effect_bold_headings_text),
    BUTTON_GROUPS("button_groups", Group.CONTROLS, R.string.effect_button_groups, R.string.effect_button_groups_text),
    SPLIT_PLAY("split_play", Group.CONTROLS, R.string.effect_split_play, R.string.effect_split_play_text),
    ADD_MENU("add_menu", Group.CONTROLS, R.string.effect_add_menu, R.string.effect_add_menu_text),
    // Off at first: long tab names, as in French, do not fit beside the icons on a narrow phone.
    WIDE_TABS("wide_tabs", Group.CONTROLS, R.string.effect_wide_tabs, R.string.effect_wide_tabs_text, default = false),
    SIDE_RAIL("side_rail", Group.CONTROLS, R.string.effect_side_rail, R.string.effect_side_rail_text),
    ;

    enum class Group(@StringRes val title: Int) {
        PLAYER(R.string.effects_player),
        APP(R.string.effects_app),
        CONTROLS(R.string.effects_controls),
    }
}

/** The look of the app: the [theme] and which [effects] run right now. */
data class Design(
    val theme: DesignTheme = DesignTheme(),
    val enabled: Set<DesignEffect> = DesignEffect.entries.filterTo(mutableSetOf()) { it.default },
    val powerSave: Boolean = false,
) {
    fun has(effect: DesignEffect): Boolean = effect in enabled && !(powerSave && effect.pausedInPowerSave)
}

/** Settings that show a dot until they have been seen. */
object NewSettings {
    const val STUDIO = "theme_studio"
    const val AUTOMATION = "automation"
    const val GLANCE = "music_glance"
    const val YOUTUBE_SYNC = "youtube_sync"
    const val YOUTUBE_LINKS = "youtube_links"
    const val PLAYLIST_IMPORT = "playlist_import"

    val EFFECTS: Set<String> = DesignEffect.entries.mapTo(mutableSetOf()) { it.id }
    val APPEARANCE: Set<String> = EFFECTS + STUDIO

    fun hasNew(group: Set<String>, seen: Set<String>): Boolean = !seen.containsAll(group)
}
