package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val ReverseLabDarkScheme = darkColorScheme(
    primary = MutedGold,
    onPrimary = ObsidianBlack,
    primaryContainer = DeepGoldContainer,
    onPrimaryContainer = ChampagneGold,
    secondary = BronzeAccent,
    onSecondary = ObsidianBlack,
    secondaryContainer = GraphiteElevated,
    onSecondaryContainer = BoneWhite,
    tertiary = SteelCyan,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = BoneWhite,
    surface = CarbonSurface,
    onSurface = BoneWhite,
    surfaceVariant = GraphiteElevated,
    onSurfaceVariant = AshGray,
    surfaceContainerLow = CarbonSurface,
    surfaceContainer = GraphiteElevated,
    surfaceContainerHigh = GraphiteHigh,
    outline = SlateBorder,
    outlineVariant = SlateBorder,
    error = CrimsonAlert,
    onError = ObsidianBlack
)

val ReverseLabShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun ReverseLabTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ReverseLabDarkScheme,
        typography = ReverseLabTypography,
        shapes = ReverseLabShapes,
        content = content
    )
}
