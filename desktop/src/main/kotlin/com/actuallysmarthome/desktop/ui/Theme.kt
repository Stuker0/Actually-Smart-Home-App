package com.actuallysmarthome.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.core.LightState
import com.actuallysmarthome.lights.core.Look

private val scheme = darkColorScheme(
    primary = Color(0xFFFFC857),
    onPrimary = Color(0xFF231A00),
    background = Color(0xFF0F1114),
    surface = Color(0xFF1F232B),
    onSurface = Color(0xFFE6E8EC),
    onSurfaceVariant = Color(0xFF8B929D),
    surfaceVariant = Color(0xFF1F232B),
    surfaceContainer = Color(0xFF1F232B),
    surfaceContainerHigh = Color(0xFF1F232B),
    surfaceContainerHighest = Color(0xFF2A2F39),
    outline = Color(0xFF2A2F38),
    error = Color(0xFFFF6B6B),
)

private val shapes = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)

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
