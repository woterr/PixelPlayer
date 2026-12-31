package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.theveloper.pixelplay.data.preferences.PlayerStyle
import com.theveloper.pixelplay.presentation.components.LocalMaterialTheme

/**
 * Draws [style]. These are Compose ports of the player styles of Koda
 * (https://github.com/Ivorisnoob/Koda, GPL-3.0), rebuilt on PixelPlayer's own state,
 * artwork, colours and seek bar. [PlayerStyle.CLASSIC] is drawn by FullPlayerContent.
 */
@Composable
internal fun StyledPlayer(
    style: PlayerStyle,
    model: StyledPlayerModel,
    actions: StyledPlayerActions,
    positionProvider: () -> Long,
    seekBar: StyledSeekBar,
) {
    MaterialTheme(
        colorScheme = LocalMaterialTheme.current,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
    ) {
        when (style) {
            PlayerStyle.CLASSIC -> Unit
            PlayerStyle.EDITORIAL -> EditorialPlayer(model, actions, seekBar)
            PlayerStyle.GESTURE -> GesturePlayer(model, actions, seekBar)
            PlayerStyle.CANVAS -> CanvasPlayer(model, actions, rememberStyleProgress(model, positionProvider, actions.onSeek))
            PlayerStyle.BENTO -> BentoPlayer(model, actions, rememberStyleProgress(model, positionProvider, actions.onSeek))
            PlayerStyle.STICKER -> StickerPlayer(model, actions, seekBar)
            PlayerStyle.MORPH -> MorphPlayer(model, actions, rememberStyleProgress(model, positionProvider, actions.onSeek), seekBar)
            PlayerStyle.DIAL -> DialPlayer(model, actions, rememberStyleProgress(model, positionProvider, actions.onSeek))
            PlayerStyle.HERO -> HeroPlayer(model, actions, seekBar)
        }
    }
}
