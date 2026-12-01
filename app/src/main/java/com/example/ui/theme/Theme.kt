package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val NivaColorScheme = darkColorScheme(
    primary = NivaViolet,
    onPrimary = Color(0xFF070C1A),
    primaryContainer = Color(0xFF2B224D),
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = NivaCyan,
    onSecondary = Color(0xFF06111B),
    secondaryContainer = Color(0xFF162B3A),
    onSecondaryContainer = Color(0xFFB7F6FF),
    tertiary = NivaPink,
    onTertiary = Color(0xFF1F0824),
    tertiaryContainer = Color(0xFF3A1A42),
    onTertiaryContainer = Color(0xFFFBD8FF),
    background = NivaBgDeep,
    onBackground = NivaTextPrimary,
    surface = NivaPanel,
    onSurface = NivaTextPrimary,
    surfaceVariant = NivaPanelElevated,
    onSurfaceVariant = NivaTextSecondary,
    surfaceContainerLowest = NivaBgDeep,
    surfaceContainerLow = NivaPanel,
    surfaceContainer = NivaPanelElevated,
    surfaceContainerHigh = NivaSurfaceCard,
    surfaceContainerHighest = Color(0xFF1C223B),
    outline = NivaLine,
    outlineVariant = NivaLineBright,
    error = NivaErrorRed,
    onError = Color(0xFF22050B)
)

private val NivaShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NivaTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NivaColorScheme,
        typography = NivaTypography,
        shapes = NivaShapes,
        content = content
    )
}
