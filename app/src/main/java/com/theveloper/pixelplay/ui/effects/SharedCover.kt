package com.theveloper.pixelplay.ui.effects

import com.theveloper.pixelplay.presentation.navigation.Screen
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.ui.theme.AppDesign

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedCovers = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** The page this is on, which is coming or going during a transition. */
val LocalPageVisibility = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * On an album's card in a list and on the header of its page: the one grows into the other.
 * Each is scaled rather than laid out again, so a frame costs no more than drawing two layers.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedCover(albumId: Long, corner: Dp): Modifier {
    val transition = LocalSharedCovers.current ?: return this
    val page = LocalPageVisibility.current ?: return this
    if (!AppDesign.has(DesignEffect.COVER_GROW)) return this
    // Both ends have the corners of a card in the list, and only the header loses them on the way.
    val rounded = page.transition.animateDp({ tween(GROW_MILLIS) }, label = "coverCorner") {
        (if (it == EnterExitState.Visible) corner else CARD_CORNER) * AppDesign.theme.corners
    }
    val shape = remember(rounded) { AnimatedCorners(rounded) }
    val isArriving = page.transition.targetState == EnterExitState.Visible
    return with(transition) {
        this@sharedCover.sharedBounds(
            sharedContentState = rememberSharedContentState("album_cover_$albumId"),
            animatedVisibilityScope = page,
            // The arriving one fades in over the leaving one, which stays solid so nothing shines through.
            enter = fadeIn(tween(GROW_MILLIS / 2)),
            exit = fadeOut(tween(durationMillis = 1, delayMillis = GROW_MILLIS)),
            boundsTransform = { _, _ -> tween(GROW_MILLIS, easing = FastOutSlowInEasing) },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop, Alignment.TopCenter),
            zIndexInOverlay = if (isArriving) 1f else 0f,
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

private const val GROW_MILLIS = 380
val CARD_CORNER = 20.dp

private class AnimatedCorners(private val corner: State<Dp>) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(size.toRect(), CornerRadius(with(density) { corner.value.toPx() })))
}

/** While a cover grows into its page, the page itself fades in place instead of sliding. */
fun growsCover(from: String?, to: String?): Boolean = AppDesign.has(DesignEffect.COVER_GROW) &&
    setOf(from, to) == setOf(Screen.Library.route, Screen.AlbumDetail.route)

fun growEnter(): EnterTransition = fadeIn(tween(GROW_MILLIS * 2 / 3))

fun growExit(): ExitTransition = fadeOut(tween(GROW_MILLIS * 2 / 3))

/** The page underneath stays as it is until the other covers it. */
fun growBehind(): ExitTransition = fadeOut(tween(durationMillis = 1, delayMillis = GROW_MILLIS))

/**
 * The album that was just tapped. Its page can draw the cover in the first frame instead of
 * after a database read, and a cover can only grow into something that is already there.
 */
object TappedAlbum {
    private var album: Album? = null

    fun set(tapped: Album) {
        album = tapped
    }

    fun take(id: Long): Album? = album?.takeIf { it.id == id }.also { album = null }
}
