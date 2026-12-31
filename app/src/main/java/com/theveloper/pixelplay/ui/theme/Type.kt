package com.theveloper.pixelplay.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Typography
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.DesignTheme


private val montserrat = GoogleFont("Montserrat")
private val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage   = "com.google.android.gms",
    certificates      = R.array.com_google_android_gms_fonts_certs
)

val MontserratFamily = FontFamily(
    Font(googleFont = montserrat, fontProvider = provider, weight = FontWeight.Black),
    Font(googleFont = montserrat, fontProvider = provider, weight = FontWeight.ExtraBold),
    Font(googleFont = montserrat, fontProvider = provider, weight = FontWeight.Bold),
    Font(googleFont = montserrat, fontProvider = provider, weight = FontWeight.SemiBold),
    Font(googleFont = montserrat, fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = montserrat, fontProvider = provider, weight = FontWeight.Normal),
    Font(googleFont = montserrat, fontProvider = provider, weight = FontWeight.Light),
)

val ExpTitleTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = MontserratFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 60.sp,
        textGeometricTransform = TextGeometricTransform(scaleX = 1.5f),
        letterSpacing = (-0.02).em,
        lineHeight = 0.95.em,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    ),
    displayMedium = TextStyle(
        fontFamily = MontserratFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 50.sp,
        //textGeometricTransform = TextGeometricTransform(scaleX = 1f),
        letterSpacing = (-0.02).em,
        lineHeight = 0.95.em,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    ),
    titleMedium = TextStyle(
        fontFamily = MontserratFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        textGeometricTransform = TextGeometricTransform(scaleX = 1.3f),
        letterSpacing = (-0.02).em,
        lineHeight = 0.95.em,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
)

/** The parts of the variable font the theme studio changes. */
data class FontAxes(val weight: Int = 0, val width: Int = 100, val roundness: Int = 100)

val DesignTheme.fontAxes: FontAxes get() = FontAxes(fontWeight, fontWidth, fontRoundness)

/** Google Sans Flex. With its default axes it looks like Google Sans Rounded. */
@OptIn(ExperimentalTextApi::class)
fun appFont(axes: FontAxes): FontFamily = FontFamily(
    listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        androidx.compose.ui.text.font.Font(
            resId = R.font.gflex_variable,
            weight = weight,
            variationSettings = FontVariation.Settings(
                FontVariation.weight((weight.weight + axes.weight).coerceIn(1, 1000)),
                FontVariation.width(axes.width.toFloat()),
                FontVariation.Setting("ROND", axes.roundness.toFloat()),
            ),
        )
    }
)

/** The font in use. State, so text that names it directly follows the theme studio too. */
var GoogleSansRounded: FontFamily by mutableStateOf(appFont(FontAxes()))
    internal set

// Tipografía - Usar fuentes amigables y modernas.
// Considerar añadir fuentes personalizadas en res/font para un look más único.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun appTypography(font: FontFamily, boldHeadings: Boolean): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Bold,
        fontSize = 48.sp,
        lineHeight = 56.sp,
        letterSpacing = 0.sp
    ),
    displayMedium = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Normal,
        fontSize = 30.sp,
        lineHeight = 38.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp
    ),
    bodySmall = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelLarge = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = font,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
).let { base ->
    fun TextStyle.heavier() = copy(fontWeight = FontWeight(((fontWeight ?: FontWeight.Normal).weight + 200).coerceAtMost(700)))
    val emphasized = base.copy(
        displayLargeEmphasized = base.displayLarge.heavier(),
        displayMediumEmphasized = base.displayMedium.heavier(),
        displaySmallEmphasized = base.displaySmall.heavier(),
        headlineLargeEmphasized = base.headlineLarge.heavier(),
        headlineMediumEmphasized = base.headlineMedium.heavier(),
        headlineSmallEmphasized = base.headlineSmall.heavier(),
        titleLargeEmphasized = base.titleLarge.heavier(),
        titleMediumEmphasized = base.titleMedium.heavier(),
        titleSmallEmphasized = base.titleSmall.heavier(),
        bodyLargeEmphasized = base.bodyLarge.heavier(),
        bodyMediumEmphasized = base.bodyMedium.heavier(),
        bodySmallEmphasized = base.bodySmall.heavier(),
        labelLargeEmphasized = base.labelLarge.heavier(),
        labelMediumEmphasized = base.labelMedium.heavier(),
        labelSmallEmphasized = base.labelSmall.heavier(),
    )
    if (!boldHeadings) emphasized else emphasized.copy(
        displaySmall = emphasized.displaySmallEmphasized,
        headlineLarge = emphasized.headlineLargeEmphasized,
        headlineMedium = emphasized.headlineMediumEmphasized,
        headlineSmall = emphasized.headlineSmallEmphasized,
        titleLarge = emphasized.titleLargeEmphasized,
    )
}
