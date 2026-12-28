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
    primary = DeepNavy,
    onPrimary = SurfaceWhite,
    primaryContainer = DeepNavyLight,
    onPrimaryContainer = SurfaceWhite,
    secondary = SuccessGreen,
    onSecondary = SurfaceWhite,
    secondaryContainer = SuccessGreenSoft,
    onSecondaryContainer = SuccessGreen,
    tertiary = WarmGold,
    onTertiary = DeepNavyDark,
    tertiaryContainer = WarmGoldSoft,
    onTertiaryContainer = WarmGoldDark,
    background = AppBackground,
    onBackground = PrimaryText,
    surface = SurfaceWhite,
    onSurface = PrimaryText,
    surfaceVariant = SurfaceSubtle,
    onSurfaceVariant = SecondaryText,
    outline = BorderGray,
    outlineVariant = BorderGray,
    error = ErrorRed,
    onError = SurfaceWhite,
    errorContainer = ErrorRedSoft,
    onErrorContainer = ErrorRed
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkNavyPrimary,
    onPrimary = DeepNavyDark,
    primaryContainer = DeepNavyLight,
    onPrimaryContainer = Color.White,
    secondary = DarkSuccessGreen,
    onSecondary = DeepNavyDark,
    secondaryContainer = Color(0xFF133A31),
    onSecondaryContainer = DarkSuccessGreen,
    tertiary = DarkGoldAccent,
    onTertiary = DeepNavyDark,
    tertiaryContainer = Color(0xFF3E3012),
    onTertiaryContainer = DarkGoldAccent,
    background = DarkBackground,
    onBackground = DarkPrimaryText,
    surface = DarkSurface,
    onSurface = DarkPrimaryText,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkSecondaryText,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = DarkErrorRed,
    onError = DeepNavyDark,
    errorContainer = Color(0xFF441C1C),
    onErrorContainer = DarkErrorRed
)

val SnapReceiptShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun SnapReceiptTheme(
    darkTheme: Boolean = false,
    useSystemTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = if (useSystemTheme) isSystemInDarkTheme() else darkTheme
    val colorScheme = if (isDark) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SnapReceiptTypography,
        shapes = SnapReceiptShapes,
        content = content
    )
}
