package com.tailcheck.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Mint,
    onPrimary = Ink,
    primaryContainer = MintDeep,
    onPrimaryContainer = TextHi,
    secondary = Mint,
    secondaryContainer = MintDeep,
    onSecondaryContainer = TextHi,
    background = Ink,
    onBackground = TextHi,
    surface = Panel,
    onSurface = TextHi,
    surfaceVariant = PanelHigh,
    onSurfaceVariant = TextMid,
    surfaceContainer = Panel,
    surfaceContainerHigh = PanelHigh,
    surfaceContainerHighest = PanelHigh,
    surfaceContainerLow = Panel,
    outline = Line,
    outlineVariant = Line,
    error = RiskHigh,
)

private val Light = lightColorScheme(
    primary = MintDeep,
    onPrimary = LightPanel,
    primaryContainer = Mint,
    onPrimaryContainer = Ink,
    secondary = MintDeep,
    secondaryContainer = Color(0xFFCDF5E4),
    onSecondaryContainer = Ink,
    background = LightBg,
    onBackground = LightText,
    surface = LightPanel,
    onSurface = LightText,
    surfaceVariant = LightBg,
    onSurfaceVariant = LightMid,
    surfaceContainer = LightPanel,
    surfaceContainerHigh = LightBg,
    surfaceContainerLow = LightPanel,
    outline = LightLine,
    outlineVariant = LightLine,
)

@Composable
fun TailcheckTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (darkTheme) Dark else Light
    MaterialTheme(colorScheme = scheme, typography = Typography) {
        // Text drawn outside a Surface/Scaffold (onboarding, overlays) would otherwise default to black,
        // which is unreadable on the dark background.
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}
