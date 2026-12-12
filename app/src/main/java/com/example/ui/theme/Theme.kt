package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkroomColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = DeepBronze,
    primaryContainer = WarmAmberContainer,
    onPrimaryContainer = SoftAmberTint,
    secondary = TerracottaAccent,
    onSecondary = DeepTerracotta,
    secondaryContainer = WarmRoseContainer,
    onSecondaryContainer = SoftBlushTint,
    tertiary = SuccessSage,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = SuccessSageContainer,
    onTertiaryContainer = SuccessSage,
    background = ObsidianCanvas,
    onBackground = SoftIvoryInk,
    surface = DarkroomSurface,
    onSurface = SoftIvoryInk,
    surfaceVariant = WarmSlateContainer,
    onSurfaceVariant = MutedSandInk,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = DarkroomSurface,
    surfaceContainer = WarmSlateContainer,
    surfaceContainerHigh = ElevatedDarkroom,
    surfaceContainerHighest = HairlineWarmBorder,
    outline = HairlineWarmBorder,
    outlineVariant = SubtleAshInk,
    error = ErrorCoral,
    onError = ObsidianCanvas,
    errorContainer = ErrorCoralContainer,
    onErrorContainer = ErrorCoral
)

private val IvoryLightColorScheme = lightColorScheme(
    primary = BronzePrimaryLight,
    onPrimary = IvoryCardSurface,
    primaryContainer = SoftAmberTint,
    onPrimaryContainer = DeepBronze,
    secondary = TerracottaAccent,
    onSecondary = IvoryCardSurface,
    background = IvoryPaperBg,
    onBackground = EspressoInk,
    surface = IvoryCardSurface,
    onSurface = EspressoInk,
    surfaceVariant = IvoryContainer,
    onSurfaceVariant = WarmTaupeInk,
    outline = WarmTaupeInk
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NetThoiGianTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkroomColorScheme else IvoryLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
