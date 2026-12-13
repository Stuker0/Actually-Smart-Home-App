@file:OptIn(ExperimentalMaterial3Api::class)

package com.actuallysmarthome.lights.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.actuallysmarthome.lights.core.LightState
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Hue and saturation shortcuts shown under the colour wheel. */
val quickColours = listOf(0 to 1000, 25 to 1000, 50 to 1000, 120 to 900, 180 to 900, 225 to 1000, 270 to 900, 320 to 800, 30 to 300)

/** Countdown presets in minutes. */
val countdownPresets = listOf(15, 30, 60, 120)

/** The current time, refreshed every few seconds, for "off in 12 min" labels. */
@Composable
fun rememberNow(periodMs: Long = 5_000): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) {
            delay(periodMs)
            now = System.currentTimeMillis()
        }
    }
    return now
}

fun minutesLabel(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

fun remainingLabel(endMs: Long, now: Long): String? {
    if (endMs <= now) return null
    val minutes = ((endMs - now + 59_999) / 60_000).toInt()
    return minutesLabel(minutes)
}

private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
fun clockLabel(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(timeFormat)

/** White (warmth) or colour (wheel + shortcuts). Shared by one light and all lights. */
@Composable
fun LightEditor(st: LightState, onWhite: (Int) -> Unit, onColour: (Int, Int) -> Unit) {
    var tab by remember { mutableIntStateOf(if (st.colour) 1 else 0) }
    var temp by remember { mutableFloatStateOf(st.temp.toFloat()) }

    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("White") })
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Colour") })
        }
        if (tab == 0) {
            Row(Modifier.fillMaxWidth()) {
                Text("Warm", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text("Cool", style = MaterialTheme.typography.labelMedium)
            }
            Slider(value = temp, onValueChange = { temp = it; onWhite(it.toInt()) }, valueRange = 0f..1000f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Candle" to 0, "Warm" to 250, "Neutral" to 500, "Daylight" to 1000).forEach { (name, value) ->
                    FilterChip(
                        selected = !st.colour && st.temp == value,
                        onClick = { temp = value.toFloat(); onWhite(value) },
                        label = { Text(name) },
                    )
                }
            }
        } else {
            ColorWheel(
                h = st.h,
                s = st.s,
                onChange = onColour,
                modifier = Modifier.fillMaxWidth(0.8f).align(Alignment.CenterHorizontally),
            )
            ColourDots(onPick = onColour)
        }
    }
}

@Composable
fun ColourDots(selectedHue: Int? = null, fullSaturation: Boolean = false, onPick: (Int, Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(if (fullSaturation) quickColours.dropLast(1) else quickColours) { (h, s) ->
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(Color.hsv(h.toFloat(), if (fullSaturation) 1f else s / 1000f, 1f))
                    .border(3.dp, if (selectedHue == h) Color.White else Color.Transparent, CircleShape)
                    .clickable { onPick(h, s) },
            )
        }
    }
}
