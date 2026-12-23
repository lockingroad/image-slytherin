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

private val LightColors = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainerLight,
    onPrimaryContainer = CobaltPrimary,
    secondary = EngineMlKitColor,
    onSecondary = Color.White,
    secondaryContainer = EngineMlKitBgLight,
    onSecondaryContainer = Color(0xFF0F766E),
    tertiary = EngineDspColor,
    onTertiary = Color.White,
    tertiaryContainer = EngineDspBgLight,
    onTertiaryContainer = Color(0xFF92400E),
    background = PaperBackground,
    onBackground = InkPrimaryLight,
    surface = CardSurfaceLight,
    onSurface = InkPrimaryLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = InkSecondaryLight,
    outline = OutlineLight,
    outlineVariant = Color(0xFFEFF2F7),
)

private val DarkColors = darkColorScheme(
    primary = CobaltLight,
    onPrimary = Color(0xFF0B1120),
    primaryContainer = CobaltContainerDark,
    onPrimaryContainer = Color(0xFFBFDBFE),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = EngineMlKitBgDark,
    onSecondaryContainer = Color(0xFF99F6E4),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    tertiaryContainer = EngineDspBgDark,
    onTertiaryContainer = Color(0xFFFDE68A),
    background = ObsidianBackground,
    onBackground = InkPrimaryDark,
    surface = CardSurfaceDark,
    onSurface = InkPrimaryDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = InkSecondaryDark,
    outline = OutlineDark,
    outlineVariant = Color(0xFF1F2937),
)

val EdgeVisionShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun EdgeVisionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = EdgeVisionTypography,
        shapes = EdgeVisionShapes,
        content = content,
    )
}
