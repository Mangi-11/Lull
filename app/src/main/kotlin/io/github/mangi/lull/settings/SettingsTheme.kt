package io.github.mangi.lull.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class SettingsPalette(
    val background: Color,
    val surfaceSubtle: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val chevronTint: Color,
    val divider: Color,
    val accent: Color,
    val switchUncheckedTrack: Color,
    val switchThumb: Color,
    val warningSurface: Color,
    val warningText: Color,
)

private val SettingsLightPalette = SettingsPalette(
    background = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFF7F9F9),
    primaryText = Color(0xFF0F1419),
    secondaryText = Color(0xFF536471),
    chevronTint = Color(0xFF8B98A5),
    divider = Color(0xFFEFF3F4),
    accent = Color(0xFF1D9BF0),
    switchUncheckedTrack = Color(0xFFCFD9DE),
    switchThumb = Color(0xFFFFFFFF),
    warningSurface = Color(0xFFF7F9F9),
    warningText = Color(0xFF536471),
)

private val SettingsDarkPalette = SettingsPalette(
    background = Color(0xFF000000),
    surfaceSubtle = Color(0xFF16181C),
    primaryText = Color(0xFFE7E9EA),
    secondaryText = Color(0xFF71767B),
    chevronTint = Color(0xFF536471),
    divider = Color(0xFF2F3336),
    accent = Color(0xFF1D9BF0),
    switchUncheckedTrack = Color(0xFF3E4144),
    switchThumb = Color(0xFFFFFFFF),
    warningSurface = Color(0xFF16181C),
    warningText = Color(0xFF8B98A5),
)

val LocalSettingsPalette = staticCompositionLocalOf { SettingsLightPalette }

private val SettingsLightColorScheme = lightColorScheme(
    primary = Color(0xFF1D9BF0),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF0F1419),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F1419),
    surfaceVariant = Color(0xFFF7F9F9),
    onSurfaceVariant = Color(0xFF536471),
    outline = Color(0xFFEFF3F4),
    outlineVariant = Color(0xFFEFF3F4),
)

private val SettingsDarkColorScheme = darkColorScheme(
    primary = Color(0xFF1D9BF0),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFE7E9EA),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFE7E9EA),
    surfaceVariant = Color(0xFF16181C),
    onSurfaceVariant = Color(0xFF71767B),
    outline = Color(0xFF2F3336),
    outlineVariant = Color(0xFF2F3336),
)

@Composable
fun SettingsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) SettingsDarkPalette else SettingsLightPalette
    val colorScheme = if (darkTheme) SettingsDarkColorScheme else SettingsLightColorScheme
    CompositionLocalProvider(LocalSettingsPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
