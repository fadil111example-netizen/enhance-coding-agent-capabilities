package com.nexus.agent.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

data class Palette(val id: String, val name: String, val light: Color, val dark: Color, val accent: Color)

val Palettes = listOf(
    Palette("aurora", "Aurora", Color(0xFF5B3DF5), Color(0xFFB8A4FF), Color(0xFF22D3EE)),
    Palette("ocean", "Ocean", Color(0xFF0B6BCB), Color(0xFF8CC4FF), Color(0xFF2DD4BF)),
    Palette("emerald", "Emerald", Color(0xFF0F8F5F), Color(0xFF7BE0B0), Color(0xFFFACC15)),
    Palette("sunset", "Sunset", Color(0xFFD9480F), Color(0xFFFFB38A), Color(0xFFF472B6)),
    Palette("rose", "Rose", Color(0xFFC2185B), Color(0xFFFFA6C9), Color(0xFFA78BFA)),
    Palette("mono", "Mono", Color(0xFF2B2F3A), Color(0xFFD7DAE3), Color(0xFF94A3B8)),
)

fun paletteOf(id: String): Palette = Palettes.firstOrNull { it.id == id } ?: Palettes[0]

fun buildScheme(p: Palette, dark: Boolean, amoled: Boolean): ColorScheme {
    return if (dark) {
        val bg = if (amoled) Color.Black else Color(0xFF0D0E13)
        val surf = if (amoled) Color(0xFF08080A) else Color(0xFF13141B)
        darkColorScheme(
            primary = p.dark,
            onPrimary = Color(0xFF12102A),
            primaryContainer = lerp(bg, p.dark, 0.26f),
            onPrimaryContainer = Color(0xFFF3F0FF),
            secondary = p.accent,
            onSecondary = Color(0xFF06141A),
            secondaryContainer = lerp(bg, p.accent, 0.22f),
            onSecondaryContainer = Color(0xFFF0FDFF),
            tertiary = lerp(p.dark, p.accent, 0.5f),
            onTertiary = Color(0xFF101010),
            background = bg,
            onBackground = Color(0xFFE8E9F0),
            surface = surf,
            onSurface = Color(0xFFE8E9F0),
            surfaceVariant = Color(0xFF1E2029),
            onSurfaceVariant = Color(0xFFA9ADBE),
            surfaceContainerLowest = bg,
            surfaceContainerLow = surf,
            surfaceContainer = Color(0xFF181A22),
            surfaceContainerHigh = Color(0xFF1F212B),
            surfaceContainerHighest = Color(0xFF282A35),
            outline = Color(0xFF4A4D5E),
            outlineVariant = Color(0xFF2B2D39),
            error = Color(0xFFFF8A80),
            onError = Color(0xFF2D0A07),
            errorContainer = Color(0xFF4A1C18),
            onErrorContainer = Color(0xFFFFDAD6),
        )
    } else {
        val bg = Color(0xFFF5F6FB)
        lightColorScheme(
            primary = p.light,
            onPrimary = Color.White,
            primaryContainer = lerp(Color.White, p.light, 0.14f),
            onPrimaryContainer = lerp(Color.Black, p.light, 0.7f),
            secondary = lerp(p.accent, Color.Black, 0.25f),
            onSecondary = Color.White,
            secondaryContainer = lerp(Color.White, p.accent, 0.2f),
            onSecondaryContainer = Color(0xFF0B1B1F),
            tertiary = lerp(p.light, p.accent, 0.5f),
            onTertiary = Color.White,
            background = bg,
            onBackground = Color(0xFF15161C),
            surface = Color.White,
            onSurface = Color(0xFF15161C),
            surfaceVariant = Color(0xFFEBEDF5),
            onSurfaceVariant = Color(0xFF5A5E70),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFFAFAFD),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHigh = Color(0xFFF0F1F7),
            surfaceContainerHighest = Color(0xFFE6E8F1),
            outline = Color(0xFF9096AA),
            outlineVariant = Color(0xFFE0E2EC),
            error = Color(0xFFBA1A1A),
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
        )
    }
}

private val NxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun brandBrush(): Brush {
    val cs = MaterialTheme.colorScheme
    return Brush.linearGradient(listOf(cs.primary, cs.tertiary, cs.secondary))
}

@Composable
fun NexusTheme(paletteId: String, darkMode: String, content: @Composable () -> Unit) {
    val dark = when (darkMode) {
        "light" -> false
        "dark", "amoled" -> true
        else -> isSystemInDarkTheme()
    }
    val scheme = buildScheme(paletteOf(paletteId), dark, darkMode == "amoled")
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, shapes = NxShapes, content = content)
}
