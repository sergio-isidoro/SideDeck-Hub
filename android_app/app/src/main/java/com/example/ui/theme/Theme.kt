package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.model.ThemeMode

@Immutable
data class DashColors(
    val isDark: Boolean,
    val background: Color,
    val card: Color,
    val card2: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val dim: Color,
    val accent: Color,
    val ok: Color,
    val warn: Color,
    val crit: Color
)

val DarkDashColors = DashColors(
    isDark = true,
    background = DarkBackground,
    card = DarkCard,
    card2 = DarkCard2,
    line = DarkLine,
    text = DarkText,
    muted = DarkMuted,
    dim = DarkDim,
    accent = AccentBlue,
    ok = StatusOk,
    warn = StatusWarn,
    crit = StatusCrit
)

val LightDashColors = DashColors(
    isDark = false,
    background = LightBackground,
    card = LightCard,
    card2 = LightCard2,
    line = LightLine,
    text = LightText,
    muted = LightMuted,
    dim = LightDim,
    accent = AccentBlue,
    ok = StatusOk,
    warn = StatusWarn,
    crit = StatusCrit
)

val LocalDashColors = staticCompositionLocalOf { DarkDashColors }

private val DarkM3Scheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    secondary = AccentViolet,
    onSecondary = Color.White,
    tertiary = StatusOk,
    background = DarkBackground,
    onBackground = DarkText,
    surface = DarkCard,
    onSurface = DarkText,
    surfaceVariant = DarkCard2,
    onSurfaceVariant = DarkMuted,
    outline = DarkLine,
    error = StatusCrit,
    onError = Color.White
)

private val LightM3Scheme = lightColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    secondary = AccentViolet,
    onSecondary = Color.White,
    tertiary = StatusOk,
    background = LightBackground,
    onBackground = LightText,
    surface = LightCard,
    onSurface = LightText,
    surfaceVariant = LightCard2,
    onSurfaceVariant = LightMuted,
    outline = LightLine,
    error = StatusCrit,
    onError = Color.White
)

@Composable
fun AppDashboardTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val dark = themeMode == ThemeMode.DARK
    val dashColors = if (dark) DarkDashColors else LightDashColors
    val colorScheme = if (dark) DarkM3Scheme else LightM3Scheme

    CompositionLocalProvider(LocalDashColors provides dashColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
