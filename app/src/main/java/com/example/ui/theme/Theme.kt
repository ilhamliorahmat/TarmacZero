package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val TarmacColorScheme = darkColorScheme(
    primary = FlameOrange,
    onPrimary = TarmacDeep,
    primaryContainer = FlameOrangeBright,
    onPrimaryContainer = TarmacDeep,
    secondary = AmberGold,
    onSecondary = TarmacDeep,
    tertiary = InfoCyan,
    onTertiary = TarmacDeep,
    background = TarmacDeep,
    onBackground = AsphaltWhite,
    surface = TarmacSurface,
    onSurface = AsphaltWhite,
    surfaceVariant = TarmacSurfaceHigh,
    onSurfaceVariant = SlateMuted,
    outline = TarmacBorder,
    error = DangerRed,
    onError = AsphaltWhite
)

private val TarmacShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp)
)

@Composable
fun TarmacZeroTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TarmacColorScheme,
        typography = Typography,
        shapes = TarmacShapes,
        content = content
    )
}
