package com.actuallysmarthome.lights.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Hue around the circle, saturation from the centre out. Reports every move while dragging. */
@Composable
fun ColorWheel(h: Int, s: Int, onChange: (h: Int, s: Int) -> Unit, modifier: Modifier = Modifier) {
    val report by rememberUpdatedState(onChange)
    var picked by remember { mutableStateOf(h to s) }
    LaunchedEffect(h, s) { picked = h to s }

    val hues = remember {
        Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
    }

    Canvas(
        modifier
            .aspectRatio(1f)
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun pick(p: Offset) {
                        val radius = size.width / 2f
                        val d = p - Offset(size.width / 2f, size.height / 2f)
                        val hue = ((Math.toDegrees(atan2(d.y, d.x).toDouble()) + 360.0) % 360.0).toInt()
                        val sat = ((d.getDistance() / radius).coerceIn(0f, 1f) * 1000).toInt()
                        picked = hue to sat
                        report(hue, sat)
                    }

                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        pick(change.position)
                    }
                }
            },
    ) {
        val r = size.minDimension / 2f
        drawCircle(hues, r)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), center, r), r)

        val (ph, ps) = picked
        val a = Math.toRadians(ph.toDouble())
        val dist = ps / 1000f * r
        val dot = center + Offset((cos(a) * dist).toFloat(), (sin(a) * dist).toFloat())
        drawCircle(Color.Black.copy(alpha = 0.35f), 15.dp.toPx(), dot)
        drawCircle(Color.hsv(ph.toFloat(), ps / 1000f, 1f), 12.dp.toPx(), dot)
        drawCircle(Color.White, 12.dp.toPx(), dot, style = Stroke(3.dp.toPx()))
    }
}
