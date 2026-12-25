package com.solaxmonitor.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** One colour per energy source. The light set is darker so text stays readable on pale cards. */
@Immutable
data class EnergyColors(val solar: Color, val battery: Color, val load: Color)

// The four palettes are internal because the widgets use them too, and Glance cannot read MaterialTheme.
internal val DarkEnergy =EnergyColors(
    solar = Color(0xFFFBBF24),
    battery = Color(0xFF34D399),
    load = Color(0xFF38BDF8),
)
internal val LightEnergy =EnergyColors(
    solar = Color(0xFF92400E),
    battery = Color(0xFF065F46),
    load = Color(0xFF075985),
)

internal val DarkColors =darkColorScheme(
    primary = Color(0xFFFBBF24),
    onPrimary = Color(0xFF1F1300),
    secondaryContainer = Color(0xFF2C3D5E),
    onSecondaryContainer = Color(0xFFF1F5F9),
    background = Color(0xFF0D1526),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0D1526),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFFB6C2D6),
    surfaceContainer = Color(0xFF16213A),
    surfaceContainerHigh = Color(0xFF22304A),
    outline = Color(0xFF7C8CA8),
)
internal val LightColors =lightColorScheme(
    primary = Color(0xFF92400E),
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFD5E0F0),
    onSecondaryContainer = Color(0xFF0F172A),
    background = Color(0xFFF1F5F9),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF1F5F9),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainer = Color(0xFFE6ECF5),
    surfaceContainerHigh = Color(0xFFDCE5F1),
    outline = Color(0xFF64748B),
)

private val LocalEnergyColors = staticCompositionLocalOf { DarkEnergy }

val MaterialTheme.energyColors: EnergyColors
    @Composable get() = LocalEnergyColors.current

@Composable
fun SolaxMonitorTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalEnergyColors provides if (darkTheme) DarkEnergy else LightEnergy) {
        MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
    }
}
