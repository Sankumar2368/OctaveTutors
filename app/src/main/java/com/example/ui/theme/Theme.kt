package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = OctaveNavy800,
    onPrimary = Color.White,
    primaryContainer = OctaveNavy50,
    onPrimaryContainer = OctaveNavy900,
    secondary = OctaveViolet600,
    onSecondary = Color.White,
    secondaryContainer = OctaveViolet100,
    onSecondaryContainer = OctaveNavy900,
    tertiary = OctaveSky,
    onTertiary = Color.White,
    tertiaryContainer = OctaveSkyBg,
    onTertiaryContainer = OctaveNavy900,
    background = OctaveSurfaceLight,
    onBackground = OctaveInkPrimary,
    surface = OctaveSurfaceWhite,
    onSurface = OctaveInkPrimary,
    surfaceVariant = OctaveSurfaceVariant,
    onSurfaceVariant = OctaveInkSecondary,
    outline = OctaveOutlineLight,
    outlineVariant = OctaveOutlineSubtle,
    error = OctaveRose,
    onError = Color.White,
    errorContainer = OctaveRoseBg,
    onErrorContainer = OctaveRose
)

private val DarkColorScheme = darkColorScheme(
    primary = OctaveDarkPrimary,
    onPrimary = OctaveNavy900,
    primaryContainer = OctaveNavy700,
    onPrimaryContainer = OctaveNavy50,
    secondary = OctaveDarkSecondary,
    onSecondary = OctaveNavy900,
    secondaryContainer = Color(0xFF2D255B),
    onSecondaryContainer = OctaveViolet100,
    tertiary = Color(0xFF7DD3FC),
    onTertiary = OctaveNavy900,
    background = OctaveDarkBg,
    onBackground = OctaveDarkOnSurface,
    surface = OctaveDarkSurface,
    onSurface = OctaveDarkOnSurface,
    surfaceVariant = OctaveDarkSurfaceVariant,
    onSurfaceVariant = OctaveDarkOnSurfaceVariant,
    outline = OctaveDarkOutline,
    outlineVariant = Color(0xFF1E2E4E),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

val OctaveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun OctaveTutorsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = OctaveShapes,
        content = content
    )
}
