package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ToolkitDarkColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = InkPrimary,
    primaryContainer = ElectricBlueContainer,
    onPrimaryContainer = ElectricBlueBright,
    secondary = IrisViolet,
    onSecondary = InkPrimary,
    secondaryContainer = IrisVioletContainer,
    onSecondaryContainer = IrisVioletBright,
    tertiary = EmeraldOk,
    onTertiary = GraphiteBackground,
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = EmeraldOk,
    background = GraphiteBackground,
    onBackground = InkPrimary,
    surface = DeepNavySurface,
    onSurface = InkPrimary,
    surfaceVariant = NavyElevated,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = GraphiteBackground,
    surfaceContainerLow = DeepNavySurface,
    surfaceContainer = NavyElevated,
    surfaceContainerHigh = NavyHighest,
    surfaceContainerHighest = NavyHighest,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder.copy(alpha = 0.65f),
    error = RoseError,
    onError = InkPrimary,
    errorContainer = RoseContainer,
    onErrorContainer = RoseError
)

private val ToolkitShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun Il2CppToolkitTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ToolkitDarkColorScheme,
        typography = ToolkitTypography,
        shapes = ToolkitShapes,
        content = content
    )
}
