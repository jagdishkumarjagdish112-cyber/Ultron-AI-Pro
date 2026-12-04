package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val UltronDarkColorScheme = darkColorScheme(
    primary = UltronCrimson,
    onPrimary = TitaniumWhite,
    primaryContainer = DeepCrimsonTint,
    onPrimaryContainer = MoltenCore,
    secondary = EmberGlow,
    onSecondary = VoidObsidian,
    secondaryContainer = DarkCrimsonSurface,
    onSecondaryContainer = TitaniumWhite,
    tertiary = SignalAmber,
    onTertiary = VoidObsidian,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = SignalAmber,
    background = VoidObsidian,
    onBackground = TitaniumWhite,
    surface = DeepCharcoal,
    onSurface = TitaniumWhite,
    surfaceVariant = GraphiteCarbon,
    onSurfaceVariant = CoolAsh,
    surfaceContainerLowest = VoidObsidian,
    surfaceContainerLow = DeepCharcoal,
    surfaceContainer = GraphiteCarbon,
    surfaceContainerHigh = ElevatedSlate,
    surfaceContainerHighest = MachinedRim,
    outline = MachinedRim,
    outlineVariant = SubtleDivider,
    error = ErrorCrimson,
    onError = VoidObsidian,
    errorContainer = DeepCrimsonTint,
    onErrorContainer = MoltenCore
)

val UltronShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun UltronTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = UltronDarkColorScheme,
        typography = UltronTypography,
        shapes = UltronShapes,
        content = content
    )
}
