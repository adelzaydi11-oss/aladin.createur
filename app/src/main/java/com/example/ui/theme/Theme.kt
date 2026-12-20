package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LuminaDarkColorScheme = darkColorScheme(
    primary = LuminaGold,
    onPrimary = LuminaOnGold,
    primaryContainer = LuminaGoldContainer,
    onPrimaryContainer = LuminaOnGoldContainer,
    secondary = LuminaCyan,
    onSecondary = LuminaOnCyan,
    secondaryContainer = LuminaCyanContainer,
    onSecondaryContainer = LuminaOnCyanContainer,
    tertiary = LuminaViolet,
    onTertiary = LuminaOnViolet,
    tertiaryContainer = LuminaVioletContainer,
    onTertiaryContainer = LuminaOnVioletContainer,
    background = ObsidianCanvas,
    onBackground = IvoryText,
    surface = ObsidianSurface,
    onSurface = IvoryText,
    surfaceVariant = ObsidianCardHigh,
    onSurfaceVariant = MutedIvory,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianCardHigh,
    surfaceContainerHighest = ObsidianCardHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer
)

private val LuminaLightColorScheme = lightColorScheme(
    primary = LightAmber,
    onPrimary = LightOnAmber,
    primaryContainer = LightAmberContainer,
    onPrimaryContainer = LightOnAmberContainer,
    secondary = LightTeal,
    onSecondary = LightOnTeal,
    secondaryContainer = LightTealContainer,
    onSecondaryContainer = LightOnTealContainer,
    tertiary = LightIris,
    onTertiary = LightOnIris,
    tertiaryContainer = LightIrisContainer,
    onTertiaryContainer = LightOnIrisContainer,
    background = AlabasterCanvas,
    onBackground = CharcoalInk,
    surface = AlabasterSurface,
    onSurface = CharcoalInk,
    surfaceVariant = AlabasterCardHigh,
    onSurfaceVariant = MutedCharcoal,
    surfaceContainerLowest = AlabasterCard,
    surfaceContainerLow = AlabasterCanvas,
    surfaceContainer = AlabasterSurface,
    surfaceContainerHigh = AlabasterCardHigh,
    surfaceContainerHighest = AlabasterCardHighest,
    outline = AlabasterOutline,
    outlineVariant = AlabasterOutlineVariant,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer
)

val LuminaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun LuminaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) LuminaDarkColorScheme else LuminaLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = LuminaTypography,
        shapes = LuminaShapes,
        content = content
    )
}
