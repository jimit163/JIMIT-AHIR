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

private val DarkColorScheme = darkColorScheme(
    primary = SaffronBright,
    onPrimary = Color(0xFF2E1200),
    primaryContainer = Color(0xFF5C2900),
    onPrimaryContainer = SaffronContainerLight,
    secondary = PeacockTealBright,
    onSecondary = Color(0xFF002720),
    secondaryContainer = Color(0xFF004F45),
    onSecondaryContainer = PeacockContainerLight,
    tertiary = Color(0xFFFFCF7D),
    onTertiary = Color(0xFF3A2400),
    background = IndigoDeep,
    onBackground = Color(0xFFF3F4FA),
    surface = IndigoDeep,
    onSurface = Color(0xFFF3F4FA),
    surfaceVariant = IndigoSurfaceDark,
    onSurfaceVariant = Color(0xFFC1C7DF),
    surfaceContainerLowest = Color(0xFF10152D),
    surfaceContainerLow = IndigoSurfaceDark,
    surfaceContainer = Color(0xFF232C52),
    surfaceContainerHigh = IndigoContainerDark,
    surfaceContainerHighest = Color(0xFF313C6B),
    outline = OutlineDark,
    error = ErrorRedDark,
    errorContainer = ErrorContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = SaffronPrimary,
    onPrimary = Color.White,
    primaryContainer = SaffronContainerLight,
    onPrimaryContainer = SaffronOnContainerLight,
    secondary = PeacockTeal,
    onSecondary = Color.White,
    secondaryContainer = PeacockContainerLight,
    onSecondaryContainer = PeacockOnContainerLight,
    tertiary = LotusGold,
    onTertiary = Color.White,
    background = WarmIvory,
    onBackground = InkDark,
    surface = WarmIvory,
    onSurface = InkDark,
    surfaceVariant = WarmSand,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F4EC),
    surfaceContainer = WarmSand,
    surfaceContainerHigh = WarmSurfaceHigh,
    surfaceContainerHighest = Color(0xFFE3D9C9),
    outline = OutlineWarm,
    error = ErrorRedLight,
    errorContainer = ErrorContainerLight
)

val JimmiShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun JimmiAiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = JimmiTypography,
        shapes = JimmiShapes,
        content = content
    )
}
