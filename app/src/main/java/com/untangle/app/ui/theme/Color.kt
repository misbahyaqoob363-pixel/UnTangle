package com.untangle.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class TangleColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val pastelPurple: Color,
    val pastelYellow: Color,
    val pastelPink: Color,
    val pastelMint: Color,
    val pastelCyan: Color,
    val border: Color,
    val shadow: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val purple: Color,
    val pink: Color,
    val yellow: Color,
    val mint: Color,
    val coral: Color,
    val cyan: Color,
    val warn: Color,
    val danger: Color,
    val dotColor: Color
)

val LightTangleColors = TangleColors(
    isDark = false,
    background = Color(0xFFFFF8EE),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFFFBF2),
    pastelPurple = Color(0xFFF3E8FF),
    pastelYellow = Color(0xFFFFF099),
    pastelPink = Color(0xFFFFE4EF),
    pastelMint = Color(0xFFD1FAE5),
    pastelCyan = Color(0xFFE0F2FE),
    border = Color(0xFF0F0E17),
    shadow = Color(0xFF0F0E17),
    textPrimary = Color(0xFF0F0E17),
    textSecondary = Color(0xFF4A485C),
    purple = Color(0xFF8B3DFF),
    pink = Color(0xFFFF4D8D),
    yellow = Color(0xFFFFE14D),
    mint = Color(0xFF16C784),
    coral = Color(0xFFFF5A5F),
    cyan = Color(0xFF38BDF8),
    warn = Color(0xFFD97706),
    danger = Color(0xFFE11D48),
    dotColor = Color(0x180F0E17)
)

val DarkTangleColors = TangleColors(
    isDark = true,
    background = Color(0xFF211B2B),
    surface = Color(0xFF30263D),
    surfaceElevated = Color(0xFF382D48),
    pastelPurple = Color(0xFF362A4A),
    pastelYellow = Color(0xFF3B3124),
    pastelPink = Color(0xFF3E273B),
    pastelMint = Color(0xFF233A37),
    pastelCyan = Color(0xFF24384B),
    border = Color(0xFF493B58),
    shadow = Color(0xFF15101D),
    textPrimary = Color(0xFFF8F4FF),
    textSecondary = Color(0xFFC5BBD2),
    purple = Color(0xFFB995F5),
    pink = Color(0xFFFF91B5),
    yellow = Color(0xFFFFD84D),
    mint = Color(0xFF34D399),
    coral = Color(0xFFFF5A79),
    cyan = Color(0xFF38BDF8),
    warn = Color(0xFFFFD84D),
    danger = Color(0xFFFF758F),
    dotColor = Color(0x14F8F4FF)
)
