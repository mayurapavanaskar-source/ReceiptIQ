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

private val ReceiptIqLightColorScheme = lightColorScheme(
    primary = ReceiptGold,
    onPrimary = Color.White,
    primaryContainer = ReceiptGoldContainer,
    onPrimaryContainer = DeepEspresso,
    secondary = WarmBronze,
    onSecondary = Color.White,
    secondaryContainer = SandstoneBg,
    onSecondaryContainer = DeepEspresso,
    tertiary = SuccessOlive,
    onTertiary = Color.White,
    tertiaryContainer = SuccessOliveContainer,
    onTertiaryContainer = Color(0xFF17361E),
    background = ParchmentBg,
    onBackground = DeepEspresso,
    surface = ElevatedPaper,
    onSurface = DeepEspresso,
    surfaceVariant = WarmCard,
    onSurfaceVariant = SecondaryEspresso,
    outline = SubtleBorder,
    outlineVariant = Color(0xFFE5DAC8),
    error = ErrorTerracotta,
    onError = Color.White,
    errorContainer = ErrorTerracottaContainer,
    onErrorContainer = Color(0xFF5A1610)
)

private val ReceiptIqDarkColorScheme = darkColorScheme(
    primary = ReceiptGoldHighlight,
    onPrimary = DeepEspresso,
    primaryContainer = Color(0xFF4F3E18),
    onPrimaryContainer = ReceiptGoldContainer,
    secondary = Color(0xFFC2A882),
    onSecondary = DeepEspresso,
    secondaryContainer = Color(0xFF3E3223),
    onSecondaryContainer = DarkCreamText,
    tertiary = Color(0xFF81B98D),
    onTertiary = Color(0xFF112917),
    background = DarkEspressoBg,
    onBackground = DarkCreamText,
    surface = DarkEspressoSurface,
    onSurface = DarkCreamText,
    surfaceVariant = DarkEspressoCard,
    onSurfaceVariant = DarkMutedText,
    outline = DarkEspressoBorder,
    error = Color(0xFFE8867A),
    onError = Color(0xFF4E130D),
    errorContainer = Color(0xFF6B2219),
    onErrorContainer = ErrorTerracottaContainer
)

private val ReceiptIqShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ReceiptIqTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ReceiptIqDarkColorScheme else ReceiptIqLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ReceiptIqTypography,
        shapes = ReceiptIqShapes,
        content = content
    )
}
