package com.theveloper.pixelplay.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import com.theveloper.pixelplay.data.preferences.MotionStyle

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun motionScheme(style: MotionStyle): MotionScheme = when (style) {
    MotionStyle.CALM -> MotionScheme.standard()
    MotionStyle.EXPRESSIVE -> MotionScheme.expressive()
    MotionStyle.BOUNCY -> BouncyMotion
}

/** Movement overshoots more than in the expressive scheme; colors and fades never bounce. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object BouncyMotion : MotionScheme {
    private val effects = MotionScheme.expressive()

    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.55f, stiffness = 380f)
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 700f)
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.6f, stiffness = 200f)
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = effects.defaultEffectsSpec()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = effects.fastEffectsSpec()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = effects.slowEffectsSpec()
}
