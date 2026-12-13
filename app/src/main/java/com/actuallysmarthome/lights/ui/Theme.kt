package com.actuallysmarthome.lights.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.actuallysmarthome.lights.core.LightState
import com.actuallysmarthome.lights.core.Look

private val scheme = darkColorScheme(
    primary = Color(0xFFFFC857),
    onPrimary = Color(0xFF2B1F00),
    primaryContainer = Color(0xFF4A3B12),
    onPrimaryContainer = Color(0xFFFFE3A3),
    secondaryContainer = Color(0xFF33363F),
    onSecondaryContainer = Color(0xFFE3E2E9),
    background = Color(0xFF111318),
    surface = Color(0xFF111318),
    surfaceVariant = Color(0xFF1D2027),
    surfaceContainer = Color(0xFF1D2027),
    surfaceContainerLow = Color(0xFF191C22),
    surfaceContainerHigh = Color(0xFF262930),
    surfaceContainerHighest = Color(0xFF2E3139),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, content = content)

private val warm = Color(0xFFFFB86B)
private val cool = Color(0xFFDDE8FF)

/** A colour that represents what the light looks like, for dots and chips. */
fun swatch(colour: Boolean, h: Int, s: Int, v: Int, temp: Int): Color =
    if (colour) {
        Color.hsv((h % 360).toFloat(), (s / 1000f).coerceIn(0f, 1f), 0.5f + 0.5f * (v / 1000f).coerceIn(0f, 1f))
    } else {
        lerp(warm, cool, (temp / 1000f).coerceIn(0f, 1f))
    }

fun LightState.swatch() = swatch(colour, h, s, v, temp)
fun Look.swatch() = swatch(colour, h, s, v, temp)
