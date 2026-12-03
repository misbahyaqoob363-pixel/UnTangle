package com.untangle.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalTangleColors = staticCompositionLocalOf { LightTangleColors }

object TangleTheme {
    val colors: TangleColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTangleColors.current
}

@Composable
fun UnTangleTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val tangleColors = if (darkTheme) DarkTangleColors else LightTangleColors
    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = tangleColors.purple,
            onPrimary = Color(0xFF0F0E17),
            secondary = tangleColors.pink,
            tertiary = tangleColors.yellow,
            background = tangleColors.background,
            surface = tangleColors.surface,
            onBackground = tangleColors.textPrimary,
            onSurface = tangleColors.textPrimary,
            error = tangleColors.danger
        )
    } else {
        lightColorScheme(
            primary = tangleColors.purple,
            onPrimary = Color.White,
            secondary = tangleColors.pink,
            tertiary = tangleColors.yellow,
            background = tangleColors.background,
            surface = tangleColors.surface,
            onBackground = tangleColors.textPrimary,
            onSurface = tangleColors.textPrimary,
            error = tangleColors.danger
        )
    }

    CompositionLocalProvider(LocalTangleColors provides tangleColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = TangleTypography,
            content = content
        )
    }
}
