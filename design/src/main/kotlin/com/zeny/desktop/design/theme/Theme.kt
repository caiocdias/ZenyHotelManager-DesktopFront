@file:Suppress("MagicNumber", "MatchingDeclarationName") // hexadecimais da paleta; arquivo agrupa o tema

package com.zeny.desktop.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Paleta do Zeny Smart Hotel, com cores de status legíveis (WCAG AA). */
object ZenyColors {
    val Primary = Color(0xFF921F1C)
    val OnPrimary = Color(0xFFFFFFFF)
    val Secondary = Color(0xFF654B45)
    val OnSecondary = Color(0xFFFFFFFF)
    val Background = Color(0xFFF5F5F4)
    val Surface = Color(0xFFFFFFFF)
    val OnSurface = Color(0xFF231F20)
    val Outline = Color(0xFF76645F)

    val Success = Color(0xFF1B6B3A)
    val OnSuccess = Color(0xFFFFFFFF)
    val Warning = Color(0xFFFFE08A)
    val OnWarning = Color(0xFF4A3500)
    val Danger = Color(0xFFB3261E)
    val OnDanger = Color(0xFFFFFFFF)
    val Info = Color(0xFF1F5FA8)
    val OnInfo = Color(0xFFFFFFFF)
    val Neutral = Color(0xFF5B666A)
    val OnNeutral = Color(0xFFFFFFFF)
}

private val SecondaryContainer = Color(0xFFF0E1DA)
private val OnSecondaryContainer = Color(0xFF35201B)
private val DimSurface = Color(0xFFE4E2DF)

val ZenyColorScheme =
    lightColorScheme(
        primary = ZenyColors.Primary,
        onPrimary = ZenyColors.OnPrimary,
        primaryContainer = Color(0xFFF8DEDA),
        onPrimaryContainer = Color(0xFF50110F),
        inversePrimary = Color(0xFFFFB4A9),
        secondary = ZenyColors.Secondary,
        onSecondary = ZenyColors.OnSecondary,
        secondaryContainer = SecondaryContainer,
        onSecondaryContainer = OnSecondaryContainer,
        tertiary = ZenyColors.Secondary,
        onTertiary = ZenyColors.OnSecondary,
        tertiaryContainer = SecondaryContainer,
        onTertiaryContainer = OnSecondaryContainer,
        background = ZenyColors.Background,
        onBackground = ZenyColors.OnSurface,
        surface = ZenyColors.Surface,
        onSurface = ZenyColors.OnSurface,
        surfaceTint = ZenyColors.Primary,
        surfaceVariant = Color(0xFFEEECEA),
        onSurfaceVariant = Color(0xFF514541),
        surfaceBright = ZenyColors.Surface,
        surfaceDim = DimSurface,
        surfaceContainerLowest = ZenyColors.Surface,
        surfaceContainerLow = Color(0xFFFAFAF9),
        surfaceContainer = Color(0xFFF0EFED),
        surfaceContainerHigh = Color(0xFFEAE9E7),
        surfaceContainerHighest = DimSurface,
        inverseSurface = Color(0xFF392C2A),
        inverseOnSurface = Color.White,
        error = ZenyColors.Danger,
        onError = ZenyColors.OnDanger,
        errorContainer = Color(0xFFF9DEDC),
        onErrorContainer = Color(0xFF410E0B),
        outline = ZenyColors.Outline,
        outlineVariant = ZenyColors.Outline,
    )

val ZenyTypography =
    Typography(
        headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    )

@Composable
fun ZenyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ZenyColorScheme, typography = ZenyTypography, content = content)
}
