package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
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

val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val DarkAgroColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = ForestGreen,
    onPrimaryContainer = SoftMintContainer,
    secondary = DarkPrimary,
    onSecondary = DarkOnPrimary,
    secondaryContainer = DarkSurfaceHigh,
    onSecondaryContainer = DarkInk,
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    background = DarkBackground,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = DarkSecondaryInk,
    outline = Color(0xFF3E634B),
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
    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildAgroTypography(isTamil = isTamil),
            shapes = AgroShapes,
            content = content,
        )
    }
}

@Composable
fun agroPrimaryButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = ForestGreen,
    contentColor = PureWhite,
    disabledContainerColor = DisabledButtonBg,
    disabledContentColor = DisabledButtonInk,
)

@Composable
fun agroDangerButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = DangerButtonBg,
    contentColor = PureWhite,
    disabledContainerColor = DisabledButtonBg,
    disabledContentColor = DisabledButtonInk,
)

@Composable
fun agroCreditInk(): Color = if (LocalIsDarkTheme.current) DarkCreditInk else CreditGreen

@Composable
fun agroDebitInk(): Color = if (LocalIsDarkTheme.current) DarkDebitInk else DebitRed

@Composable
fun agroWarningInk(): Color = if (LocalIsDarkTheme.current) DarkWarningInk else StatusPartialText

@Composable
fun agroLightFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = PrimaryInk,
    unfocusedTextColor = PrimaryInk,
    disabledTextColor = SecondaryInk,
    errorTextColor = StatusDueText,
    focusedContainerColor = PureWhite,
    unfocusedContainerColor = LightInputBg,
    disabledContainerColor = Color(0xFFEEF3EF),
    cursorColor = ForestGreen,
    focusedBorderColor = ForestGreen,
    unfocusedBorderColor = LightInputBorder,
    disabledBorderColor = DisabledButtonBorder,
    errorBorderColor = DangerButtonBg,
    focusedLabelColor = ForestGreenDark,
    unfocusedLabelColor = SecondaryInk,
    disabledLabelColor = SecondaryInk,
    focusedPlaceholderColor = LightPlaceholderInk,
    unfocusedPlaceholderColor = LightPlaceholderInk,
    disabledPlaceholderColor = LightPlaceholderInk,
    focusedLeadingIconColor = ForestGreen,
    unfocusedLeadingIconColor = ForestGreen,
    disabledLeadingIconColor = SecondaryInk,
    focusedTrailingIconColor = ForestGreen,
    unfocusedTrailingIconColor = SecondaryInk,
    focusedPrefixColor = ForestGreenDark,
    unfocusedPrefixColor = PrimaryInk,
    disabledPrefixColor = SecondaryInk,
)
