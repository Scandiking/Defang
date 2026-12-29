package com.defang.launcher.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text colours must stay readable: WCAG AA, 4.5:1 for normal text. */
class ContrastTest {

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun check(name: String, scheme: ColorScheme) {
        val texts = mapOf(
            "onSurface" to scheme.onSurface,
            "onSurfaceVariant" to scheme.onSurfaceVariant,
            "primary" to scheme.primary,
            "error" to scheme.error,
        )
        val backgrounds = mapOf(
            "background" to scheme.background,
            "surface" to scheme.surface,
            "surfaceContainerHigh" to scheme.surfaceContainerHigh,
        )
        for ((text, fg) in texts) for ((back, bg) in backgrounds) {
            val ratio = contrast(fg, bg)
            assertTrue("$name: $text on $back is $ratio:1", ratio >= 4.5f)
        }
    }

    @Test
    fun `text colours pass AA in dark mode`() = check("dark", DarkColorScheme)

    @Test
    fun `text colours pass AA in light mode`() = check("light", LightColorScheme)
}
