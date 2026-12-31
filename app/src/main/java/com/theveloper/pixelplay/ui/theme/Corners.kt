package com.theveloper.pixelplay.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape as PlainCorners
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape as PlainSmoothCorners

/*
 * The app's rounded shapes. They stand in for the functions of the same name so that the
 * theme studio's corner setting reaches every screen; percentages stay as they are.
 */

typealias RoundedCornerShape = PlainCorners

private fun Dp.themed(): Dp = this * AppDesign.theme.corners

fun RoundedCornerShape(size: Dp): PlainCorners = PlainCorners(size.themed())

fun RoundedCornerShape(percent: Int): PlainCorners = PlainCorners(percent)

fun RoundedCornerShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp,
): PlainCorners = PlainCorners(topStart.themed(), topEnd.themed(), bottomEnd.themed(), bottomStart.themed())

fun AbsoluteSmoothCornerShape(cornerRadius: Dp, smoothnessAsPercent: Int): PlainSmoothCorners =
    PlainSmoothCorners(cornerRadius.themed(), smoothnessAsPercent)

fun AbsoluteSmoothCornerShape(
    cornerRadiusTL: Dp = 0.dp,
    smoothnessAsPercentTL: Int = 60,
    cornerRadiusTR: Dp = 0.dp,
    smoothnessAsPercentTR: Int = 60,
    cornerRadiusBR: Dp = 0.dp,
    smoothnessAsPercentBR: Int = 60,
    cornerRadiusBL: Dp = 0.dp,
    smoothnessAsPercentBL: Int = 60,
): PlainSmoothCorners = PlainSmoothCorners(
    cornerRadiusTL.themed(), smoothnessAsPercentTL,
    cornerRadiusTR.themed(), smoothnessAsPercentTR,
    cornerRadiusBR.themed(), smoothnessAsPercentBR,
    cornerRadiusBL.themed(), smoothnessAsPercentBL,
)
