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

enum class ThemeMode(val label: String) {
    DARK("Dark Studio"),
    LIGHT("Light Crisp"),
    SYSTEM("System")
}

private val StreamPulseDarkColorScheme = darkColorScheme(
    primary = PulseCrimson,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4B0B19),
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = PulseCyan,
    onSecondary = Color(0xFF00232E),
    secondaryContainer = Color(0xFF063647),
    onSecondaryContainer = Color(0xFFBDF2FF),
    tertiary = PulseCoral,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF4D1E0B),
    onTertiaryContainer = Color(0xFFFFDBCC),
    background = ObsidianBg,
    onBackground = InkWhite,
    surface = ObsidianSurface,
    onSurface = InkWhite,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = Color(0xFF10131D),
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = Color(0xFFFF5E6C),
    onError = Color(0xFF3B000A)
)

private val StreamPulseLightColorScheme = lightColorScheme(
    primary = PulseCrimsonDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDE2),
    onPrimaryContainer = Color(0xFF41000C),
    secondary = PulseCyanDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6F5FF),
    onSecondaryContainer = Color(0xFF002A38),
    tertiary = PulseCoral,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE2D4),
    onTertiaryContainer = Color(0xFF3D1300),
    background = AlabasterBg,
    onBackground = InkDark,
    surface = AlabasterSurface,
    onSurface = InkDark,
    surfaceVariant = AlabasterSurfaceHigh,
    onSurfaceVariant = InkDarkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = AlabasterBg,
    surfaceContainer = AlabasterSurface,
    surfaceContainerHigh = AlabasterSurfaceHigh,
    surfaceContainerHighest = AlabasterSurfaceHighest,
    outline = AlabasterOutline,
    outlineVariant = Color(0xFFE5EAF4),
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

val StreamPulseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun StreamPulseTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) StreamPulseDarkColorScheme else StreamPulseLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StreamPulseTypography,
        shapes = StreamPulseShapes,
        content = content
    )
}
