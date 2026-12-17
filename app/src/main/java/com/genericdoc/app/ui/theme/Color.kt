package com.genericdoc.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Identidad de color GenericDoc (sin modo opcional)
val IndigoPrimary = Color(0xFF4F46E5)
val VioletAccent = Color(0xFF7C3AED)
val CyanAccent = Color(0xFF22E6D0)
val AmberWarning = Color(0xFFD97706)
val EmeraldSuccess = Color(0xFF059669)
val CrimsonError = Color(0xFFDC2626)

// Modo claro
val LightBackground = Color(0xFFF2F2F2)
val LightSurface = Color(0xFFFAFAFA)
val LightSurfaceVariant = Color(0xFFE5E7EB)
val LightTextPrimary = Color(0xFF1A1A1A)
val LightTextSecondary = Color(0xFF4B5563)
val LightOutline = Color(0xFF6B7280)
val LightPrimaryContainer = Color(0xFFE0E7FF)
val LightOnPrimaryContainer = Color(0xFF1E1B4B)

// Modo oscuro
val DarkBackground = Color(0xFF000000)
val DarkSurface = Color(0xFF1C1C1C)
val DarkSurfaceVariant = Color(0xFF262630)
val DarkTextPrimary = Color(0xFFEDEDED)
val DarkTextSecondary = Color(0xFFB3B8C4)
val DarkOutline = Color(0xFF71717A)
val DarkPrimary = Color(0xFFA5B4FC)
val DarkOnPrimary = Color(0xFF111033)
val DarkPrimaryContainer = Color(0xFF312E81)
val DarkOnPrimaryContainer = Color(0xFFE0E7FF)

val PrimaryGradientBrush = Brush.linearGradient(
    colors = listOf(VioletAccent, IndigoPrimary)
)
