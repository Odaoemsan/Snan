package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val SananDarkColorScheme = darkColorScheme(
    primary = LuminousCyan,
    onPrimary = ObsidianVoid,
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = LuminousCyan,
    secondary = AuroraViolet,
    onSecondary = ObsidianVoid,
    secondaryContainer = DeepVioletContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = DamascusAmber,
    onTertiary = ObsidianVoid,
    tertiaryContainer = DeepAmberContainer,
    onTertiaryContainer = DamascusAmber,
    background = ObsidianVoid,
    onBackground = TextPrimary,
    surface = DeepSpaceSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassCardSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = DeepSpaceSurface,
    surfaceContainer = GlassCardSurface,
    surfaceContainerHigh = ElevatedGlass,
    surfaceContainerHighest = ElevatedGlass,
    outline = SubtleBorder,
    outlineVariant = SubtleBorder.copy(alpha = 0.55f),
    error = CrimsonLive,
    onError = ObsidianVoid,
    errorContainer = DeepCrimsonContainer,
    onErrorContainer = CrimsonLive
)

private val SananShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun SananTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = SananDarkColorScheme,
            typography = SananTypography,
            shapes = SananShapes,
            content = content
        )
    }
}
