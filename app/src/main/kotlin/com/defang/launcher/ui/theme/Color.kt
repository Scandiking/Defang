package com.defang.launcher.ui.theme

import androidx.compose.ui.graphics.Color

// Defang palette — intentionally desaturated and quiet.
// The phone should feel less rewarding to use, not more. Text still has to be
// readable: at least 4.5:1 (WCAG AA), see ContrastTest.

val BackgroundDark = Color(0xFF0A0A0A)
val BackgroundLight = Color(0xFFF5F5F5)

val SurfaceDark = Color(0xFF141414)
val SurfaceLight = Color(0xFFFFFFFF)

// Raised surfaces, such as the search bar
val SurfaceHighDark = Color(0xFF1C1C1C)
val SurfaceHighLight = Color(0xFFEBEBEB)

val OnBackgroundDark = Color(0xFFE0E0E0)
val OnBackgroundLight = Color(0xFF1A1A1A)

val SubtleTextDark = Color(0xFF8A8A8A)
val SubtleTextLight = Color(0xFF606060)

// Accent — used sparingly for countdowns and timers only.
// Warm but not red (red = cue; we don't want to be a cue).
val Accent = Color(0xFFB07D4A)
// Darker for light mode, where Accent as text is only 3.3:1 on the background.
val AccentLight = Color(0xFF8F5F30)
val AccentDisabled = Color(0xFF4A3820)

val DestructiveRed = Color(0xFFB04040)
// Lighter for dark mode, where DestructiveRed as text is only 3.2:1 on a surface.
val DestructiveRedDark = Color(0xFFD06A6A)
val SuccessGreen = Color(0xFF4A8C5A)
