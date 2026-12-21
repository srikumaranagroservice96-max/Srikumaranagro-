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

private val LightAgroColors = lightColorScheme(
    primary = ForestGreen,
    onPrimary = PureWhite,
    primaryContainer = SoftMintContainer,
    onPrimaryContainer = ForestGreenDark,
    secondary = FreshGreen,
    onSecondary = PureWhite,
    secondaryContainer = CardElevatedSurface,
    onSecondaryContainer = ForestGreen,
    tertiary = HarvestGold,
    onTertiary = PureWhite,
    background = SageSurface,
    onBackground = PrimaryInk,
    surface = PureWhite,
    onSurface = PrimaryInk,
    surfaceVariant = CardElevatedSurface,
    onSurfaceVariant = SecondaryInk,
    outline = CardBorder,
    outlineVariant = CardBorder,
    error = StatusDueText,
    errorContainer = StatusDueBg,
    onError = PureWhite,
    onErrorContainer = StatusDueText,
)

private val DarkAgroColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = ForestGreen,
    onPrimaryContainer = SoftMintContainer,
    secondary = FreshGreen,
    onSecondary = PureWhite,
    secondaryContainer = DarkSurfaceHigh,
    onSecondaryContainer = DarkInk,
    tertiary = HarvestGold,
    onTertiary = PureWhite,
    background = DarkBackground,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = DarkSecondaryInk,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF450A0A),
    onError = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA),
)

private val AgroShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SriKumaranAgroTheme(
    isTamil: Boolean = false,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkAgroColors else LightAgroColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = buildAgroTypography(isTamil = isTamil),
        shapes = AgroShapes,
        content = content,
    )
}
