/*
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 * If a copy of the MPL was not distributed with this file, you can obtain one at
 * https://www.mozilla.org/MPL/2.0/.
 *
 * Adapted from LiquidRippleModifier.kt in AirSync for Android by sameerasw. Changed: samples
 * stay inside the layer, the origin no longer divides by zero, the origin is a fraction of the
 * size, and older Android versions draw rings.
 */
package com.theveloper.pixelplay.ui.effects

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Seconds until the last wave has died down. */
const val LIQUID_RIPPLE_SECONDS = 3f

private const val AMPLITUDE_DP = 32f
private const val FREQUENCY = 12f
private const val DECAY = 4.5f
private const val SPEED_DP = 1400f

private const val LIQUID_RIPPLE_AGSL = """
    uniform shader inputShader;
    uniform float2 uResolution;
    uniform float2 uOrigin;
    uniform float uTime;
    uniform float uAmplitude;
    uniform float uFrequency;
    uniform float uDecay;
    uniform float uSpeed;

    half4 main(float2 fragCoord) {
        float2 away = fragCoord - uOrigin;
        float distance = length(away);
        float time = max(0.0, uTime - distance / uSpeed);

        float wave1 = uAmplitude * sin(uFrequency * time) * exp(-uDecay * time);
        float subTime = max(0.0, time - 0.22);
        float wave2 = (uAmplitude * 0.55) * sin(uFrequency * 1.15 * subTime) * exp(-(uDecay * 0.8) * subTime);
        float wave = wave1 + wave2;

        float2 pos = fragCoord + wave * (away / max(distance, 1.0));
        half4 color = inputShader.eval(clamp(pos, float2(0.5), uResolution - 0.5));
        half highlight = half(0.16 * (wave / max(1.0, uAmplitude)));
        return half4(clamp(color.rgb + highlight, half3(0.0), half3(color.a)), color.a);
    }
"""

/**
 * Bends everything under it like water around [origin], a fraction of the size. [seconds] is
 * read while drawing, and at 0 the layer costs nothing.
 */
fun Modifier.liquidRipple(seconds: () -> Float, origin: () -> Offset, ringColor: Color): Modifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        shaderRipple(seconds, origin)
    } else {
        ringRipple(seconds, origin, ringColor)
    }

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun Modifier.shaderRipple(seconds: () -> Float, origin: () -> Offset): Modifier {
    val shader = lazy(LazyThreadSafetyMode.NONE) { RuntimeShader(LIQUID_RIPPLE_AGSL) }
    return graphicsLayer {
        val time = seconds()
        renderEffect = if (time <= 0f || time >= LIQUID_RIPPLE_SECONDS || size.width < 1f || size.height < 1f) null else {
            with(shader.value) {
                setFloatUniform("uResolution", size.width, size.height)
                setFloatUniform("uOrigin", origin().x * size.width, origin().y * size.height)
                setFloatUniform("uTime", time)
                setFloatUniform("uAmplitude", AMPLITUDE_DP * density)
                setFloatUniform("uFrequency", FREQUENCY)
                setFloatUniform("uDecay", DECAY)
                setFloatUniform("uSpeed", SPEED_DP * density)
                RenderEffect.createRuntimeShaderEffect(this, "inputShader").asComposeRenderEffect()
            }
        }
    }
}

private fun Modifier.ringRipple(seconds: () -> Float, origin: () -> Offset, color: Color): Modifier = drawWithContent {
    drawContent()
    val time = seconds()
    if (time <= 0f) return@drawWithContent
    val center = Offset(origin().x * size.width, origin().y * size.height)
    repeat(2) { ring ->
        val age = time - ring * 0.22f
        val fade = (1f - age / 1.2f).coerceIn(0f, 1f)
        if (age > 0f && fade > 0f) {
            drawCircle(
                color = color.copy(alpha = 0.35f * fade),
                radius = age * SPEED_DP.dp.toPx() * 0.7f,
                center = center,
                style = Stroke(width = (10.dp.toPx() + 14.dp.toPx() * age)),
            )
        }
    }
}
